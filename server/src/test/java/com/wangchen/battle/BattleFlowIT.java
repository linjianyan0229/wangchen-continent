package com.wangchen.battle;

import cn.dev33.satoken.stp.StpUtil;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.wangchen.common.BusinessException;
import com.wangchen.common.TimeProvider;
import com.wangchen.explore.ExploreService;
import com.wangchen.gamedata.GameDataRegistry;
import com.wangchen.item.ItemGrantService;
import com.wangchen.item.ItemService;
import com.wangchen.idle.IdleService;
import com.wangchen.player.PlayerAccess;
import com.wangchen.player.PlayerStatCalculator;
import java.net.URI;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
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
import java.util.concurrent.atomic.AtomicReference;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.core.io.DefaultResourceLoader;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.spy;

/** Real PostgreSQL, row locks and Spring transactions in one disposable _test schema. */
@SpringJUnitConfig(BattleFlowIT.Config.class)
class BattleFlowIT {
    private static final Instant NOW = Instant.parse("2026-12-11T02:00:00.123456Z");
    private static final String SCHEMA = "battle_it_" + UUID.randomUUID().toString().replace("-", "");
    private static final String REGION = "wild_bluestone";
    private static final String MONSTER = "monster_demon_wolf";
    private static final String SKILL = "skill_thunder";
    private static DataSource testDataSource;
    @Autowired private BattleRoomManager rooms;
    @Autowired private ItemService items;
    @Autowired private ExploreService explore;
    @Autowired private PlayerAccess access;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private GameDataRegistry data;
    @Autowired private ObjectMapper mapper;
    @Autowired private TransactionTemplate transactions;
    @Autowired private ItemGrantService grants;
    @Autowired private BattleRoll roll;
    @Autowired private TimeProvider time;
    @Autowired private PlatformTransactionManager transactionManager;
    @Autowired private MutableClock clock;
    @Autowired private PlayerDeathService deaths;
    @Autowired private com.wangchen.battle.ws.OnlineSessionRegistry sockets;
    private Map<String, Object> bundle;
    private long userId;
    private long playerId;
    private long hpPotionId;

    @BeforeEach
    void createDurablePlayerWithSkillsPotionsAndAHarmlessMonster() {
        clock.set(NOW);
        ReflectionTestUtils.setField(deaths, "gmPermadeath", false);
        reset(data);
        bundle = new LinkedHashMap<>(data.bundle());
        doReturn(bundle).when(data).bundle();
        ObjectNode monster = config("monsters", MONSTER);
        ObjectNode stats = (ObjectNode) monster.required("baseStats");
        stats.put("maxHp", 1_000_000).put("atk", 1).put("def", 0).put("spd", 1);
        monster.set("skills", mapper.createArrayNode());
        monster.set("drops", mapper.createArrayNode());
        userId = createUser();
        playerId = createPlayer(userId);
        jdbc.update("""
                INSERT INTO player_skills (player_id, skill_code, combat_slot)
                VALUES (?, 'skill_thunder', 1), (?, 'skill_sword_qi', 2), (?, 'skill_qi_shield', NULL)
                """, playerId, playerId, playerId);
        jdbc.update("""
                INSERT INTO player_skills (player_id, skill_code, is_main_cultivation)
                VALUES (?, 'cult_basic_breath', true)
                """, playerId);
        hpPotionId = item(playerId, "elixir_hp_small", 5);
        item(playerId, "elixir_mp_small", 5);
    }

    @AfterAll
    static void dropOnlyOurOwnedSchema() {
        if (testDataSource != null) {
            assertThat(SCHEMA).matches("battle_it_[a-f0-9]{32}");
            new JdbcTemplate(testDataSource).execute("DROP SCHEMA " + SCHEMA + " CASCADE");
        }
    }

    @Test
    void startCommitsTheBattleFlagAndCurrentRestoresTheWholeSessionWithoutReplayingActions() {
        assertThat(rooms.current(playerId)).isNull();
        JsonNode initial = start();
        assertThat(initial.required("battleId").asText()).isNotBlank();
        assertThat(initial.required("status").asText()).isEqualTo("ACTIVE");
        assertThat(activeBattleId(playerId)).isEqualTo(initial.required("battleId").asText());
        assertThat(current(playerId)).isEqualTo(initial);

        JsonNode cast = act(initial, "CAST_SKILL", SKILL, null);
        JsonNode used = act(cast, "USE_ITEM", null, hpPotionId);
        Map<String, Object> persisted = player(playerId);
        List<Map<String, Object>> inventory = inventory(playerId);
        List<Map<String, Object>> audits = audits(playerId);
        for (int reconnect = 0; reconnect < 3; reconnect++) {
            // A fresh current() call models a new HTTP/WS connection; keep the same server room.
            assertThat(current(playerId)).isEqualTo(used);
        }
        assertThat(used.required("recentLogs").isArray()).isTrue();
        assertThat(used.required("recentLogs").size()).isPositive();
        assertThat(player(playerId)).isEqualTo(persisted);
        assertThat(inventory(playerId)).isEqualTo(inventory);
        assertThat(audits(playerId)).isEqualTo(audits);
        assertVitalsPersisted(used);
    }

    @Test
    void rolledBackStartPublishesNeitherARoomNorABattleFlagAndCanBeRetried() {
        Map<String, Object> before = player(playerId);
        transactions.executeWithoutResult(transaction -> {
            access.lockPlayer(playerId);
            JsonNode candidate = snapshot(rooms.start(playerId, REGION, MONSTER, bundle));
            assertThat(activeBattleId(playerId)).isEqualTo(candidate.required("battleId").asText());
            transaction.setRollbackOnly();
        });
        assertThat(player(playerId)).isEqualTo(before);
        assertThat(rooms.current(playerId)).isNull();
        assertThat(audits(playerId)).isEmpty();
        JsonNode committed = start();
        assertThat(current(playerId)).isEqualTo(committed);
    }

    @Test
    void startingASecondBattleCannotReplaceTheCommittedActiveRoom() {
        JsonNode initial = start();
        Map<String, Object> before = player(playerId);
        assertConflict(this::start);
        assertThat(current(playerId)).isEqualTo(initial);
        assertThat(player(playerId)).isEqualTo(before);
        assertThat(audits(playerId)).isEmpty();
    }

    @Test
    void castingConsumesMpEnforcesCooldownAndBecomesAvailableAfterOrdinaryTurns() {
        JsonNode initial = start();
        int cost = config("skills", SKILL).required("mpCost").asInt();
        JsonNode cast = act(initial, "CAST_SKILL", SKILL, null);
        assertAdvancedOnce(initial, cast);
        assertThat(cast.required("player").required("mp").asInt())
                .isEqualTo(initial.required("player").required("mp").asInt() - cost);
        assertThat(skill(cast, SKILL).required("remainingCooldown").asInt()).isPositive();
        assertVitalsPersisted(cast);
        assertRejectedWithoutWrites(cast, request(cast, "CAST_SKILL", SKILL, null));

        JsonNode ready = cast;
        int maximumTurns = config("skills", SKILL).required("cooldown").asInt() + 2;
        for (int turn = 0; turn < maximumTurns
                && skill(ready, SKILL).required("remainingCooldown").asInt() > 0; turn++) {
            int previousCooldown = skill(ready, SKILL).required("remainingCooldown").asInt();
            JsonNode next = act(ready, "ATTACK", null, null);
            assertAdvancedOnce(ready, next);
            assertThat(next.required("player").required("mp")).isEqualTo(ready.required("player").required("mp"));
            assertThat(skill(next, SKILL).required("remainingCooldown").asInt()).isLessThan(previousCooldown);
            assertVitalsPersisted(next);
            ready = next;
        }
        assertThat(skill(ready, SKILL).required("remainingCooldown").asInt()).isZero();
        JsonNode secondCast = act(ready, "CAST_SKILL", SKILL, null);
        assertThat(secondCast.required("player").required("mp").asInt())
                .isEqualTo(initial.required("player").required("mp").asInt() - 2 * cost);
        assertVitalsPersisted(secondCast);
    }

    @Test
    void insufficientMpRejectsCastingWithoutSpendingATurnOrChangingTheDatabase() {
        jdbc.update("UPDATE players SET mp = 0 WHERE id = ?", playerId);
        JsonNode initial = start();
        assertRejectedWithoutWrites(initial, request(initial, "CAST_SKILL", SKILL, null));
        assertThat(proficiency(SKILL)).isZero();
    }

    @Test
    void potionImmediatelyConsumesInventoryAndAuditsExactlyOnceForConcurrentAndRepeatedRevisions() throws Exception {
        JsonNode initial = start();
        ObjectNode request = request(initial, "USE_ITEM", null, hpPotionId);
        assertThat(race(() -> actionStatus(playerId, request))).containsExactlyInAnyOrder(200, 409);
        JsonNode after = current(playerId);
        assertAdvancedOnce(initial, after);
        assertThat(after.required("status").asText()).isEqualTo("ACTIVE");
        assertThat(after.required("player").required("hp").asInt())
                .isGreaterThan(initial.required("player").required("hp").asInt());
        assertThat(quantity(hpPotionId)).isEqualTo(4);
        assertThat(potion(after, hpPotionId).required("quantity").asInt()).isEqualTo(4);
        assertThat(potion(after, hpPotionId).required("used").asInt()).isEqualTo(1);
        assertThat(auditCount("BATTLE_POTION")).isEqualTo(1);
        assertThat(auditCount("BATTLE_LOOT")).isZero();
        JsonNode changes = auditChanges("BATTLE_POTION");
        assertThat(changes.size()).isEqualTo(1);
        assertThat(changes.get(0).required("itemCode").asText()).isEqualTo("elixir_hp_small");
        assertThat(changes.get(0).required("quantity").asInt()).isEqualTo(-1);
        assertVitalsPersisted(after);
        assertRejectedWithoutWrites(after, request);
        assertRejectedWithoutWrites(after, request);
    }

