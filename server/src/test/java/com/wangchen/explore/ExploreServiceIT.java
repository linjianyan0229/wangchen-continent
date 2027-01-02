package com.wangchen.explore;

import cn.dev33.satoken.stp.StpUtil;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wangchen.common.BusinessException;
import com.wangchen.common.TimeProvider;
import com.wangchen.gamedata.GameDataRegistry;
import java.net.URI;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.MockedStatic;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.DefaultResourceLoader;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.transaction.annotation.EnableTransactionManagement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.when;

/** Real PostgreSQL transactions in an isolated schema in a guarded _test database. */
@SpringJUnitConfig(ExploreServiceIT.Config.class)
class ExploreServiceIT {
    private static final Instant NOW = Instant.parse("2026-12-10T12:00:00.123456Z");
    private static final String SCHEMA = "explore_it_" + UUID.randomUUID().toString().replace("-", "");
    private static DataSource testDataSource;
    @Autowired private ExploreService service;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private GameDataRegistry data;
    @Autowired private TimeProvider time;
    @Autowired private ObjectMapper mapper;
    private Map<String, Object> bundle;
    private long userId;
    private long playerId;

    @BeforeEach
    void fixture() {
        reset(data, time);
        GameDataRegistry real = new GameDataRegistry(mapper, new DefaultResourceLoader());
        real.initialize();
        bundle = new LinkedHashMap<>(real.bundle());
        when(data.bundle()).thenAnswer(invocation -> bundle);
        when(data.require(anyString(), anyString())).thenAnswer(invocation ->
                real.require(invocation.getArgument(0), invocation.getArgument(1)));
        when(time.now()).thenReturn(NOW);
        String suffix = UUID.randomUUID().toString().replace("-", "");
        userId = jdbc.queryForObject("INSERT INTO users (username, password_hash) VALUES (?, 'test') RETURNING id",
                Long.class, "ex_" + suffix.substring(0, 24));
        playerId = jdbc.queryForObject("""
                INSERT INTO players (user_id, dao_name, spirit_root, realm_code, realm_order,
                    stamina, stamina_updated_at, hp, max_hp, mp, max_mp, atk, def, spd,
                    idle_region_code, idle_settled_at)
                VALUES (?, ?, 'WOOD', 'LIANQI_1', 1, 100, ?, 100, 100, 50, 50, 10, 5, 10,
                    'wild_bluestone', ?) RETURNING id
                """, Long.class, userId, "ex" + suffix.substring(0, 16), Timestamp.from(NOW), Timestamp.from(NOW));
    }

    @AfterAll
    static void removeOnlyOurIsolatedSchema() {
        if (testDataSource != null) new JdbcTemplate(testDataSource).execute("DROP SCHEMA " + SCHEMA + " CASCADE");
    }

    @Test
    void regionsIncludeAllConfigurationAndEnforceRealmAndSecretUnlockTogether() {
        Map<String, Object> initial = asUser(service::regions);
        List<JsonNode> regions = regions(initial);
        assertThat(regions).hasSize(24).extracting(region -> region.path("code").asText())
                .contains("secret_nether_abyss", "secret_jade_palace", "secret_primordial_hall",
                        "frost_mirror_valley", "primordial_chaos_wilds", "secret_taichu_sacred_court");
        assertThat(regions.getFirst().path("unlocked").asBoolean()).isTrue();
        assertThat(regions.getFirst().path("current").asBoolean()).isTrue();
        assertThat(regions.get(1).path("reason").asText()).contains("需达到");
        assertThat(regions.get(1).path("background").asText()).isNotBlank();
        assertThat(initial.get("battleAvailable")).isEqualTo(false);
        jdbc.update("UPDATE players SET realm_order = 4 WHERE id = ?", playerId);
        assertThat(regions(asUser(service::regions)).get(3).path("reason").asText()).contains("需组队解锁");
        jdbc.update("""
                INSERT INTO player_region_progress (player_id, region_code, secret_unlocked)
                VALUES (?, 'secret_sword_tomb', true)
                """, playerId);
        assertThat(regions(asUser(service::regions)).get(3).path("unlocked").asBoolean()).isTrue();
        jdbc.update("UPDATE players SET realm_order = 1 WHERE id = ?", playerId);
        assertThat(regions(asUser(service::regions)).get(3).path("unlocked").asBoolean()).isFalse();
        assertThat(count("economy_logs")).isZero();
    }

