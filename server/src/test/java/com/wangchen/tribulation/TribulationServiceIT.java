package com.wangchen.tribulation;
import com.wangchen.player.*;
import com.wangchen.battle.PlayerDeathService;
import com.wangchen.battle.ws.OnlineSessionRegistry;
import com.wangchen.chat.SystemMessageService;
import com.wangchen.sect.SectSupport;
import com.wangchen.mail.MailService;
import org.springframework.context.ApplicationEventPublisher;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.test.util.ReflectionTestUtils;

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
class TribulationServiceIT {
    private static final Instant NOW = Instant.parse("2026-12-10T12:00:00Z");
    private final AtomicReference<Double> random = new AtomicReference<>(0.0);
    private JdbcTemplate root;
    private JdbcTemplate jdbc;
    private String schema;
    private PlayerAccess access;
    private PlayerStatCalculator stats;
    private TribulationService service;
    private GameDataRegistry data;
    private final ObjectMapper mapper = new ObjectMapper();
    private final AtomicReference<Instant> clock = new AtomicReference<>(NOW);
    private PlayerDeathService deaths;
    private final OnlineSessionRegistry sockets = mock(OnlineSessionRegistry.class);
    private TimeProvider time;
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
        schema = "tribulation_test_" + UUID.randomUUID().toString().replace("-", "");
        root.execute("CREATE SCHEMA " + schema);
        DataSource isolated = new DelegatingDataSource(source) {
            @Override public Connection getConnection() throws SQLException {
                Connection connection = super.getConnection(); connection.setSchema(schema); return connection;
            }
        };
        Flyway.configure().dataSource(isolated).schemas(schema).defaultSchema(schema).load().migrate();
        jdbc = new JdbcTemplate(isolated);
        data = new GameDataRegistry(mapper, new DefaultResourceLoader()); data.initialize();
        access = new PlayerAccess(jdbc); stats = new PlayerStatCalculator(jdbc, data, mapper);
        TribulationRoll rolls = mock(TribulationRoll.class);
        when(rolls.nextDouble()).thenAnswer(call -> random.get());
        time = mock(TimeProvider.class); when(time.now()).thenAnswer(call -> clock.get());
        var events = mock(ApplicationEventPublisher.class);
        var messages = new SystemMessageService(jdbc, time, events);
        var sects = new SectSupport(jdbc, mock(MailService.class), events, time, messages);
        deaths = new PlayerDeathService(jdbc, mapper, time, messages, sockets, events, sects);
        var target = new TribulationService(access, stats, messages, deaths, jdbc, data,
                time, rolls, mapper, new TribulationLogRepository(jdbc));
        var manager = new DataSourceTransactionManager(isolated);
        transactions = new TransactionTemplate(manager);
        var interceptor = new TransactionInterceptor();
        interceptor.setTransactionManager(manager);
        interceptor.setTransactionAttributeSource(new AnnotationTransactionAttributeSource());
        var proxy = new ProxyFactory(target); proxy.setProxyTargetClass(true); proxy.addAdvice(interceptor);
        service = (TribulationService) proxy.getProxy();
    }

    @BeforeEach
    void freshCharacter() {
        random.set(0.0); clock.set(NOW); ReflectionTestUtils.setField(deaths, "gmPermadeath", false);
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
            assertThat(schema).matches("tribulation_test_[a-f0-9]{32}"); root.execute("DROP SCHEMA " + schema + " CASCADE");
        }
    }

    @Test void oneCharacterAdvancesThroughAllTwentyFourRealms() throws Exception {
        var rolls = mock(BreakthroughRoll.class);
        when(rolls.nextDouble()).thenReturn(0.0);
        var players = mock(PlayerService.class);
        when(players.me()).thenReturn(Map.of());
        var ordinary = new BreakthroughService(access, stats, players, jdbc, data, time, rolls, mapper);

        // Fund the complete route once. No equipment, stat resets or refills between realms.
        long exp = 84_717_250, stones = 449_575;
        jdbc.update("UPDATE players SET exp=?, spirit_stones=? WHERE id=?", exp, stones, playerId);
        long ward = item("elixir_thunder_ward", 3);
        long masterWard = item("elixir_thunder_ward_master", 5);
        long heal = item("elixir_hp_medium", 9);
        long supremeHeal = item("elixir_hp_supreme", 15);
        long talisman = item("item_lightning_talisman", 24);
        for (int order = 1; order < 24; order++) {
            JsonNode current = realmConfig(order), next = realmConfig(order + 1);
            boolean gate = List.of(4, 6, 9, 12, 14, 17, 20, 22).contains(order);
            var preview = logged(() -> transactions.execute(tx -> ordinary.preview()));
            assertThat(preview).as("preview at realm %d", order)
                    .containsEntry("currentRealm", current).containsEntry("nextRealm", next)
                    .containsEntry("ready", true).containsEntry("requiresTribulation", gate);
            if (gate) {
                passGate(current.path("tribulation").path("totalWaves").asInt(), order >= 12 ? masterWard : ward,
                        order >= 12 ? supremeHeal : heal, talisman);
            } else {
                var result = logged(() -> transactions.execute(tx -> ordinary.breakthrough(0)));
                assertThat(result).containsEntry("success", true).containsEntry("realmCode", next.path("code").asText());
            }
            exp -= current.path("expRequired").asLong();
            stones -= current.path("breakthroughStones").asLong();
            var predicted = (PlayerStatCalculator.Stats) preview.get("stats");
            var saved = jdbc.queryForMap("""
                    SELECT realm_code, realm_order, exp, spirit_stones, hp, max_hp, mp, max_mp,
                           flags->'activeTribulation' AS session, flags->'activeTribulationId' AS session_id
                    FROM players WHERE id=?
                    """, playerId);
            assertThat(saved).as("after reaching realm %d", order + 1)
                    .containsEntry("realm_code", next.path("code").asText()).containsEntry("realm_order", order + 1)
                    .containsEntry("exp", exp).containsEntry("spirit_stones", stones)
                    .containsEntry("hp", predicted.maxHp()).containsEntry("max_hp", predicted.maxHp())
                    .containsEntry("mp", predicted.maxMp()).containsEntry("max_mp", predicted.maxMp())
                    .containsEntry("session", null).containsEntry("session_id", null);
        }
        assertThat(exp).isZero();
        assertThat(stones).isZero();
        assertThat(items("elixir_thunder_ward")).isZero();
        assertThat(items("elixir_thunder_ward_master")).isZero();
        assertThat(items("item_lightning_talisman")).isZero();
        var last = logged(() -> transactions.execute(tx -> ordinary.preview()));
        assertThat(last).containsEntry("ready", false).containsEntry("nextRealm", null);
        assertThatThrownBy(() -> logged(() -> transactions.execute(tx -> ordinary.breakthrough(0))))
                .isInstanceOf(BusinessException.class).hasMessageContaining("最高境界");
        assertThat(jdbc.queryForList("""
                SELECT waves_survived FROM tribulation_logs
                WHERE player_id=? AND outcome='SUCCESS' AND waves_survived=total_waves ORDER BY id
                """, Integer.class, playerId)).containsExactly(4, 6, 7, 9, 9, 9, 12, 12);
        assertThat(jdbc.queryForObject("SELECT sum(delta_stones) FROM economy_logs WHERE player_id=?",
                Long.class, playerId)).isEqualTo(-449_575);
    }

    private void passGate(int waves, long ward, long heal, long talisman) throws Exception {
        var state = logged(() -> service.start(new TribulationStartRequest(0, ward, null)));
        assertThat(state).containsEntry("outcome", "STARTED");
        for (int wave = 1; wave <= waves; wave++) {
            if ((int) state.get("hp") * 2 < (int) state.get("maxHp")) {
                var healed = action("HEAL", heal);
                assertThat(healed).containsEntry("outcome", "HEAL");
                assertThat(mapper.valueToTree(healed.get("active")).path("wave").asInt(-1)).isEqualTo(wave - 1);
            }
            state = wave > waves - 3 ? action("TALISMAN", talisman) : action("ENDURE", null);
            assertThat(state).as("wave %d/%d", wave, waves).containsEntry("outcome", wave == waves ? "SUCCESS" : "WAVE");
        }
    }

    @Test void allFiveGatesResumeAndCompleteAtNextRealm() throws Exception {
        for (int order : List.of(4, 6, 9, 12, 14)) {
            realm(order, 100000);
            var started = logged(() -> service.start(new TribulationStartRequest(0, null, null)));
            assertThat(started.get("outcome")).isEqualTo("STARTED");
            assertThat(((Map<?,?>)logged(service::current).get("active")).get("id")).isEqualTo(((Map<?,?>)started.get("active")).get("id"));
            assertThat(balance("realm_order")).isEqualTo(order);
            int total = ((Number) ((Map<?, ?>) started.get("active")).get("totalWaves")).intValue();
            for (int wave = 0; wave < total; wave++) action("ENDURE", null);
            assertThat(balance("realm_order")).isEqualTo(order + 1);
            assertThat(logged(service::current).get("active")).isNull();
            assertThat(balance("hp")).isEqualTo(balance("max_hp"));
            assertThat(balance("exp")).isEqualTo(1000000 - realmConfig(order).path("expRequired").asLong());
        }
    }

    @Test void masterWardAndSupremePillApplyFullReductionAndOneShield() throws Exception {
        realm(14, 10000);
        long ward = item("elixir_thunder_ward_master", 1);
        item("elixir_breakthrough_supreme", 1);
        logged(() -> service.start(new TribulationStartRequest(1, ward, "elixir_breakthrough_supreme")));
        assertThat(active().path("shield").asInt()).isEqualTo(2500);
        assertThat(active().path("wardResistance").asDouble()).isEqualTo(.45);
        assertThat(items("elixir_thunder_ward_master") + items("elixir_breakthrough_supreme")).isZero();
        random.set(.5);
        assertThat(action("ENDURE", null).get("shieldAbsorbed")).isEqualTo((int) Math.round(1660 * .70 * .55));
        assertThat(active().path("wardResistance").asDouble()).isEqualTo(.45);
    }

    @Test void rejectsWastedDoseBeforeSpendingWardOrStartingSession() throws Exception {
        realm(14, 10000);
        long ward = item("elixir_thunder_ward_master", 1);
        item("elixir_breakthrough_supreme", 2);
        var before = jdbc.queryForMap("SELECT * FROM players WHERE id=?", playerId);
        assertThatThrownBy(() -> logged(() -> service.start(new TribulationStartRequest(2, ward, "elixir_breakthrough_supreme"))))
                .isInstanceOf(BusinessException.class).hasMessageContaining("有效上限");
        assertThat(jdbc.queryForMap("SELECT * FROM players WHERE id=?", playerId)).isEqualTo(before);
        assertThat(items("elixir_breakthrough_supreme")).isEqualTo(2);
        assertThat(items("elixir_thunder_ward_master")).isOne();
        assertThat(logged(service::current).get("active")).isNull();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM economy_logs WHERE player_id=?", Long.class, playerId)).isZero();
    }

    @Test void twoEffectivePillsAtRealm22ApplyOnlyOneShield() throws Exception {
        realm(22, 10000);
        jdbc.update("UPDATE players SET exp=18500000,spirit_stones=90000 WHERE id=?", playerId);
        item("elixir_breakthrough_supreme", 2);
        var result = logged(() -> service.start(new TribulationStartRequest(2, null, "elixir_breakthrough_supreme")));
        assertThat(result).containsEntry("outcome", "STARTED");
        assertThat(active().path("shield").asInt()).isEqualTo(2500);
        assertThat(items("elixir_breakthrough_supreme")).isZero();
    }

    @Test void rejectsMissingOrIneffectivePillBeforeSpendingWard() throws Exception {
        realm(22, 10000);
        jdbc.update("UPDATE players SET exp=18500000,spirit_stones=90000 WHERE id=?", playerId);
        long ward = item("elixir_thunder_ward_master", 1);
        item("elixir_dujie", 1);
        var before = jdbc.queryForMap("SELECT * FROM players WHERE id=?", playerId);
        assertThatThrownBy(() -> logged(() -> service.start(new TribulationStartRequest(1, ward, "elixir_dujie"))))
                .hasMessageContaining("当前境界已无效");
        assertThatThrownBy(() -> logged(() -> service.start(new TribulationStartRequest(1, ward, "elixir_breakthrough_supreme"))))
                .hasMessageContaining("破境丹不足");
        assertThat(jdbc.queryForMap("SELECT * FROM players WHERE id=?", playerId)).isEqualTo(before);
        assertThat(items("elixir_dujie")).isOne();
        assertThat(items("elixir_thunder_ward_master")).isOne();
        assertThat(logged(service::current).get("active")).isNull();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM economy_logs WHERE player_id=?", Long.class, playerId)).isZero();
    }

    @Test void greaterWardRequiresNinthRealmAndAppliesToTheWholeTribulation() throws Exception {
        realm(6, 10000);
        long ward = item("elixir_thunder_ward_plus", 1);
        assertThatThrownBy(() -> logged(() -> service.start(new TribulationStartRequest(0, ward, null))))
                .hasMessageContaining("境界不足");
        assertThat(items("elixir_thunder_ward_plus")).isOne();
        realm(9, 10000);
        var state = logged(() -> service.start(new TribulationStartRequest(0, ward, null)));
        assertThat(mapper.valueToTree(state.get("active")).path("wardResistance").asDouble()).isEqualTo(.35);
        assertThat(items("elixir_thunder_ward_plus")).isZero();
    }

    @Test void gateFailureConsumesSelectedPillWardAndStonesOnlyOnce() throws Exception {
        realm(4, 275); long ward = item("elixir_thunder_ward", 1); random.set(.999);
        var result = logged(() -> service.start(new TribulationStartRequest(1, ward, "elixir_breakthrough")));
        assertThat(result.get("outcome")).isEqualTo("GATE_FAILED");
        assertThat(jdbc.queryForObject("SELECT item_changes->0->>'wardPill' FROM economy_logs WHERE player_id=? AND source_type='TRIBULATION_GATE'", String.class, playerId)).isEqualTo("true");
        assertThat(balance("exp")).isEqualTo(999720);
        assertThat(balance("spirit_stones")).isEqualTo(99955);
        assertThat(items("elixir_breakthrough")).isZero(); assertThat(items("elixir_thunder_ward")).isZero();
        assertThat(jdbc.queryForObject("SELECT sum(delta_stones) FROM economy_logs WHERE player_id=?", Long.class, playerId)).isEqualTo(-45);
    }

    @Test void healingDoesNotAdvanceAndHasSharedLimitWithReplayProtection() throws Exception {
        realm(6, 540); start();
        long hp = item("elixir_hp_medium", 4), mp = item("elixir_mp_medium", 4);
        jdbc.update("UPDATE players SET hp=1,mp=1 WHERE id=?", playerId);
        var before = active();
        var request = new TribulationActionRequest("HEAL", hp, before.path("id").asText(), before.path("revision").asInt());
        logged(() -> service.action(request));
        assertThat(balance("hp")).isEqualTo(409); assertThat(active().path("wave").asInt()).isZero();
        assertThatThrownBy(() -> logged(() -> service.action(request))).hasMessageContaining("回合已变化");
        action("HEAL", mp); action("HEAL", hp);
        assertThatThrownBy(() -> action("HEAL", hp)).hasMessageContaining("最多服用三颗");
        assertThat(items("elixir_hp_medium")).isEqualTo(2); assertThat(items("elixir_mp_medium")).isEqualTo(3);
    }

    @Test void readinessIncludesStoneCostAndActiveSession() throws Exception {
        realm(4, 275);
        jdbc.update("UPDATE players SET spirit_stones=29 WHERE id=?", playerId);
        assertThat(logged(service::current).get("ready")).isEqualTo(false);
        jdbc.update("UPDATE players SET spirit_stones=60 WHERE id=?", playerId);
        assertThat(logged(service::current).get("ready")).isEqualTo(true);
        jdbc.update("UPDATE players SET flags=jsonb_build_object('activeBattleId','battle') WHERE id=?", playerId);
        assertThat(logged(service::current).get("ready")).isEqualTo(false);
        jdbc.update("UPDATE players SET flags='{}'::jsonb WHERE id=?", playerId);
        start();
        assertThat(logged(service::current).get("ready")).isEqualTo(false);
    }

    @Test void ineffectiveDosesLeaveBothInventoryAndTurnUntouched() throws Exception {
        realm(6, 540); start();
        long hp = item("elixir_hp_medium", 1), mp = item("elixir_mp_small", 1);
        assertThatThrownBy(() -> action("HEAL", hp)).hasMessageContaining("气血已满");
        assertThatThrownBy(() -> action("HEAL", mp)).hasMessageContaining("灵力已满");
        assertThat(active().path("revision").asInt()).isZero();
        assertThat(active().path("healUsed").asInt()).isZero();
        assertThat(items("elixir_mp_small")).isEqualTo(1);
        jdbc.update("UPDATE players SET mp=10 WHERE id=?", playerId);
        action("HEAL", null);
        assertThat(items("elixir_hp_medium")).isEqualTo(1);
        assertThat(items("elixir_mp_small")).isZero();
        assertThat(balance("mp")).isEqualTo(245);
    }

    @Test void talismanConsumesOnceAndStopsAtThree() throws Exception {
        realm(6, 100000); start(); item("item_lightning_talisman", 4);
        for (int i=0;i<3;i++) action("TALISMAN", null);
        assertThat(active().path("wave").asInt()).isEqualTo(3);
        assertThatThrownBy(() -> action("TALISMAN", null)).hasMessageContaining("最多使用三张");
        assertThat(items("item_lightning_talisman")).isEqualTo(1);
    }

    @Test void abortAndTimeoutAlwaysSurviveWithOnlyFailureLoss() throws Exception {
        for (boolean timeout : List.of(false,true)) {
            realm(6, 540); start(); jdbc.update("UPDATE players SET hp=1 WHERE id=?", playerId);
            if (timeout) { clock.set(NOW.plusSeconds(901)); service.expire(playerId); }
            else action("ABORT", null);
            assertThat(balance("hp")).isEqualTo(108); assertThat(balance("realm_order")).isEqualTo(6);
            assertThat(balance("exp")).isEqualTo(998176); assertThat(logged(service::current).get("active")).isNull();
            clock.set(NOW);
        }
    }

    @Test void foundationLethalIsNonfatalAndLosesFifteenPercent() throws Exception {
        realm(4, 275); start(); jdbc.update("UPDATE players SET hp=1 WHERE id=?", playerId);
        assertThat(action("ENDURE", null).get("outcome")).isEqualTo("FOUNDATION_DAMAGED");
        assertThat(balance("exp")).isEqualTo(999737); assertThat(balance("hp")).isEqualTo(55);
        assertThat(balance("realm_order")).isEqualTo(4);
    }

    @Test void substituteDollTakesPriorityAndLeavesFifteenPercentHp() throws Exception {
        realm(6, 540); start(); item("item_substitute_doll", 2);
        jdbc.update("UPDATE players SET hp=1 WHERE id=?", playerId);
        assertThat(action("ENDURE", null).get("outcome")).isEqualTo("SUBSTITUTE_SURVIVED");
        assertThat(items("item_substitute_doll")).isEqualTo(1); assertThat(balance("hp")).isEqualTo(81);
        assertThat(balance("exp")).isEqualTo(998176);
    }

    @Test void lethalHighRealmDeletesAccountInventoryAndPreservesAudit() throws Exception {
        realm(6, 540); start(); jdbc.update("UPDATE players SET hp=1 WHERE id=?", playerId);
        var result = action("ENDURE", null);
        assertThat(result).containsEntry("accountDeleted", true).containsEntry("outcome", "DEAD");
        var summary = mapper.valueToTree(result.get("deathSummary"));
        assertThat(jdbc.queryForMap("SELECT * FROM fallen_cultivators WHERE dao_name=?", summary.path("daoName").asText()))
                .containsEntry("cause_type", "TRIBULATION").containsEntry("cause_name", "六道玄雷劫")
                .containsEntry("region_name", "天劫之下");
        assertThat(summary.path("cause").asText()).isEqualTo("TRIBULATION");
        assertThat(summary.path("tribulationName").asText()).isEqualTo("六道玄雷劫");
        assertThat(summary.path("wavesSurvived").asInt(-1)).isZero();
        assertThat(summary.path("totalWaves").asInt()).isEqualTo(6);
        var order = inOrder(sockets);
        order.verify(sockets).sendDeathSnapshot(eq(playerId), eq(mapper.valueToTree(result)));
        order.verify(sockets).finishDeath(playerId);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM users WHERE id=?", Integer.class, userId)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM player_items WHERE player_id=?", Integer.class, playerId)).isZero();
        assertThat(jdbc.queryForObject("SELECT outcome FROM tribulation_logs WHERE player_id=? ORDER BY id DESC LIMIT 1", String.class, playerId)).isEqualTo("DEAD");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM chat_messages WHERE content LIKE '%渡劫陨落%'", Integer.class)).isPositive();
    }

    @Test void failedLethalCommitNeitherDeliversDeathNorRevokesConnections() throws Exception {
        realm(6, 540); start();
        jdbc.update("UPDATE players SET hp=1 WHERE id=?", playerId);
        jdbc.execute("ALTER TABLE tribulation_logs ADD CONSTRAINT reject_death CHECK (player_id <> " + playerId + ") NOT VALID");
        try { assertThatThrownBy(() -> action("ENDURE", null)).isInstanceOf(DataIntegrityViolationException.class); }
        finally { jdbc.execute("ALTER TABLE tribulation_logs DROP CONSTRAINT reject_death"); }
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM fallen_cultivators WHERE dao_name=(SELECT dao_name FROM players WHERE id=?)",
                Integer.class, playerId)).isZero();
        verify(sockets).cancelDeath(playerId);
        verify(sockets, never()).sendDeathSnapshot(eq(playerId), any());
        verify(sockets, never()).finishDeath(playerId);
        assertThat(balance("hp")).isEqualTo(1);
        assertThat(active().path("revision").asInt()).isZero();
    }

    @Test void gmProtectionAndAuditRollbackDoNotDeleteAccounts() throws Exception {
        realm(6, 540); start(); jdbc.update("UPDATE players SET hp=1 WHERE id=?", playerId);
        jdbc.update("UPDATE users SET role='GM' WHERE id=?", userId);
        assertThat(action("ENDURE", null).get("outcome")).isEqualTo("GM_SAVED");
        realm(6, 540); start();
        jdbc.execute("ALTER TABLE tribulation_logs ADD CONSTRAINT reject_tribulation CHECK (player_id <> " + playerId + ") NOT VALID");
        try { assertThatThrownBy(() -> action("ABORT", null)).isInstanceOf(DataIntegrityViolationException.class); }
        finally { jdbc.execute("ALTER TABLE tribulation_logs DROP CONSTRAINT reject_tribulation"); }
        assertThat(active().path("wave").asInt()).isZero(); assertThat(balance("exp")).isEqualTo(1000000);
    }

    @Test void shieldingEquipmentRootAndLowManaFollowDamageFormula() throws Exception {
        realm(12, 3750); item("elixir_dujie",1); long ward=item("elixir_thunder_ward",1);
        logged(() -> service.start(new TribulationStartRequest(1, ward,"elixir_dujie")));
        assertThat(active().path("shield").asInt()).isEqualTo(750);
        equip("equip_tribulation_jade","ACCESSORY"); equip("equip_chaos_lotus_lamp","ARTIFACT");
        jdbc.update("UPDATE players SET spirit_root='THUNDER',def=100,mp=0 WHERE id=?", playerId);
        random.set(.5);
        var result=action("ENDURE",null);
        int expected=(int)Math.round((920-65)*.9*(1-.25-.12-.15)*.85);
        assertThat(result.get("shieldAbsorbed")).isEqualTo(expected);
        assertThat(result.get("waveDamage")).isEqualTo(0);
        assertThat(active().path("shield").asInt()).isEqualTo(750-expected);
    }

    @Test void noPassiveRecoveryAndConcurrentActionOnlyAdvancesOnce() throws Exception {
        realm(6,540); start(); jdbc.update("UPDATE players SET hp=10 WHERE id=?",playerId);
        transactions.executeWithoutResult(tx -> Vitals.settle(jdbc,playerId,NOW.plusSeconds(300)));
        assertThat(balance("hp")).isEqualTo(10);
        jdbc.update("UPDATE players SET hp=540 WHERE id=?",playerId);
        JsonNode state=active(); var request=new TribulationActionRequest("ENDURE",null,state.path("id").asText(),0);
        try(var pool=Executors.newFixedThreadPool(2)) {
            Callable<Boolean> call=()->{try {logged(()->service.action(request));return true;}catch(BusinessException e){return false;}};
            var results=pool.invokeAll(List.of(call,call)); assertThat(results.get(0).get() ^ results.get(1).get()).isTrue();
        }
        assertThat(active().path("wave").asInt()).isEqualTo(1);
    }

    private JsonNode realmConfig(int order) { return ((JsonNode)data.bundle().get("realms")).get(order-1); }
    private void realm(int order,int hp) {
        jdbc.update("UPDATE players SET realm_code=?,realm_order=?,hp=?,max_hp=?,mp=1000,max_mp=1000,def=0,exp=1000000,spirit_stones=100000,flags='{}'::jsonb WHERE id=?",realmConfig(order).path("code").asText(),order,hp,hp,playerId);
    }
    private void start() throws Exception { logged(()->service.start(new TribulationStartRequest(0,null,null))); }
    private JsonNode active() throws Exception { return mapper.valueToTree(logged(service::current).get("active")); }
    private Map<String,Object> action(String type,Long item) throws Exception {
        JsonNode s=active();return logged(()->service.action(new TribulationActionRequest(type,item,s.path("id").asText(),s.path("revision").asInt())));
    }
    private long item(String code, int n) {
        String category = data.require("items", code).path("category").asText();
        return jdbc.queryForObject("INSERT INTO player_items(player_id,item_code,category,quantity) VALUES(?,?,?,?) RETURNING id",
                Long.class, playerId, code, category, n);
    }
    private void equip(String code,String slot) { jdbc.update("INSERT INTO player_items(player_id,item_code,category,quantity,status,equip_slot) VALUES(?,?,'EQUIP',1,'EQUIPPED',?)",playerId,code,slot); }
    private long items(String code) { return jdbc.queryForObject("SELECT COALESCE(sum(quantity),0) FROM player_items WHERE player_id=? AND item_code=?",Long.class,playerId,code); }
    private long balance(String key) { return ((Number)jdbc.queryForMap("SELECT * FROM players WHERE id=?",playerId).get(key)).longValue(); }
    private <T>T logged(Callable<T> call) throws Exception {
        try(var auth=mockStatic(StpUtil.class)) { auth.when(StpUtil::getLoginIdAsLong).thenReturn(userId);return call.call(); }
    }
}
