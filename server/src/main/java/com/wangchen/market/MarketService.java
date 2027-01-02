package com.wangchen.market;

import cn.dev33.satoken.stp.StpUtil;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wangchen.common.BusinessException;
import com.wangchen.common.TimeProvider;
import com.wangchen.gamedata.GameDataRegistry;
import com.wangchen.item.ItemGrantService;
import com.wangchen.item.ItemGrantService.StoredItem;
import com.wangchen.mail.MailService;
import com.wangchen.mail.MailService.Attachments;
import com.wangchen.player.PlayerAccess;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class MarketService {
    public enum Category { ALL, ELIXIR, EQUIP, MATERIAL, TOKEN }
    public enum Sort { LATEST, PRICE_ASC, PRICE_DESC }
    public record Listing(long id, long sellerId, String sellerName, String itemCode, String category, int quantity,
                          JsonNode itemSnapshot, long priceStones, String status, Long buyerId, String buyerName,
                          long taxStones, Instant expiresAt, Instant soldAt, Instant createdAt) {
        StoredItem item() { return new StoredItem(itemCode, quantity, itemSnapshot.path("extraData")); }
    }
    public record Page(List<Listing> listings, int page, int pageSize, long total) {}
    public record MarketPrice(String itemCode, int baseUnitPrice, long activeListings, long activeQuantity,
                              int discountPercent, int suggestedUnitPrice) {
        static MarketPrice quote(String code, int base, long lots, long quantity) {
            // Count both lots and units so splitting a stack is not required to affect supply.
            int discount = lots >= 10 || quantity >= 60 ? 30
                    : lots >= 7 || quantity >= 40 ? 20
                    : lots >= 4 || quantity >= 20 ? 10 : 0;
            int suggested = (int) Math.max(1, (base * (100L - discount) + 50) / 100);
            return new MarketPrice(code, base, lots, quantity, discount, suggested);
        }
    }
    private static final int PAGE_SIZE = 20;
    private final JdbcTemplate jdbc;
    private final PlayerAccess access;
    private final GameDataRegistry data;
    private final ItemGrantService grants;
    private final MailService mail;
    private final TimeProvider time;
    private final ObjectMapper json;
    private final BigDecimal taxRate;

    public MarketService(JdbcTemplate jdbc, PlayerAccess access, GameDataRegistry data, ItemGrantService grants,
                         MailService mail, TimeProvider time, ObjectMapper json,
                         @Value("${wangchen.market.tax-rate:0.05}") BigDecimal taxRate) {
        this.jdbc = jdbc;
        this.access = access;
        this.data = data;
        this.grants = grants;
        this.mail = mail;
        this.time = time;
        this.json = json;
        if (taxRate.signum() < 0 || taxRate.compareTo(BigDecimal.ONE) >= 0)
            throw new IllegalArgumentException("坊市税率须在 [0,1) 范围内");
        this.taxRate = taxRate;
    }

    public List<MarketPrice> prices() {
        record Supply(long lots, long quantity) {}
        var supply = new HashMap<String, Supply>();
        jdbc.query("""
                SELECT item_code, count(*), sum(quantity) FROM market_listings
                WHERE status = 'ACTIVE' AND expires_at > ? GROUP BY item_code
                """, rs -> {
                    supply.put(rs.getString(1), new Supply(rs.getLong(2), rs.getLong(3)));
                }, Timestamp.from(time.now()));
        var prices = new ArrayList<MarketPrice>();
        var empty = new Supply(0, 0);
        for (var item : data.readView().collection("items")) {
            String code = item.path("code").asText();
            var stock = supply.getOrDefault(code, empty);
            prices.add(MarketPrice.quote(code, item.path("marketBasePrice").asInt(), stock.lots(), stock.quantity()));
        }
        return prices;
    }

    public Page browse(Category category, String keyword, Sort sort, int page) {
        if (page < 1 || keyword.length() > 80) throw new BusinessException(400, "页码或搜索词无效");
        String where = " FROM market_listings WHERE status = 'ACTIVE' AND expires_at > ?";
        List<Object> args = new ArrayList<>();
        args.add(Timestamp.from(time.now()));
        if (category != Category.ALL) {
            where += " AND category = ?";
            args.add(category.name());
        }
        if (!keyword.isBlank()) {
            where += " AND strpos(lower(item_snapshot->>'name'), lower(?)) > 0";
            args.add(keyword.strip());
        }
        String order = switch (sort) {
            case LATEST -> "created_at DESC";
            case PRICE_ASC -> "price_stones ASC";
            case PRICE_DESC -> "price_stones DESC";
        };
        long total = jdbc.queryForObject("SELECT count(*)" + where, Long.class, args.toArray());
        args.add(PAGE_SIZE);
        args.add((page - 1L) * PAGE_SIZE);
        var rows = jdbc.query("SELECT *" + where + " ORDER BY " + order + ", id DESC LIMIT ? OFFSET ?",
                this::mapListing, args.toArray());
        return new Page(rows, page, PAGE_SIZE, total);
    }

    public List<Listing> myListings() {
        return jdbc.query("""
                SELECT * FROM market_listings WHERE seller_id = ? AND status = 'ACTIVE'
                ORDER BY created_at DESC, id DESC
                """, this::mapListing, currentPlayerId());
    }

    public List<Listing> history() {
        long playerId = currentPlayerId();
        return jdbc.query("""
                SELECT * FROM market_listings WHERE status = 'SOLD' AND (seller_id = ? OR buyer_id = ?)
                ORDER BY sold_at DESC, id DESC LIMIT 30
                """, this::mapListing, playerId, playerId);
    }

    private long currentPlayerId() {
        var ids = jdbc.queryForList("""
                SELECT p.id FROM players p JOIN users u ON u.id = p.user_id WHERE u.id = ? AND u.status = 1
                """, Long.class, StpUtil.getLoginIdAsLong());
        if (ids.isEmpty()) throw new BusinessException(404, "当前角色不存在或已停用");
        return ids.getFirst();
    }

    @Transactional
    public Listing list(long itemId, int quantity, long priceStones) {
        if (itemId <= 0 || quantity <= 0 || priceStones < 1 || priceStones > 99_999_999)
            throw new BusinessException(400, "物品、数量或售价无效");
        var seller = access.lockCurrent();
        access.requireNoBattle(seller);
        if (jdbc.queryForObject("SELECT count(*) FROM market_listings WHERE seller_id = ? AND status = 'ACTIVE'",
                Integer.class, seller.getId()) >= 10) throw new BusinessException(409, "最多同时寄售十笔物品");
        var items = jdbc.query("""
                SELECT item_code, category, quantity, status, extra_data FROM player_items
                WHERE id = ? AND player_id = ? FOR UPDATE
                """, (rs, row) -> new BagItem(rs.getString("item_code"), rs.getString("category"), rs.getInt("quantity"),
                rs.getString("status"), parse(rs.getString("extra_data"))), itemId, seller.getId());
        if (items.isEmpty()) throw new BusinessException(404, "物品不存在");
        var item = items.getFirst();
        if (!"BAG".equals(item.status())) throw new BusinessException(409, "仅可寄售储物袋内物品");
        if (quantity > item.quantity() || ("EQUIP".equals(item.category()) && item.quantity() != 1))
            throw new BusinessException(409, "物品数量不足或装备数量无效");
        var config = data.require("items", item.code());
        if (!config.path("category").asText().equals(item.category()) || !item.extra().isObject())
            throw new BusinessException(409, "物品数据异常");
        if (item.extra().hasNonNull("pendingAffixes")) throw new BusinessException(409, "请先在器房确认洗练结果");
        var snapshot = json.createObjectNode().put("itemCode", item.code()).put("category", item.category())
                .put("name", config.path("name").asText(item.code())).put("quantity", quantity);
        snapshot.set("extraData", item.extra());
        Instant now = time.now();
        if (quantity == item.quantity()) {
            jdbc.update("DELETE FROM player_items WHERE id = ? AND player_id = ?", itemId, seller.getId());
        } else {
            jdbc.update("""
                    UPDATE player_items SET quantity = quantity - ?, version = version + 1, updated_at = ?
                    WHERE id = ? AND player_id = ?
                    """, quantity, Timestamp.from(now), itemId, seller.getId());
        }
        Listing listing = jdbc.queryForObject("""
                INSERT INTO market_listings(seller_id, seller_name, item_code, category, quantity, item_snapshot,
                                            price_stones, expires_at, created_at)
                VALUES (?, ?, ?, ?, ?, CAST(? AS jsonb), ?, ?, ?) RETURNING *
                """, this::mapListing, seller.getId(), seller.getDaoName(), item.code(), item.category(), quantity,
                snapshot.toString(), priceStones, Timestamp.from(now.plus(72, ChronoUnit.HOURS)), Timestamp.from(now));
        audit(seller.getId(), "MARKET_LIST", listing, -quantity, 0, now);
        return listing;
    }

    private record BagItem(String code, String category, int quantity, String status, JsonNode extra) {}

    @Transactional
    public Listing buy(long id) {
        Listing listing = lockActive(id);
        requireOpen(listing, time.now());
        if (listing.sellerId() == currentPlayerId()) throw new BusinessException(409, "不能购买自己的挂单");
        var buyer = access.lockCurrent();
        access.requireNoBattle(buyer);
        long price = listing.priceStones();
        if (buyer.getSpiritStones() < price) throw new BusinessException(409, "灵石不足");
        requireSeller(listing);
        Instant now = time.now();
        requireOpen(listing, now);
        long tax = price == 1 ? 0 : Math.max(1, taxRate.multiply(BigDecimal.valueOf(price)).longValue());
        jdbc.update("UPDATE players SET spirit_stones = spirit_stones - ?, version = version + 1 WHERE id = ?",
                price, buyer.getId());
        grants.restore(buyer.getId(), listing.item(), now);
        Listing sold = jdbc.queryForObject("""
                UPDATE market_listings SET status = 'SOLD', buyer_id = ?, buyer_name = ?, tax_stones = ?,
                    sold_at = ?, version = version + 1 WHERE id = ? RETURNING *
                """, this::mapListing, buyer.getId(), buyer.getDaoName(), tax, Timestamp.from(now), id);
        mail.send(sold.sellerId(), MailService.Type.MARKET_PROCEEDS, "坊市成交回款",
                "【%s】×%d 已售出，成交价 %d 灵石，灵税 %d 灵石，实得 %d 灵石。".formatted(
                        sold.itemSnapshot().path("name").asText(), sold.quantity(), price, tax, price - tax),
                new Attachments(price - tax, List.of()));
        audit(buyer.getId(), "MARKET_BUY", sold, sold.quantity(), -price, now);
        // Inventory left at listing; actual proceeds are credited only by MAIL_CLAIM.
        audit(sold.sellerId(), "MARKET_SELL", sold, 0, 0, now);
        return sold;
    }

    private static void requireOpen(Listing listing, Instant now) {
        if (!listing.expiresAt().isAfter(now)) throw new BusinessException(409, "挂单已到期");
    }

    private Listing lockActive(long id) {
        var rows = jdbc.query("SELECT * FROM market_listings WHERE id = ? FOR UPDATE", this::mapListing, id);
        if (rows.isEmpty()) throw new BusinessException(404, "挂单不存在");
        var listing = rows.getFirst();
        if (!"ACTIVE".equals(listing.status())) throw new BusinessException(409, "挂单已结束");
        return listing;
    }

    // Death holds the player before closing listings. Never wait in reverse order for the mail FK.
    private void requireSeller(Listing listing) {
        if (jdbc.queryForList("SELECT id FROM players WHERE id = ? FOR KEY SHARE SKIP LOCKED",
                Long.class, listing.sellerId()).isEmpty()) throw new BusinessException(409, "摊主状态变化，请稍后重试");
    }

    @Transactional
    public Listing cancel(long id) {
        long playerId = currentPlayerId();
        Listing listing = lockActive(id);
        if (listing.sellerId() != playerId) throw new BusinessException(403, "只能下架自己的挂单");
        requireSeller(listing);
        return returnItem(listing, !listing.expiresAt().isAfter(time.now()));
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void expire(long id) {
        var rows = jdbc.query("""
                SELECT * FROM market_listings WHERE id = ? AND status = 'ACTIVE' AND expires_at <= ?
                FOR UPDATE SKIP LOCKED
                """, this::mapListing, id, Timestamp.from(time.now()));
        if (rows.isEmpty()) return;
        Listing listing = rows.getFirst();
        requireSeller(listing);
        returnItem(listing, true);
    }

    private Listing returnItem(Listing listing, boolean expired) {
        Listing closed = jdbc.queryForObject("""
                UPDATE market_listings SET status = ?, version = version + 1 WHERE id = ? RETURNING *
                """, this::mapListing, expired ? "EXPIRED" : "CANCELLED", listing.id());
        mail.send(listing.sellerId(), MailService.Type.MARKET_RETURN, expired ? "坊市到期退件" : "坊市下架退件",
                "【%s】×%d 已退回，请领取附件。".formatted(listing.itemSnapshot().path("name").asText(), listing.quantity()),
                new Attachments(0, List.of(listing.item())));
        return closed;
    }

    private void audit(long playerId, String source, Listing listing, int quantity, long delta, Instant now) {
        var change = json.createObjectNode().put("listingId", listing.id()).put("itemCode", listing.itemCode())
                .put("quantity", quantity).put("priceStones", listing.priceStones()).put("taxStones", listing.taxStones());
        jdbc.update("""
                INSERT INTO economy_logs(player_id, source_type, delta_stones, item_changes, created_at)
                VALUES (?, ?, ?, CAST(? AS jsonb), ?)
                """, playerId, source, delta, json.createArrayNode().add(change).toString(), Timestamp.from(now));
    }

    private Listing mapListing(ResultSet rs, int row) throws SQLException {
        Timestamp sold = rs.getTimestamp("sold_at");
        return new Listing(rs.getLong("id"), rs.getLong("seller_id"), rs.getString("seller_name"),
                rs.getString("item_code"), rs.getString("category"), rs.getInt("quantity"), parse(rs.getString("item_snapshot")),
                rs.getLong("price_stones"), rs.getString("status"), rs.getObject("buyer_id", Long.class),
                rs.getString("buyer_name"), rs.getLong("tax_stones"), rs.getTimestamp("expires_at").toInstant(),
                sold == null ? null : sold.toInstant(), rs.getTimestamp("created_at").toInstant());
    }

    private JsonNode parse(String text) {
        try { return json.readTree(text); }
        catch (JsonProcessingException e) { throw new IllegalStateException("物品快照无效", e); }
    }
}
