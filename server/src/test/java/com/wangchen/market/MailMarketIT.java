package com.wangchen.market;

import cn.dev33.satoken.stp.StpUtil;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wangchen.battle.ws.OnlineSessionRegistry;
import com.wangchen.common.BusinessException;
import com.wangchen.common.GlobalExceptionHandler;
import com.wangchen.common.TimeProvider;
import com.wangchen.gamedata.GameDataRegistry;
import com.wangchen.item.ItemGrantService;
import com.wangchen.item.ItemGrantService.StoredItem;
import com.wangchen.mail.MailController;
import com.wangchen.mail.MailNotifier;
import com.wangchen.mail.MailService;
import com.wangchen.mail.MailService.Attachments;
import com.wangchen.mail.MailService.Type;
import com.wangchen.player.PlayerAccess;
import java.net.URI;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.contains;
import static org.mockito.Mockito.mockStatic;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringJUnitConfig(MailMarketIT.Config.class)
class MailMarketIT {
    private static final String SCHEMA = "mail_market_it_" + UUID.randomUUID().toString().replace("-", "");
    private static final Instant NOW = Instant.parse("2026-12-12T02:00:00Z");
    private static final String HERB = "mat_spirit_herb";
    private static final String SWORD = "equip_jade_sword";
    private static final String EXTRA = """
            {"affixes":[{"code":"keen_edge","name":"锋锐","stat":"atk","value":4}],"origin":{"seed":17}}
            """;
    private static DataSource testDataSource;
    @Autowired JdbcTemplate jdbc;
    @Autowired MailService mail;
    @Autowired MarketService market;
    @Autowired MarketExpiryJob job;
    @Autowired TransactionTemplate transactions;
    @Autowired ObjectMapper json;
    private Account seller, buyer;
    private record Account(long user, long id) {}

    @BeforeEach
    void setup() {
        jdbc.execute("TRUNCATE mails, market_listings, economy_logs, users CASCADE");
        seller = account("卖家");
        buyer = account("买家");
    }

    @AfterAll
    static void cleanup() {
        if (testDataSource != null) new JdbcTemplate(testDataSource).execute("DROP SCHEMA " + SCHEMA + " CASCADE");
    }

    private Account account(String name) {
        long user = number("INSERT INTO users(username,password_hash) VALUES (?, 'fixture') RETURNING id", name);
        long player = number("""
                INSERT INTO players(user_id, dao_name, spirit_root, realm_code, spirit_stones,
                                    hp, max_hp, mp, max_mp, atk, def, spd, idle_region_code)
                VALUES (?, ?, 'WOOD', 'LIANQI_1', 1000, 10, 10, 10, 10, 1, 1, 1, 'wild_bluestone') RETURNING id
                """, user, name);
        return new Account(user, player);
    }

    private long item(Account owner, String code, int count, String extra) {
        boolean equip = SWORD.equals(code);
        return number("""
                INSERT INTO player_items(player_id, item_code, category, quantity, equip_slot, extra_data)
                VALUES (?, ?, ?, ?, ?, CAST(? AS jsonb)) RETURNING id
                """, owner.id(), code, equip ? "EQUIP" : "MATERIAL", count, equip ? "WEAPON" : null, extra);
    }

    private long number(String sql, Object... args) { return jdbc.queryForObject(sql, Long.class, args); }
    private long stones(Account who) { return number("SELECT spirit_stones FROM players WHERE id=?", who.id()); }
    private long inventory(Account who, String extra) {
        return number("SELECT coalesce(sum(quantity),0) FROM player_items WHERE player_id=? AND extra_data=CAST(? AS jsonb)",
                who.id(), extra);
    }

    private <T> T as(Account who, Supplier<T> action) {
        try (var auth = mockStatic(StpUtil.class)) {
            auth.when(StpUtil::getLoginIdAsLong).thenReturn(who.user());
            return action.get();
        }
    }