    @Test
    void potionAuditFailureRollsBackInventoryVitalsRevisionAndTheInMemoryCandidate() {
        JsonNode initial = start();
        ObjectNode request = request(initial, "USE_ITEM", null, hpPotionId);
        Map<String, Object> before = player(playerId);
        List<Map<String, Object>> inventory = inventory(playerId);
        jdbc.execute("ALTER TABLE economy_logs ADD CONSTRAINT reject_battle_potion_it CHECK (player_id <> "
                + playerId + " OR source_type <> 'BATTLE_POTION')");
        try {
            assertThatThrownBy(() -> rooms.action(playerId, request)).isInstanceOf(DataIntegrityViolationException.class);
            assertThat(current(playerId)).isEqualTo(initial);
            assertThat(player(playerId)).isEqualTo(before);
            assertThat(inventory(playerId)).isEqualTo(inventory);
            assertThat(audits(playerId)).isEmpty();
        } finally {
            jdbc.execute("ALTER TABLE economy_logs DROP CONSTRAINT reject_battle_potion_it");
        }
        JsonNode retry = snapshot(rooms.action(playerId, request));
        assertAdvancedOnce(initial, retry);
        assertThat(quantity(hpPotionId)).isEqualTo(4);
        assertThat(auditCount("BATTLE_POTION")).isEqualTo(1);
        assertVitalsPersisted(retry);
    }

    @Test
    void startSettlesOnlyOutOfBattleTicksAndEscapeResetsTheCursorWithoutAwardingCasts() {
        jdbc.update("UPDATE players SET mp=100 WHERE id=?", playerId);
        clock.set(NOW.plusSeconds(65));
        JsonNode initial = start();
        assertThat(initial.required("player").required("hp").asInt()).isEqualTo(16_000);
        assertThat(initial.required("player").required("mp").asInt()).isEqualTo(116);
        assertVitalsPersisted(initial);
        JsonNode cast = act(initial, "CAST_SKILL", SKILL, null);
        clock.set(NOW.plusSeconds(155));
        JsonNode fled = act(cast, "FLEE", null, null);
        assertThat(fled.required("status").asText()).isEqualTo("FLED");
        assertThat(player(playerId).get("vitals_updated_at")).isEqualTo(Timestamp.from(NOW.plusSeconds(155)));
        assertThat(proficiency(SKILL)).isZero();
        clock.set(NOW.plusSeconds(184));
        JsonNode next = start();
        assertThat(next.required("player").required("hp")).isEqualTo(cast.required("player").required("hp"));
        assertThat(next.required("player").required("mp")).isEqualTo(cast.required("player").required("mp"));
    }

    @Test
    void cultivationRankPersistsAndRecalculatesAtVictoryWithoutHealing() {
        jdbc.update("UPDATE player_skills SET skill_code='cult_immortal_ascension', proficiency=14 WHERE player_id=? AND is_main_cultivation", playerId);
        jdbc.update("UPDATE players SET realm_code='LIANQI_1',hp=75,mp=30 WHERE id=?", playerId);
        ((ObjectNode) config("monsters", MONSTER).required("baseStats")).put("maxHp", 1);
        var victory = act(start(), "ATTACK", null, null);
        assertThat(victory.at("/rewards/skillProficiency/0/newLevel").asInt()).isEqualTo(2);
        assertThat(victory.at("/rewards/skillProficiency/0/leveledUp").asBoolean()).isTrue();
        assertThat(victory.at("/player/maxHp").asInt()).isEqualTo(682);
        assertThat(victory.at("/player/atk").asInt()).isEqualTo(73);
        assertThat(jdbc.queryForMap("SELECT hp,max_hp,atk FROM players WHERE id=?", playerId))
                .containsEntry("hp", 75).containsEntry("max_hp", 682).containsEntry("atk", 73);
        assertThat(proficiency("cult_immortal_ascension")).isEqualTo(15);
        assertThat(jdbc.queryForObject("SELECT level FROM player_skills WHERE player_id=? AND is_main_cultivation",
                Integer.class, playerId)).isEqualTo(2);
    }

    @Test
    void thunderResistanceStacksTwoPiecesAndResonance() {
        jdbc.update("""
                INSERT INTO player_items(player_id,item_code,category,equip_slot,status) VALUES
                  (?,'equip_thunder_plate','EQUIP','ARMOR','EQUIPPED'),
                  (?,'equip_thunder_crown','EQUIP','ACCESSORY','EQUIPPED')
                """, playerId, playerId);
        assertThat(start().at("/player/thunderReduction").asDouble()).isCloseTo(.24, org.assertj.core.data.Offset.offset(1e-9));
    }

    @Test
    void rankUpCommitsWithVictoryAndOnlyAffectsSubsequentBattles() {
        jdbc.update("UPDATE players SET spirit_root='THUNDER' WHERE id=?", playerId);
        jdbc.update("UPDATE player_skills SET proficiency=9 WHERE player_id=? AND (skill_code=? OR is_main_cultivation)",
                playerId, SKILL);
        ((ObjectNode) config("monsters", MONSTER).required("baseStats")).put("maxHp", 100);
        JsonNode initial = start();
        assertThat(initial.required("player").required("spiritRoot").asText()).isEqualTo("THUNDER");
        assertThat(skill(initial, SKILL).required("level").asInt()).isOne();
        jdbc.execute("ALTER TABLE economy_logs ADD CONSTRAINT reject_rank_up_it CHECK (player_id <> "
                + playerId + " OR source_type <> 'BATTLE_LOOT')");
        try {
            assertThatThrownBy(() -> act(initial, "CAST_SKILL", SKILL, null)).isInstanceOf(DataIntegrityViolationException.class);
            assertThat(proficiency(SKILL)).isEqualTo(9);
            assertThat(jdbc.queryForObject("SELECT level FROM player_skills WHERE player_id=? AND skill_code=?",
                    Integer.class, playerId, SKILL)).isOne();
            assertThat(current(playerId)).isEqualTo(initial);
        } finally {
            jdbc.execute("ALTER TABLE economy_logs DROP CONSTRAINT reject_rank_up_it");
        }
        JsonNode victory = act(initial, "CAST_SKILL", SKILL, null);
        assertThat(victory.required("status").asText()).isEqualTo("VICTORY");
        assertThat(victory.required("lastTurnEvents").required(0).required("damage").asInt()).isEqualTo(132);
        assertThat(skill(victory, SKILL).required("level").asInt()).isEqualTo(2);
        assertThat(skill(victory, SKILL).required("proficiency").asInt()).isEqualTo(10);
        assertThat(proficiency(SKILL)).isEqualTo(10);
        assertThat(jdbc.queryForObject("SELECT level FROM player_skills WHERE player_id=? AND skill_code=?",
                Integer.class, playerId, SKILL)).isEqualTo(2);
        assertThat(proficiency("cult_basic_breath")).isEqualTo(10);
        assertThat(jdbc.queryForObject("SELECT level FROM player_skills WHERE player_id=? AND is_main_cultivation",
                Integer.class, playerId)).isOne();
        JsonNode next = act(start(), "CAST_SKILL", SKILL, null);
        assertThat(next.required("lastTurnEvents").required(0).required("damage").asInt()).isEqualTo(143);
        assertThat(config("skills", SKILL).has("level")).isFalse();
    }

    @Test
    void victoryCommitsRewardsAndSkillProficiencyOnlyOnceUnderConcurrentAttacks() throws Exception {
        ObjectNode monster = config("monsters", MONSTER);
        ((ObjectNode) monster.required("baseStats")).put("maxHp", 1_000);
        ObjectNode rewards = (ObjectNode) monster.required("rewards");
        rewards.set("expRange", mapper.createArrayNode().add(37).add(37));
        rewards.set("spiritStonesRange", mapper.createArrayNode().add(11).add(11));
        ObjectNode drop = monster.putArray("drops").addObject();
        drop.put("itemCode", "mat_spirit_herb").put("chance", 1.0);
        drop.set("quantityRange", mapper.createArrayNode().add(2).add(2));
        JsonNode state = act(start(), "CAST_SKILL", SKILL, null);
        ObjectNode finishingRequest = null;
        for (int turn = 0; turn < 60 && "ACTIVE".equals(state.required("status").asText()); turn++) {
            assertThat(auditCount("BATTLE_LOOT")).isZero();
            ObjectNode request = request(state, "ATTACK", null, null);
            List<ActionResult> results = race(() -> actionResult(playerId, request));
            assertThat(results).extracting(ActionResult::status).containsExactlyInAnyOrder(200, 409);
            JsonNode next = results.stream().filter(result -> result.status() == 200)
                    .findFirst().orElseThrow().state();
            assertAdvancedOnce(state, next);
            assertVitalsPersisted(next);
            state = next;
            finishingRequest = request;
        }
        assertThat(finishingRequest).as("the harmless monster must be defeated within the turn bound").isNotNull();
        assertThat(state.required("status").asText()).isEqualTo("VICTORY");
        assertThat(state.required("enemy").required("hp").asInt()).isZero();
        assertThat(state.required("rewards").isNull()).isFalse();
        assertThat(current(playerId)).isEqualTo(state);
        assertThat(auditCount("BATTLE_LOOT")).isEqualTo(1);
        assertThat(activeBattleId(playerId)).isNull();
        assertThat(player(playerId).get("exp")).isEqualTo(37L);
        assertThat(player(playerId).get("spirit_stones")).isEqualTo(11L);
        assertThat(jdbc.queryForObject("""
                SELECT COALESCE(SUM(quantity), 0) FROM player_items
                WHERE player_id = ? AND item_code = 'mat_spirit_herb' AND status = 'BAG'
                """, Long.class, playerId)).isEqualTo(2L);
        assertThat(jdbc.queryForObject("""
                SELECT delta_stones FROM economy_logs WHERE player_id = ? AND source_type = 'BATTLE_LOOT'
                """, Long.class, playerId)).isEqualTo(11L);
        assertThat(auditChanges("BATTLE_LOOT").get(0).required("itemCode").asText()).isEqualTo("mat_spirit_herb");
        assertThat(auditChanges("BATTLE_LOOT").get(0).required("quantity").asInt()).isEqualTo(2);
        assertThat(proficiency(SKILL)).isPositive();
        assertThat(proficiency("cult_basic_breath")).isPositive();
        assertThat(proficiency("skill_sword_qi")).isZero();
        assertThat(proficiency("skill_qi_shield")).isZero();
        JsonNode settledRewards = state.required("rewards");
        assertThat(settledRewards.required("items").get(0).required("name").asText()).isNotBlank();
        assertThat(settledRewards.required("items").get(0).required("icon").asText()).isNotBlank();
        assertThat(settledRewards.required("skillProficiency").size()).isEqualTo(2);
        for (JsonNode change : settledRewards.required("skillProficiency")) {
            assertThat(change.required("gained").asInt()).isEqualTo(proficiency(change.required("skillCode").asText()));
            assertThat(change.required("name").asText()).isNotBlank();
        }
        Map<String, Object> settledPlayer = player(playerId);
        List<Map<String, Object>> settledInventory = inventory(playerId);
        List<Map<String, Object>> settledAudits = audits(playerId);
        int settledProficiency = proficiency(SKILL);
        ObjectNode duplicate = finishingRequest;
        for (int retry = 0; retry < 2; retry++) {
            assertConflict(() -> rooms.action(playerId, duplicate));
        }
        ObjectNode afterVictory = request(state, "ATTACK", null, null);
        assertConflict(() -> rooms.action(playerId, afterVictory));
        assertThat(player(playerId)).isEqualTo(settledPlayer);
        assertThat(inventory(playerId)).isEqualTo(settledInventory);
        assertThat(audits(playerId)).isEqualTo(settledAudits);
        assertThat(proficiency(SKILL)).isEqualTo(settledProficiency);
        assertThat(current(playerId)).isEqualTo(state);
        JsonNode nextBattle = start();
        assertThat(nextBattle.required("battleId")).isNotEqualTo(state.required("battleId"));
        assertThat(nextBattle.required("status").asText()).isEqualTo("ACTIVE");
        assertThat(current(playerId)).isEqualTo(nextBattle);
        assertThat(audits(playerId)).isEqualTo(settledAudits);
    }

