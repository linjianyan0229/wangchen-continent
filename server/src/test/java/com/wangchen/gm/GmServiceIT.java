package com.wangchen.gm;

import cn.dev33.satoken.stp.StpUtil;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wangchen.common.BusinessException;
import com.wangchen.common.TimeProvider;
import com.wangchen.gamedata.GameDataRegistry;
import com.wangchen.item.ItemGrantService;
import com.wangchen.player.PlayerAccess;
import java.net.URI;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Supplier;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.core.io.DefaultResourceLoader;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DelegatingDataSource;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.interceptor.TransactionInterceptor;

import static org.assertj.core.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.mockito.Mockito.mockStatic;

/** Real services and transaction proxy, restricted to a private schema in a _test database. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class GmServiceIT {
    private static final Instant NOW = Instant.parse("2026-12-10T12:00:00Z");
    private final ObjectMapper mapper = new ObjectMapper();
    private String schema;
    private JdbcTemplate rootJdbc;
    private JdbcTemplate jdbc;
    private DataSource dataSource;
    private GmService service;
    private long actorUserId;
    private long ordinaryUserId;
    private long playerId;
    private long otherPlayerId;

    @BeforeAll
    void createPrivateSchemaAndRealTransactionProxy() {
        String password = System.getenv("TEST_DATABASE_PASSWORD");
        assumeTrue(password != null && !password.isBlank(), "Set TEST_DATABASE_PASSWORD to run isolated GM PostgreSQL tests");
        String url = environment("TEST_DATABASE_URL", "jdbc:postgresql://127.0.0.1:55432/wangchen_test");
        requireTestDatabase(url);
        DriverManagerDataSource root = new DriverManagerDataSource(
                url, environment("TEST_DATABASE_USERNAME", "wangchen"), password);
        rootJdbc = new JdbcTemplate(root);
        rootJdbc.execute((ConnectionCallback<Void>) connection -> {
            requireTestDatabase(connection.getMetaData().getURL());
            if (!connection.getCatalog().matches("[A-Za-z0-9_]+_test")) {
                throw new IllegalStateException("GM tests require an actual _test database");
            }
            return null;
        });
        schema = "gm_test_" + UUID.randomUUID().toString().replace("-", "");
        rootJdbc.execute("CREATE SCHEMA " + schema);
        dataSource = new DelegatingDataSource(root) {
            @Override
            public Connection getConnection() throws SQLException {
                Connection connection = super.getConnection();
                connection.setSchema(schema);
                return connection;
            }
        };
        Flyway.configure().dataSource(dataSource).schemas(schema).defaultSchema(schema)
                .locations("classpath:db/migration").load().migrate();
        jdbc = new JdbcTemplate(dataSource);
        GameDataRegistry registry = new GameDataRegistry(mapper, new DefaultResourceLoader());
        registry.initialize();
        GmService target = new GmService(jdbc, new PlayerAccess(jdbc),
                new ItemGrantService(jdbc, registry, mapper), registry, mapper,
                new TimeProvider(Clock.fixed(NOW, ZoneOffset.UTC)));
        TransactionInterceptor transaction = new TransactionInterceptor();
        transaction.setTransactionManager(new DataSourceTransactionManager(dataSource));
        transaction.setTransactionAttributeSource(new AnnotationTransactionAttributeSource());
        ProxyFactory proxy = new ProxyFactory(target);
        proxy.setProxyTargetClass(true);
        proxy.addAdvice(transaction);
        service = (GmService) proxy.getProxy();
    }

    @BeforeEach
    void createFreshAccountsAndPlayers() {
        actorUserId = createUser("GM");
        ordinaryUserId = createUser("PLAYER");
        playerId = createPlayer(ordinaryUserId);
        otherPlayerId = createPlayer(createUser("PLAYER"));
    }

    @AfterAll
    void dropOnlyOwnedTestSchema() {
        if (rootJdbc != null && schema != null) {
            assertThat(schema).matches("gm_test_[a-f0-9]{32}");
            rootJdbc.execute("DROP SCHEMA " + schema + " CASCADE");
        }
    }

    @Test
    void gmWithoutOwnPlayerCanGrantAnotherPlayerAndAuditOperatorWithoutChangingOtherPlayers() throws Exception {
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM players WHERE user_id = ?", Long.class, actorUserId)).isZero();
        Map<String, Object> untouched = player(otherPlayerId);
        authenticated(actorUserId, () -> service.grant(request(100L, 30L, Integer.MAX_VALUE, "elixir_hp_small", 2)));
        assertThat(player(playerId)).containsEntry("exp", 110L).containsEntry("spirit_stones", 50L)
                .containsEntry("stamina", 100).containsEntry("version", 1)
                .containsEntry("stamina_updated_at", Timestamp.from(NOW));
        assertThat(player(otherPlayerId)).isEqualTo(untouched);
        assertThat(jdbc.queryForObject("SELECT quantity FROM player_items WHERE player_id = ?", Integer.class, playerId)).isEqualTo(2);
        JsonNode audit = mapper.readTree(jdbc.queryForObject(
                "SELECT item_changes::text FROM economy_logs WHERE player_id = ?", String.class, playerId));
        assertThat(audit.isArray()).isTrue();
        assertThat(audit.get(0).path("actorUserId").asLong()).isEqualTo(actorUserId);
        assertThat(audit.get(0).path("resources").path("exp").asLong()).isEqualTo(100);
        assertThat(audit.get(0).path("resources").path("stamina").asInt()).isEqualTo(3);
        assertThat(audit.get(0).path("resources").path("staminaRecovered").asInt()).isEqualTo(2);
        assertThat(audit.get(1).path("quantity").asInt()).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT delta_stones FROM economy_logs WHERE player_id = ?", Long.class, playerId)).isEqualTo(30L);
        assertThat(audits(otherPlayerId)).isZero();
    }

    @Test
    void databaseRoleAndStatusChangesImmediatelyRevokeBothOperations() {
        Map<String, Object> before = player(playerId);
        assertStatus(403, () -> authenticated(ordinaryUserId, () -> service.grant(request(1L, null, null, null, null))));
        assertStatus(403, () -> authenticated(ordinaryUserId, service::reload));
        jdbc.update("UPDATE users SET role = 'PLAYER' WHERE id = ?", actorUserId);
        assertStatus(403, () -> authenticated(actorUserId, () -> service.grant(request(1L, null, null, null, null))));
        assertStatus(403, () -> authenticated(actorUserId, service::reload));
        jdbc.update("UPDATE users SET role = 'GM', status = 0 WHERE id = ?", actorUserId);
        assertStatus(403, () -> authenticated(actorUserId, () -> service.grant(request(1L, null, null, null, null))));
        assertStatus(403, () -> authenticated(actorUserId, service::reload));
        jdbc.update("DELETE FROM users WHERE id = ?", actorUserId);
        assertStatus(401, () -> authenticated(actorUserId, service::reload));
        assertThat(player(playerId)).isEqualTo(before);
        assertThat(audits(playerId)).isZero();
    }

    @Test
    void staminaGrantSettlesNaturalRecoveryAndPreservesTheRemainingSeconds() {
        jdbc.update("UPDATE players SET stamina=10, stamina_updated_at=? WHERE id=?",
                Timestamp.from(NOW.minusSeconds(26)), playerId);
        authenticated(actorUserId, () -> service.grant(request(null, null, 1, null, null)));
        assertThat(player(playerId)).containsEntry("stamina", 13)
                .containsEntry("stamina_updated_at", Timestamp.from(NOW.minusSeconds(2)));
        jdbc.update("UPDATE players SET stamina=10, stamina_updated_at=? WHERE id=?",
                Timestamp.from(NOW.minusSeconds(26)), playerId);
        authenticated(actorUserId, () -> service.grant(request(1L, null, 0, null, null)));
        assertThat(player(playerId)).containsEntry("stamina", 12)
                .containsEntry("stamina_updated_at", Timestamp.from(NOW.minusSeconds(2)));
    }

    @Test
    void sectIdentityPersistsMapsAuditsAndBlankResets() throws Exception {
        authenticated(actorUserId, () -> service.playerSect(new GmPlayerSectRequest(playerId, " 青云宗 ", "内门弟子")));
        assertThat(player(playerId)).containsEntry("sect_name", "青云宗").containsEntry("sect_title", "内门弟子");
        JsonNode audit = mapper.readTree(jdbc.queryForObject(
                "SELECT item_changes::text FROM economy_logs WHERE player_id=?", String.class, playerId)).get(0);
        assertThat(audit.path("actorUserId").asLong()).isEqualTo(actorUserId);
        assertThat(audit.path("before").path("sectName").asText()).isEqualTo("散修");
        assertThat(audit.path("after").path("sectTitle").asText()).isEqualTo("内门弟子");
        authenticated(actorUserId, () -> service.playerSect(new GmPlayerSectRequest(playerId, "　", null)));
        assertThat(player(playerId)).containsEntry("sect_name", "散修").containsEntry("sect_title", "无门无派");
    }

    @Test
    void sectAuditFailureRollsBackIdentityAndVersion() {
        Map<String, Object> before = player(playerId);
        jdbc.execute("ALTER TABLE economy_logs ADD CONSTRAINT gm_sect_reject CHECK (player_id <> " + playerId + ")");
        try {
            assertThatThrownBy(() -> authenticated(actorUserId,
                    () -> service.playerSect(new GmPlayerSectRequest(playerId, "青云宗", "长老"))))
                    .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
            assertThat(player(playerId)).isEqualTo(before);
        } finally {
            jdbc.execute("ALTER TABLE economy_logs DROP CONSTRAINT gm_sect_reject");
        }
    }

    @Test
    void missingTargetInvalidItemAndBattleDoNotChangeResourcesOrInventory() {
        Map<String, Object> before = player(playerId);
        assertStatus(404, () -> authenticated(actorUserId, () -> service.grant(
                new GmGrantRequest(Long.MAX_VALUE, 1L, null, null, null, null))));
        assertThatThrownBy(() -> authenticated(actorUserId, () -> service.grant(request(1L, null, null, "missing_item", 1))))
                .isInstanceOf(BusinessException.class);
        assertStatus(400, () -> authenticated(actorUserId, () -> service.grant(request(-1L, null, null, null, null))));
        assertThat(player(playerId)).isEqualTo(before);
        jdbc.update("UPDATE players SET flags = '{\"inBattle\":true}'::jsonb WHERE id = ?", playerId);
        Map<String, Object> inBattle = player(playerId);
        assertStatus(409, () -> authenticated(actorUserId, () -> service.grant(request(1L, null, null, null, null))));
        assertThat(player(playerId)).isEqualTo(inBattle);
        assertThat(audits(playerId)).isZero();
        assertThat(inventory(playerId)).isEmpty();
    }

    @Test
    void auditFailureRollsBackResourcesItemsRecoveryTimestampAndVersion() {
        Map<String, Object> before = player(playerId);
        jdbc.execute("ALTER TABLE economy_logs ADD CONSTRAINT gm_test_reject CHECK (player_id <> " + playerId + " OR source_type <> 'GM')");
        try {
            assertStatus(409, () -> authenticated(actorUserId, () -> service.grant(request(100L, 30L, 50, "elixir_hp_small", 2))));
            assertThat(player(playerId)).isEqualTo(before);
            assertThat(inventory(playerId)).isEmpty();
            assertThat(audits(playerId)).isZero();
        } finally {
            jdbc.execute("ALTER TABLE economy_logs DROP CONSTRAINT gm_test_reject");
        }
    }

    @Test
    void equipmentFailureAfterFirstInsertRollsBackPartialItemsAndResourceWrite() {
        Map<String, Object> before = player(playerId);
        jdbc.execute("CREATE UNIQUE INDEX gm_test_single_item ON player_items (player_id) WHERE player_id = " + playerId);
        try {
            assertStatus(409, () -> authenticated(actorUserId, () -> service.grant(request(1L, 1L, 1, "equip_jade_sword", 2))));
            assertThat(player(playerId)).isEqualTo(before);
            assertThat(inventory(playerId)).isEmpty();
            assertThat(audits(playerId)).isZero();
        } finally {
            jdbc.execute("DROP INDEX gm_test_single_item");
        }
    }

    @Test
    void itemStackOverflowIs409AndRollsBackEarlierResourceUpdate() {
        jdbc.update("""
                INSERT INTO player_items (player_id, item_code, category, quantity)
                VALUES (?, 'elixir_hp_small', 'ELIXIR', ?)
                """, playerId, Integer.MAX_VALUE);
        Map<String, Object> before = player(playerId);
        List<Map<String, Object>> itemsBefore = inventory(playerId);
        assertStatus(409, () -> authenticated(actorUserId, () -> service.grant(request(100L, 30L, 50, "elixir_hp_small", 1))));
        assertThat(player(playerId)).isEqualTo(before);
        assertThat(inventory(playerId)).isEqualTo(itemsBefore);
        assertThat(audits(playerId)).isZero();
    }

    @Test
    void expAndStonesOverflowLeavePlayerAndInventoryUntouched() {
        for (String column : List.of("exp", "spirit_stones")) {
            jdbc.update("UPDATE players SET exp = 10, spirit_stones = 20 WHERE id = ?", playerId);
            jdbc.update("UPDATE players SET " + column + " = ? WHERE id = ?", Long.MAX_VALUE, playerId);
            Map<String, Object> before = player(playerId);
            assertStatus(409, () -> authenticated(actorUserId, () -> service.grant(request(1L, 1L, 5, "elixir_hp_small", 1))));
            assertThat(player(playerId)).isEqualTo(before);
            assertThat(inventory(playerId)).isEmpty();
            assertThat(audits(playerId)).isZero();
        }
    }

    @Test
    void concurrentGrantsWaitForPlayerLockReadCommittedBalancesAndKeepOtherPlayerIsolated() throws Exception {
        Map<String, Object> otherBefore = player(otherPlayerId);
        var executor = Executors.newFixedThreadPool(2);
        CountDownLatch started = new CountDownLatch(2);
        try (Connection blocker = dataSource.getConnection()) {
            blocker.setAutoCommit(false);
            try (var lock = blocker.prepareStatement("SELECT id FROM players WHERE id = ? FOR UPDATE")) {
                lock.setLong(1, playerId);
                lock.executeQuery().close();
            }
            var first = executor.submit(() -> {
                started.countDown();
                return authenticated(actorUserId, () -> service.grant(request(100L, 30L, null, "elixir_hp_small", 1)));
            });
            var second = executor.submit(() -> {
                started.countDown();
                return authenticated(actorUserId, () -> service.grant(request(100L, 30L, null, "elixir_hp_small", 1)));
            });
            assertThat(started.await(10, TimeUnit.SECONDS)).isTrue();
            assertThatThrownBy(() -> first.get(200, TimeUnit.MILLISECONDS)).isInstanceOf(TimeoutException.class);
            assertThatThrownBy(() -> second.get(200, TimeUnit.MILLISECONDS)).isInstanceOf(TimeoutException.class);
            try (var update = blocker.prepareStatement("UPDATE players SET exp = 1_000 WHERE id = ?")) {
                update.setLong(1, playerId);
                assertThat(update.executeUpdate()).isEqualTo(1);
            }
            blocker.commit();
            assertThat(first.get(10, TimeUnit.SECONDS)).containsEntry("playerId", playerId);
            assertThat(second.get(10, TimeUnit.SECONDS)).containsEntry("playerId", playerId);
            assertThat(player(playerId)).containsEntry("exp", 1_200L).containsEntry("spirit_stones", 80L)
                    .containsEntry("version", 2);
            assertThat(jdbc.queryForObject("SELECT SUM(quantity) FROM player_items WHERE player_id = ?", Long.class, playerId)).isEqualTo(2L);
            assertThat(audits(playerId)).isEqualTo(2);
            assertThat(player(otherPlayerId)).isEqualTo(otherBefore);
        } finally {
            executor.shutdownNow();
            assertThat(executor.awaitTermination(10, TimeUnit.SECONDS)).isTrue();
        }
    }

    @Test
    void reloadWithoutGmPlayerDoesNotCreateFakeEconomyRows() {
        long before = jdbc.queryForObject("SELECT COUNT(*) FROM economy_logs", Long.class);
        assertThat(authenticated(actorUserId, service::reload).get("versionHash").toString()).matches("[0-9a-f]{64}");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM economy_logs", Long.class)).isEqualTo(before);
    }

    @Test
    void databaseGuardRejectsMainDatabaseUrlsBeforeAnyConnection() {
        assertThatThrownBy(() -> requireTestDatabase("jdbc:postgresql://127.0.0.1:55432/wangchen"))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> requireTestDatabase("jdbc:postgresql://user:secret@127.0.0.1:55432/wangchen_test"))
                .isInstanceOf(IllegalStateException.class);
        assertThat(jdbc.queryForObject("SELECT current_schema()", String.class)).isEqualTo(schema);
    }

    private long createUser(String role) {
        return jdbc.queryForObject("INSERT INTO users (username, password_hash, role) VALUES (?, 'test-only', ?) RETURNING id",
                Long.class, "gm-" + UUID.randomUUID().toString().substring(0, 16), role);
    }

    private long createPlayer(long userId) {
        return jdbc.queryForObject("""
                INSERT INTO players (user_id, dao_name, spirit_root, realm_code, exp, spirit_stones,
                    stamina, max_stamina, stamina_updated_at, hp, max_hp, mp, max_mp, atk, def, spd,
                    idle_region_code, idle_settled_at)
                VALUES (?, ?, 'WOOD', 'LIANQI_1', 10, 20, 95, 100, ?, 120, 120, 80, 80, 14, 8, 12,
                    'wild_bluestone', ?) RETURNING id
                """, Long.class, userId, "gm-" + UUID.randomUUID().toString().substring(0, 16),
                Timestamp.from(NOW.minusSeconds(26)), Timestamp.from(NOW.minusSeconds(1_000)));
    }

    private GmGrantRequest request(Long exp, Long stones, Integer stamina, String item, Integer quantity) {
        return new GmGrantRequest(playerId, exp, stones, stamina, item, quantity);
    }

    private <T> T authenticated(long userId, Supplier<T> action) {
        try (var login = mockStatic(StpUtil.class)) {
            login.when(StpUtil::getLoginIdAsLong).thenReturn(userId);
            return action.get();
        }
    }

    private Map<String, Object> player(long id) { return jdbc.queryForMap("SELECT * FROM players WHERE id = ?", id); }
    private List<Map<String, Object>> inventory(long id) {
        return jdbc.queryForList("SELECT * FROM player_items WHERE player_id = ? ORDER BY id", id);
    }
    private long audits(long id) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM economy_logs WHERE player_id = ? AND source_type = 'GM'", Long.class, id);
    }
    private static void assertStatus(int code, org.assertj.core.api.ThrowableAssert.ThrowingCallable action) {
        assertThatThrownBy(action).isInstanceOfSatisfying(BusinessException.class,
                error -> assertThat(error.getCode()).isEqualTo(code));
    }
    private static String environment(String name, String fallback) {
        String value = System.getenv(name);
        return value == null || value.isBlank() ? fallback : value;
    }
    private static void requireTestDatabase(String url) {
        if (url == null || !url.startsWith("jdbc:postgresql://")) {
            throw new IllegalStateException("GM tests require a PostgreSQL _test URL");
        }
        URI target = URI.create(url.substring(5));
        if (target.getHost() == null || target.getRawUserInfo() != null || target.getRawFragment() != null
                || target.getRawPath() == null || !target.getRawPath().matches("/[A-Za-z0-9_]+_test")) {
            throw new IllegalStateException("GM tests require a database name ending in _test");
        }
    }
}