    private void race(Account a, Runnable first, Account b, Runnable second) throws Exception {
        var barrier = new CyclicBarrier(2);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var left = pool.submit(contender(a, first, barrier));
            var right = pool.submit(contender(b, second, barrier));
            assertThat(List.of(left.get(15, TimeUnit.SECONDS), right.get(15, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder(0, 409);
        }
    }

    private Callable<Integer> contender(Account who, Runnable action, CyclicBarrier barrier) {
        return () -> {
            barrier.await(5, TimeUnit.SECONDS);
            try { return as(who, () -> { action.run(); return 0; }); }
            catch (BusinessException e) { return e.getCode(); }
        };
    }

    @Test
    void competingBuyersTransferOneExactItemAndOneNetPayment() throws Exception {
        var rival = account("另一买家");
        long bagId = item(seller, SWORD, 1, EXTRA);
        var lot = as(seller, () -> market.list(bagId, 1, 119));
        assertThat(lot.expiresAt()).isEqualTo(NOW.plus(72, ChronoUnit.HOURS));
        assertThat(lot.itemSnapshot().path("extraData")).isEqualTo(json.readTree(EXTRA));
        assertThat(inventory(seller, EXTRA)).isZero();
        race(buyer, () -> market.buy(lot.id()), rival, () -> market.buy(lot.id()));
        var sold = as(seller, market::history).getFirst();
        assertThat(sold.status()).isEqualTo("SOLD");
        assertThat(sold.taxStones()).isEqualTo(5);
        assertThat(sold.soldAt()).isEqualTo(NOW);
        Account winner = sold.buyerId() == buyer.id() ? buyer : rival;
        Account loser = winner == buyer ? rival : buyer;
        assertThat(as(winner, market::history)).containsExactly(sold);
        assertThat(stones(winner)).isEqualTo(881);
        assertThat(stones(loser)).isEqualTo(1000);
        assertThat(inventory(winner, EXTRA)).isOne();
        assertThat(inventory(loser, EXTRA)).isZero();
        assertThat(number("SELECT count(*) FROM economy_logs WHERE source_type='MARKET_BUY' AND delta_stones=-119")).isOne();
        assertThat(number("SELECT count(*) FROM economy_logs WHERE source_type='MARKET_SELL' AND delta_stones=0")).isOne();
        assertThat(stones(seller)).isEqualTo(1000);
        var inbox = as(seller, () -> mail.list(1));
        assertThat(inbox.mails()).hasSize(1);
        var proceeds = inbox.mails().getFirst();
        assertThat(proceeds.mailType()).isEqualTo(Type.MARKET_PROCEEDS);
        assertThat(proceeds.attachments().spiritStones()).isEqualTo(114);
        race(seller, () -> mail.claim(proceeds.id()), seller, () -> mail.claim(proceeds.id()));
        assertThat(stones(seller)).isEqualTo(1114);
        assertThat(number("SELECT count(*) FROM economy_logs WHERE source_type='MAIL_CLAIM' AND delta_stones=114")).isOne();
    }

    @ParameterizedTest
    @CsvSource({"1,0", "2,1", "19,1", "40,2"})
    void taxAndStackSplitting(int price, int tax) {
        long bagId = item(seller, HERB, 5, "{}");
        item(buyer, HERB, 4, "{}");
        var lot = as(seller, () -> market.list(bagId, 2, price));
        assertThat(inventory(seller, "{}")).isEqualTo(3);
        assertThat(as(buyer, () -> market.buy(lot.id())).taxStones()).isEqualTo(tax);
        assertThat(inventory(buyer, "{}")).isEqualTo(6);
        assertThat(number("SELECT count(*) FROM player_items WHERE player_id=?", buyer.id())).isOne();
        as(seller, mail::claimAll);
        assertThat(stones(seller)).isEqualTo(1000 + price - tax);
    }

    @Test
    void cancelAndExpiryNeverRerollOrDuplicate() {
        long first = item(seller, SWORD, 1, EXTRA);
        long second = item(seller, SWORD, 1, "{}");
        var a = as(seller, () -> market.list(first, 1, 15));
        var b = as(seller, () -> market.list(second, 1, 20));
        assertThatThrownBy(() -> as(buyer, () -> market.cancel(a.id()))).isInstanceOf(BusinessException.class);
        assertThat(as(seller, () -> market.cancel(a.id())).status()).isEqualTo("CANCELLED");
        assertThatThrownBy(() -> as(seller, () -> market.cancel(a.id()))).isInstanceOf(BusinessException.class);
        jdbc.update("UPDATE market_listings SET expires_at=? WHERE id=?", Timestamp.from(NOW), b.id());
        assertThatThrownBy(() -> as(buyer, () -> market.buy(b.id()))).isInstanceOf(BusinessException.class);
        job.expireDue();
        job.expireDue();
        assertThat(number("SELECT count(*) FROM market_listings WHERE status='EXPIRED' AND version=1")).isOne();
        assertThat(number("SELECT count(*) FROM mails WHERE mail_type='MARKET_RETURN'")).isEqualTo(2);
        assertThat(as(seller, mail::claimAll).affected()).isEqualTo(2);
        assertThat(as(seller, mail::claimAll).affected()).isZero();
        assertThat(inventory(seller, EXTRA)).isOne();
        assertThat(inventory(seller, "{}")).isOne();
    }

    @Test
    void failedReturnDoesNotRollBackTheNextListingAndIsRetried() {
        long id = item(seller, HERB, 2, "{}");
        var a = as(seller, () -> market.list(id, 1, 1));
        as(seller, () -> market.list(id, 1, 1));
        jdbc.update("UPDATE market_listings SET expires_at=?", Timestamp.from(NOW));
        jdbc.update("UPDATE market_listings SET item_snapshot=item_snapshot - 'extraData' WHERE id=?", a.id());
        job.expireDue();
        assertThat(number("SELECT count(*) FROM mails")).isOne();
        assertThat(as(seller, market::myListings)).extracting(MarketService.Listing::id).containsExactly(a.id());
        jdbc.update("UPDATE market_listings SET item_snapshot=CAST(? AS jsonb) WHERE id=?", a.itemSnapshot().toString(), a.id());
        job.expireDue();
        assertThat(number("SELECT count(*) FROM mails")).isEqualTo(2);
    }

    @Test
    void purchaseDoesNotWaitForSellerLockHeldByDeathCleanup() {
        long bagId = item(seller, HERB, 1, "{}");
        var lot = as(seller, () -> market.list(bagId, 1, 40));
        try (var pool = Executors.newSingleThreadExecutor()) {
            transactions.executeWithoutResult(tx -> {
                number("SELECT id FROM players WHERE id = ? FOR UPDATE", seller.id());
                var purchase = pool.submit(() -> as(buyer, () -> market.buy(lot.id())));
                assertThatThrownBy(() -> purchase.get(5, TimeUnit.SECONDS))
                        .hasCauseInstanceOf(BusinessException.class).hasRootCauseMessage("摊主状态变化，请稍后重试");
            });
        }
        assertThat(stones(buyer)).isEqualTo(1000);
        assertThat(as(seller, market::myListings)).containsExactly(lot);
        assertThat(number("SELECT count(*) FROM mails")).isZero();
        assertThat(as(buyer, () -> market.buy(lot.id())).status()).isEqualTo("SOLD");
    }

    @Test
    void claimAllRollsBackEarlierCreditsWhenLaterItemOverflows() {
        item(seller, HERB, Integer.MAX_VALUE, "{}");
        mail.send(seller.id(), Type.MARKET_PROCEEDS, "回款", "", new Attachments(80, List.of()));
        mail.send(seller.id(), Type.MARKET_RETURN, "退件", "",
                new Attachments(0, List.of(new StoredItem(HERB, 1, json.createObjectNode()))));
        assertThatThrownBy(() -> as(seller, mail::claimAll)).isInstanceOf(DataIntegrityViolationException.class);
        assertThat(stones(seller)).isEqualTo(1000);
        assertThat(inventory(seller, "{}")).isEqualTo(Integer.MAX_VALUE);
        var inbox = as(seller, () -> mail.list(1));
        assertThat(inbox.unreadCount()).isEqualTo(2);
        assertThat(inbox.unclaimedCount()).isEqualTo(2);
        assertThat(number("SELECT count(*) FROM economy_logs")).isZero();
    }

    @Test
    void fullStackRollsBackDebitAndLeavesEscrowIntact() {
        long id = item(seller, HERB, 1, "{}");
        item(buyer, HERB, Integer.MAX_VALUE, "{}");
        var lot = as(seller, () -> market.list(id, 1, 99));
        assertThatThrownBy(() -> as(buyer, () -> market.buy(lot.id()))).isInstanceOf(DataIntegrityViolationException.class);
        assertThat(stones(buyer)).isEqualTo(1000);
        assertThat(inventory(buyer, "{}")).isEqualTo(Integer.MAX_VALUE);
        assertThat(as(seller, market::myListings)).containsExactly(lot);
        assertThat(number("SELECT count(*) FROM mails")).isZero();
        assertThat(number("SELECT count(*) FROM economy_logs WHERE source_type <> 'MARKET_LIST'")).isZero();
    }

    @Test
    void ownershipBattleBalanceAndCapAreCheckedBeforeSpending() {
        long id = item(seller, HERB, 12, "{}");
        long equipped = item(seller, SWORD, 1, EXTRA);
        jdbc.update("UPDATE player_items SET status='EQUIPPED' WHERE id=?", equipped);
        assertThatThrownBy(() -> as(seller, () -> market.list(equipped, 1, 20))).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> as(buyer, () -> market.list(id, 1, 20))).isInstanceOf(BusinessException.class);
        var expensive = as(seller, () -> market.list(id, 1, 99_999_999));
        assertThatThrownBy(() -> as(buyer, () -> market.buy(expensive.id()))).hasMessageContaining("灵石不足");
        var cheap = as(seller, () -> market.list(id, 1, 1));
        assertThatThrownBy(() -> as(seller, () -> market.buy(cheap.id()))).hasMessageContaining("自己");
        jdbc.update("UPDATE players SET flags=jsonb_build_object('inBattle',true)");
        assertThatThrownBy(() -> as(buyer, () -> market.buy(cheap.id()))).hasMessageContaining("激战");
        assertThatThrownBy(() -> as(seller, () -> market.list(id, 1, 20))).hasMessageContaining("激战");
        jdbc.update("UPDATE players SET flags='{}'");
        for (int i = 0; i < 8; i++) as(seller, () -> market.list(id, 1, 10));
        assertThatThrownBy(() -> as(seller, () -> market.list(id, 1, 10))).hasMessageContaining("十笔");
        assertThat(as(seller, market::myListings)).hasSize(10);
        assertThat(inventory(seller, "{}")).isEqualTo(2);
        assertThat(stones(buyer)).isEqualTo(1000);
    }

    @Test
    void onlyOwnersCanReadOrClaimAndCleanupProtectsPendingAttachments() throws Exception {
        mail.sendNotice(seller.id(), "宗门", "审批通过");
        long id = mail.send(seller.id(), Type.SYSTEM, "补偿", "请查收",
                new Attachments(50, List.of(new StoredItem(HERB, 2, json.readTree(EXTRA)))));
        var page = as(seller, () -> mail.list(1));
        assertThat(page.unreadCount()).isEqualTo(2);
        assertThat(page.unclaimedCount()).isOne();
        var notice = page.mails().getLast();
        assertThat(notice.mailType()).isEqualTo(Type.SECT_NOTICE);
        assertThat(notice.expiresAt()).isEqualTo(NOW.plus(30, ChronoUnit.DAYS));
        assertThatThrownBy(() -> as(buyer, () -> mail.read(id))).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> as(buyer, () -> mail.claim(id))).isInstanceOf(BusinessException.class);
        as(seller, () -> mail.read(notice.id()));
        as(seller, () -> mail.read(id));
        assertThat(as(seller, mail::cleanup).affected()).isOne();
        assertThat(as(seller, mail::claimAll).affected()).isOne();
        assertThat(inventory(seller, EXTRA)).isEqualTo(2);
        assertThat(stones(seller)).isEqualTo(1050);
        assertThat(as(seller, mail::cleanup).affected()).isOne();
        assertThat(as(seller, () -> mail.list(1)).mails()).isEmpty();
    }

