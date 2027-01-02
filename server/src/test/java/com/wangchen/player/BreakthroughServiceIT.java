package com.wangchen.player;

import cn.dev33.satoken.stp.StpUtil;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wangchen.common.BusinessException;
import com.wangchen.common.TimeProvider;
import com.wangchen.gamedata.GameDataRegistry;
import java.net.URI;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicReference;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.core.io.DefaultResourceLoader;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DelegatingDataSource;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.interceptor.TransactionInterceptor;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.mockito.Mockito.*;

/** Real locks, constraints and rollback in an isolated schema of a guarded test database. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class BreakthroughServiceIT {
    private static final Instant NOW = Instant.parse("2026-12-10T12:00:00Z");
    private final AtomicReference<Double> random = new AtomicReference<>(0.0);
    private JdbcTemplate root;
    private JdbcTemplate jdbc;
    private String schema;
    private PlayerAccess access;
    private PlayerStatCalculator stats;
    private BreakthroughService service;
    private TransactionTemplate transactions;
    private long userId;
    private long playerId;

    @BeforeAll
    void initialize() {
        String password = System.getenv("TEST_DATABASE_PASSWORD");
        assumeTrue(password != null && !password.isBlank(), "Set TEST_DATABASE_PASSWORD for PostgreSQL integration tests");
        String url = System.getenv().getOrDefault("TEST_DATABASE_URL", "jdbc:postgresql://127.0.0.1:55432/wangchen_test");
        if (!url.startsWith("jdbc:postgresql://") || !URI.create(url.substring(5)).getPath().matches("/[A-Za-z0-9_]+_test"))
            throw new IllegalStateException("Breakthrough tests require a _test database");
        var source = new DriverManagerDataSource(url, System.getenv().getOrDefault("TEST_DATABASE_USERNAME", "wangchen"), password);
        root = new JdbcTemplate(source);
        assertThat(root.queryForObject("SELECT current_database()", String.class)).matches("[A-Za-z0-9_]+_test");
        schema = "breakthrough_test_" + UUID.randomUUID().toString().replace("-", "");
        root.execute("CREATE SCHEMA " + schema);
        DataSource isolated = new DelegatingDataSource(source) {
            @Override public Connection getConnection() throws SQLException {
                Connection connection = super.getConnection(); connection.setSchema(schema); return connection;
            }
        };
        Flyway.configure().dataSource(isolated).schemas(schema).defaultSchema(schema).load().migrate();
        jdbc = new JdbcTemplate(isolated);
        ObjectMapper mapper = new ObjectMapper();
        var data = new GameDataRegistry(mapper, new DefaultResourceLoader()); data.initialize();
        access = new PlayerAccess(jdbc); stats = new PlayerStatCalculator(jdbc, data, mapper);
        BreakthroughRoll rolls = mock(BreakthroughRoll.class);
        when(rolls.nextDouble()).thenAnswer(call -> random.get());
        PlayerService players = mock(PlayerService.class); when(players.me()).thenReturn(Map.of());
        var target = new BreakthroughService(access, stats, players, jdbc, data,
                new TimeProvider(Clock.fixed(NOW, ZoneOffset.UTC)), rolls, mapper);
        var manager = new DataSourceTransactionManager(isolated);
        transactions = new TransactionTemplate(manager);
        var interceptor = new TransactionInterceptor();
        interceptor.setTransactionManager(manager);
        interceptor.setTransactionAttributeSource(new AnnotationTransactionAttributeSource());
        var proxy = new ProxyFactory(target); proxy.setProxyTargetClass(true); proxy.addAdvice(interceptor);
        service = (BreakthroughService) proxy.getProxy();
    }

    @BeforeEach
    void freshCharacter() {
        random.set(0.0);
        String suffix = UUID.randomUUID().toString().substring(0, 10);
        userId = jdbc.queryForObject("INSERT INTO users (username,password_hash) VALUES (?,'test-only') RETURNING id",
                Long.class, "break-" + suffix);
        playerId = jdbc.queryForObject("""
                INSERT INTO players (user_id,dao_name,spirit_root,realm_code,realm_order,exp,
                    hp,max_hp,mp,max_mp,atk,def,spd,idle_region_code,idle_settled_at)
                VALUES (?, ?, 'WOOD', 'LIANQI_1', 1, 120, 25,120,10,80,14,8,12,'wild_bluestone',?) RETURNING id
                """, Long.class, userId, "break-" + suffix, Timestamp.from(NOW));
        jdbc.update("INSERT INTO player_items (player_id,item_code,category,quantity) VALUES (?,'elixir_breakthrough','ELIXIR',1)", playerId);
        jdbc.update("INSERT INTO player_skills (player_id,skill_code,is_main_cultivation) VALUES (?,'cult_basic_breath',true)", playerId);
    }

    @AfterAll
    void cleanupOwnedSchema() {
        if (schema != null && root != null) {
            assertThat(schema).matches("breakthrough_test_[a-f0-9]{32}"); root.execute("DROP SCHEMA " + schema + " CASCADE");
        }
    }

    @Test
    void previewDoesNotSpendAnythingAndIncludesGear() throws Exception {
        equipSword();
        Map<String, Object> result = logged(() -> service.preview());
        assertThat(result.get("ready")).isEqualTo(true);
        assertThat(result.get("pillsOwned")).isEqualTo(1L);
        assertThat(result.get("stats")).isEqualTo(new PlayerStatCalculator.Stats(155,105,27,11,15));
        assertThat(balance("exp")).isEqualTo(120);
        assertThat(pills()).isEqualTo(1);
        assertThat(audits()).isZero();
    }

    @Test
    void previewShowsAllEffectiveDosesEvenWithoutInventoryAtGoldenImmortal() throws Exception {
        jdbc.update("UPDATE players SET realm_code='JINXIAN_1',realm_order=23 WHERE id=?", playerId);
        var options = new ObjectMapper().valueToTree(logged(service::preview).get("pillOptions"));
        assertThat(options.size()).isEqualTo(13);
        var supreme = options.get(BreakthroughPills.CODES.indexOf("elixir_breakthrough_supreme"));
        assertThat(supreme.path("available").asBoolean()).isTrue();
        assertThat(supreme.path("owned").asLong(-1)).isZero();
        assertThat(supreme.path("maxPills").asInt(-1)).isZero();
        assertThat(supreme.path("unavailableReason").asText()).isEqualTo("OUT_OF_STOCK");
        var rates = new ArrayList<Double>();
        supreme.path("rates").forEach(rate -> rates.add(rate.asDouble()));
        assertThat(rates).containsExactly(.08, .16, .24, .26);
        assertThat(options.get(BreakthroughPills.CODES.indexOf("elixir_dujie")).path("unavailableReason").asText()).isEqualTo("INEFFECTIVE");
    }

    @Test
    void rejectsWastedDoseEvenWhenThereIsEnoughInventory() {
        jdbc.update("UPDATE player_items SET quantity=5 WHERE player_id=?", playerId);
        var before = jdbc.queryForMap("SELECT * FROM players WHERE id=?", playerId);
        assertThatThrownBy(() -> logged(() -> service.breakthrough(2)))
                .isInstanceOf(BusinessException.class).hasMessageContaining("有效上限");
        assertThat(jdbc.queryForMap("SELECT * FROM players WHERE id=?", playerId)).isEqualTo(before);
        assertThat(pills()).isEqualTo(5);
        assertThat(audits()).isZero();
    }

    @Test
    void rejectsChangedInventoryAndIneffectivePillWithoutCharging() throws Exception {
        assertThat(logged(service::preview).get("pillsOwned")).isEqualTo(1L);
        jdbc.update("DELETE FROM player_items WHERE player_id=?", playerId);
        var before = jdbc.queryForMap("SELECT * FROM players WHERE id=?", playerId);
        assertThatThrownBy(() -> logged(() -> service.breakthrough(1))).hasMessageContaining("破境丹不足");
        assertThat(jdbc.queryForMap("SELECT * FROM players WHERE id=?", playerId)).isEqualTo(before);
        assertThat(pills()).isZero();

        jdbc.update("UPDATE players SET realm_code='ZHENXIAN_1',realm_order=21,exp=12500000,spirit_stones=65000 WHERE id=?", playerId);
        jdbc.update("INSERT INTO player_items (player_id,item_code,category,quantity) VALUES (?,'elixir_dujie','ELIXIR',1)", playerId);
        before = jdbc.queryForMap("SELECT * FROM players WHERE id=?", playerId);
        assertThatThrownBy(() -> logged(() -> service.breakthrough(1, "elixir_dujie"))).hasMessageContaining("当前境界已无效");
        assertThat(jdbc.queryForMap("SELECT * FROM players WHERE id=?", playerId)).isEqualTo(before);
        assertThat(jdbc.queryForObject("SELECT quantity FROM player_items WHERE player_id=?", Long.class, playerId)).isOne();
        assertThat(audits()).isZero();
    }

    @Test
    void successfulBreakthroughConsumesOnceAndRestoresNewStats() throws Exception {
        equipSword(); random.set(0.9999); // guaranteed only because a pill raises rate to 100%.
        long broadcasts = jdbc.queryForObject("SELECT count(*) FROM chat_messages WHERE channel='SYSTEM'", Long.class);
        Map<String, Object> result = logged(() -> service.breakthrough(1));
        assertThat(result.get("success")).isEqualTo(true);
        assertThat(result.get("expSpent")).isEqualTo(120L);
        assertThat(balance("exp")).isZero(); assertThat(pills()).isZero();
        assertThat(balance("realm_order")).isEqualTo(2);
        assertThat(balance("atk")).isEqualTo(27);
        assertThat(balance("hp")).isEqualTo(155); assertThat(balance("mp")).isEqualTo(105);
        assertThat(audits()).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM chat_messages WHERE channel='SYSTEM'", Long.class)).isEqualTo(broadcasts + 1);
        assertThatThrownBy(() -> logged(() -> service.breakthrough(0))).isInstanceOf(BusinessException.class);
        assertThat(audits()).isEqualTo(1);
    }

    @Test
    void failureUsesTierLossAndConsumesSelectedPills() throws Exception {
        jdbc.update("UPDATE players SET realm_code='FEISHENG_1',realm_order=24,exp=99999999 WHERE id=?", playerId);
        // Highest realm rejects before consuming anything.
        assertThatThrownBy(() -> logged(() -> service.breakthrough(1))).isInstanceOf(BusinessException.class)
                .hasMessageContaining("最高境界");
        assertThat(pills()).isEqualTo(1);
        jdbc.update("UPDATE players SET realm_code='JINDAN_1',realm_order=7,exp=19500,spirit_stones=300 WHERE id=?", playerId);
        random.set(0.99);
        var result = logged(() -> service.breakthrough(1));
        assertThat(result.get("success")).isEqualTo(false);
        assertThat(result.get("expLost")).isEqualTo(3705L);
        assertThat(result.get("message")).isEqualTo("破境未成，损失修为 3705，消耗破境丹 1 颗。");
        assertThat(balance("exp")).isEqualTo(15795); assertThat(balance("realm_order")).isEqualTo(7);
        assertThat(balance("hp")).isEqualTo(25); assertThat(pills()).isZero();
        assertThat(audits()).isEqualTo(1);
    }

    @Test
    void failureWithoutPillsOnlyReportsTheLostExperience() throws Exception {
        jdbc.update("UPDATE players SET realm_code='ZHUJI_1',realm_order=5,exp=4200,spirit_stones=90 WHERE id=?", playerId);
        random.set(0.99);
        var result = logged(() -> service.breakthrough(0));
        assertThat(result.get("message")).isEqualTo("破境未成，损失修为 672。");
        assertThat(pills()).isOne();
    }

    @Test
    void newRegionUnlocksAtTheRequiredRealmOnly() throws Exception {
        jdbc.update("UPDATE players SET realm_code='LIANQI_2',realm_order=2,exp=320,spirit_stones=10 WHERE id=?", playerId);
        var result = logged(() -> service.breakthrough(1));
        assertThat(result.get("unlockedRegions")).isEqualTo(List.of(Map.of("code","mist_bamboo","name","幽雾竹林")));
        assertThat(balance("realm_order")).isEqualTo(3);
    }

    @Test
    void invalidRequestAndInsufficientResourcesLeaveBalancesUntouched() {
        for (int quantity : List.of(-1,101,2))
            assertThatThrownBy(() -> logged(() -> service.breakthrough(quantity))).isInstanceOf(BusinessException.class);
        jdbc.update("UPDATE players SET exp=119 WHERE id=?", playerId);
        assertThatThrownBy(() -> logged(() -> service.breakthrough(1))).isInstanceOf(BusinessException.class);
        assertThat(pills()).isEqualTo(1); assertThat(audits()).isZero();
    }

    @Test
    void activeBattleAndDisabledAccountCannotBreakthrough() throws Exception {
        jdbc.update("UPDATE players SET flags=jsonb_build_object('activeTribulationId','t1') WHERE id=?", playerId);
        assertThat(logged(service::preview).get("ready")).isEqualTo(false);
        jdbc.update("UPDATE players SET flags=jsonb_build_object('activeBattleId','b1') WHERE id=?", playerId);
        assertThat(logged(service::preview).get("ready")).isEqualTo(false);
        assertThatThrownBy(() -> logged(() -> service.breakthrough(1))).isInstanceOf(BusinessException.class);
        jdbc.update("UPDATE users SET status=0 WHERE id=?", userId);
        assertThatThrownBy(() -> logged(() -> service.preview())).isInstanceOf(BusinessException.class);
        assertThat(pills()).isEqualTo(1); assertThat(audits()).isZero();
    }

    @Test
    void concurrentRequestsCannotSpendTheSamePillOrExperienceTwice() throws Exception {
        try (var executor = Executors.newFixedThreadPool(2)) {
            Callable<Boolean> action = () -> {
                try { return Boolean.TRUE.equals(logged(() -> service.breakthrough(1)).get("success")); }
                catch (BusinessException expected) { return false; }
            };
            var results = executor.invokeAll(List.of(action, action));
            assertThat(results.get(0).get() ^ results.get(1).get()).isTrue();
        }
        assertThat(balance("realm_order")).isEqualTo(2); assertThat(audits()).isEqualTo(1);
        assertThat(balance("exp")).isZero(); assertThat(pills()).isZero();
    }

    @Test
    void auditFailureRollsBackPillsRealmStatsAndSystemMessage() {
        jdbc.execute("ALTER TABLE economy_logs ADD CONSTRAINT reject_breakthrough CHECK (source_type <> 'BREAKTHROUGH') NOT VALID");
        try {
            assertThatThrownBy(() -> logged(() -> service.breakthrough(1))).isInstanceOf(DataIntegrityViolationException.class);
            assertThat(balance("realm_order")).isEqualTo(1); assertThat(balance("exp")).isEqualTo(120);
            assertThat(balance("hp")).isEqualTo(25); assertThat(pills()).isEqualTo(1); assertThat(audits()).isZero();
        } finally { jdbc.execute("ALTER TABLE economy_logs DROP CONSTRAINT reject_breakthrough"); }
    }

    @Test
    void calculatorRebuildsStatsWithoutHealingOrCompoundingAndAddsMainCultivation() throws Exception {
        equipSword();
        logged(() -> transactions.execute(status -> {
            var player = access.lockCurrent();
            stats.recalculate(player,false); stats.recalculate(player,false); return null;
        }));
        assertThat(balance("atk")).isEqualTo(22); assertThat(balance("hp")).isEqualTo(25);
        jdbc.update("UPDATE player_items SET status='BAG' WHERE player_id=? AND category='EQUIP'", playerId);
        jdbc.update("UPDATE player_skills SET skill_code='cult_azure_cloud' WHERE player_id=?", playerId);
        logged(() -> transactions.execute(status -> { stats.recalculate(access.lockCurrent(),false); return null; }));
        assertThat(balance("atk")).isEqualTo(14); assertThat(balance("max_mp")).isEqualTo(100);
        assertThat(balance("mp")).isEqualTo(10);
    }

    private void equipSword() {
        jdbc.update("""
                INSERT INTO player_items (player_id,item_code,category,quantity,equip_slot,status,extra_data)
                VALUES (?,'equip_jade_sword','EQUIP',1,'WEAPON','EQUIPPED',
                    '{"affixes":[{"code":"keen_edge","name":"锋锐","stat":"atk","value":3}]}'::jsonb)
                """, playerId);
    }
    private long balance(String column) {
        assertThat(List.of("exp","realm_order","atk","hp","mp","max_mp")).contains(column);
        return jdbc.queryForObject("SELECT " + column + " FROM players WHERE id=?", Long.class, playerId);
    }
    private long pills() { return jdbc.queryForObject("SELECT COALESCE(sum(quantity),0) FROM player_items WHERE player_id=? AND item_code='elixir_breakthrough'", Long.class,playerId); }
    private long audits() { return jdbc.queryForObject("SELECT count(*) FROM economy_logs WHERE player_id=?", Long.class,playerId); }
    private <T> T logged(Callable<T> work) throws Exception {
        try (var login = mockStatic(StpUtil.class)) {
            login.when(StpUtil::getLoginIdAsLong).thenReturn(userId); return work.call();
        }
    }
}
