package com.wangchen.idle;

import cn.dev33.satoken.stp.StpUtil;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wangchen.common.BusinessException;
import com.wangchen.common.TimeProvider;
import com.wangchen.gamedata.GameDataRegistry;
import com.wangchen.player.PlayerEntity;
import com.wangchen.player.PlayerMapper;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.core.io.DefaultResourceLoader;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DelegatingDataSource;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.interceptor.TransactionInterceptor;

import javax.sql.DataSource;
import java.net.URI;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

/**
 * Opt-in real PostgreSQL + transaction-proxy tests, without Spring Boot or HTTP.
 * Uses TEST_DATABASE_* and a disposable schema inside a database ending in _test.
 * Never truncates shared tables or connects to the running main service.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class IdleServiceIT {
    private static final Instant NOW = Instant.parse("2026-12-10T12:00:00Z");
    private final AtomicReference<Instant> now = new AtomicReference<>(NOW);
    private final AtomicReference<CountDownLatch> identityReads = new AtomicReference<>();
    private String schema;
    private JdbcTemplate rootJdbc;
    private JdbcTemplate jdbc;
    private DataSource dataSource;
    private IdleService service;
    private long userId;
    private long playerId;

    @BeforeAll
    void initializeIsolatedSchemaAndTransactionProxy() {
        String password = System.getenv("TEST_DATABASE_PASSWORD");
        assumeTrue(password != null && !password.isBlank(),
                "Set TEST_DATABASE_PASSWORD to run the isolated PostgreSQL idle tests");
        String suppliedUrl = System.getenv("TEST_DATABASE_URL");
        String url = suppliedUrl == null || suppliedUrl.isBlank()
                ? "jdbc:postgresql://127.0.0.1:55432/wangchen_test" : suppliedUrl;
        requireTestDatabase(url);
        String suppliedUser = System.getenv("TEST_DATABASE_USERNAME");
        String username = suppliedUser == null || suppliedUser.isBlank() ? "wangchen" : suppliedUser;
        DriverManagerDataSource root = new DriverManagerDataSource(url, username, password);
        rootJdbc = new JdbcTemplate(root);
        rootJdbc.execute((ConnectionCallback<Void>) connection -> {
            requireTestDatabase(connection.getMetaData().getURL());
            if (!connection.getCatalog().matches("[A-Za-z0-9_]+_test")) {
                throw new IllegalStateException("Idle tests require an actual _test database");
            }
            return null;
        });
        schema = "idle_test_" + UUID.randomUUID().toString().replace("-", "");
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
        PlayerMapper players = mock(PlayerMapper.class);
        when(players.selectByUserId(anyLong())).thenAnswer(invocation -> {
            List<Long> ids = jdbc.queryForList("SELECT id FROM players WHERE user_id = ?",
                    Long.class, invocation.getArgument(0, Long.class));
            CountDownLatch reads = identityReads.get();
            if (reads != null) reads.countDown();
            if (ids.isEmpty()) return null;
            PlayerEntity identity = new PlayerEntity();
            identity.setId(ids.getFirst());
            return identity;
        });
        TimeProvider time = mock(TimeProvider.class);
        when(time.now()).thenAnswer(invocation -> now.get());
        GameDataRegistry registry = new GameDataRegistry(new ObjectMapper(), new DefaultResourceLoader());
        registry.initialize();
        IdleService target = new IdleService(players, jdbc, registry, time);
        TransactionInterceptor transaction = new TransactionInterceptor();
        transaction.setTransactionManager(new DataSourceTransactionManager(dataSource));
        transaction.setTransactionAttributeSource(new AnnotationTransactionAttributeSource());
        ProxyFactory proxy = new ProxyFactory(target);
        proxy.setProxyTargetClass(true);
        proxy.addAdvice(transaction);
        service = (IdleService) proxy.getProxy();
    }

    @BeforeEach
    void createFreshPlayerWithoutTouchingOtherTests() {
        now.set(NOW);
        identityReads.set(null);
        String suffix = UUID.randomUUID().toString().substring(0, 12);
        userId = jdbc.queryForObject("""
                INSERT INTO users (username, password_hash) VALUES (?, 'test-only') RETURNING id
                """, Long.class, "idle-" + suffix);
        playerId = jdbc.queryForObject("""
                INSERT INTO players (user_id, dao_name, spirit_root, realm_code, realm_order,
                    exp, spirit_stones, stamina, max_stamina, stamina_updated_at,
                    hp, max_hp, mp, max_mp, atk, def, spd, idle_region_code, idle_settled_at)
                VALUES (?, ?, 'WOOD', 'LIANQI_3', 3, 10, 20, 40, 100, ?,
                    120, 120, 80, 80, 14, 8, 12, 'wild_bluestone', ?) RETURNING id
                """, Long.class, userId, "idle-" + suffix,
                Timestamp.from(NOW.minusSeconds(26)), Timestamp.from(NOW.minusSeconds(1_000)));
    }

    @Test
    void recoveryCarriesRemainderAndSkipsCombat() {
        jdbc.update("UPDATE players SET hp=10,mp=5,vitals_updated_at=? WHERE id=?", Timestamp.from(NOW.minusSeconds(59)), playerId);
        authenticated(service::settle);
        authenticated(service::settle);
        assertVitals(14, 8);
        now.set(NOW.plusSeconds(1));
        authenticated(service::settle);
        assertVitals(18, 11);
        jdbc.update("UPDATE players SET flags='{\"inBattle\":true}'::jsonb WHERE id=?", playerId);
        now.set(NOW.plusSeconds(61));
        authenticated(service::settle);
        assertVitals(18, 11);
    }

    @Test
    void maxVeinChangesBothRecoveryAndCultivation() {
        long id = jdbc.queryForObject("INSERT INTO sects(name,leader_id,level,spirit_vein_level) VALUES(?, ?, 5, 5) RETURNING id", Long.class, "灵脉" + playerId, playerId);
        jdbc.update("INSERT INTO sect_members(sect_id,player_id,role) VALUES(?,?,'LEADER')", id, playerId);
        jdbc.update("UPDATE players SET hp=10,mp=5,vitals_updated_at=? WHERE id=?", Timestamp.from(NOW.minusSeconds(20)), playerId);
        assertThat(authenticated(service::settle).rewards()).isEqualTo(new IdleResult.Rewards(144, 15));
        assertVitals(14, 8);
    }

    private void assertVitals(int hp, int mp) {
        assertThat(jdbc.queryForMap("SELECT hp,mp FROM players WHERE id=?", playerId))
                .containsEntry("hp", hp).containsEntry("mp", mp);
    }

    @AfterAll
    void removeOnlyTheOwnedSchema() {
        if (rootJdbc != null && schema != null) {
            assertThat(schema).matches("idle_test_[a-f0-9]{32}");
            rootJdbc.execute("DROP SCHEMA " + schema + " CASCADE");
        }
    }

    @Test
    void capsOfflineRewardsAndPersistsStaminaRemainderWithoutDuplicateAudit() {
        jdbc.update("UPDATE players SET idle_settled_at = ? WHERE id = ?",
                Timestamp.from(NOW.minusSeconds(172_800)), playerId);
        IdleResult first = authenticated(service::settle);
        assertThat(first.rewards()).isEqualTo(new IdleResult.Rewards(5_184, 648));
        assertThat(first.deltaSec()).isEqualTo(43_200);
        assertThat(first.stamina()).isEqualTo(42);
        assertThat(first.staminaUpdatedAt()).isEqualTo(NOW.minusSeconds(2));
        IdleResult repeated = authenticated(service::settle);
        assertThat(repeated.rewards()).isEqualTo(new IdleResult.Rewards(0, 0));
        assertThat(repeated.exp()).isEqualTo(first.exp());
        assertThat(repeated.spiritStones()).isEqualTo(first.spiritStones());
        assertThat(auditCount()).isEqualTo(1L);
        assertThat(jdbc.queryForObject("SELECT delta_stones FROM economy_logs WHERE player_id = ?",
                Long.class, playerId)).isEqualTo(648L);
        assertThat(jdbc.queryForObject("SELECT idle_settled_at FROM players WHERE id = ?",
                Timestamp.class, playerId).toInstant()).isEqualTo(NOW);
        assertThat(jdbc.queryForObject("SELECT stamina_updated_at FROM players WHERE id = ?",
                Timestamp.class, playerId).toInstant()).isEqualTo(NOW.minusSeconds(2));
    }

    @Test
    void switchSettlesOldRateAndSubsequentSettlementUsesNewRate() {
        IdleResult switched = authenticated(() -> service.switchRegion("mist_bamboo"));
        assertThat(switched.rewards()).isEqualTo(new IdleResult.Rewards(120, 15));
        assertThat(switched.idleRegionCode()).isEqualTo("mist_bamboo");
        assertThat(switched.idleSettledAt()).isEqualTo(NOW);
        now.set(NOW.plusSeconds(1_000));
        IdleResult next = authenticated(service::settle);
        assertThat(next.rewards()).isEqualTo(new IdleResult.Rewards(190, 22));
        assertThat(next.exp()).isEqualTo(320);
        assertThat(next.spiritStones()).isEqualTo(57);
        assertThat(next.stamina()).isEqualTo(100);
        assertThat(next.staminaUpdatedAt()).isEqualTo(NOW.plusSeconds(1_000));
        assertThat(auditCount()).isEqualTo(2L);
    }

    @Test
    void rejectsLockedAndSecretRegionsWithoutChangingAnyPlayerFields() {
        Map<String, Object> before = persistedPlayer();
        assertThatThrownBy(() -> authenticated(() -> service.switchRegion("crimson_ridge")))
                .isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.getCode()).isEqualTo(403));
        jdbc.update("UPDATE players SET realm_order = 7 WHERE id = ?", playerId);
        before.put("realm_order", 7);
        assertThatThrownBy(() -> authenticated(() -> service.switchRegion("secret_sword_tomb")))
                .isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.getCode()).isEqualTo(400));
        assertThat(persistedPlayer()).isEqualTo(before);
        assertThat(auditCount()).isZero();
    }

    @Test
    void auditFailureRollsBackRewardsRegionStaminaAndVersion() {
        Map<String, Object> before = persistedPlayer();
        jdbc.execute("ALTER TABLE economy_logs ADD CONSTRAINT idle_test_reject CHECK (player_id <> "
                + playerId + " OR source_type <> 'IDLE')");
        try {
            assertThatThrownBy(() -> authenticated(() -> service.switchRegion("mist_bamboo")))
                    .isInstanceOf(DataIntegrityViolationException.class);
            assertThat(persistedPlayer()).isEqualTo(before);
            assertThat(auditCount()).isZero();
        } finally {
            jdbc.execute("ALTER TABLE economy_logs DROP CONSTRAINT idle_test_reject");
        }
        assertThat(authenticated(service::settle).rewards()).isEqualTo(new IdleResult.Rewards(120, 15));
        assertThat(auditCount()).isEqualTo(1L);
    }

    @Test
    void concurrentSettlementsWaitForPlayerLockThenReadFreshBalanceAndTime() throws Exception {
        CountDownLatch readers = new CountDownLatch(2);
        identityReads.set(readers);
        var executor = Executors.newFixedThreadPool(2);
        try (Connection blocker = dataSource.getConnection()) {
            blocker.setAutoCommit(false);
            try (var statement = blocker.prepareStatement("SELECT id FROM players WHERE id = ? FOR UPDATE")) {
                statement.setLong(1, playerId);
                try (var rows = statement.executeQuery()) {
                    assertThat(rows.next()).isTrue();
                }
            }
            var first = executor.submit(() -> authenticated(service::settle));
            var second = executor.submit(() -> authenticated(service::settle));
            assertThat(readers.await(10, TimeUnit.SECONDS)).isTrue();
            assertThatThrownBy(() -> first.get(200, TimeUnit.MILLISECONDS))
                    .isInstanceOf(TimeoutException.class);
            try (var statement = blocker.prepareStatement("UPDATE players SET exp = 1_000 WHERE id = ?")) {
                statement.setLong(1, playerId);
                assertThat(statement.executeUpdate()).isEqualTo(1);
            }
            now.set(NOW.plusSeconds(300));
            blocker.commit();
            IdleResult a = first.get(10, TimeUnit.SECONDS);
            IdleResult b = second.get(10, TimeUnit.SECONDS);
            assertThat(a.rewards().exp() + b.rewards().exp()).isEqualTo(156);
            assertThat(a.rewards().spiritStones() + b.rewards().spiritStones()).isEqualTo(19);
            assertThat(a.exp()).isEqualTo(1_156);
            assertThat(b.exp()).isEqualTo(1_156);
            assertThat(auditCount()).isEqualTo(1L);
            assertThat(jdbc.queryForObject("SELECT exp FROM players WHERE id = ?", Long.class, playerId))
                    .isEqualTo(1_156L);
        } finally {
            identityReads.set(null);
            executor.shutdownNow();
            assertThat(executor.awaitTermination(10, TimeUnit.SECONDS)).isTrue();
        }
    }

    private IdleResult authenticated(Supplier<IdleResult> action) {
        try (var login = mockStatic(StpUtil.class)) {
            login.when(StpUtil::getLoginIdAsLong).thenReturn(userId);
            return action.get();
        }
    }

    private long auditCount() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM economy_logs WHERE player_id = ? AND source_type = 'IDLE'",
                Long.class, playerId);
    }

    private Map<String, Object> persistedPlayer() {
        return jdbc.queryForMap("SELECT * FROM players WHERE id = ?", playerId);
    }

    private static void requireTestDatabase(String url) {
        if (!url.startsWith("jdbc:postgresql://")) {
            throw new IllegalStateException("Idle tests require a PostgreSQL _test URL");
        }
        URI target = URI.create(url.substring(5));
        if (target.getHost() == null || target.getUserInfo() != null || target.getFragment() != null
                || !target.getPath().matches("/[A-Za-z0-9_]+_test")) {
            throw new IllegalStateException("Idle tests require a database name ending in _test");
        }
    }
}