    @Test
    void inboxCapDoesNotDestroyOlderRewardsAndExpiredMailCannotBeClaimed() {
        mail.send(seller.id(), Type.SYSTEM, "旧回款", "", new Attachments(12, List.of()));
        jdbc.update("""
                INSERT INTO mails(receiver_id,mail_type,title,content,expires_at,created_at)
                SELECT ?, 'SYSTEM', '通知', '', ?, ? FROM generate_series(1,100)
                """, seller.id(), Timestamp.from(NOW.plusSeconds(1)), Timestamp.from(NOW));
        long expired = mail.send(seller.id(), Type.SYSTEM, "已过期", "", new Attachments(50, List.of()));
        jdbc.update("UPDATE mails SET expires_at=? WHERE id=?", Timestamp.from(NOW), expired);
        var last = as(seller, () -> mail.list(5));
        assertThat(last.total()).isEqualTo(100);
        assertThat(last.mails()).hasSize(20);
        assertThat(last.unclaimedCount()).isOne();
        assertThat(as(seller, () -> mail.list(6)).mails()).isEmpty();
        assertThatThrownBy(() -> as(seller, () -> mail.claim(expired))).isInstanceOf(BusinessException.class);
        assertThat(as(seller, mail::claimAll).affected()).isOne();
        assertThat(stones(seller)).isEqualTo(1012);
    }

