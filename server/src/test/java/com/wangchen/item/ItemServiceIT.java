package com.wangchen.item;

import cn.dev33.satoken.stp.StpUtil;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wangchen.common.BusinessException;
import com.wangchen.common.TimeProvider;
import com.wangchen.idle.IdleService;
import com.wangchen.gamedata.GameDataRegistry;
import com.wangchen.player.PlayerAccess;
import com.wangchen.player.PlayerStatCalculator;
import java.net.URI;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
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
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

/** Real row locks and transaction rollback, using only our isolated schema in a guarded _test DB. */
@SpringJUnitConfig(ItemServiceIT.Config.class)
class ItemServiceIT {
    private static final Instant NOW = Instant.parse("2026-12-10T12:00:00.123456Z");
    private static final String SCHEMA = "item_it_" + UUID.randomUUID().toString().replace("-", "");
    private static DataSource testDataSource;
    @Autowired private ItemService service;
    @Autowired private ItemGrantService grants;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private GameDataRegistry data;
    @Autowired private ObjectMapper mapper;
    @Autowired private TransactionTemplate transactions;
    private long userId;
    private long playerId;

    @BeforeEach
    void fixture() {
        String suffix = UUID.randomUUID().toString().replace("-", "");
        userId = jdbc.queryForObject("INSERT INTO users (username, password_hash) VALUES (?, 'test') RETURNING id",
                Long.class, "it_" + suffix.substring(0, 24));
        JsonNode base = data.require("realms", "LIANQI_1").path("baseStats");
        playerId = jdbc.queryForObject("""
                INSERT INTO players (user_id, dao_name, spirit_root, realm_code, realm_order,
                    hp, max_hp, mp, max_mp, atk, def, spd, idle_region_code, idle_settled_at)
                VALUES (?, ?, 'WOOD', 'LIANQI_1', 1, 10, ?, 5, ?, ?, ?, ?, 'wild_bluestone', ?) RETURNING id
                """, Long.class, userId, "it" + suffix.substring(0, 16), base.path("maxHp").asInt(),
                base.path("maxMp").asInt(), base.path("atk").asInt(), base.path("def").asInt(),
                base.path("spd").asInt(), Timestamp.from(NOW));
    }

    @AfterAll
    static void cleanup() {
        if (testDataSource != null) new JdbcTemplate(testDataSource).execute("DROP SCHEMA " + SCHEMA + " CASCADE");
    }

    @Test
    void potionConsumesExactlyOneAndRestoresOnlyItsConfiguredVital() {
        long hp = item("elixir_hp_small", 2);
        Map<String, Object> before = player();
        assertThat(asUser(() -> service.use(hp))).containsKey("message");
        int maxHp = (int) before.get("max_hp");
        assertThat(player()).containsEntry("hp", Math.min(maxHp, 10 + (60 + maxHp / 5) * 110 / 100))
                .containsEntry("mp", 5);
        assertThat(row(hp)).containsEntry("quantity", 1).containsEntry("version", 1);
        long mp = item("elixir_mp_small", 1);
        asUser(() -> service.use(mp));
        assertThat(exists(mp)).isFalse();
        assertThat(player().get("mp")).isEqualTo(Math.min((int) before.get("max_mp"),
                5 + 35 + (int) ((int) before.get("max_mp") * 0.2)));
        assertThat(logs()).isEqualTo(2);
    }

    @Test
    void dualRecoveryRequiresRealmAndConsumesOnlyForMissingVitals() {
        long dose = item("elixir_dual_small", 3);
        assertThatThrownBy(() -> asUser(() -> service.use(dose))).hasMessageContaining("境界不足");
        jdbc.update("UPDATE players SET realm_order=3, max_hp=1000, max_mp=500 WHERE id=?", playerId);
        assertThat(asUser(() -> service.use(dose))).containsEntry("statChanges", Map.of("hp", 275, "mp", 135));
        jdbc.update("UPDATE players SET hp=max_hp, mp=max_mp-1 WHERE id=?", playerId);
        assertThat(asUser(() -> service.use(dose))).containsEntry("statChanges", Map.of("mp", 1));
        assertThatThrownBy(() -> asUser(() -> service.use(dose))).isInstanceOfSatisfying(BusinessException.class,
                e -> assertThat(e.getCode()).isEqualTo(409)).hasMessage("气血与灵力已满，无需服用丹药");
        assertThat(row(dose)).containsEntry("quantity", 1);
        assertThat(logs()).isEqualTo(2);
    }