    @Test
    void foreignBattleAndForeignInventoryCannotBeUsedOrDisclosed() {
        long otherId = createPlayer(createUser());
        long foreignPotion = item(otherId, "elixir_hp_small", 2);
        JsonNode own = start();
        assertThat(rooms.current(otherId)).isNull();
        Map<String, Object> ownBefore = player(playerId);
        Map<String, Object> otherBefore = player(otherId);
        List<Map<String, Object>> ownItems = inventory(playerId);
        List<Map<String, Object>> otherItems = inventory(otherId);
        assertThatThrownBy(() -> rooms.action(otherId, request(own, "ATTACK", null, null)))
                .isInstanceOfSatisfying(BusinessException.class, error ->
                        assertThat(error.getCode()).isIn(403, 404));
        assertRejectedWithoutWrites(own, request(own, "USE_ITEM", null, foreignPotion));
        assertThat(current(playerId)).isEqualTo(own);
        assertThat(rooms.current(otherId)).isNull();
        assertThat(player(playerId)).isEqualTo(ownBefore);
        assertThat(player(otherId)).isEqualTo(otherBefore);
        assertThat(inventory(playerId)).isEqualTo(ownItems);
        assertThat(inventory(otherId)).isEqualTo(otherItems);
        assertThat(audits(otherId)).isEmpty();
    }