    @Test
    void publicPricesUseAllLiveLotsAcrossSellersAndIgnoreAskingPricesAndClosedLots() throws Exception {
        var mvc = MockMvcBuilders.standaloneSetup(new MarketController(market)).build();
        long id = item(seller, HERB, 50, "{}");
        var sold = as(seller, () -> market.list(id, 1, 2));
        as(buyer, () -> market.buy(sold.id()));
        var cancelled = as(seller, () -> market.list(id, 1, 10));
        as(seller, () -> market.cancel(cancelled.id()));
        var expired = as(seller, () -> market.list(id, 20, 20));
        jdbc.update("UPDATE market_listings SET expires_at=? WHERE id=?", Timestamp.from(NOW), expired.id());
        var herb = "$.data[?(@.itemCode == '" + HERB + "')]";
        mvc.perform(get("/api/market/prices")).andExpect(status().isOk())
                .andExpect(jsonPath(herb + ".activeListings").value(contains(0)))
                .andExpect(jsonPath(herb + ".suggestedUnitPrice").value(contains(10)));

        long other = item(buyer, HERB, 25, "{\"source\":1}");
        as(seller, () -> market.list(id, 18, 99_999_999));
        var lot = as(buyer, () -> market.list(other, 2, 1));
        as(seller, () -> market.list(item(seller, SWORD, 1, EXTRA), 1, 400));
        mvc.perform(get("/api/market/prices"))
                .andExpect(jsonPath(herb + ".activeListings").value(contains(2)))
                .andExpect(jsonPath(herb + ".activeQuantity").value(contains(20)))
                .andExpect(jsonPath(herb + ".suggestedUnitPrice").value(contains(9)))
                .andExpect(jsonPath("$.data[?(@.itemCode == '" + SWORD + "')].discountPercent").value(contains(0)));
        as(buyer, () -> market.cancel(lot.id()));
        mvc.perform(get("/api/market/prices"))
                .andExpect(jsonPath(herb + ".suggestedUnitPrice").value(contains(10)));
        assertThat(as(seller, market::myListings)).extracting(MarketService.Listing::priceStones)
                .contains(99_999_999L);
    }

