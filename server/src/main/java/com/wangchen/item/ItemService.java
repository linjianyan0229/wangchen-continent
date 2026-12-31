package com.wangchen.item;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.wangchen.common.BusinessException;
import com.wangchen.common.TimeProvider;
import com.wangchen.gamedata.GameDataRegistry;
import com.wangchen.idle.IdleService;
import com.wangchen.player.PlayerAccess;
import com.wangchen.player.PlayerEntity;
import com.wangchen.player.PlayerStatCalculator;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ItemService {
    private final JdbcTemplate jdbc;
    private final GameDataRegistry data;
    private final ObjectMapper mapper;
    private final PlayerAccess access;
    private final PlayerStatCalculator stats;
    private final TimeProvider time;
    private final EquipmentAffixGenerator affixes;
    private final ItemGrantService grants;
    private final IdleService idle;

    public ItemService(JdbcTemplate jdbc, GameDataRegistry data, ObjectMapper mapper,
                       PlayerAccess access, PlayerStatCalculator stats, TimeProvider time, ItemGrantService grants, IdleService idle) {
        this.jdbc = jdbc;
        this.data = data;
        this.mapper = mapper;
        this.access = access;
        this.stats = stats;
        this.time = time;
        this.affixes = new EquipmentAffixGenerator(mapper);
        this.grants = grants;
        this.idle = idle;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Map<String, Object> use(Long itemId) {
        PlayerEntity player = lockPlayer();
        Item item = lockItem(player.getId(), itemId, "BAG");
        JsonNode config = config(item);
        requireRealm(player, config.path("requiredRealmOrder").asInt(1));
        Instant now = time.now();
        String message;
        String skillCode = config.path("learnsSkillCode").asText();
        if (!skillCode.isBlank()) {
            JsonNode skill = data.require("skills", skillCode);
            requireRealm(player, skill.path("unlockRealmOrder").asInt(1));
            Integer known = jdbc.queryForObject("""
                    SELECT COUNT(*) FROM player_skills WHERE player_id = ? AND skill_code = ?
                    """, Integer.class, player.getId(), skillCode);
            if (known != null && known > 0) throw new BusinessException(409, "已学会该功法，无需重复使用书卷");
            jdbc.update("""
                    INSERT INTO player_skills (player_id, skill_code, level, proficiency, is_main_cultivation)
                    VALUES (?, ?, 1, 0, false)
                    """, player.getId(), skillCode);
            consume(item, now);
            stats.recalculate(player, false);
            message = "领悟了【" + skill.path("name").asText(skillCode) + "】";
        } else {
            if (!"ELIXIR".equals(item.category())) throw new BusinessException(400, "该物品不能直接使用");
            JsonNode effect = config.path("useEffect");
            String type = effect.path("type").asText();
            if ("BREAKTHROUGH_RATE_BONUS".equals(type)) throw new BusinessException(400, "破境丹请在突破境界时使用");
            Map<String, Integer> statChanges = new java.util.LinkedHashMap<>();
            Instant buffUntil = null;
            BigDecimal buffRatio = null;
            if ("PERMANENT_STAT".equals(type)) {
                JsonNode statConfig = effect.path("stats");
                if (!statConfig.isObject() || statConfig.isEmpty()) throw new IllegalStateException("永久属性丹配置无效");
                int maximum = effect.path("maxUseCount").asInt();
                if (maximum <= 0) throw new IllegalStateException("永久属性丹上限配置无效");
                Integer persistedUsage = jdbc.queryForObject("SELECT COALESCE((SELECT used_count FROM player_elixir_usage WHERE player_id=? AND item_code=? FOR UPDATE),0)",
                        Integer.class, player.getId(), item.code());
                int used = persistedUsage == null ? 0 : persistedUsage;
                if (used >= maximum) throw new BusinessException(409, "此种永久属性丹已达终生服用上限");
                jdbc.update("""
                        INSERT INTO player_elixir_usage(player_id,item_code,used_count,updated_at) VALUES(?,?,1,?)
                        ON CONFLICT(player_id,item_code) DO UPDATE SET used_count=player_elixir_usage.used_count+1,updated_at=EXCLUDED.updated_at
                        """, player.getId(), item.code(), Timestamp.from(now));
                consume(item, now);
                statConfig.fields().forEachRemaining(field -> {
                    if ("maxHp".equals(field.getKey())) player.setHp(Math.addExact(player.getHp(), field.getValue().intValue()));
                    if ("maxMp".equals(field.getKey())) player.setMp(Math.addExact(player.getMp(), field.getValue().intValue()));
                    statChanges.put(field.getKey(), field.getValue().intValue());
                });
                stats.recalculate(player, false);
            } else if ("HEAL".equals(type) || "RESTORE_MP".equals(type) || "DUAL_RECOVERY".equals(type)) {
                int hp = player.getHp(), mp = player.getMp();
                ElixirRecovery.apply(player, effect);
                consume(item, now);
                jdbc.update("UPDATE players SET hp = ?, mp = ?, version = version + 1 WHERE id = ?",
                        player.getHp(), player.getMp(), player.getId());
                if (player.getHp() != hp) statChanges.put("hp", player.getHp() - hp);
                if (player.getMp() != mp) statChanges.put("mp", player.getMp() - mp);
            } else if ("EXP_BUFF".equals(type)) {
                Instant current = player.getExpBuffUntil();
                boolean active = current != null && current.isAfter(now);
                int maxHours = effect.path("maxHours").asInt();
                Instant cap = now.plusSeconds(maxHours * 3600L);
                buffUntil = (active ? current : now).plusSeconds(effect.path("durationHours").asLong() * 3600);
                if (buffUntil.isAfter(cap)) throw new BusinessException(409, "续香将超过 " + maxHours + " 小时上限，请稍后再用");
                // Account for elapsed time at the previous rate before changing the remaining window.
                if (current != null && player.getIdleSettledAt().isBefore(current)) idle.settle();
                buffRatio = effect.path("ratio").decimalValue();
                if (active) buffRatio = buffRatio.max(player.getExpBuffRatio());
                jdbc.update("UPDATE players SET exp_buff_started_at=?,exp_buff_until=?,exp_buff_ratio=?,version=version+1 WHERE id=?",
                        Timestamp.from(now), Timestamp.from(buffUntil), buffRatio, player.getId());
                consume(item, now);
            } else throw new BusinessException(400, "该丹药只能在突破或战斗中使用");
            message = "服用了【" + config.path("name").asText(item.code()) + "】";
            Map<String, Object> result = new java.util.LinkedHashMap<>();
            if (buffUntil != null) {
                String pct = buffRatio.movePointRight(2).stripTrailingZeros().toPlainString();
                message = "燃起" + config.path("name").asText() + "，挂机修为提升 " + pct + "%，持续至 " + java.time.format.DateTimeFormatter.ofPattern("MM-dd HH:mm")
                        .withZone(java.time.ZoneId.of("Asia/Shanghai")).format(buffUntil) + "（北京时间）";
                result.put("expBuffUntil", buffUntil);
                result.put("expBuffRatio", buffRatio);
            }
            result.put("message", message); result.put("itemCode", item.code()); result.put("useEffect", effect);
            result.put("statChanges", statChanges); result.put("elixirUsage", elixirUsage(player.getId()));
            audit(player.getId(), "ITEM_USE", List.of(Map.of("itemId", item.id(), "itemCode", item.code(), "quantity", -1)), now);
            return result;
        }
        audit(player.getId(), "ITEM_USE", List.of(Map.of(
                "itemId", item.id(), "itemCode", item.code(), "quantity", -1)), now);
        return Map.of("message", message);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Map<String, Object> equip(Long itemId) {
        PlayerEntity player = lockPlayer();
        Item item = lockItem(player.getId(), itemId, "BAG");
        JsonNode config = config(item);
        String slot = config.path("equipSlot").asText();
        if (!"EQUIP".equals(item.category()) || item.quantity() != 1 || !ItemGrantService.SLOTS.contains(slot)) {
            throw new BusinessException(400, "该物品不是有效的单件装备");
        }
        requireRealm(player, config.path("requiredRealmOrder").asInt(1));
        ObjectNode extra = affixes.initialize(config, item.extra());
        Instant now = time.now();
        // The player lock serializes all slot changes, including when the slot was empty.
        List<Item> previous = jdbc.query("""
                SELECT * FROM player_items WHERE player_id = ? AND status = 'EQUIPPED'
                    AND equip_slot = ? ORDER BY id FOR UPDATE
                """, (rs, row) -> readItem(rs), player.getId(), slot);
        jdbc.update("""
                UPDATE player_items SET status = 'BAG', version = version + 1, updated_at = ?
                WHERE player_id = ? AND status = 'EQUIPPED' AND equip_slot = ?
                """, Timestamp.from(now), player.getId(), slot);
        int changed = jdbc.update("""
                UPDATE player_items SET status = 'EQUIPPED', equip_slot = ?, extra_data = CAST(? AS jsonb),
                    version = version + 1, updated_at = ? WHERE id = ? AND player_id = ? AND status = 'BAG'
                """, slot, json(extra), Timestamp.from(now), item.id(), player.getId());
        requireChanged(changed);
        stats.recalculate(player, false);
        var changes = mapper.createArrayNode();
        for (Item old : previous) changes.addObject().put("itemId", old.id()).put("itemCode", old.code())
                .put("quantity", 0).put("fromStatus", "EQUIPPED").put("toStatus", "BAG").put("slot", slot);
        changes.addObject().put("itemId", item.id()).put("itemCode", item.code()).put("quantity", 0)
                .put("fromStatus", "BAG").put("toStatus", "EQUIPPED").put("slot", slot);
        audit(player.getId(), "ITEM_EQUIP", changes, now);
        return Map.of("message", "穿戴了【" + config.path("name").asText(item.code()) + "】");
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Map<String, Object> unequip(Long itemId) {
        PlayerEntity player = lockPlayer();
        return unequipLocked(player, lockItem(player.getId(), itemId, "EQUIPPED"));
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Map<String, Object> unequipSlot(String slot) {
        PlayerEntity player = lockPlayer();
        if (slot == null || !ItemGrantService.SLOTS.contains(slot)) throw new BusinessException(400, "无效装备槽位");
        List<Long> ids = jdbc.query("""
                SELECT id FROM player_items WHERE player_id = ? AND equip_slot = ? AND status = 'EQUIPPED'
                ORDER BY id FOR UPDATE
                """, (rs, row) -> rs.getLong("id"), player.getId(), slot);
        if (ids.isEmpty()) throw new BusinessException(409, "该槽位没有已穿戴的装备");
        return unequipLocked(player, lockItem(player.getId(), ids.getFirst(), "EQUIPPED"));
    }

    private Map<String, Object> unequipLocked(PlayerEntity player, Item item) {
        JsonNode config = config(item);
        if (!"EQUIP".equals(item.category())) throw new BusinessException(400, "该物品不是装备");
        Instant now = time.now();
        requireChanged(jdbc.update("""
                UPDATE player_items SET status = 'BAG', version = version + 1, updated_at = ?
                WHERE id = ? AND player_id = ? AND status = 'EQUIPPED'
                """, Timestamp.from(now), item.id(), player.getId()));
        stats.recalculate(player, false);
        audit(player.getId(), "ITEM_UNEQUIP", List.of(Map.of("itemId", item.id(), "itemCode", item.code(),
                "quantity", 0, "fromStatus", "EQUIPPED", "toStatus", "BAG")), now);
        return Map.of("message", "卸下了【" + config.path("name").asText(item.code()) + "】");
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Map<String, Object> recycle(List<Long> itemIds) {
        List<Long> ids = ItemRecycleRequest.normalize(itemIds);
        PlayerEntity player = lockPlayer();
        String placeholders = String.join(",", Collections.nCopies(ids.size(), "?"));
        List<Object> parameters = new ArrayList<>();
        parameters.add(player.getId());
        parameters.addAll(ids);
        // Lock the entire batch before validating it. All inventory writers lock the player first.
        List<Item> items = jdbc.query("SELECT * FROM player_items WHERE player_id = ? AND id IN ("
                        + placeholders + ") ORDER BY id ASC FOR UPDATE",
                (rs, row) -> readItem(rs), parameters.toArray());
        if (items.size() != ids.size()) throw new BusinessException(409, "回收物品不存在或不属于当前角色");
        var view = data.readView();
        var changes = mapper.createArrayNode();
        long total = 0;
        int stoneCount = 0;
        long balance;
        try {
            for (Item item : items) {
                if (!"BAG".equals(item.status()) || !"EQUIP".equals(item.category()) || item.quantity() != 1) {
                    throw new BusinessException(409, "只能回收储物袋中的单件装备");
                }
                JsonNode config;
                try { config = view.require("items", item.code()); }
                catch (BusinessException error) { throw new BusinessException(409, "回收装备配置不存在"); }
                if (item.extra().hasNonNull("pendingAffixes")) throw new BusinessException(409, "请先处理待确认的洗练结果");
                long value = EquipmentRecycleValue.calculate(config, item.extra());
                total = Math.addExact(total, value);
                var change = changes.addObject().put("itemId", item.id()).put("itemCode", item.code())
                        .put("quantity", -1).put("spiritStonesGained", value);
                int reforgeStones = EquipmentRecycleValue.reforgeStones(config);
                stoneCount += reforgeStones;
                if (reforgeStones > 0) change.put("reforgeStonesGained", reforgeStones);
            }
            balance = Math.addExact(player.getSpiritStones(), total);
        } catch (ArithmeticException error) {
            throw new BusinessException(409, "回收后灵石超出上限");
        }
        int deleted = jdbc.update("DELETE FROM player_items WHERE player_id = ? AND id IN ("
                        + placeholders + ") AND status = 'BAG' AND category = 'EQUIP' AND quantity = 1",
                parameters.toArray());
        if (deleted != ids.size()) throw new BusinessException(409, "回收物品已变化，请刷新后重试");
        if (stoneCount > 0) grants.grant(player.getId(), "mat_reforge_stone", stoneCount, time.now());
        requireChanged(jdbc.update("UPDATE players SET spirit_stones = ?, version = version + 1 WHERE id = ?",
                balance, player.getId()));
        requireChanged(jdbc.update("""
                INSERT INTO economy_logs (player_id, source_type, delta_stones, item_changes, created_at)
                VALUES (?, 'EQUIP_RECYCLE', ?, CAST(? AS jsonb), ?)
                """, player.getId(), total, json(changes), Timestamp.from(time.now())));
        return Map.of("reforgeStonesGained", stoneCount, "recycledCount", items.size(), "spiritStonesGained", total, "spiritStones", balance,
                "message", "已炼化回收 " + items.size() + " 件法器，获得 " + total + " 灵石" + (stoneCount > 0 ? "、洗练灵石 ×" + stoneCount : "") + "。");
    }

    private Map<String, Integer> elixirUsage(long playerId) {
        Map<String, Integer> result = data.readView().initialElixirUsage();
        jdbc.query("SELECT item_code,used_count FROM player_elixir_usage WHERE player_id=?",
                rs -> { result.put(rs.getString("item_code"), rs.getInt("used_count")); }, playerId);
        return result;
    }

    private PlayerEntity lockPlayer() {
        PlayerEntity player = access.lockCurrent();
        access.requireNoBattle(player);
        return player;
    }

    /** Internal battle operation; joins the room action transaction and never heals by itself. */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public String consumeItem(long playerId, long itemId, int quantity, String source) {
        if (quantity != 1 || !"BATTLE_POTION".equals(source)) throw new IllegalArgumentException("Invalid battle consumption");
        PlayerEntity player = access.lockPlayer(playerId);
        if (player.getFlags() == null || !player.getFlags().containsKey("activeBattleId"))
            throw new BusinessException(409, "当前没有进行中的战斗");
        Item item = lockItem(playerId, itemId, "BAG");
        if (!"ELIXIR".equals(item.category())) throw new BusinessException(400, "只能服用战斗丹药");
        int version = jdbc.queryForObject("SELECT version FROM player_items WHERE id=? AND player_id=?", Integer.class, itemId, playerId);
        int changed = item.quantity() == 1
                ? jdbc.update("DELETE FROM player_items WHERE id=? AND player_id=? AND status='BAG' AND quantity=1 AND version=?", itemId, playerId, version)
                : jdbc.update("UPDATE player_items SET quantity=quantity-1,version=version+1,updated_at=? WHERE id=? AND player_id=? AND status='BAG' AND quantity=? AND version=?",
                    Timestamp.from(time.now()), itemId, playerId, item.quantity(), version);
        requireChanged(changed);
        audit(playerId, source, List.of(Map.of("itemId", itemId, "itemCode", item.code(), "quantity", -1)), time.now());
        return item.code();
    }

    private Item lockItem(long playerId, Long itemId, String status) {
        if (itemId == null || itemId <= 0) throw new BusinessException(400, "请提供有效的 itemId");
        List<Item> items = jdbc.query("SELECT * FROM player_items WHERE id = ? AND player_id = ? FOR UPDATE",
                (rs, row) -> readItem(rs), itemId, playerId);
        if (items.isEmpty()) throw new BusinessException(404, "物品不存在或不属于当前角色");
        Item item = items.getFirst();
        if (!status.equals(item.status())) throw new BusinessException(409, "物品状态已变化，请刷新储物袋");
        return item;
    }

    private Item readItem(java.sql.ResultSet rs) throws java.sql.SQLException {
        try {
            return new Item(rs.getLong("id"), rs.getLong("player_id"), rs.getString("item_code"),
                    rs.getString("category"), rs.getInt("quantity"), rs.getString("status"),
                    mapper.readTree(rs.getString("extra_data")));
        } catch (JsonProcessingException error) {
            throw new IllegalStateException("物品附加数据无效", error);
        }
    }

    private JsonNode config(Item item) {
        JsonNode config = data.require("items", item.code());
        if (!item.category().equals(config.path("category").asText())) {
            throw new IllegalStateException("物品分类与配置不符");
        }
        return config;
    }

    private void consume(Item item, Instant now) {
        int changed = item.quantity() == 1
                ? jdbc.update("DELETE FROM player_items WHERE id = ? AND player_id = ? AND status = 'BAG' AND quantity = 1",
                    item.id(), item.playerId())
                : jdbc.update("""
                    UPDATE player_items SET quantity = quantity - 1, version = version + 1, updated_at = ?
                    WHERE id = ? AND player_id = ? AND status = 'BAG' AND quantity > 1
                    """, Timestamp.from(now), item.id(), item.playerId());
        requireChanged(changed);
    }

    private void audit(long playerId, String source, Object changes, Instant now) {
        jdbc.update("""
                INSERT INTO economy_logs (player_id, source_type, item_changes, created_at)
                VALUES (?, ?, CAST(? AS jsonb), ?)
                """, playerId, source, json(changes), Timestamp.from(now));
    }

    private String json(Object value) {
        try { return mapper.writeValueAsString(value); }
        catch (JsonProcessingException error) { throw new IllegalStateException("无法序列化物品数据", error); }
    }


    private static void requireRealm(PlayerEntity player, int required) {
        if (player.getRealmOrder() < required) throw new BusinessException(403, "境界不足，暂时无法使用该物品或学习功法");
    }

    private static void requireChanged(int changed) {
        if (changed != 1) throw new BusinessException(409, "物品已变化，请刷新后重试");
    }

    private record Item(long id, long playerId, String code, String category, int quantity,
                        String status, JsonNode extra) { }
}