    @Test
    void gatherRecoversWithRemainderChargesOnceAndStacksRewardsWithAnAudit() throws Exception {
        only("wild_herb_patch");
        jdbc.update("UPDATE players SET stamina = 10, stamina_updated_at = ? WHERE id = ?",
                Timestamp.from(NOW.minusSeconds(26)), playerId);
        Map<String, Object> result = asUser(() -> service.step("wild_bluestone"));
        assertThat(result.get("type")).isEqualTo("GATHER");
        assertThat(result.get("stamina")).isEqualTo(11);
        assertThat(result.get("staminaUpdatedAt")).isEqualTo(NOW.minusSeconds(2));
        assertThat(result.get("nextStaminaRecoveryAt")).isEqualTo(NOW.plusSeconds(10));
        assertThat(result).doesNotContainKeys("battleId", "activeBattleId");
        assertThat(result.get("battleAvailable")).isEqualTo(false);
        assertThat(player().get("exp")).isEqualTo(12L);
        assertThat(player().get("spirit_stones")).isEqualTo(2L);
        assertThat(count("player_items")).isEqualTo(1);
        assertThat(count("economy_logs")).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT explore_count FROM player_region_progress WHERE player_id = ?",
                Integer.class, playerId)).isEqualTo(1);
        asUser(() -> service.step(null));
        assertThat(count("player_items")).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT quantity FROM player_items WHERE player_id = ?",
                Integer.class, playerId)).isEqualTo(2);
        assertThat(count("economy_logs")).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT source_type FROM economy_logs WHERE player_id = ? LIMIT 1",
                String.class, playerId)).isEqualTo("EXPLORE");
        JsonNode changes = mapper.readTree(jdbc.queryForObject("""
                SELECT item_changes::text FROM economy_logs WHERE player_id = ? LIMIT 1
                """, String.class, playerId));
        assertThat(changes.get(0).path("itemCode").asText()).isEqualTo("mat_spirit_herb");
    }

    @Test
    void loreAwardsExperienceAndTheHealingBookWithAnAuditWithoutStones() throws Exception {
        only("wild_old_stele");
        asUser(() -> service.step(null));
        assertThat(player().get("exp")).isEqualTo(30L);
        assertThat(count("player_items")).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT item_code FROM player_items WHERE player_id = ?",
                String.class, playerId)).isEqualTo("book_talisman_heal");
        assertThat(count("economy_logs")).isEqualTo(1);
    }

    @ParameterizedTest
    @CsvSource({"follow_cyan,equip_jade_sword,WEAPON", "gather_fragments,equip_bronze_mirror,ARMOR"})
    void equipmentChoiceRewardsPersistSingleEquipmentWithSlotAndAffixes(
            String choice, String code, String slot) throws Exception {
        only("wild_sword_whisper");
        asUser(() -> service.step(null));
        asUser(() -> service.choice("wild_sword_whisper", choice));
        Map<String, Object> equipment = jdbc.queryForMap("""
                SELECT item_code, quantity, status, equip_slot, extra_data::text AS extra
                FROM player_items WHERE player_id = ? AND category = 'EQUIP'
                """, playerId);
        assertThat(equipment).containsEntry("item_code", code).containsEntry("quantity", 1)
                .containsEntry("status", "BAG").containsEntry("equip_slot", slot);
        assertThat(mapper.readTree((String) equipment.get("extra")).path("affixes")).hasSize(1);
        assertThat(count("economy_logs")).isEqualTo(1);
    }

    @Test
    void guidingTheCultivatorAwardsTheCultivationBook() {
        jdbc.update("UPDATE players SET realm_order = 3, idle_region_code = 'mist_bamboo' WHERE id = ?", playerId);
        only("mist_bamboo_lost_cultivator");
        asUser(() -> service.step(null));
        asUser(() -> service.choice("mist_bamboo_lost_cultivator", "guide_out"));
        assertThat(jdbc.queryForObject("SELECT item_code FROM player_items WHERE player_id = ?",
                String.class, playerId)).isEqualTo("book_azure_cultivation");
        assertThat(count("economy_logs")).isEqualTo(1);
    }

    @Test
    void equipmentRewardRollsBackWithThePendingChoiceOnAuditFailure() {
        only("wild_sword_whisper");
        JsonNode pending = (JsonNode) asUser(() -> service.step(null)).get("pendingEvent");
        Map<String, Object> before = player();
        rejectAudit();
        try {
            assertThatThrownBy(() -> asUser(() -> service.choice("wild_sword_whisper", "follow_cyan")))
                    .isInstanceOf(DataIntegrityViolationException.class);
            assertThat(count("player_items")).isZero();
            assertThat(count("economy_logs")).isZero();
            assertThat(player()).isEqualTo(before);
            assertThat(asUser(service::regions).get("pendingEvent")).isEqualTo(pending);
        } finally { allowAudit(); }
    }

    @Test
    void pendingChoiceSurvivesRefreshAndConfigChangesAndCannotBeSubmittedTwice() throws Exception {
        only("wild_herbalist_choice");
        Map<String, Object> first = asUser(() -> service.step(null));
        JsonNode event = (JsonNode) first.get("pendingEvent");
        assertThat(event.path("eventCode").asText()).isEqualTo("wild_herbalist_choice");
        assertThat(event.path("choices").size()).isEqualTo(3);
        Map<String, Object> stored = player();
        only("wild_herb_patch");
        assertThat(asUser(service::regions).get("pendingEvent")).isEqualTo(event);
        assertThat(asUser(() -> service.step(null)).get("pendingEvent")).isEqualTo(event);
        assertThat(player()).isEqualTo(stored);
        assertThat(count("economy_logs")).isZero();
        assertThatThrownBy(() -> asUser(() -> service.choice("wrong_event", "help_gather")))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> asUser(() -> service.choice("wild_herbalist_choice", "wrong_choice")))
                .isInstanceOf(BusinessException.class);
        assertThat(player()).isEqualTo(stored);
        assertThat(asUser(service::regions).get("pendingEvent")).isEqualTo(event);
        Map<String, Object> choice = asUser(() -> service.choice("wild_herbalist_choice", "help_gather"));
        assertThat(choice.get("pendingEvent")).isNull();
        assertThat(player().get("exp")).isEqualTo(24L);
        assertThat(player().get("spirit_stones")).isEqualTo(6L);
        assertThat(player().get("stamina")).isEqualTo(99);
        assertThat(count("economy_logs")).isEqualTo(1);
        assertThatThrownBy(() -> asUser(() -> service.choice("wild_herbalist_choice", "help_gather")))
                .isInstanceOf(BusinessException.class);
        assertThat(count("economy_logs")).isEqualTo(1);
    }

    private int encounters(String npcCode) {
        return jdbc.queryForObject("SELECT coalesce((flags->'metNpcs'->>?)::int, 0) FROM players WHERE id=?",
                Integer.class, npcCode, playerId);
    }

    @Test
    void midTierRegionsProduceThunderWoodAndRepeatableLoreCountsEachMeeting() {
        jdbc.update("UPDATE players SET idle_region_code='mist_bamboo',realm_order=3,realm_code='LIANQI_3' WHERE id=?", playerId);
        only("mist_bamboo_flute");
        asUser(() -> service.step(null));
        asUser(() -> service.step(null));
        assertThat(encounters("npc_bamboo_maiden")).isEqualTo(2);
        only("mist_bamboo_thunder_branch");
        asUser(() -> service.step(null));
        jdbc.update("UPDATE players SET idle_region_code='crimson_ridge',realm_order=5,realm_code='ZHUJI_1' WHERE id=?", playerId);
        only("crimson_charred_peach");
        asUser(() -> service.step(null));
        assertThat(jdbc.queryForObject("SELECT sum(quantity) FROM player_items WHERE player_id=? AND item_code='mat_thunder_wood'",
                Integer.class, playerId)).isEqualTo(2);
        assertThat(encounters("npc_bamboo_maiden")).isEqualTo(2);
    }

    @Test
    void storyFlagsGateAndRetireTheBrokenSwordChapters() throws Exception {
        only("v026_broken_sword_1");
        asUser(() -> service.step(null));
        Map<String, Object> first = asUser(() -> service.choice("v026_broken_sword_1", "meet_sword"));
        assertThat(first.get("outcomeText")).isNotNull();
        JsonNode flags = mapper.readTree(jdbc.queryForObject("SELECT flags::text FROM players WHERE id=?", String.class, playerId));
        assertThat(flags.path("storyFlags").path("story_sword_1").asBoolean()).isTrue();
        assertThat(encounters("npc_sword_vagrant")).isOne();
        int staminaAfterChapter = (int) player().get("stamina");
        assertThatThrownBy(() -> asUser(() -> service.step(null))).isInstanceOf(BusinessException.class)
                .hasMessageContaining("暂无可用探索事件");
        assertThat(player().get("stamina")).isEqualTo(staminaAfterChapter);

        jdbc.update("UPDATE players SET idle_region_code='mist_bamboo', realm_order=3, realm_code='LIANQI_3' WHERE id=?", playerId);
        only("v026_broken_sword_2");
        asUser(() -> service.step(null));
        asUser(() -> service.choice("v026_broken_sword_2", "study_marks"));
        flags = mapper.readTree(jdbc.queryForObject("SELECT flags::text FROM players WHERE id=?", String.class, playerId));
        assertThat(encounters("npc_sword_vagrant")).isEqualTo(2);
        assertThat(flags.path("storyFlags").path("story_sword_2").asBoolean()).isTrue();
    }

    @Test
    void paidChoiceRejectsInsufficientStonesThenAtomicallyChargesAndAwards() {
        only("v026_merchant_wilderness");
        Map<String, Object> opened = asUser(() -> service.step(null));
        JsonNode pending = (JsonNode) opened.get("pendingEvent");
        assertThatThrownBy(() -> asUser(() -> service.choice("v026_merchant_wilderness", "buy_secret_box")))
                .isInstanceOf(BusinessException.class).hasMessageContaining("灵石不足");
        assertThat(asUser(service::regions).get("pendingEvent")).isEqualTo(pending);
        assertThat(count("player_items")).isZero();
        assertThat(count("economy_logs")).isZero();

        assertThat(encounters("npc_market_merchant")).isZero();
        jdbc.update("UPDATE players SET spirit_stones=30 WHERE id=?", playerId);
        Map<String, Object> result = asUser(() -> service.choice("v026_merchant_wilderness", "buy_secret_box"));
        assertThat(result.get("outcomeText")).isNotNull();
        assertThat(encounters("npc_market_merchant")).isOne();
        assertThat(player().get("spirit_stones")).isEqualTo(5L);
        assertThat(count("player_items")).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT delta_stones FROM economy_logs WHERE player_id=?",
                Long.class, playerId)).isEqualTo(-25L);
    }

    @Test
    void insufficientStaminaAndCombatOnlyPoolLeaveEveryValueUnchanged() throws Exception {
        only("wild_herb_patch");
        jdbc.update("UPDATE players SET stamina = 0, stamina_updated_at = ? WHERE id = ?",
                Timestamp.from(NOW.minusSeconds(11)), playerId);
        Map<String, Object> before = player();
        assertThatThrownBy(() -> asUser(() -> service.step(null))).isInstanceOf(BusinessException.class)
                .hasMessageContaining("精力不足");
        assertThat(player()).isEqualTo(before);
        only("wild_wolf_encounter");
        assertThatThrownBy(() -> asUser(() -> service.step(null))).isInstanceOf(BusinessException.class)
                .hasMessageContaining("未消耗精力");
        assertThat(player()).isEqualTo(before);
        assertThat(count("player_region_progress")).isZero();
        assertThat(count("economy_logs")).isZero();
    }

    @Test
    void activeBattleLockedRegionInactiveAccountAndRegionMismatchAreRejectedWithoutWrites() throws Exception {
        only("wild_herb_patch");
        jdbc.update("UPDATE players SET flags = '{\"activeBattleId\":\"existing-battle\"}'::jsonb WHERE id = ?", playerId);
        Map<String, Object> before = player();
        assertThatThrownBy(() -> asUser(() -> service.step(null))).hasMessageContaining("战斗");
        assertThat(player()).isEqualTo(before);
        jdbc.update("UPDATE players SET flags = '{}'::jsonb WHERE id = ?", playerId);
        assertThatThrownBy(() -> asUser(() -> service.step("mist_bamboo"))).hasMessageContaining("当前地区已变化");
        jdbc.update("UPDATE players SET idle_region_code = 'mist_bamboo' WHERE id = ?", playerId);
        assertThatThrownBy(() -> asUser(() -> service.step(null))).hasMessageContaining("需达到");
        jdbc.update("UPDATE users SET status = 0 WHERE id = ?", userId);
        assertThatThrownBy(() -> asUser(service::regions)).hasMessageContaining("账号已停用");
        assertThat(count("economy_logs")).isZero();
        assertThat(count("player_region_progress")).isZero();
    }

    @Test
    void lateFailureRollsBackStaminaProgressRewardAndInventoryInStep() throws Exception {
        only("wild_herb_patch");
        Map<String, Object> before = player();
        rejectAudit();
        try {
            assertThatThrownBy(() -> asUser(() -> service.step(null)))
                    .isInstanceOf(DataIntegrityViolationException.class);
            assertThat(player()).isEqualTo(before);
            assertThat(count("player_region_progress")).isZero();
            assertThat(count("player_items")).isZero();
            assertThat(count("economy_logs")).isZero();
        } finally {
            allowAudit();
        }
    }

    @Test
    void lateFailureRestoresThePendingChoiceAndAllRewardsSoItCanBeRetried() throws Exception {
        only("wild_herbalist_choice");
        JsonNode pending = (JsonNode) asUser(() -> service.step(null)).get("pendingEvent");
        Map<String, Object> before = player();
        rejectAudit();
        try {
            assertThatThrownBy(() -> asUser(() -> service.choice("wild_herbalist_choice", "help_gather")))
                    .isInstanceOf(DataIntegrityViolationException.class);
            assertThat(player()).isEqualTo(before);
            assertThat(asUser(service::regions).get("pendingEvent")).isEqualTo(pending);
            assertThat(count("player_items")).isZero();
            assertThat(count("economy_logs")).isZero();
        } finally {
            allowAudit();
        }
        asUser(() -> service.choice("wild_herbalist_choice", "help_gather"));
        assertThat(count("economy_logs")).isEqualTo(1);
    }

    @Test
    void concurrentChoiceSubmissionsHaveOneWinnerAndOneReward() throws Exception {
        only("wild_herbalist_choice");
        asUser(() -> service.step(null));
        List<Integer> statuses = race(() -> {
            try {
                asUser(() -> service.choice("wild_herbalist_choice", "help_gather"));
                return 200;
            } catch (BusinessException error) {
                return error.getCode();
            }
        });
        assertThat(statuses).containsExactlyInAnyOrder(200, 409);
        assertThat(player().get("exp")).isEqualTo(24L);
        assertThat(count("economy_logs")).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT quantity FROM player_items WHERE player_id = ?",
                Integer.class, playerId)).isEqualTo(2);
    }

    @Test
    void concurrentStepsCannotOverwriteThePendingChoiceOrChargeItTwice() throws Exception {
        only("wild_herbalist_choice");
        assertThat(race(() -> {
            asUser(() -> service.step(null));
            return 200;
        })).containsExactly(200, 200);
        assertThat(player().get("stamina")).isEqualTo(99);
        assertThat(jdbc.queryForObject("SELECT explore_count FROM player_region_progress WHERE player_id = ?",
                Integer.class, playerId)).isEqualTo(1);
        assertThat(count("economy_logs")).isZero();
    }

    private void only(String eventCode) {
        JsonNode event = data.require("events", eventCode);
        bundle.put("events", mapper.createArrayNode().add(event));
    }

    private void rejectAudit() {
        jdbc.execute("ALTER TABLE economy_logs ADD CONSTRAINT reject_explore_test CHECK (player_id <> " + playerId + ")");
    }

    private void allowAudit() {
        jdbc.execute("ALTER TABLE economy_logs DROP CONSTRAINT reject_explore_test");
    }

    private Map<String, Object> player() {
        return jdbc.queryForMap("SELECT * FROM players WHERE id = ?", playerId);
    }

    private int count(String table) {
        if (!List.of("economy_logs", "player_items", "player_region_progress").contains(table)) {
            throw new IllegalArgumentException("Unknown table");
        }
        return jdbc.queryForObject("SELECT COUNT(*) FROM " + table + " WHERE player_id = ?", Integer.class, playerId);
    }

    @SuppressWarnings("unchecked")
    private static List<JsonNode> regions(Map<String, Object> response) {
        return (List<JsonNode>) response.get("regions");
    }

    private <T> T asUser(Callable<T> work) {
        try (MockedStatic<StpUtil> auth = mockStatic(StpUtil.class)) {
            auth.when(StpUtil::getLoginIdAsLong).thenReturn(userId);
            return work.call();
        } catch (RuntimeException error) {
            throw error;
        } catch (Exception error) {
            throw new IllegalStateException(error);
        }
    }

    private static List<Integer> race(Callable<Integer> operation) throws Exception {
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        var executor = Executors.newFixedThreadPool(2);
        try {
            List<Future<Integer>> futures = new ArrayList<>();
            for (int i = 0; i < 2; i++) futures.add(executor.submit(() -> {
                ready.countDown();
                if (!start.await(10, TimeUnit.SECONDS)) throw new IllegalStateException("Start timed out");
                return operation.call();
            }));
            assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            List<Integer> statuses = new ArrayList<>();
            for (Future<Integer> future : futures) statuses.add(future.get(15, TimeUnit.SECONDS));
            return statuses;
        } finally {
            start.countDown();
            executor.shutdownNow();
        }
    }

    @Configuration
    @EnableTransactionManagement
    static class Config {
        @Bean
        DataSource dataSource() throws Exception {
            String url = System.getenv().getOrDefault("TEST_DATABASE_URL",
                    "jdbc:postgresql://127.0.0.1:55432/wangchen_test");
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
        @Bean DataSourceTransactionManager transactions(DataSource source) { return new DataSourceTransactionManager(source); }
        @Bean ObjectMapper mapper() { return new ObjectMapper(); }
        @Bean GameDataRegistry data() { return mock(GameDataRegistry.class); }
        @Bean TimeProvider time() { return mock(TimeProvider.class); }
        @Bean ExploreService service(JdbcTemplate jdbc, GameDataRegistry data, TimeProvider time, ObjectMapper mapper) {
            return new ExploreService(jdbc, data, time, mapper);
        }
    }
}