    @Test
    void marketAndMailHttpContractsRejectFractionalPricesAndHandleReturns() throws Exception {
        var mvc = MockMvcBuilders.standaloneSetup(new MarketController(market), new MailController(mail))
                .setControllerAdvice(new GlobalExceptionHandler()).build();
        long id = item(seller, HERB, 3, "{}");
        try (var auth = mockStatic(StpUtil.class)) {
            auth.when(StpUtil::getLoginIdAsLong).thenReturn(seller.user());
            for (String price : List.of("1.25", "0", "100000000", "null", "4", "8")) {
                mvc.perform(post("/api/market/listings").contentType(MediaType.APPLICATION_JSON).content("""
                        {"itemId":%d,"quantity":1,"priceStones":%s}
                        """.formatted(id, price))).andExpect(price.equals("4") || price.equals("8")
                        ? status().isOk() : status().isBadRequest());
            }
            mvc.perform(get("/api/market/listings").param("category", "MATERIAL").param("keyword", "灵草")
                    .param("sort", "PRICE_ASC")).andExpect(status().isOk()).andExpect(jsonPath("$.data.total").value(2))
                    .andExpect(jsonPath("$.data.listings[0].priceStones").value(4));
            mvc.perform(get("/api/market/listings").param("category", "EQUIP"))
                    .andExpect(jsonPath("$.data.total").value(0));
            mvc.perform(post("/api/market/listings/{id}/cancel", market.myListings().getFirst().id()))
                    .andExpect(status().isOk());
            mvc.perform(get("/api/mails")).andExpect(jsonPath("$.data.unclaimedCount").value(1))
                    .andExpect(jsonPath("$.data.mails[0].isRead").value(false));
            mvc.perform(post("/api/mails/claim-all")).andExpect(jsonPath("$.data.affected").value(1));
            mvc.perform(delete("/api/mails/cleanup")).andExpect(jsonPath("$.data.affected").value(1));
        }
    }