    @Test
    void highRankPermanentPillsHaveSeparateLifetimeCaps() {
        jdbc.update("UPDATE players SET realm_order=14,realm_code='HUASHEN_2' WHERE id=?", playerId);
        for (var dose : Map.of("elixir_perm_huashen", 6, "elixir_saint_all_stat", 3).entrySet()) {
            long id = item(dose.getKey(), dose.getValue() + 1);
            for (int i = 0; i < dose.getValue(); i++) asUser(() -> service.use(id));
            assertThatThrownBy(() -> asUser(() -> service.use(id))).hasMessageContaining("终生");
            assertThat(row(id)).containsEntry("quantity", 1);
        }
        assertThat(player()).containsEntry("hp", 10 + 45 * 6 + 120 * 3).containsEntry("mp", 5 + 40 * 6 + 90 * 3);
    }

    @Test
    void fullVitalsAndUnsupportedItemsDoNotConsumeOrAudit() {
        jdbc.update("UPDATE players SET hp = max_hp, mp = max_mp WHERE id = ?", playerId);
        for (String code : List.of("elixir_hp_small", "elixir_mp_small", "elixir_breakthrough",
                "elixir_minor_tonic", "mat_spirit_herb", "equip_jade_sword")) {
            long id = item(code, 1);
            Map<String, Object> before = row(id);
            assertThatThrownBy(() -> asUser(() -> service.use(id))).isInstanceOf(BusinessException.class);
            assertThat(row(id)).isEqualTo(before);
        }
        assertThat(logs()).isZero();
    }