    @Test
    void normalItemUseEquipmentAndExplorationRejectTheRealActiveBattleFlag() {
        long equipment = item(playerId, "equip_jade_sword", 1);
        JsonNode initial = start();
        Map<String, Object> before = player(playerId);
        List<Map<String, Object>> inventory = inventory(playerId);
        for (Callable<?> operation : List.<Callable<?>>of(
                () -> items.use(hpPotionId), () -> items.equip(equipment),
                () -> items.unequipSlot("WEAPON"), () -> explore.step(REGION))) {
            assertThatThrownBy(() -> asUser(operation)).isInstanceOfSatisfying(BusinessException.class, error -> {
                assertThat(error.getCode()).isEqualTo(409);
                assertThat(error.getMessage()).contains("战斗");
            });
        }
        assertThat(current(playerId)).isEqualTo(initial);
        assertThat(player(playerId)).isEqualTo(before);
        assertThat(inventory(playerId)).isEqualTo(inventory);
        assertThat(audits(playerId)).isEmpty();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM player_region_progress WHERE player_id = ?",
                Integer.class, playerId)).isZero();
    }

    @Test
    void missingActionFieldsUnknownTypesAndUnequippedSkillsCannotAdvanceTheBattle() {
        JsonNode initial = start();
        for (String field : List.of("battleId", "actionType", "expectedRevision")) {
            ObjectNode invalid = request(initial, "ATTACK", null, null);
            invalid.remove(field);
            assertRejectedWithoutWrites(initial, invalid);
        }
        assertRejectedWithoutWrites(initial, request(initial, "UNKNOWN", null, null));
        assertRejectedWithoutWrites(initial, request(initial, "CAST_SKILL", null, null));
        assertRejectedWithoutWrites(initial, request(initial, "USE_ITEM", null, null));
        assertRejectedWithoutWrites(initial, request(initial, "CAST_SKILL", "skill_qi_shield", null));
    }

    @Test
    void cleanupExpiresAnIdleRoomPersistsVitalsAndReleasesOnlyItsBattleFlag() {
        jdbc.update("UPDATE players SET flags = jsonb_build_object('exploreRegionCode', 'mist_bamboo') WHERE id = ?", playerId);
        JsonNode active = act(act(start(), "CAST_SKILL", SKILL, null), "USE_ITEM", null, hpPotionId);
        List<Map<String, Object>> inventory = inventory(playerId);
        List<Map<String, Object>> audits = audits(playerId);
        int version = (Integer) player(playerId).get("version");
        clock.set(NOW.plusSeconds(900));
        rooms.cleanup();
        assertThat(current(playerId)).isEqualTo(active);
        assertThat(activeBattleId(playerId)).isEqualTo(active.required("battleId").asText());

        // Make flag-only cleanup distinguishable from writing the room's committed vitals back.
        jdbc.update("UPDATE players SET hp = 1, mp = 0 WHERE id = ?", playerId);
        clock.set(NOW.plusSeconds(901));
        rooms.cleanup();
        JsonNode expired = current(playerId);
        assertAdvancedOnce(active, expired);
        assertThat(expired.required("status").asText()).isEqualTo("EXPIRED");
        assertThat(expired.required("player")).isEqualTo(active.required("player"));
        assertThat(expired.required("rewards").isNull()).isTrue();
        assertVitalsPersisted(expired);
        assertThat(player(playerId).get("vitals_updated_at")).isEqualTo(Timestamp.from(NOW.plusSeconds(901)));
        assertThat((Integer) player(playerId).get("version")).isGreaterThan(version);
        assertThat(activeBattleId(playerId)).isNull();
        assertThat(exploreRegionCode()).isEqualTo("mist_bamboo");
        assertThat(inventory(playerId)).isEqualTo(inventory);
        assertThat(audits(playerId)).isEqualTo(audits);
        assertThat(proficiency(SKILL)).isZero();
        Map<String, Object> settled = player(playerId);
        assertConflict(() -> rooms.action(playerId, request(expired, "ATTACK", null, null)));
        rooms.cleanup();
        assertThat(current(playerId)).isEqualTo(expired);
        assertThat(player(playerId)).isEqualTo(settled);

        clock.set(NOW.plusSeconds(1_802));
        rooms.cleanup();
        assertThat(rooms.current(playerId)).isNull();
        assertThat(player(playerId)).isEqualTo(settled);
        assertThat(audits(playerId)).isEqualTo(audits);
    }

    @Test
    void aNewManagerClearsOrphanFlagsWithoutRefundingPotionsOrResettingCommittedVitals() {
        jdbc.update("UPDATE players SET flags = jsonb_build_object('exploreRegionCode', 'mist_bamboo') WHERE id = ?", playerId);
        JsonNode active = act(act(start(), "CAST_SKILL", SKILL, null), "USE_ITEM", null, hpPotionId);
        Map<String, Object> committed = player(playerId);
        List<Map<String, Object>> inventory = inventory(playerId);
        List<Map<String, Object>> audits = audits(playerId);
        // A fresh instance shares PostgreSQL and services, but none of the old process's room maps.
        assertThat(committed.get("vitals_updated_at")).isEqualTo(Timestamp.from(NOW));
        Instant restartTime = NOW.plusSeconds(120);
        clock.set(restartTime);
        BattleRoomManager restarted = newManager(access);
        assertThat(restarted.current(playerId)).isNull();
        assertThat(activeBattleId(playerId)).isNull();
        assertThat(exploreRegionCode()).isEqualTo("mist_bamboo");
        assertVitalsPersisted(active);
        Map<String, Object> recovered = player(playerId);
        assertThat(recovered.get("vitals_updated_at")).isEqualTo(Timestamp.from(restartTime));
        Map<String, Object> expected = new LinkedHashMap<>(committed);
        expected.put("vitals_updated_at", Timestamp.from(restartTime));
        expected.remove("flags"); expected.remove("version");
        Map<String, Object> actual = new LinkedHashMap<>(recovered);
        actual.remove("flags"); actual.remove("version");
        assertThat(actual).isEqualTo(expected);
        assertThat((Integer) recovered.get("version")).isGreaterThan((Integer) committed.get("version"));
        assertThat(quantity(hpPotionId)).isEqualTo(4);
        assertThat(inventory(playerId)).isEqualTo(inventory);
        assertThat(audits(playerId)).isEqualTo(audits);
        assertThat(restarted.current(playerId)).isNull();
        assertThat(player(playerId)).isEqualTo(recovered);
        assertThatThrownBy(() -> restarted.action(playerId, request(active, "ATTACK", null, null)))
                .isInstanceOfSatisfying(BusinessException.class, error -> assertThat(error.getCode()).isEqualTo(404));
        JsonNode next = transactions.execute(tx -> {
            access.lockPlayer(playerId);
            return snapshot(restarted.start(playerId, REGION, MONSTER, bundle));
        });
        assertThat(next.required("battleId")).isNotEqualTo(active.required("battleId"));
        assertThat(next.required("player").required("hp")).isEqualTo(active.required("player").required("hp"));
        assertThat(next.required("player").required("mp")).isEqualTo(active.required("player").required("mp"));
        assertThat(snapshot(restarted.current(playerId))).isEqualTo(next);
        assertThat(inventory(playerId)).isEqualTo(inventory);
        assertThat(audits(playerId)).isEqualTo(audits);
    }

    private void dolls(int quantity) {
        jdbc.update("INSERT INTO player_items(player_id,item_code,category,quantity) VALUES (?,'item_substitute_doll','TOKEN',?)",
                playerId, quantity);
    }

    @Test
    void substituteConsumesExactlyOnePerDefeatAndKeepsTheSessionAlive() {
        dolls(2);
        String daoName = (String) player(playerId).get("dao_name");
        ((ObjectNode) config("monsters", MONSTER).required("baseStats")).put("atk", 1000).put("spd", 20000);
        for (int used = 1; used <= 2; used++) {
            jdbc.update("UPDATE players SET hp=1,max_hp=207,def=0 WHERE id=?", playerId);
            JsonNode initial = start();
            JsonNode defeat = act(initial, "ATTACK", null, null);
            assertAdvancedOnce(initial, defeat);
            assertThat(defeat.required("status").asText()).isEqualTo("DEFEAT");
            assertThat(defeat.required("accountDeleted").asBoolean()).isFalse();
            assertThat(defeat.required("substituteSaved").asBoolean()).isTrue();
            assertThat(defeat.required("savedHp").asInt()).isEqualTo(32);
            assertThat(defeat.at("/player/hp").asInt()).isEqualTo(32);
            assertThat(defeat.path("recentLogs").toString()).contains("替劫灵偶", "侥幸脱险");
            assertVitalsPersisted(defeat);
            assertThat(activeBattleId(playerId)).isNull();
            assertThat(current(playerId)).isEqualTo(defeat);
            assertThat(sockets.isDying(playerId)).isFalse();
            assertConflict(() -> rooms.action(playerId, request(initial, "ATTACK", null, null)));
            assertThat(auditCount("BATTLE_SUBSTITUTE")).isEqualTo(used);
            assertThat(jdbc.queryForObject("SELECT coalesce(sum(quantity),0) FROM player_items WHERE player_id=? AND item_code='item_substitute_doll'",
                    Integer.class, playerId)).isEqualTo(2 - used);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM fallen_cultivators WHERE dao_name=?", Long.class, daoName)).isZero();
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM chat_messages WHERE channel='SYSTEM' AND content LIKE ?",
                    Integer.class, "%【替劫脱险】" + daoName + "%")).isEqualTo(used);
        }
    }

    @Test
    void protectedGmDefeatPersistsTenPercentHpAndNeverGrantsLoot() {
        dolls(1);
        jdbc.update("UPDATE users SET role='GM' WHERE id=?", userId);
        ((ObjectNode) config("monsters", MONSTER).required("baseStats")).put("atk", 1_000).put("spd", 20_000);
        List<Map<String, Object>> inventory = inventory(playerId);
        for (int maxHp : new int[]{207, 7}) {
            jdbc.update("UPDATE players SET hp = 1, max_hp = ?, mp = 45, def = 0 WHERE id = ?", maxHp, playerId);
            JsonNode initial = start();
            JsonNode defeat = act(initial, "ATTACK", null, null);
            assertAdvancedOnce(initial, defeat);
            assertThat(defeat.required("status").asText()).isEqualTo("DEFEAT");
            assertThat(defeat.path("recentLogs").toString()).contains("GM 保护生效，账号保留").doesNotContain("账号已删除", "保住一线生机");
            assertThat(defeat.required("player").required("hp").asInt()).isEqualTo(Math.max(1, maxHp / 10));
            assertThat(defeat.required("player").required("mp").asInt()).isEqualTo(45);
            assertThat(defeat.required("rewards").isNull()).isTrue();
            assertVitalsPersisted(defeat);
            assertThat(activeBattleId(playerId)).isNull();
            assertThat(current(playerId)).isEqualTo(defeat);
            Map<String, Object> settled = player(playerId);
            assertConflict(() -> rooms.action(playerId, request(defeat, "ATTACK", null, null)));
            assertThat(player(playerId)).isEqualTo(settled);
        }
        assertThat(player(playerId).get("exp")).isEqualTo(0L);
        assertThat(player(playerId).get("spirit_stones")).isEqualTo(0L);
        assertThat(inventory(playerId)).isEqualTo(inventory);
        assertThat(audits(playerId)).isEmpty();
        assertThat(proficiency("cult_basic_breath")).isZero();
    }

    private long foundSect() {
        long sect = jdbc.queryForObject("INSERT INTO sects(name, leader_id) VALUES (?,?) RETURNING id",
                Long.class, "云山" + playerId, playerId);
        jdbc.update("INSERT INTO sect_members(sect_id,player_id,role) VALUES(?,?,'LEADER')", sect, playerId);
        jdbc.update("UPDATE players SET hp=1,def=0 WHERE id=?", playerId);
        ((ObjectNode) config("monsters", MONSTER).required("baseStats")).put("atk", 1000).put("spd", 20000);
        return sect;
    }

    @Test
    void leaderDeathPromotesEarliestTopElderAndPreservesTheirBadge() {
        long sect = foundSect();
        long elder = createPlayer(createUser());
        jdbc.update("UPDATE players SET alchemy_rank='JUNIOR_ALCHEMIST' WHERE id=?", elder);
        jdbc.update("""
                INSERT INTO sect_members(sect_id,player_id,role,contribution,joined_at) VALUES
                (?,?,'DISCIPLE',500,now()), (?,?,'ELDER',30,now()), (?,?,'ELDER',30,now()-interval '1 hour')
                """, sect, createPlayer(createUser()), sect, createPlayer(createUser()), sect, elder);
        assertThat(act(start(), "ATTACK", null, null).path("accountDeleted").asBoolean()).isTrue();
        assertThat(jdbc.queryForObject("SELECT leader_id FROM sects WHERE id=?", Long.class, sect)).isEqualTo(elder);
        assertThat(player(elder).get("sect_title")).isEqualTo("宗主·初级炼丹师");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM mails WHERE receiver_id=? AND mail_type='SECT_NOTICE'", Long.class, elder)).isOne();
        assertThat(jdbc.queryForObject("SELECT content FROM chat_messages WHERE channel='SECT' AND target_id=?", String.class, sect))
                .contains("仙门哀讯", "继任宗主");
        rooms.afterDeathDelivered(userId, playerId);
    }

    @Test
    void finalLeaderDeathDissolvesSectAndClosesApplications() {
        long sect = foundSect();
        jdbc.update("INSERT INTO sect_applications(sect_id,player_id) VALUES(?,?)", sect, createPlayer(createUser()));
        assertThat(act(start(), "ATTACK", null, null).path("accountDeleted").asBoolean()).isTrue();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM sects WHERE id=?", Long.class, sect)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM sect_applications WHERE sect_id=?", Long.class, sect)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM chat_messages WHERE channel='SYSTEM' AND content LIKE ?",
                Long.class, "%香火断绝%云山" + playerId + "%")).isOne();
        rooms.afterDeathDelivered(userId, playerId);
    }

    @Test
    void playerDeathAtomicallyDeletesOwnedDataRetainsHistoryAndFreesNameAndIp() {
        String username = jdbc.queryForObject("SELECT username FROM users WHERE id=?", String.class, userId);
        String daoName = (String) player(playerId).get("dao_name");
        jdbc.update("UPDATE users SET registered_ip='198.51.100.7' WHERE id=?", userId);
        jdbc.update("UPDATE players SET hp=1,def=0,spirit_stones=93 WHERE id=?", playerId);
        jdbc.update("""
                INSERT INTO market_listings(seller_id,seller_name,item_code,category,quantity,price_stones,expires_at)
                VALUES(?,?,'mat_spirit_herb','MATERIAL',1,10,now()+interval '1 day')
                """, playerId, daoName);
        jdbc.update("""
                INSERT INTO mails(receiver_id,mail_type,title,content,expires_at,attachments)
                VALUES(?,'MARKET_PROCEEDS','成交','回款',now()+interval '1 day','{"spiritStones":10,"items":[]}')
                """, playerId);
        jdbc.update("INSERT INTO player_region_progress(player_id,region_code) VALUES(?,?)", playerId, REGION);
        jdbc.update("INSERT INTO chat_messages(channel,sender_id,sender_name,content) VALUES('WORLD',?,?,'前世留声')", playerId, daoName);
        ((ObjectNode) config("monsters", MONSTER).required("baseStats")).put("atk", 1000).put("spd", 20000);
        JsonNode initial = start();
        JsonNode dead = act(initial, "ATTACK", null, null);
        assertAdvancedOnce(initial, dead);
        assertThat(dead.path("accountDeleted").asBoolean()).isTrue();
        assertThat(dead.path("recentLogs").toString()).contains("账号已删除，可再入轮回重修").doesNotContain("保住一线生机", "账号保留");
        assertThat(dead.path("player").path("hp").asInt()).isZero();
        assertThat(dead.path("deathSummary").path("daoName").asText()).isEqualTo(daoName);
        assertThat(dead.toString()).doesNotContain("198.51.100.7");
        assertThat(jdbc.queryForObject("SELECT status FROM market_listings WHERE seller_id=?", String.class, playerId))
                .isEqualTo("CANCELLED_DEAD");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM mails WHERE receiver_id=?", Long.class, playerId)).isZero();
        for (String table : List.of("player_items", "player_skills", "player_region_progress"))
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM " + table + " WHERE player_id=?", Long.class, playerId)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM players WHERE id=?", Long.class, playerId)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM users WHERE id=?", Long.class, userId)).isZero();
        assertThat(jdbc.queryForMap("SELECT * FROM fallen_cultivators WHERE dao_name=?", daoName))
                .containsEntry("cause_type", "BATTLE")
                .containsEntry("cause_name", dead.at("/deathSummary/killerName").asText())
                .containsEntry("region_name", dead.at("/deathSummary/regionName").asText());
        assertThat(auditCount("PLAYER_DEATH")).isEqualTo(1);
        assertThat(auditChanges("PLAYER_DEATH").get(0).path("registeredIp").asText()).isEqualTo("198.51.100.7");
        assertThat(jdbc.queryForObject("SELECT delta_stones FROM economy_logs WHERE player_id=? AND source_type='PLAYER_DEATH'", Long.class, playerId)).isEqualTo(-93);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM chat_messages WHERE sender_id=?", Long.class, playerId)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM chat_messages WHERE channel='SYSTEM' AND content LIKE ?", Long.class, "%" + daoName + "%")).isEqualTo(1);
        assertThat(sockets.isDying(playerId)).isTrue();
        rooms.afterDeathDelivered(userId, playerId);
        assertThat(sockets.isDying(playerId)).isFalse();
        assertThat(((Map<?, ?>) ReflectionTestUtils.getField(rooms, "latestResult")).containsKey(playerId)).isFalse();
        long reincarnated = jdbc.queryForObject("INSERT INTO users(username,password_hash,registered_ip) VALUES(?,'test','198.51.100.7') RETURNING id", Long.class, username);
        long nextPlayer = createPlayer(reincarnated);
        jdbc.update("UPDATE players SET dao_name=? WHERE id=?", daoName, nextPlayer);
    }

    @Test
    void failedDeathRollsBackEverythingAndSameRevisionCanBeRetried() {
        jdbc.update("UPDATE players SET hp=1,def=0 WHERE id=?", playerId);
        ((ObjectNode) config("monsters", MONSTER).required("baseStats")).put("atk", 1000).put("spd", 20000);
        JsonNode initial = start();
        Map<String, Object> before = player(playerId);
        List<Map<String, Object>> inventory = inventory(playerId);
        long messages = jdbc.queryForObject("SELECT COUNT(*) FROM chat_messages", Long.class);
        jdbc.execute("CREATE FUNCTION reject_death() RETURNS trigger LANGUAGE plpgsql AS 'BEGIN RAISE EXCEPTION ''synthetic failure''; RETURN OLD; END'");
        jdbc.execute("CREATE TRIGGER reject_death BEFORE DELETE ON users FOR EACH ROW EXECUTE FUNCTION reject_death()");
        try {
            assertThatThrownBy(() -> act(initial, "ATTACK", null, null)).isInstanceOf(org.springframework.dao.DataAccessException.class);
            assertThat(player(playerId)).isEqualTo(before);
            assertThat(inventory(playerId)).isEqualTo(inventory);
            assertThat(current(playerId)).isEqualTo(initial);
            assertThat(audits(playerId)).isEmpty();
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM fallen_cultivators WHERE dao_name=?", Long.class, before.get("dao_name"))).isZero();
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM chat_messages", Long.class)).isEqualTo(messages);
            assertThat(sockets.isDying(playerId)).isFalse();
        } finally {
            jdbc.execute("DROP TRIGGER reject_death ON users");
            jdbc.execute("DROP FUNCTION reject_death()");
        }
        JsonNode dead = act(initial, "ATTACK", null, null);
        assertThat(dead.path("accountDeleted").asBoolean()).isTrue();
        rooms.afterDeathDelivered(userId, playerId);
    }

    @Test
    void explicitlyEnabledGmPermadeathAlsoDeletesGm() {
        ReflectionTestUtils.setField(deaths, "gmPermadeath", true);
        jdbc.update("UPDATE users SET role='GM' WHERE id=?", userId);
        jdbc.update("UPDATE players SET hp=1,def=0 WHERE id=?", playerId);
        ((ObjectNode) config("monsters", MONSTER).required("baseStats")).put("atk", 1000).put("spd", 20000);
        assertThat(act(start(), "ATTACK", null, null).path("accountDeleted").asBoolean()).isTrue();
        rooms.afterDeathDelivered(userId, playerId);
    }

    @Test
    void shieldBuffAbsorbsCounterattacksThenExpiresAndDamageResumes() {
        jdbc.update("UPDATE player_skills SET combat_slot = 3 WHERE player_id = ? AND skill_code = 'skill_qi_shield'", playerId);
        JsonNode initial = start();
        JsonNode shielded = act(initial, "CAST_SKILL", "skill_qi_shield", null);
        JsonNode player = shielded.required("player");
        assertThat(player.required("hp")).isEqualTo(initial.required("player").required("hp"));
        assertThat(player.required("mp").asInt()).isEqualTo(200 - config("skills", "skill_qi_shield").required("mpCost").asInt());
        int originalShield = (int) Math.floor(player.required("maxHp").asInt()
                * config("skills", "skill_qi_shield").required("effect").required("shieldMaxHpRatio").asDouble());
        assertThat(player.required("shield").asInt()).isBetween(1, originalShield - 1);
        assertThat(player.required("buffs").size()).isEqualTo(1);
        assertThat(player.required("buffs").get(0).required("damageReduction").asDouble()).isPositive();
        assertVitalsPersisted(shielded);
        JsonNode unshielded = act(shielded, "ATTACK", null, null);
        assertThat(unshielded.required("player").required("shield").asInt()).isZero();
        assertThat(unshielded.required("player").required("buffs").isEmpty()).isTrue();
        assertThat(unshielded.required("player").required("hp")).isEqualTo(player.required("hp"));
        JsonNode hurt = act(unshielded, "ATTACK", null, null);
        assertThat(hurt.required("player").required("hp").asInt()).isLessThan(player.required("hp").asInt());
        assertVitalsPersisted(hurt);
        assertThat(audits(playerId)).isEmpty();
    }

    @Test
    void healingPotionResolvesBeforeAFasterEnemiesOtherwiseFatalCounterattack() {
        jdbc.update("UPDATE players SET hp = 1, def = 0 WHERE id = ?", playerId);
        ((ObjectNode) config("monsters", MONSTER).required("baseStats")).put("atk", 100).put("spd", 20_000);
        JsonNode initial = start();
        JsonNode healed = act(initial, "USE_ITEM", null, hpPotionId);
        assertAdvancedOnce(initial, healed);
        assertThat(healed.required("status").asText()).isEqualTo("ACTIVE");
        assertThat(healed.required("player").required("hp").asInt()).isGreaterThan(1);
        assertThat(healed.required("enemy").required("hp").asInt())
                .isEqualTo(initial.required("enemy").required("hp").asInt());
        assertThat(healed.required("enemy").required("maxHp").asInt())
                .isEqualTo(initial.required("enemy").required("maxHp").asInt());
        assertThat(quantity(hpPotionId)).isEqualTo(4);
        assertThat(potion(healed, hpPotionId).required("used").asInt()).isEqualTo(1);
        assertThat(auditCount("BATTLE_POTION")).isEqualTo(1);
        assertVitalsPersisted(healed);
    }

    @Test
    void manaPotionsRestoreConfiguredMpAndClampAtTheMaximum() {
        jdbc.update("UPDATE players SET mp = 0 WHERE id = ?", playerId);
        long potionId = jdbc.queryForObject("SELECT id FROM player_items WHERE player_id = ? AND item_code = 'elixir_mp_small'",
                Long.class, playerId);
        JsonNode effect = config("items", "elixir_mp_small").required("useEffect");
        int recovery = (int) Math.floor(effect.required("flatAmount").asDouble()
                + 200 * effect.required("maxMpRatio").asDouble());
        JsonNode state = start();
        for (int use = 1; use <= 3; use++) {
            state = waitForPotion(state, potionId);
            state = act(state, "USE_ITEM", null, potionId);
            assertThat(state.required("player").required("mp").asInt()).isEqualTo(Math.min(200, recovery * use));
            assertThat(potion(state, potionId).required("used").asInt()).isEqualTo(use);
            assertThat(quantity(potionId)).isEqualTo(5 - use);
            assertVitalsPersisted(state);
        }
        assertThat(auditCount("BATTLE_POTION")).isEqualTo(3);
        assertThat(auditCount("BATTLE_LOOT")).isZero();
    }

    @Test
    void potionStacksWithTheSameCodeShareCooldownAndTheSingleBattleUseLimit() {
        long secondStack = item(playerId, "elixir_hp_small", 5);
        JsonNode state = start();
        int limit = config("items", "elixir_hp_small").required("combatUseLimit").asInt();
        for (int use = 1; use <= limit; use++) {
            long selected = use % 2 == 1 ? hpPotionId : secondStack;
            long alternate = selected == hpPotionId ? secondStack : hpPotionId;
            state = waitForPotion(state, selected);
            state = act(state, "USE_ITEM", null, selected);
            assertThat(potion(state, hpPotionId).required("used").asInt()).isEqualTo(use);
            assertThat(potion(state, secondStack).required("used").asInt()).isEqualTo(use);
            assertThat(potion(state, selected).required("remainingCooldown").asInt()).isPositive();
            assertThat(potion(state, alternate).required("remainingCooldown"))
                    .isEqualTo(potion(state, selected).required("remainingCooldown"));
            assertRejectedWithoutWrites(state, request(state, "USE_ITEM", null, alternate));
        }
        state = waitForPotion(state, hpPotionId);
        assertThat(state.required("player").required("hp").asInt())
                .isLessThan(state.required("player").required("maxHp").asInt());
        assertThat(quantity(hpPotionId)).isPositive();
        assertThat(quantity(secondStack)).isPositive();
        assertRejectedWithoutWrites(state, request(state, "USE_ITEM", null, hpPotionId));
        assertRejectedWithoutWrites(state, request(state, "USE_ITEM", null, secondStack));
        assertThat(quantity(hpPotionId) + quantity(secondStack)).isEqualTo(10 - limit);
        assertThat(auditCount("BATTLE_POTION")).isEqualTo(limit);
        assertVitalsPersisted(state);
    }

    @Test
    void attackBuffPotionIsAppliedForItsConfiguredLifetimeAndAudited() {
        long tonic = item(playerId, "elixir_minor_tonic", 2);
        JsonNode state = act(start(), "USE_ITEM", null, tonic);
        JsonNode buffs = state.required("player").required("buffs");
        assertThat(buffs.size()).isEqualTo(1);
        assertThat(buffs.get(0).required("attackBonus").asDouble())
                .isEqualTo(config("items", "elixir_minor_tonic").required("useEffect").required("value").asDouble());
        assertThat(buffs.get(0).required("remainingRounds").asInt()).isPositive();
        JsonNode next = act(state, "ATTACK", null, null);
        assertThat(next.required("enemy").required("hp").asInt()).isLessThan(state.required("enemy").required("hp").asInt());
        assertThat(next.required("player").required("buffs").isEmpty()).isTrue();
        assertThat(quantity(tonic)).isEqualTo(1);
        assertThat(auditCount("BATTLE_POTION")).isEqualTo(1);
        assertVitalsPersisted(next);
    }

    @Test
    void externalBundleChangesCannotAlterAnExistingRoomsSkillsPotionsMonsterOrEquipmentLoot() throws Exception {
        ObjectNode monster = config("monsters", MONSTER);
        ((ObjectNode) monster.required("baseStats")).put("maxHp", 1_000);
        ObjectNode rewards = (ObjectNode) monster.required("rewards");
        rewards.set("expRange", mapper.createArrayNode().add(43).add(43));
        rewards.set("spiritStonesRange", mapper.createArrayNode().add(17).add(17));
        ObjectNode drop = monster.putArray("drops").addObject();
        drop.put("itemCode", "equip_jade_sword").put("chance", 1.0);
        drop.set("quantityRange", mapper.createArrayNode().add(1).add(1));
        ObjectNode equipment = config("items", "equip_jade_sword");
        equipment.put("affixRollCount", 1);
        equipment.putArray("affixPool").addObject().put("code", "it_pinned_attack").put("name", "Pinned attack")
                .put("stat", "atk").put("min", 23).put("max", 23).put("weight", 1);
        jdbc.update("UPDATE players SET mp = 60 WHERE id = ?", playerId);
        long mpPotion = jdbc.queryForObject("SELECT id FROM player_items WHERE player_id = ? AND item_code = 'elixir_mp_small'",
                Long.class, playerId);
        JsonNode initial = start();
        JsonNode originalSkill = skill(initial, SKILL);
        JsonNode originalPotion = potion(initial, mpPotion);
        int recovery = (int) Math.floor(originalPotion.required("useEffect").required("flatAmount").asDouble()
                + 200 * originalPotion.required("useEffect").required("maxMpRatio").asDouble());

        // Mutate nested nodes as well as replace tables: a shallow copy must not pass this test.
        config("skills", SKILL).put("mpCost", 199).put("cooldown", 99).put("damageMultiplier", 0);
        ((ObjectNode) config("skills", SKILL).required("effect")).put("type", "HEAL").put("maxHpRatio", .99);
        config("items", "elixir_mp_small").put("combatUseLimit", 1).put("combatCooldown", 99);
        ((ObjectNode) config("items", "elixir_mp_small").required("useEffect"))
                .put("flatAmount", 1).put("maxMpRatio", 0);
        ((ObjectNode) monster.required("baseStats")).put("maxHp", 1).put("atk", 1_000_000);
        monster.putArray("skills").addObject().put("code", "it_changed_special").put("name", "Changed special")
                .put("type", "DAMAGE").put("damageMultiplier", 1_000_000);
        rewards.set("expRange", mapper.createArrayNode().add(999).add(999));
        rewards.set("spiritStonesRange", mapper.createArrayNode().add(999).add(999));
        drop.put("chance", 0).set("quantityRange", mapper.createArrayNode().add(9).add(9));
        equipment.put("category", "MATERIAL").put("equipSlot", "ARMOR").put("affixRollCount", 0);
        equipment.putArray("affixPool");
        config("regions", REGION).put("background", "changed-after-start");
        for (String table : List.of("skills", "items", "monsters", "regions")) bundle.put(table, mapper.createArrayNode());
        assertThat(current(playerId)).isEqualTo(initial);

        JsonNode cast = act(initial, "CAST_SKILL", SKILL, null);
        assertThat(cast.required("player").required("mp").asInt())
                .isEqualTo(60 - originalSkill.required("mpCost").asInt());
        assertThat(skill(cast, SKILL).required("remainingCooldown")).isEqualTo(originalSkill.required("cooldown"));
        assertThat(skill(cast, SKILL).required("effect")).isEqualTo(originalSkill.required("effect"));
        assertThat(cast.required("enemy").required("hp").asInt()).isLessThan(1_000).isPositive();
        JsonNode state = act(cast, "USE_ITEM", null, mpPotion);
        assertThat(state.required("player").required("mp").asInt())
                .isEqualTo(Math.min(200, cast.required("player").required("mp").asInt() + recovery));
        assertThat(potion(state, mpPotion).required("remainingCooldown")).isEqualTo(originalPotion.required("combatCooldown"));
        assertThat(potion(state, mpPotion).required("useEffect")).isEqualTo(originalPotion.required("useEffect"));
        assertThat(potion(state, mpPotion).required("combatUseLimit")).isEqualTo(originalPotion.required("combatUseLimit"));
        state = act(state, "ATTACK", null, null); // Third round would use the externally inserted lethal special.
        assertThat(state.required("status").asText()).isEqualTo("ACTIVE");
        for (int turn = 0; turn < 40 && "ACTIVE".equals(state.required("status").asText()); turn++) {
            state = act(state, "ATTACK", null, null);
        }
        assertThat(state.required("status").asText()).isEqualTo("VICTORY");
        assertThat(state.required("background")).isEqualTo(initial.required("background"));
        assertThat(state.required("rewards").required("exp").asLong()).isEqualTo(43);
        assertThat(state.required("rewards").required("spiritStones").asLong()).isEqualTo(17);
        assertThat(player(playerId).get("exp")).isEqualTo(43L);
        assertThat(player(playerId).get("spirit_stones")).isEqualTo(17L);
        Map<String, Object> loot = jdbc.queryForMap("""
                SELECT category, equip_slot, quantity, extra_data::text AS extra_data
                FROM player_items WHERE player_id = ? AND item_code = 'equip_jade_sword'
                """, playerId);
        assertThat(loot.get("category")).isEqualTo("EQUIP");
        assertThat(loot.get("equip_slot")).isEqualTo("WEAPON");
        assertThat(loot.get("quantity")).isEqualTo(1);
        JsonNode affixes = mapper.readTree((String) loot.get("extra_data")).required("affixes");
        assertThat(affixes.size()).isEqualTo(1);
        assertThat(affixes.get(0).required("code").asText()).isEqualTo("it_pinned_attack");
        assertThat(affixes.get(0).required("value").asInt()).isEqualTo(23);
        assertThat(quantity(mpPotion)).isEqualTo(4);
        assertThat(auditCount("BATTLE_POTION")).isEqualTo(1);
        assertThat(auditCount("BATTLE_LOOT")).isEqualTo(1);
        assertVitalsPersisted(state);
    }

    @Test
    void fiveArgumentExploreConstructorKeepsCombatDisabledWithoutChargingStaminaOrProgress() {
        combatOnlyEvents(REGION);
        ExploreService legacy = new ExploreService(jdbc, data, time, mapper, grants);
        ReflectionTestUtils.setField(legacy, "combatEnabled", true);
        assertThat(asUser(legacy::regions).get("battleAvailable")).isEqualTo(false);
        Map<String, Object> before = player(playerId);
        List<Map<String, Object>> inventory = inventory(playerId);
        assertConflict(() -> asUser(() -> transactions.execute(tx -> legacy.step(REGION))));
        assertThat(player(playerId)).isEqualTo(before);
        assertThat(inventory(playerId)).isEqualTo(inventory);
        assertThat(audits(playerId)).isEmpty();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM player_region_progress WHERE player_id = ?",
                Integer.class, playerId)).isZero();
        assertThat(rooms.current(playerId)).isNull();
    }

    @Test
    void enabledExplorationSwitchesItsOwnRegionAndCommitsAnEncounterRecoverableByCurrent() {
        String region = "mist_bamboo";
        combatOnlyEvents(region);
        ExploreService enabled = new ExploreService(jdbc, data, time, mapper, grants, rooms);
        ReflectionTestUtils.setField(enabled, "combatEnabled", true);
        Map<String, Object> before = player(playerId);
        Map<String, Object> switched = asUser(() -> transactions.execute(tx -> enabled.switchRegion(region)));
        assertThat(switched.get("currentRegionCode")).isEqualTo(region);
        assertThat(switched.get("battleAvailable")).isEqualTo(true);
        assertThat(exploreRegionCode()).isEqualTo(region);
        assertThat(player(playerId).get("idle_region_code")).isEqualTo(before.get("idle_region_code"));
        assertThat(player(playerId).get("idle_settled_at")).isEqualTo(before.get("idle_settled_at"));
        Map<String, Object> afterSwitch = player(playerId);
        assertConflict(() -> asUser(() -> transactions.execute(tx -> enabled.step(REGION))));
        assertThat(player(playerId)).isEqualTo(afterSwitch);

        Map<String, Object> response = asUser(() -> transactions.execute(tx -> enabled.step(region)));
        assertThat(response.get("type")).isEqualTo("COMBAT");
        assertThat(response.get("currentRegionCode")).isEqualTo(region);
        assertThat(response.get("exploreCount")).isEqualTo(1);
        int cost = config("regions", region).required("exploreStaminaCost").asInt();
        assertThat(response.get("stamina")).isEqualTo((Integer) before.get("stamina") - cost);
        JsonNode encountered = snapshot(response.get("battleState"));
        assertThat(encountered.required("battleId").asText()).isEqualTo(response.get("battleId"));
        assertThat(encountered.required("regionCode").asText()).isEqualTo(region);
        assertThat(encountered.required("status").asText()).isEqualTo("ACTIVE");
        assertThat(activeBattleId(playerId)).isEqualTo(encountered.required("battleId").asText());
        assertThat(jdbc.queryForObject("""
                SELECT explore_count FROM player_region_progress WHERE player_id = ? AND region_code = ?
                """, Integer.class, playerId, region)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM player_region_progress WHERE player_id = ?",
                Integer.class, playerId)).isEqualTo(1);
        Map<String, Object> committed = player(playerId);
        for (int reconnect = 0; reconnect < 3; reconnect++) assertThat(current(playerId)).isEqualTo(encountered);
        assertConflict(() -> asUser(() -> transactions.execute(tx -> enabled.step(region))));
        assertConflict(() -> asUser(() -> transactions.execute(tx -> enabled.switchRegion(REGION))));
        assertThat(player(playerId)).isEqualTo(committed);
        assertThat(committed.get("stamina")).isEqualTo(response.get("stamina"));
        assertThat(committed.get("idle_region_code")).isEqualTo(before.get("idle_region_code"));
        assertThat(committed.get("idle_settled_at")).isEqualTo(before.get("idle_settled_at"));
        assertThat(exploreRegionCode()).isEqualTo(region);
        assertThat(audits(playerId)).isEmpty();
        assertVitalsPersisted(encountered);
    }

    @Test
    void currentDoesNotClearACommittedFlagWhileAfterCommitPublicationIsStillPending() throws Exception {
        CountDownLatch committed = new CountDownLatch(1);
        CountDownLatch publish = new CountDownLatch(1);
        AtomicReference<JsonNode> candidate = new AtomicReference<>();
        var executor = Executors.newSingleThreadExecutor();
        try {
            Future<JsonNode> creation = executor.submit(() -> transactions.execute(tx -> {
                // Register first so PostgreSQL commits before the room manager's publication callback runs.
                TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                    @Override public void afterCommit() {
                        committed.countDown();
                        try {
                            if (!publish.await(15, TimeUnit.SECONDS)) throw new IllegalStateException("Publication wait timed out");
                        } catch (InterruptedException error) {
                            Thread.currentThread().interrupt();
                            throw new IllegalStateException(error);
                        }
                    }
                });
                access.lockPlayer(playerId);
                JsonNode state = snapshot(rooms.start(playerId, REGION, MONSTER, bundle));
                candidate.set(state);
                return state;
            }));
            assertThat(committed.await(10, TimeUnit.SECONDS)).isTrue();
            JsonNode pending = candidate.get();
            assertThat(pending).isNotNull();
            String id = pending.required("battleId").asText();
            assertThat(activeBattleId(playerId)).isEqualTo(id);
            Map<String, Object> beforeCurrent = player(playerId);
            assertThat(rooms.current(playerId)).isNull();
            assertThat(activeBattleId(playerId)).isEqualTo(id);
            assertThat(player(playerId)).isEqualTo(beforeCurrent);
            publish.countDown();
            assertThat(creation.get(15, TimeUnit.SECONDS)).isEqualTo(pending);
            assertThat(current(playerId)).isEqualTo(pending);
            assertThat(activeBattleId(playerId)).isEqualTo(id);
            assertThat(audits(playerId)).isEmpty();
        } finally {
            publish.countDown();
            executor.shutdownNow();
            assertThat(executor.awaitTermination(10, TimeUnit.SECONDS)).isTrue();
        }
    }

    private void combatOnlyEvents(String regionCode) {
        ObjectNode event = config("events", "wild_wolf_encounter").deepCopy();
        event.put("regionCode", regionCode).put("weight", 1);
        bundle.put("events", mapper.createArrayNode().add(event));
    }

    private BattleRoomManager newManager(PlayerAccess playerAccess) {
        BattleRoomManager manager = new BattleRoomManager(jdbc, mapper, playerAccess, items, grants, roll, time, transactionManager,
                new PlayerStatCalculator(jdbc, data, mapper));
        manager.setDeaths(deaths);
        return manager;
    }

    private JsonNode waitForPotion(JsonNode state, long itemId) {
        int remaining = potion(state, itemId).required("remainingCooldown").asInt();
        for (int turn = 0; turn < remaining; turn++) state = act(state, "ATTACK", null, null);
        assertThat(potion(state, itemId).required("remainingCooldown").asInt()).isZero();
        return state;
    }

    private String exploreRegionCode() {
        return jdbc.queryForObject("SELECT flags ->> 'exploreRegionCode' FROM players WHERE id = ?", String.class, playerId);
    }

    @Test void higherRealmPotionsCannotBeUsedBeforeTheirRealmRequirement() {
        long medium = item(playerId, "elixir_hp_medium", 3);
        jdbc.update("UPDATE players SET realm_order=3,realm_code='LIANQI_3' WHERE id=?", playerId);
        JsonNode initial = start();
        assertThat(initial.path("items").findValuesAsText("itemCode")).doesNotContain("elixir_hp_medium");
        assertRejectedWithoutWrites(initial, request(initial, "USE_ITEM", null, medium));
        assertThat(quantity(medium)).isEqualTo(3);
    }

    @Test void mediumPotionsAreAvailableInBattleFromFourthRealm() {
        long hp = item(playerId, "elixir_hp_medium", 3), mp = item(playerId, "elixir_mp_medium", 3);
        jdbc.update("UPDATE players SET realm_order=4,realm_code='LIANQI_4',hp=10,mp=1 WHERE id=?", playerId);
        JsonNode initial = start();
        for (long id : List.of(hp, mp)) {
            assertThat(potion(initial, id).required("combatUseLimit").asInt()).isEqualTo(3);
            assertThat(potion(initial, id).required("combatCooldown").asInt()).isEqualTo(1);
        }
        JsonNode healed = act(initial, "USE_ITEM", null, hp);
        assertThat(healed.path("player").path("hp").asInt()).isGreaterThan(10);
        JsonNode restored = act(healed, "USE_ITEM", null, mp);
        assertThat(restored.path("player").path("mp").asInt()).isGreaterThan(1);
        assertThat(quantity(hp)).isEqualTo(2);
        assertThat(quantity(mp)).isEqualTo(2);
    }

    @Test void chaosLampGrantsOnlyFirstRoundShield() {
        jdbc.update("INSERT INTO player_items(player_id,item_code,category,quantity,status,equip_slot) VALUES(?,'equip_chaos_lotus_lamp','EQUIP',1,'EQUIPPED','ARTIFACT')", playerId);
        JsonNode initial = start();
        assertThat(initial.path("player").path("shield").asInt()).isEqualTo((int)Math.round(initial.path("player").path("maxHp").asInt() * .1));
        JsonNode next = act(initial, "ATTACK", null, null);
        assertThat(next.path("player").path("shield").asInt()).isZero();
    }

    private JsonNode start() {
        // start() is deliberately not called outside a transaction or without the player row lock.
        return transactions.execute(transaction -> {
            access.lockPlayer(playerId);
            return snapshot(rooms.start(playerId, REGION, MONSTER, bundle));
        });
    }

    private JsonNode act(JsonNode before, String type, String skill, Long itemId) {
        return snapshot(rooms.action(playerId, request(before, type, skill, itemId)));
    }

    private ObjectNode request(JsonNode state, String type, String skill, Long itemId) {
        ObjectNode payload = mapper.createObjectNode();
        payload.put("battleId", state.required("battleId").asText()).put("actionType", type)
                .put("expectedRevision", state.required("revision").asLong());
        if (skill != null) payload.put("skillCode", skill);
        if (itemId != null) payload.put("itemId", itemId);
        return payload;
    }

    private void assertRejectedWithoutWrites(JsonNode before, JsonNode payload) {
        Map<String, Object> persisted = player(playerId);
        List<Map<String, Object>> inventory = inventory(playerId);
        List<Map<String, Object>> audits = audits(playerId);
        List<Map<String, Object>> skills = jdbc.queryForList(
                "SELECT * FROM player_skills WHERE player_id = ? ORDER BY id", playerId);
        assertThatThrownBy(() -> rooms.action(playerId, payload)).isInstanceOf(BusinessException.class);
        assertThat(current(playerId)).isEqualTo(before);
        assertThat(player(playerId)).isEqualTo(persisted);
        assertThat(inventory(playerId)).isEqualTo(inventory);
        assertThat(audits(playerId)).isEqualTo(audits);
        assertThat(jdbc.queryForList("SELECT * FROM player_skills WHERE player_id = ? ORDER BY id", playerId))
                .isEqualTo(skills);
    }

    private void assertAdvancedOnce(JsonNode before, JsonNode after) {
        assertThat(after.required("battleId")).isEqualTo(before.required("battleId"));
        assertThat(after.required("revision").asLong()).isEqualTo(before.required("revision").asLong() + 1);
        if ("ACTIVE".equals(after.required("status").asText())) {
            assertThat(after.required("round").asInt()).isEqualTo(before.required("round").asInt() + 1);
        } else {
            assertThat(after.required("round").asInt()).isBetween(
                    before.required("round").asInt(), before.required("round").asInt() + 1);
        }
    }

    private void assertVitalsPersisted(JsonNode state) {
        Map<String, Object> player = player(playerId);
        assertThat(player.get("hp")).isEqualTo(state.required("player").required("hp").asInt());
        assertThat(player.get("mp")).isEqualTo(state.required("player").required("mp").asInt());
    }

    private JsonNode current(long id) {
        Object current = rooms.current(id);
        return current == null ? null : snapshot(current);
    }

    private JsonNode snapshot(Object value) {
        assertThat(value).isInstanceOf(Map.class);
        return mapper.valueToTree(value);
    }

    private JsonNode skill(JsonNode state, String code) {
        for (JsonNode row : state.required("skills")) {
            if (code.equals(row.path("code").asText()) || code.equals(row.path("skillCode").asText())) return row;
        }
        throw new AssertionError("Missing equipped skill: " + code);
    }

    private JsonNode potion(JsonNode state, long id) {
        for (JsonNode row : state.required("items")) {
            if (row.path("itemId").asLong(-1) == id || row.path("id").asLong(-1) == id) return row;
        }
        throw new AssertionError("Missing battle potion: " + id);
    }

    private ObjectNode config(String collection, String code) {
        for (JsonNode row : (ArrayNode) bundle.get(collection)) {
            if (code.equals(row.path("code").asText())) return (ObjectNode) row;
        }
        throw new AssertionError("Missing fixture config: " + collection + "/" + code);
    }

    private long createUser() {
        return jdbc.queryForObject("INSERT INTO users (username, password_hash) VALUES (?, 'test') RETURNING id",
                Long.class, "battle_" + UUID.randomUUID().toString().replace("-", "").substring(0, 24));
    }

    private long createPlayer(long owner) {
        return jdbc.queryForObject("""
                INSERT INTO players (user_id, dao_name, spirit_root, realm_code, realm_order,
                    hp, max_hp, mp, max_mp, atk, def, spd, stamina_updated_at, idle_region_code, idle_settled_at, vitals_updated_at)
                VALUES (?, ?, 'WOOD', 'LIANQI_3', 3, 10000, 100000, 200, 200, 50, 10000, 10000, ?, ?, ?, ?)
                RETURNING id
                """, Long.class, owner, "bt" + UUID.randomUUID().toString().replace("-", "").substring(0, 16),
                Timestamp.from(NOW), REGION, Timestamp.from(NOW), Timestamp.from(NOW));
    }

    private long item(long owner, String code, int quantity) {
        JsonNode config = data.require("items", code);
        return jdbc.queryForObject("""
                INSERT INTO player_items (player_id, item_code, category, quantity, equip_slot, status, updated_at)
                VALUES (?, ?, ?, ?, ?, 'BAG', ?) RETURNING id
                """, Long.class, owner, code, config.required("category").asText(), quantity,
                config.path("equipSlot").asText(null), Timestamp.from(NOW));
    }

    private Map<String, Object> player(long id) { return jdbc.queryForMap("SELECT * FROM players WHERE id = ?", id); }
    private List<Map<String, Object>> inventory(long id) {
        return jdbc.queryForList("SELECT * FROM player_items WHERE player_id = ? ORDER BY id", id);
    }
    private List<Map<String, Object>> audits(long id) {
        return jdbc.queryForList("SELECT * FROM economy_logs WHERE player_id = ? ORDER BY id", id);
    }
    private String activeBattleId(long id) {
        return jdbc.queryForObject("SELECT flags ->> 'activeBattleId' FROM players WHERE id = ?", String.class, id);
    }
    private int quantity(long id) {
        return jdbc.queryForObject("SELECT COALESCE(SUM(quantity), 0) FROM player_items WHERE id = ?", Integer.class, id);
    }
    private int proficiency(String code) {
        return jdbc.queryForObject("SELECT proficiency FROM player_skills WHERE player_id = ? AND skill_code = ?",
                Integer.class, playerId, code);
    }
    private int auditCount(String source) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM economy_logs WHERE player_id = ? AND source_type = ?",
                Integer.class, playerId, source);
    }
    private JsonNode auditChanges(String source) {
        try {
            return mapper.readTree(jdbc.queryForObject(
                    "SELECT item_changes::text FROM economy_logs WHERE player_id = ? AND source_type = ?",
                    String.class, playerId, source));
        } catch (java.io.IOException error) { throw new IllegalStateException(error); }
    }

    private int actionStatus(long id, JsonNode request) {
        try { rooms.action(id, request); return 200; }
        catch (BusinessException error) { return error.getCode(); }
    }

    private record ActionResult(int status, JsonNode state) {}

    private ActionResult actionResult(long id, JsonNode request) {
        try { return new ActionResult(200, snapshot(rooms.action(id, request))); }
        catch (BusinessException error) { return new ActionResult(error.getCode(), null); }
    }

    private static void assertConflict(Callable<?> work) {
        assertThatThrownBy(work::call).isInstanceOfSatisfying(BusinessException.class, error ->
                assertThat(error.getCode()).isEqualTo(409));
    }

    private <T> T asUser(Callable<T> work) {
        try (MockedStatic<StpUtil> auth = mockStatic(StpUtil.class)) {
            auth.when(StpUtil::getLoginIdAsLong).thenReturn(userId);
            return work.call();
        } catch (RuntimeException error) { throw error; }
        catch (Exception error) { throw new IllegalStateException(error); }
    }

    private static <T> List<T> race(Callable<T> work) throws Exception {
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        var executor = Executors.newFixedThreadPool(2);
        try {
            List<Future<T>> futures = new ArrayList<>();
            for (int i = 0; i < 2; i++) futures.add(executor.submit(() -> {
                ready.countDown();
                if (!start.await(10, TimeUnit.SECONDS)) throw new IllegalStateException("Race start timed out");
                return work.call();
            }));
            assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            List<T> results = new ArrayList<>();
            for (Future<T> future : futures) results.add(future.get(15, TimeUnit.SECONDS));
            return results;
        } finally {
            start.countDown();
            executor.shutdownNow();
            assertThat(executor.awaitTermination(10, TimeUnit.SECONDS)).isTrue();
        }
    }

    private static final class MutableClock extends Clock {
        private final AtomicReference<Instant> instant;
        private final ZoneId zone;

        private MutableClock() { this(new AtomicReference<>(NOW), ZoneOffset.UTC); }
        private MutableClock(AtomicReference<Instant> instant, ZoneId zone) {
            this.instant = instant;
            this.zone = zone;
        }

        void set(Instant value) { instant.set(value); }
        @Override public Instant instant() { return instant.get(); }
        @Override public ZoneId getZone() { return zone; }
        @Override public Clock withZone(ZoneId zone) { return new MutableClock(instant, zone); }
    }

    @Configuration
    @EnableTransactionManagement
    @Import({BattleRoomManager.class, ItemService.class, ExploreService.class,
            PlayerAccess.class, PlayerStatCalculator.class, ItemGrantService.class, PlayerDeathService.class,
            com.wangchen.sect.SectSupport.class, com.wangchen.mail.MailService.class,
            com.wangchen.chat.SystemMessageService.class, com.wangchen.battle.ws.OnlineSessionRegistry.class,
            com.wangchen.idle.StaminaSettings.class})
    static class Config {
        @Bean IdleService idle() { return org.mockito.Mockito.mock(IdleService.class); }
        @Bean DataSource dataSource() throws Exception {
            String supplied = System.getenv("TEST_DATABASE_URL");
            String url = supplied == null || supplied.isBlank()
                    ? "jdbc:postgresql://127.0.0.1:55432/wangchen_test" : supplied;
            requireTestUrl(url);
            String password = System.getenv("TEST_DATABASE_PASSWORD");
            if (password == null || password.isBlank()) throw new IllegalStateException("TEST_DATABASE_PASSWORD required");
            String suppliedUser = System.getenv("TEST_DATABASE_USERNAME");
            String username = suppliedUser == null || suppliedUser.isBlank() ? "wangchen" : suppliedUser;
            DriverManagerDataSource base = new DriverManagerDataSource(url, username, password);
            try (var connection = base.getConnection(); var statement = connection.createStatement();
                 var rows = statement.executeQuery("SELECT current_database()")) {
                requireTestUrl(connection.getMetaData().getURL());
                if (!rows.next() || !rows.getString(1).matches("[A-Za-z0-9_]+_test")) {
                    throw new IllegalStateException("Actual PostgreSQL database must end in _test");
                }
            }
            // Record ownership before migrating so @AfterAll can also clean up a failed migration.
            testDataSource = new DriverManagerDataSource(url + "?currentSchema=" + SCHEMA, username, password);
            Flyway.configure().dataSource(base).schemas(SCHEMA).defaultSchema(SCHEMA)
                    .locations("classpath:db/migration").load().migrate();
            return testDataSource;
        }

        private static void requireTestUrl(String url) {
            if (!url.startsWith("jdbc:postgresql://")) throw new IllegalStateException("Expected PostgreSQL _test URL");
            URI target = URI.create(url.substring(5));
            if (target.getHost() == null || target.getUserInfo() != null || target.getFragment() != null
                    || target.getQuery() != null || target.getPath() == null
                    || !target.getPath().matches("/[A-Za-z0-9_]+_test")) {
                throw new IllegalStateException("Battle tests require a plain PostgreSQL _test URL");
            }
        }

        @Bean JdbcTemplate jdbc(DataSource source) { return new JdbcTemplate(source); }
        @Bean DataSourceTransactionManager transactionManager(DataSource source) { return new DataSourceTransactionManager(source); }
        @Bean TransactionTemplate transactions(DataSourceTransactionManager manager) { return new TransactionTemplate(manager); }
        @Bean ObjectMapper mapper() { return new ObjectMapper(); }
        @Bean GameDataRegistry data(ObjectMapper mapper) { return spy(new GameDataRegistry(mapper, new DefaultResourceLoader())); }
        @Bean BattleRoll battleRoll() {
            return new BattleRoll() {
                @Override public double random() { return .5; }
                @Override public long between(long minimum, long maximum) { return minimum; }
            };
        }
        @Bean MutableClock clock() { return new MutableClock(); }
        @Bean TimeProvider time(MutableClock clock) { return new TimeProvider(clock); }
    }
}