    @Configuration
    @EnableTransactionManagement
    @Import({GameDataRegistry.class, PlayerAccess.class, ItemGrantService.class, MailService.class, MailNotifier.class,
            OnlineSessionRegistry.class, MarketService.class, MarketExpiryJob.class})
    static class Config {
        @Bean DataSource dataSource() throws Exception {
            String url = System.getenv().getOrDefault("TEST_DATABASE_URL", "jdbc:postgresql://127.0.0.1:55432/wangchen_test");
            if (!url.startsWith("jdbc:postgresql://")) throw new IllegalStateException("Expected PostgreSQL _test URL");
            URI target = URI.create(url.substring(5));
            if (target.getHost() == null || target.getUserInfo() != null || target.getFragment() != null
                    || target.getQuery() != null || !target.getPath().matches("/[A-Za-z0-9_]+_test")) {
                throw new IllegalStateException("Integration tests require a plain PostgreSQL _test URL");
            }
            String password = System.getenv("TEST_DATABASE_PASSWORD");
            if (password == null || password.isBlank()) throw new IllegalStateException("TEST_DATABASE_PASSWORD required");
            String username = System.getenv().getOrDefault("TEST_DATABASE_USERNAME", "wangchen");
            DriverManagerDataSource base = new DriverManagerDataSource(url, username, password);
            try (var connection = base.getConnection(); var statement = connection.createStatement();
                 var rows = statement.executeQuery("SELECT current_database()")) {
                if (!rows.next() || !rows.getString(1).matches("[A-Za-z0-9_]+_test")) {
                    throw new IllegalStateException("Actual database must end in _test");
                }
            }
            Flyway.configure().dataSource(base).schemas(SCHEMA).defaultSchema(SCHEMA).load().migrate();
            testDataSource = new DriverManagerDataSource(url + "?currentSchema=" + SCHEMA, username, password);
            return testDataSource;
        }
        @Bean JdbcTemplate jdbc(DataSource source) { return new JdbcTemplate(source); }
        @Bean DataSourceTransactionManager transactionManager(DataSource source) { return new DataSourceTransactionManager(source); }
        @Bean TransactionTemplate transactions(DataSourceTransactionManager manager) { return new TransactionTemplate(manager); }
        @Bean ObjectMapper mapper() { return new ObjectMapper(); }
        @Bean TimeProvider time() { return new TimeProvider(Clock.fixed(NOW, ZoneOffset.UTC)); }
    }
}