    @Test
    void booksCheckRealmAndKnownSkillAndConsumeOnlyOneCopy() {
        long book = item("book_thunder_skill", 2);
        assertThatThrownBy(() -> asUser(() -> service.use(book))).hasMessageContaining("境界不足");
        assertThat(row(book).get("quantity")).isEqualTo(2);
        jdbc.update("UPDATE players SET realm_order = 2 WHERE id = ?", playerId);
        asUser(() -> service.use(book));
        assertThat(row(book).get("quantity")).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM player_skills WHERE player_id = ? AND skill_code = 'skill_thunder'",
                Integer.class, playerId)).isEqualTo(1);
        assertThatThrownBy(() -> asUser(() -> service.use(book))).hasMessageContaining("已学会");
        assertThat(row(book).get("quantity")).isEqualTo(1);
        assertThat(logs()).isEqualTo(1);
        assertThatThrownBy(() -> asUser(() -> service.use(Long.MAX_VALUE))).isInstanceOf(BusinessException.class);
    }

    @Test
    void theNewCultivationAndHealingBooksUseConfigurationWithoutSpecialCases() {
        long cultivation = item("book_azure_cultivation", 1);
        assertThatThrownBy(() -> asUser(() -> service.use(cultivation))).hasMessageContaining("境界不足");
        jdbc.update("UPDATE players SET realm_order = 3 WHERE id = ?", playerId);
        asUser(() -> service.use(cultivation));
        assertThat(exists(cultivation)).isFalse();
        long healing = item("book_talisman_heal", 1);
        asUser(() -> service.use(healing));
        assertThat(jdbc.queryForList("SELECT skill_code FROM player_skills WHERE player_id = ? ORDER BY skill_code",
                String.class, playerId)).containsExactly("cult_azure_cloud", "skill_talisman_heal");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM player_skills WHERE player_id = ? AND is_main_cultivation",
                Integer.class, playerId)).isZero();
        assertThat(player()).containsEntry("hp", 10).containsEntry("mp", 5);
    }

    @Test
    void permanentElixirsRespectTheLifetimeCapAndSurviveStatRecalculation() {
        jdbc.update("UPDATE players SET realm_code='LIANQI_4', realm_order=4 WHERE id=?", playerId);
        long pills = item("elixir_perm_atk", 11);
        for (int i = 0; i < 10; i++) asUser(() -> service.use(pills));
        int baseAttack = data.require("realms", "LIANQI_4").path("baseStats").path("atk").asInt();
        assertThat(player().get("atk")).isEqualTo(baseAttack + 40);
        assertThat(jdbc.queryForObject("SELECT used_count FROM player_elixir_usage WHERE player_id=? AND item_code='elixir_perm_atk'",
                Integer.class, playerId)).isEqualTo(10);
        assertThat(row(pills).get("quantity")).isEqualTo(1);
        assertThatThrownBy(() -> asUser(() -> service.use(pills))).isInstanceOf(BusinessException.class)
                .hasMessageContaining("终生服用上限");
        assertThat(row(pills).get("quantity")).isEqualTo(1);

        long sword = item("equip_jade_sword", 1);
        asUser(() -> service.equip(sword));
        asUser(() -> service.unequip(sword));
        assertThat(player().get("atk")).isEqualTo(baseAttack + 40);
    }

    @Test
    void permanentHpElixirRaisesTheMaximumAndCurrentVitalAndReturnsUsage() {
        jdbc.update("UPDATE players SET realm_code='LIANQI_2', realm_order=2 WHERE id=?", playerId);
        long pill = item("elixir_perm_hp", 1);
        Map<String, Object> result = asUser(() -> service.use(pill));
        int expectedMaximum = data.require("realms", "LIANQI_2").path("baseStats").path("maxHp").asInt() + 18;
        assertThat(player()).containsEntry("max_hp", expectedMaximum).containsEntry("hp", 28);
        assertThat(result).containsEntry("elixirUsage", Map.of("elixir_perm_hp", 1, "elixir_perm_mp", 0,
                "elixir_perm_atk", 0, "elixir_perm_def", 0, "elixir_perm_spd", 0,
                "elixir_perm_yuanying", 0, "elixir_chaos_all_stat", 0, "elixir_perm_huashen", 0, "elixir_saint_all_stat", 0));
    }

    @Test
    void chaosPillAddsAllFiveStatsAndRefusesTheSixthDose() {
        jdbc.update("UPDATE players SET realm_code='HUASHEN_1', realm_order=13 WHERE id=?", playerId);
        long pills = item("elixir_chaos_all_stat", 6);
        for (int i = 0; i < 5; i++) {
            assertThat(asUser(() -> service.use(pills))).containsEntry("statChanges",
                    Map.of("maxHp", 80, "maxMp", 60, "atk", 12, "def", 10, "spd", 4));
        }
        assertThatThrownBy(() -> asUser(() -> service.use(pills))).isInstanceOf(BusinessException.class);
        assertThat(row(pills).get("quantity")).isEqualTo(1);
        assertThat(player()).containsEntry("hp", 410).containsEntry("mp", 305);
    }

    @Test
    void yuanyingPillAddsConfiguredStatsEightTimesAndRejectsTheNinth() {
        jdbc.update("UPDATE players SET realm_code='JINDAN_3', realm_order=9 WHERE id=?", playerId);
        long pills = item("elixir_perm_yuanying", 9);
        JsonNode base = data.require("realms", "JINDAN_3").path("baseStats");

        for (int i = 0; i < 8; i++) {
            assertThat(asUser(() -> service.use(pills))).containsEntry("statChanges",
                    Map.of("maxHp", 35, "atk", 6, "def", 5));
        }

        assertThat(player()).containsEntry("max_hp", base.path("maxHp").asInt() + 280)
                .containsEntry("atk", base.path("atk").asInt() + 48).containsEntry("def", base.path("def").asInt() + 40);
        assertThat(jdbc.queryForObject("SELECT used_count FROM player_elixir_usage WHERE player_id=? AND item_code=?",
                Integer.class, playerId, "elixir_perm_yuanying")).isEqualTo(8);
        assertThatThrownBy(() -> asUser(() -> service.use(pills))).isInstanceOf(BusinessException.class)
                .hasMessageContaining("终生服用上限");
    }

    @Test
    void allElevenV050BooksUnlockTheirDistinctSkills() {
        jdbc.update("UPDATE players SET realm_code='DUJIE_1', realm_order=15 WHERE id=?", playerId);
        List<String> books = List.of("book_metal_sword_array", "book_wind_blade", "book_earth_bastion",
                "book_water_mirror", "book_wood_vine_bloom", "book_void_sword_fall",
                "book_blazing_yang", "book_xuanwu_breath", "book_wind_cloud",
                "book_azure_lotus_heart", "book_immortal_ascension");

        for (String code : books) asUser(() -> service.use(item(code, 1)));

        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM player_skills WHERE player_id=?", Integer.class, playerId))
                .isEqualTo(books.size());
        assertThat(books).allSatisfy(code -> assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM player_skills WHERE player_id=? AND skill_code=?", Integer.class, playerId,
                data.require("items", code).path("learnsSkillCode").asText())).isEqualTo(1));
    }

    @Test
    void permanentElixirUsageIsRemovedByPlayerDeletion() {
        jdbc.update("INSERT INTO player_elixir_usage(player_id,item_code,used_count) VALUES (?,'elixir_perm_hp',3)", playerId);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM player_elixir_usage WHERE player_id=?", Integer.class, playerId))
                .isEqualTo(1);
        jdbc.update("DELETE FROM players WHERE id=?", playerId);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM player_elixir_usage WHERE player_id=?", Integer.class, playerId))
                .isZero();
    }

    @Test
    void concurrentConsumptionOfTheLastPotionHasOneWinner() throws Exception {
        long potion = item("elixir_hp_small", 1);
        assertThat(race(() -> status(() -> service.use(potion)))).containsExactlyInAnyOrder(200, 404);
        assertThat(exists(potion)).isFalse();
        assertThat(logs()).isEqualTo(1);
    }

    @Test
    void concurrentConsumptionOfAStackKeepsBothEffectsAndBothAudits() throws Exception {
        long potion = item("elixir_mp_small", 2);
        jdbc.update("UPDATE players SET max_mp = 1000, mp = 0 WHERE id = ?", playerId);
        assertThat(race(() -> status(() -> service.use(potion)))).containsExactly(200, 200);
        assertThat(exists(potion)).isFalse();
        assertThat(player().get("mp")).isEqualTo(470);
        assertThat(logs()).isEqualTo(2);
    }

    @Test
    void concurrentLearningConsumesOnlyOneOfTheStackedBooks() throws Exception {
        jdbc.update("UPDATE players SET realm_order = 2 WHERE id = ?", playerId);
        long book = item("book_thunder_skill", 2);
        assertThat(race(() -> status(() -> service.use(book)))).containsExactlyInAnyOrder(200, 409);
        assertThat(row(book).get("quantity")).isEqualTo(1);
        assertThat(logs()).isEqualTo(1);
    }

    @Test
    void concurrentEquipOfDifferentItemsKeepsExactlyOneItemInTheSlot() throws Exception {
        long first = item("equip_jade_sword", 1);
        long second = item("equip_jade_sword", 1);
        AtomicInteger index = new AtomicInteger();
        assertThat(race(() -> status(() -> service.equip(index.getAndIncrement() == 0 ? first : second))))
                .containsExactly(200, 200);
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM player_items WHERE player_id = ? AND status = 'EQUIPPED' AND equip_slot = 'WEAPON'
                """, Integer.class, playerId)).isEqualTo(1);
        assertThat(player()).containsEntry("hp", 10).containsEntry("mp", 5);
        assertThat(logs()).isEqualTo(2);
    }

    @Test
    void concurrentEquipOfTheSameItemOnlySucceedsOnce() throws Exception {
        long sword = item("equip_jade_sword", 1);
        assertThat(race(() -> status(() -> service.equip(sword)))).containsExactlyInAnyOrder(200, 409);
        assertThat(logs()).isEqualTo(1);
    }

    @Test
    void repeatedEquipKeepsPersistedAffixesAndNeverHealsAndUnequipClampsVitals() throws Exception {
        long mirror = item("equip_bronze_mirror", 1);
        int baseHp = (int) player().get("max_hp");
        asUser(() -> service.equip(mirror));
        assertThat(player()).containsEntry("hp", 10).containsEntry("mp", 5);
        String extra = metadata(mirror);
        assertThat(mapper.readTree(extra).path("affixes")).hasSize(1);
        int equippedHp = (int) player().get("max_hp");
        assertThat(equippedHp).isGreaterThan(baseHp);
        for (int i = 0; i < 4; i++) {
            asUser(() -> service.unequipSlot("ARMOR"));
            asUser(() -> service.equip(mirror));
            assertThat(metadata(mirror)).isEqualTo(extra);
            assertThat(player()).containsEntry("hp", 10).containsEntry("mp", 5).containsEntry("max_hp", equippedHp);
        }
        jdbc.update("UPDATE players SET hp = max_hp WHERE id = ?", playerId);
        asUser(() -> service.unequip(mirror));
        assertThat(player()).containsEntry("hp", baseHp).containsEntry("max_hp", baseHp);
        asUser(() -> service.equip(mirror));
        assertThat(player()).containsEntry("hp", baseHp).containsEntry("max_hp", equippedHp);
    }

    @Test
    void differentSlotsCoexistAndBadOrEmptySlotsAndNonEquipmentAreRejected() {
        long sword = item("equip_jade_sword", 1);
        long mirror = item("equip_bronze_mirror", 1);
        asUser(() -> service.equip(sword));
        asUser(() -> service.equip(mirror));
        assertThat(row(sword).get("status")).isEqualTo("EQUIPPED");
        assertThat(row(mirror).get("status")).isEqualTo("EQUIPPED");
        asUser(() -> service.unequipSlot("WEAPON"));
        assertThat(row(mirror).get("status")).isEqualTo("EQUIPPED");
        assertThatThrownBy(() -> asUser(() -> service.unequipSlot("WEAPON"))).hasMessageContaining("没有");
        assertThatThrownBy(() -> asUser(() -> service.unequipSlot("INVALID"))).hasMessageContaining("无效");
        long herb = item("mat_spirit_herb", 1);
        assertThatThrownBy(() -> asUser(() -> service.equip(herb))).isInstanceOf(BusinessException.class);
    }

    @Test
    void foreignItemsInactiveAccountsBattleFlagsAndNonBagStatesCannotMutateInventory() {
        long potion = item("elixir_hp_small", 1);
        long sword = item("equip_jade_sword", 1);
        asUser(() -> service.equip(sword));
        fixture();
        long otherPlayerId = playerId;
        assertThatThrownBy(() -> asUser(() -> service.use(potion))).hasMessageContaining("不属于");
        assertThatThrownBy(() -> asUser(() -> service.equip(sword))).hasMessageContaining("不属于");
        assertThatThrownBy(() -> asUser(() -> service.unequip(sword))).hasMessageContaining("不属于");
        assertThat(jdbc.queryForObject("SELECT quantity FROM player_items WHERE id = ?", Integer.class, potion)).isEqualTo(1);
        long ownPotion = item("elixir_hp_small", 1);
        long ownSword = item("equip_jade_sword", 1);
        for (String flag : List.of("{\"activeBattleId\":\"battle\"}", "{\"inBattle\":true}")) {
            jdbc.update("UPDATE players SET flags = CAST(? AS jsonb) WHERE id = ?", flag, otherPlayerId);
            assertThatThrownBy(() -> asUser(() -> service.use(ownPotion))).hasMessageContaining("战");
            assertThatThrownBy(() -> asUser(() -> service.equip(ownSword))).hasMessageContaining("战");
            assertThatThrownBy(() -> asUser(() -> service.unequipSlot("WEAPON"))).hasMessageContaining("战");
        }
        jdbc.update("UPDATE players SET flags = '{}'::jsonb WHERE id = ?", otherPlayerId);
        jdbc.update("UPDATE users SET status = 0 WHERE id = ?", userId);
        assertThatThrownBy(() -> asUser(() -> service.use(ownPotion))).hasMessageContaining("停用");
        assertThatThrownBy(() -> asUser(() -> service.equip(ownSword))).hasMessageContaining("停用");
        assertThatThrownBy(() -> asUser(() -> service.unequip(ownSword))).hasMessageContaining("停用");
        jdbc.update("UPDATE users SET status = 1 WHERE id = ?", userId);
        jdbc.update("UPDATE player_items SET status = 'LISTED' WHERE id IN (?, ?)", ownPotion, ownSword);
        assertThatThrownBy(() -> asUser(() -> service.use(ownPotion))).hasMessageContaining("状态");
        assertThatThrownBy(() -> asUser(() -> service.equip(ownSword))).hasMessageContaining("状态");
        assertThat(logs()).isZero();
    }

    @Test
    void auditFailureRollsBackPotionAndBookConsumptionAndTheirEffects() {
        long potion = item("elixir_hp_small", 1);
        long book = item("book_thunder_skill", 2);
        jdbc.update("UPDATE players SET realm_order = 2 WHERE id = ?", playerId);
        Map<String, Object> before = player();
        rejectAudit();
        try {
            for (long id : new long[]{potion, book}) {
                Map<String, Object> inventory = row(id);
                assertThatThrownBy(() -> asUser(() -> service.use(id))).isInstanceOf(DataIntegrityViolationException.class);
                assertThat(row(id)).isEqualTo(inventory);
                assertThat(player()).isEqualTo(before);
            }
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM player_skills WHERE player_id = ?", Integer.class, playerId)).isZero();
            assertThat(logs()).isZero();
        } finally { allowAudit(); }
    }

    @Test
    void auditFailureRollsBackSlotReplacementStatsAndLegacyAffixInitialization() {
        long first = item("equip_jade_sword", 1);
        long second = item("equip_jade_sword", 1);
        asUser(() -> service.equip(first));
        Map<String, Object> player = player();
        Map<String, Object> old = row(first);
        Map<String, Object> next = row(second);
        rejectAudit();
        try {
            assertThatThrownBy(() -> asUser(() -> service.equip(second))).isInstanceOf(DataIntegrityViolationException.class);
            assertThat(row(first)).isEqualTo(old);
            assertThat(row(second)).isEqualTo(next);
            assertThat(player()).isEqualTo(player);
            assertThatThrownBy(() -> asUser(() -> service.unequip(first))).isInstanceOf(DataIntegrityViolationException.class);
            assertThat(row(first)).isEqualTo(old);
            assertThat(player()).isEqualTo(player);
            assertThat(logs()).isEqualTo(1);
        } finally { allowAudit(); }
    }

    @Test
    void grantsStackOnlyPlainBagItemsAndGenerateEveryEquipmentAsASinglePersistentRoll() throws Exception {
        long listed = item("mat_spirit_herb", 2);
        jdbc.update("UPDATE player_items SET status = 'LISTED' WHERE id = ?", listed);
        grant("mat_spirit_herb", 3);
        grant("mat_spirit_herb", 2);
        assertThat(row(listed).get("quantity")).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT quantity FROM player_items WHERE player_id = ? AND status = 'BAG'",
                Integer.class, playerId)).isEqualTo(5);
        grant("equip_jade_sword", 3);
        var equipment = jdbc.queryForList("SELECT * FROM player_items WHERE player_id = ? AND category = 'EQUIP'", playerId);
        assertThat(equipment).hasSize(3);
        for (var entry : equipment) {
            assertThat(entry).containsEntry("quantity", 1).containsEntry("status", "BAG").containsEntry("equip_slot", "WEAPON");
            long id = (long) entry.get("id");
            String extra = metadata(id);
            assertThat(mapper.readTree(extra).path("affixes")).hasSize(1);
            asUser(() -> service.equip(id));
            assertThat(metadata(id)).isEqualTo(extra);
        }
    }

    @Test void recyclePricesBatchAndRejectsReplay() {
        long sword = item("equip_jade_sword", 1), box = item("equip_sword_box", 1);
        jdbc.update("UPDATE player_items SET extra_data='{\"affixes\":[{\"name\":\"锋锐\"}]}'::jsonb WHERE id=?", sword);
        var result = asUser(() -> service.recycle(List.of(sword, box)));
        assertThat(result).containsEntry("recycledCount", 2).containsEntry("spiritStonesGained", 369L);
        assertThat(player().get("spirit_stones")).isEqualTo(369L);
        assertThatThrownBy(() -> asUser(() -> service.recycle(List.of(sword)))).isInstanceOf(BusinessException.class);
        assertThat(logs()).isEqualTo(1);
    }

    @Test void invalidRecycleBatchAndAuditFailureRollbackEverything() {
        long sword = item("equip_jade_sword", 1), herb = item("mat_spirit_herb", 1);
        assertThatThrownBy(() -> asUser(() -> service.recycle(List.of(sword, herb)))).isInstanceOf(BusinessException.class);
        assertThat(exists(sword)).isTrue(); assertThat(exists(herb)).isTrue();
        rejectAudit();
        try { assertThatThrownBy(() -> asUser(() -> service.recycle(List.of(sword)))).isInstanceOf(DataIntegrityViolationException.class); }
        finally { allowAudit(); }
        assertThat(exists(sword)).isTrue(); assertThat(player().get("spirit_stones")).isEqualTo(0L);
        assertThat(logs()).isZero();
    }

    @Test void recyclingIsBlockedByCombatTribulationEquipmentAndOverflow() {
        long sword = item("equip_jade_sword", 1);
        for (String flags : List.of("{\"activeBattleId\":\"b\"}", "{\"activeTribulationId\":\"t\"}")) {
            jdbc.update("UPDATE players SET flags=CAST(? AS jsonb) WHERE id=?", flags, playerId);
            assertThatThrownBy(() -> asUser(() -> service.recycle(List.of(sword)))).isInstanceOf(BusinessException.class);
        }
        jdbc.update("UPDATE players SET flags='{}'::jsonb WHERE id=?", playerId);
        jdbc.update("UPDATE player_items SET status='EQUIPPED',equip_slot='WEAPON' WHERE id=?", sword);
        assertThatThrownBy(() -> asUser(() -> service.recycle(List.of(sword)))).isInstanceOf(BusinessException.class);
        jdbc.update("UPDATE player_items SET status='BAG' WHERE id=?", sword);
        jdbc.update("UPDATE players SET spirit_stones=? WHERE id=?", Long.MAX_VALUE, playerId);
        assertThatThrownBy(() -> asUser(() -> service.recycle(List.of(sword)))).isInstanceOf(BusinessException.class);
        assertThat(exists(sword)).isTrue(); assertThat(logs()).isZero();
    }

    @Test void concurrentRecyclingCreditsOnlyOnce() throws Exception {
        long sword = item("equip_jade_sword", 1);
        assertThat(race(() -> status(() -> service.recycle(List.of(sword))))).containsExactlyInAnyOrder(200, 409);
        assertThat(player().get("spirit_stones")).isEqualTo(45L); assertThat(logs()).isEqualTo(1);
    }

    private long item(String code, int quantity) {
        return jdbc.queryForObject("""
                INSERT INTO player_items (player_id, item_code, category, quantity) VALUES (?, ?, ?, ?) RETURNING id
                """, Long.class, playerId, code, data.require("items", code).path("category").asText(), quantity);
    }

    private void grant(String code, int quantity) {
        transactions.executeWithoutResult(status -> {
            jdbc.queryForObject("SELECT id FROM players WHERE id = ? FOR UPDATE", Long.class, playerId);
            grants.grant(playerId, code, quantity, NOW);
        });
    }

    private Map<String, Object> player() { return jdbc.queryForMap("SELECT * FROM players WHERE id = ?", playerId); }
    private Map<String, Object> row(long id) { return jdbc.queryForMap("SELECT * FROM player_items WHERE id = ?", id); }
    private String metadata(long id) { return jdbc.queryForObject("SELECT extra_data::text FROM player_items WHERE id = ?", String.class, id); }
    private boolean exists(long id) { return jdbc.queryForObject("SELECT COUNT(*) FROM player_items WHERE id = ?", Integer.class, id) > 0; }
    private int logs() { return jdbc.queryForObject("SELECT COUNT(*) FROM economy_logs WHERE player_id = ?", Integer.class, playerId); }
    private void rejectAudit() { jdbc.execute("ALTER TABLE economy_logs ADD CONSTRAINT reject_item_it CHECK (player_id <> " + playerId + ") NOT VALID"); }
    private void allowAudit() { jdbc.execute("ALTER TABLE economy_logs DROP CONSTRAINT reject_item_it"); }

    private int status(Callable<?> work) {
        try { asUser(work); return 200; }
        catch (BusinessException error) { return error.getCode(); }
    }

    private <T> T asUser(Callable<T> work) {
        try (MockedStatic<StpUtil> auth = mockStatic(StpUtil.class)) {
            auth.when(StpUtil::getLoginIdAsLong).thenReturn(userId);
            return work.call();
        } catch (RuntimeException error) { throw error; }
        catch (Exception error) { throw new IllegalStateException(error); }
    }

    private static List<Integer> race(Callable<Integer> work) throws Exception {
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var tasks = new ArrayList<java.util.concurrent.Future<Integer>>();
            for (int i = 0; i < 2; i++) tasks.add(executor.submit(() -> {
                ready.countDown();
                if (!start.await(10, TimeUnit.SECONDS)) throw new IllegalStateException("Start timed out");
                return work.call();
            }));
            assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            var result = new ArrayList<Integer>();
            for (var task : tasks) result.add(task.get(15, TimeUnit.SECONDS));
            return result;
        } finally { start.countDown(); }
    }

    @Configuration
    @EnableTransactionManagement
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
        @Bean GameDataRegistry data(ObjectMapper mapper) { return new GameDataRegistry(mapper, new DefaultResourceLoader()); }
        @Bean PlayerAccess access(JdbcTemplate jdbc) { return new PlayerAccess(jdbc); }
        @Bean PlayerStatCalculator stats(JdbcTemplate jdbc, GameDataRegistry data, ObjectMapper mapper) {
            return new PlayerStatCalculator(jdbc, data, mapper);
        }
        @Bean TimeProvider time() { TimeProvider time = mock(TimeProvider.class); when(time.now()).thenReturn(NOW); return time; }
        @Bean ItemGrantService grants(JdbcTemplate jdbc, GameDataRegistry data, ObjectMapper mapper) {
            return new ItemGrantService(jdbc, data, mapper);
        }
        @Bean ItemService service(JdbcTemplate jdbc, GameDataRegistry data, ObjectMapper mapper,
                                  PlayerAccess access, PlayerStatCalculator stats, TimeProvider time, ItemGrantService grants) {
            return new ItemService(jdbc, data, mapper, access, stats, time, grants, mock(IdleService.class));
        }
    }
}
