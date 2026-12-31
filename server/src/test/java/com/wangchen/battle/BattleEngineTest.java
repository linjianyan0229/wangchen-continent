package com.wangchen.battle;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.wangchen.common.BusinessException;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.stream.StreamSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Pure engine tests: validate before advancing, with no room manager, Spring context or database. */
class BattleEngineTest {
    private final ObjectMapper json = new ObjectMapper();
    private BattleRoll roll;
    private BattleEngine engine;
    private ObjectNode state;
    private ObjectNode monster;
    private JsonNode skills;
    private JsonNode items;
    private JsonNode monsters;

    @BeforeEach
    void setup() throws IOException {
        roll = mock(BattleRoll.class);
        when(roll.random()).thenReturn(.5);
        engine = new BattleEngine(roll);
        skills = configuration("skills");
        items = configuration("items");
        monsters = configuration("monsters");
        state = json.createObjectNode().put("round", 1).put("status", "ACTIVE");
        state.set("player", unit("player-1", "修士", 200, 40, 10, 20));
        state.set("enemy", unit("enemy-1", "妖兽", 10_000, 30, 10, 10));
        state.putArray("skills");
        state.putArray("items");
        state.putArray("recentLogs");
        monster = json.createObjectNode();
        monster.putArray("skills");
    }

    @ParameterizedTest
    @CsvSource({"21, 修士, 妖兽", "10, 修士, 妖兽", "9, 妖兽, 修士"})
    void speedDeterminesAttackOrderAndTiesFavorPlayer(int speed, String first, String second) {
        player().put("spd", speed);

        step(action("ATTACK"));

        assertThat(logs()).hasSize(2);
        assertThat(logs().get(0)).startsWith(first);
        assertThat(logs().get(1)).startsWith(second);
        assertThat(player().path("hp").asInt()).isEqualTo(175);
        assertThat(enemy().path("hp").asInt()).isEqualTo(9_965);
        assertThat(state.path("round").asInt()).isEqualTo(2);
        assertThat(state.path("status").asText()).isEqualTo("ACTIVE");
        assertThat(events()).hasSize(2);
        assertThat(event(0).path("seq").asInt()).isEqualTo(1);
        assertThat(event(1).path("seq").asInt()).isEqualTo(2);
        assertThat(event(0).path("actor").asText()).isEqualTo(speed >= 10 ? "player" : "enemy");
        assertThat(event(1).path("actor").asText()).isEqualTo(speed >= 10 ? "enemy" : "player");
        JsonNode playerAttack = event(speed >= 10 ? 0 : 1), enemyAttack = event(speed >= 10 ? 1 : 0);
        assertThat(playerAttack.path("actionCode").asText()).isEqualTo("ATTACK");
        assertThat(playerAttack.path("damage").asInt()).isEqualTo(35);
        assertThat(enemyAttack.path("actionCode").asText()).isEqualTo("ENEMY_ATTACK");
        assertThat(enemyAttack.path("target").asText()).isEqualTo("player");
        assertThat(enemyAttack.path("kind").asText()).isEqualTo("ATTACK");
        assertThat(enemyAttack.path("actionName").asText()).isEqualTo("扑击");
        assertThat(enemyAttack.path("damage").asInt()).isEqualTo(25);
    }

    @Test
    void lethalFasterEnemyPreventsPlayerCastingAndSpendingMp() {
        ObjectNode sword = equipSkill("skill_sword_qi");
        player().put("hp", 20).put("spd", 1);

        step(cast("skill_sword_qi"));

        assertThat(player().path("hp").asInt()).isZero();
        assertThat(player().path("mp").asInt()).isEqualTo(200);
        assertThat(sword.path("casts").asInt()).isZero();
        assertThat(sword.path("remainingCooldown").asInt()).isZero();
        assertThat(enemy().path("hp").asInt()).isEqualTo(10_000);
        assertThat(state.path("status").asText()).isEqualTo("DEFEAT");
        assertThat(logs()).hasSize(2).noneMatch(text -> text.startsWith("修士使出"));
        assertThat(logs().getFirst()).startsWith("妖兽使出【扑击】");
        assertThat(events()).hasSize(1);
        assertThat(event(0).path("actor").asText()).isEqualTo("enemy");
        assertThat(event(0).path("killed").asBoolean()).isTrue();
        assertThat(event(0).path("damage").asInt()).isEqualTo(25); // Keep the log's overkill amount.
    }

    @Test
    void lethalPlayerAttackPreventsEnemyCounterattack() {
        enemy().put("hp", 35);

        step(action("ATTACK"));

        assertThat(enemy().path("hp").asInt()).isZero();
        assertThat(player().path("hp").asInt()).isEqualTo(200);
        assertThat(state.path("status").asText()).isEqualTo("VICTORY");
        assertThat(logs()).hasSize(2).noneMatch(text -> text.startsWith("妖兽使出"));
        assertThat(events()).hasSize(1);
        assertThat(event(0).path("actor").asText()).isEqualTo("player");
        assertThat(event(0).path("killed").asBoolean()).isTrue();
    }

    @Test
    void potionHealsImmediatelyBeforeAFasterOtherwiseLethalEnemyResponds() {
        ObjectNode potion = addItem("elixir_hp_small", 1, 5);
        player().put("hp", 1).put("spd", 1);
        enemy().put("atk", 50);

        step(use(1));

        // Actual potion: 60 + 20% of 200 = 100; enemy damage: 50 - 10/2 = 45.
        assertThat(player().path("hp").asInt()).isEqualTo(56);
        assertThat(potion.path("quantity").asInt()).isEqualTo(4);
        assertThat(potion.path("used").asInt()).isEqualTo(1);
        assertThat(potion.path("remainingCooldown").asInt()).isEqualTo(1);
        assertThat(enemy().path("hp").asInt()).isEqualTo(10_000);
        assertThat(logs()).hasSize(2);
        assertThat(logs().get(0)).contains("回春丹", "恢复气血 +100");
        assertThat(logs().get(1)).contains("妖兽使出", "气血 -45");
        assertThat(state.path("status").asText()).isEqualTo("ACTIVE");
        assertThat(events()).hasSize(2);
        assertThat(event(0).path("kind").asText()).isEqualTo("USE_ITEM");
        assertThat(event(0).path("actionCode").asText()).isEqualTo("elixir_hp_small");
        assertThat(event(0).path("actionName").asText()).isEqualTo("回春丹");
        assertThat(event(0).path("actor").asText()).isEqualTo("player");
        assertThat(event(0).path("target").asText()).isEqualTo("player");
        assertThat(event(0).path("healHp").asInt()).isEqualTo(100);
        assertThat(event(1).path("actor").asText()).isEqualTo("enemy");
        assertThat(event(1).path("damage").asInt()).isEqualTo(45);
    }

    @Test
    void manaPotionCapsRecoveryAtMaximumAndStillAllowsEnemyResponse() {
        ObjectNode potion = addItem("elixir_mp_small", 1, 2);
        player().put("mp", 195);

        step(use(1));

        assertThat(player().path("mp").asInt()).isEqualTo(200);
        assertThat(player().path("hp").asInt()).isEqualTo(175);
        assertThat(potion.path("quantity").asInt()).isEqualTo(1);
        assertThat(logs().getFirst()).contains("恢复灵力 +5");
        assertThat(event(0).path("actionCode").asText()).isEqualTo("elixir_mp_small");
        assertThat(event(0).path("restoreMp").asInt()).isEqualTo(5);
        assertThat(event(0).path("healHp").asInt()).isZero();
        assertThat(event(0).path("buffCode").isNull()).isTrue();
    }

    @Test
    void cooldownOneRejectsTheNextCastAndOrdinaryActionMakesItReady() {
        ObjectNode sword = equipSkill("skill_sword_qi");
        ObjectNode cast = cast("skill_sword_qi");

        step(cast);

        assertThat(player().path("mp").asInt()).isEqualTo(185);
        assertThat(enemy().path("hp").asInt()).isEqualTo(9_941);
        assertThat(sword.path("remainingCooldown").asInt()).isEqualTo(1);
        assertThat(sword.path("casts").asInt()).isEqualTo(1);
        assertRejectedWithoutMutation(cast, 409, "冷却");

        step(action("ATTACK"));

        assertThat(sword.path("remainingCooldown").asInt()).isZero();
        assertThatCode(() -> engine.validate(state, cast)).doesNotThrowAnyException();
        step(cast);
        assertThat(sword.path("casts").asInt()).isEqualTo(2);
        assertThat(player().path("mp").asInt()).isEqualTo(170);
        assertThat(sword.path("remainingCooldown").asInt()).isEqualTo(1);
    }

    @Test
    void twoStacksOfTheSamePotionShareCooldownAndBattleLimitButKeepSeparateQuantities() {
        ObjectNode first = addItem("elixir_hp_small", 1, 2);
        ObjectNode second = addItem("elixir_hp_small", 2, 3);
        ObjectNode otherCode = addItem("elixir_mp_small", 3, 2);
        player().put("hp", 40);

        step(use(1));

        assertThat(first.path("quantity").asInt()).isEqualTo(1);
        assertThat(second.path("quantity").asInt()).isEqualTo(3);
        for (ObjectNode stack : List.of(first, second)) {
            assertThat(stack.path("used").asInt()).isEqualTo(1);
            assertThat(stack.path("remainingCooldown").asInt()).isEqualTo(1);
        }
        assertRejectedWithoutMutation(use(2), 409, "冷却");
        step(action("ATTACK"));
        assertThat(first.path("remainingCooldown").asInt()).isZero();
        assertThat(second.path("remainingCooldown").asInt()).isZero();
        step(use(2));
        step(action("ATTACK"));
        step(use(1));
        step(action("ATTACK"));

        assertThat(first.path("quantity").asInt()).isZero();
        assertThat(second.path("quantity").asInt()).isEqualTo(2);
        assertThat(first.path("used").asInt()).isEqualTo(3);
        assertThat(second.path("used").asInt()).isEqualTo(3);
        assertThat(second.path("remainingCooldown").asInt()).isZero();
        assertRejectedWithoutMutation(use(2), 409, "上限");
        assertThat(otherCode.path("used").asInt()).isZero();
        assertThat(otherCode.path("remainingCooldown").asInt()).isZero();
        assertThat(otherCode.path("quantity").asInt()).isEqualTo(2);
    }

    @Test
    void shieldAbsorbsDamageBeforeHpAndDamageReductionExpiresWithItsBuff() {
        equipSkill("skill_qi_shield");

        step(cast("skill_qi_shield"));

        // Shield 24, reduced response damage round(25 * .6) = 15.
        assertThat(player().path("hp").asInt()).isEqualTo(200);
        assertThat(player().path("shield").asInt()).isEqualTo(9);
        assertThat(player().withArray("buffs").get(0).path("remainingRounds").asInt()).isEqualTo(1);
        assertThat(logs().getLast()).contains("气血 -0", "护盾吸收 15");
        assertThat(event(0).path("kind").asText()).isEqualTo("CAST_SKILL");
        assertThat(event(0).path("target").asText()).isEqualTo("player");
        assertThat(event(0).path("buffCode").asText()).isEqualTo("skill_qi_shield");
        assertThat(event(1).path("damage").asInt()).isZero();
        assertThat(event(1).path("shieldAbsorbed").asInt()).isEqualTo(15);
        assertThat(event(1).path("shieldBroken").asBoolean()).isFalse();

        step(action("ATTACK"));

        assertThat(player().path("hp").asInt()).isEqualTo(194);
        assertThat(player().path("shield").asInt()).isZero();
        assertThat(player().withArray("buffs")).isEmpty();
        assertThat(logs().getLast()).contains("气血 -6", "护盾吸收 9");
        assertThat(event(1).path("damage").asInt()).isEqualTo(6);
        assertThat(event(1).path("shieldAbsorbed").asInt()).isEqualTo(9);
        assertThat(event(1).path("shieldBroken").asBoolean()).isTrue();
        step(action("ATTACK"));
        assertThat(player().path("hp").asInt()).isEqualTo(169);
    }

    @Test
    void durationExpiryRemovesAnUnspentShield() {
        equipSkill("skill_qi_shield");
        enemy().put("atk", 10);

        step(cast("skill_qi_shield"));

        assertThat(player().path("shield").asInt()).isEqualTo(21);
        step(action("ATTACK"));
        assertThat(player().path("hp").asInt()).isEqualTo(200);
        assertThat(player().withArray("buffs")).isEmpty();
        assertThat(player().path("shield").asInt()).isZero();
        assertThat(event(1).path("shieldAbsorbed").asInt()).isEqualTo(3);
        assertThat(event(1).path("shieldBroken").asBoolean()).isFalse();
        step(action("ATTACK"));
        assertThat(player().path("hp").asInt()).isEqualTo(195);
    }

    @Test
    void minorTonicRaisesTheFollowingAttackThenExpiresWithoutChangingBaseAttack() {
        ObjectNode tonic = addItem("elixir_minor_tonic", 1, 2);

        step(use(1));

        assertThat(player().withArray("buffs").get(0).path("attackBonus").asDouble()).isEqualTo(.15);
        assertThat(tonic.path("quantity").asInt()).isEqualTo(1);
        assertThat(event(0).path("kind").asText()).isEqualTo("USE_ITEM");
        assertThat(event(0).path("actionCode").asText()).isEqualTo("elixir_minor_tonic");
        assertThat(event(0).path("buffCode").asText()).isEqualTo("elixir_minor_tonic");
        assertThat(event(0).path("damage").asInt()).isZero();
        assertThat(enemy().path("hp").asInt()).isEqualTo(10_000);
        step(action("ATTACK"));
        assertThat(enemy().path("hp").asInt()).isEqualTo(9_959); // round(40 * 1.15 - 5) = 41
        assertThat(player().withArray("buffs")).isEmpty();
        assertThat(player().path("atk").asInt()).isEqualTo(40);
        step(action("ATTACK"));
        assertThat(enemy().path("hp").asInt()).isEqualTo(9_924);
    }

    @ParameterizedTest
    @CsvSource({"20, 55, 60", "190, 175, 10"})
    void healingTalismanHealsSelfCapsAtMaximumSpendsMpAndReceivesCounterattack(
            int initialHp, int finalHp, int recovery) {
        ObjectNode talisman = equipSkill("skill_talisman_heal");
        player().put("hp", initialHp);

        step(cast("skill_talisman_heal").put("targetUnitId", "player-1"));

        assertThat(player().path("hp").asInt()).isEqualTo(finalHp);
        assertThat(player().path("mp").asInt()).isEqualTo(182);
        assertThat(talisman.path("remainingCooldown").asInt()).isEqualTo(2);
        assertThat(talisman.path("casts").asInt()).isEqualTo(1);
        assertThat(logs().getFirst()).contains("回春灵符", "恢复气血 +" + recovery);
        assertThat(logs().getLast()).startsWith("妖兽使出");
        assertThat(enemy().path("hp").asInt()).isEqualTo(10_000);
        assertThat(event(0).path("kind").asText()).isEqualTo("CAST_SKILL");
        assertThat(event(0).path("actionCode").asText()).isEqualTo("skill_talisman_heal");
        assertThat(event(0).path("target").asText()).isEqualTo("player");
        assertThat(event(0).path("healHp").asInt()).isEqualTo(recovery);
        assertThat(event(0).path("buffCode").isNull()).isTrue();
    }

    @Test
    void fullHpAndInsufficientMpRejectHealingWithoutSpendingATurn() {
        equipSkill("skill_talisman_heal");
        assertRejectedWithoutMutation(cast("skill_talisman_heal"), 409, "气血已满");
        player().put("hp", 20).put("mp", 17);
        assertRejectedWithoutMutation(cast("skill_talisman_heal"), 409, "灵力不足");
    }

    @Test
    void stoneGolemUsesGuardOnThirdRoundAndReductionLastsThroughTheFollowingRound() {
        selectMonster("monster_stone_golem");
        state.put("round", 3);

        step(action("ATTACK"));

        assertThat(enemy().path("hp").asInt()).isEqualTo(216); // 245 - (40 - 22/2)
        assertThat(player().path("hp").asInt()).isEqualTo(200);
        assertThat(enemy().withArray("buffs").get(0).path("damageReduction").asDouble()).isEqualTo(.35);
        assertThat(enemy().withArray("buffs").get(0).path("remainingRounds").asInt()).isEqualTo(1);
        assertThat(logs().getLast()).contains("磐石护体");
        assertThat(event(1).path("actor").asText()).isEqualTo("enemy");
        assertThat(event(1).path("target").asText()).isEqualTo("enemy");
        assertThat(event(1).path("kind").asText()).isEqualTo("CAST_SKILL");
        assertThat(event(1).path("actionCode").asText()).isEqualTo("mossy_stone_guard");
        assertThat(event(1).path("buffCode").asText()).isEqualTo("mossy_stone_guard");
        step(action("ATTACK"));
        assertThat(enemy().path("hp").asInt()).isEqualTo(197); // round(29 * .65) = 19
        assertThat(player().path("hp").asInt()).isEqualTo(179);
        assertThat(enemy().withArray("buffs")).isEmpty();
    }

    @Test
    void stoneGolemRotatesToHeavyFistOnSixthRound() {
        selectMonster("monster_stone_golem");
        state.put("round", 6);

        step(action("ATTACK"));

        assertThat(player().path("hp").asInt()).isEqualTo(170); // round(26 * 1.35 - 5) = 30
        assertThat(logs().getLast()).contains("山岩重拳", "气血 -30");
        assertThat(event(1).path("actionCode").asText()).isEqualTo("stone_fist");
        assertThat(event(1).path("kind").asText()).isEqualTo("CAST_SKILL");
        assertThat(event(1).path("damage").asInt()).isEqualTo(30);
        assertThat(enemy().withArray("buffs")).isEmpty();
    }

    @ParameterizedTest
    @CsvSource({"3, 200, 273, 73", "3, 600, 610, 10", "9, 200, 273, 73"})
    void spiritDeerHealsAndShieldsBeforeSlowerPlayerActsAndCyclesItsSpecials(
            int round, int initialHp, int finalHp, int recovery) {
        selectMonster("monster_spirit_deer");
        state.put("round", round);
        enemy().put("hp", initialHp);

        step(action("ATTACK"));

        assertThat(enemy().path("hp").asInt()).isEqualTo(finalHp);
        assertThat(enemy().path("shield").asInt()).isEqualTo(25); // floor(610 * .08) - (40 - 34/2)
        assertThat(player().path("hp").asInt()).isEqualTo(200);
        assertThat(enemy().withArray("buffs").get(0).path("remainingRounds").asInt()).isEqualTo(1);
        assertThat(logs().getFirst()).contains("青冥灵光", "恢复气血 +" + recovery);
        assertThat(logs().getLast()).contains("修士使出", "气血 -0", "护盾吸收 23");
        assertThat(events()).hasSize(2); // Healing and shielding belong to one executed skill.
        assertThat(event(0).path("actor").asText()).isEqualTo("enemy");
        assertThat(event(0).path("target").asText()).isEqualTo("enemy");
        assertThat(event(0).path("kind").asText()).isEqualTo("CAST_SKILL");
        assertThat(event(0).path("actionCode").asText()).isEqualTo("azure_spirit_glow");
        assertThat(event(0).path("healHp").asInt()).isEqualTo(recovery);
        assertThat(event(0).path("buffCode").asText()).isEqualTo("azure_spirit_glow");
        assertThat(event(1).path("target").asText()).isEqualTo("enemy");
        assertThat(event(1).path("shieldAbsorbed").asInt()).isEqualTo(23);
    }

    @Test
    void spiritDeerUsesAntlerSwordWaveOnSixthRoundBeforePlayerAttack() {
        selectMonster("monster_spirit_deer");
        state.put("round", 6);

        step(action("ATTACK"));

        assertThat(player().path("hp").asInt()).isEqualTo(117); // round(52 * 1.7 - 5) = 83
        assertThat(enemy().path("hp").asInt()).isEqualTo(587);
        assertThat(logs().getFirst()).contains("鹿角剑波", "气血 -83");
        assertThat(logs().getLast()).startsWith("修士使出");
        assertThat(event(0).path("actionCode").asText()).isEqualTo("antler_sword_wave");
        assertThat(event(0).path("kind").asText()).isEqualTo("CAST_SKILL");
        assertThat(event(0).path("target").asText()).isEqualTo("player");
        assertThat(event(0).path("damage").asInt()).isEqualTo(83);
    }

    @ParameterizedTest
    @CsvSource({"10,10,.65,.03,.05", "20,10,.85,.03,.10", "10,20,.45,.15,.05",
            "2147483647,-1,.95,.03,.20", "-1,2147483647,.35,.25,.05"})
    void speedChancesRespectTheirFloorsAndCaps(int attacker, int defender, double flee, double dodge, double crit) {
        var tolerance = org.assertj.core.data.Offset.offset(1e-12);
        assertThat(BattleRoll.fleeChance(.65, attacker, defender)).isCloseTo(flee, tolerance);
        assertThat(BattleRoll.dodgeChance(attacker, defender)).isCloseTo(dodge, tolerance);
        assertThat(BattleRoll.critChance(attacker, defender)).isCloseTo(crit, tolerance);
    }

    @Test
    void bothSidesCanDodgeDamageSkillsWithoutSpendingShieldsOrCancellingTheCast() {
        ObjectNode skill = equipSkill("skill_thunder");
        state.put("round", 3);
        monster.withArray("skills").addObject().put("type", "DAMAGE").put("damageMultiplier", 2);
        player().put("shield", 20).withArray("buffs").addObject().put("shield", 20).put("remainingRounds", 3);
        when(roll.random()).thenReturn(.02, .14, .5); // 3% against the player attack, 15% against the enemy.

        step(cast("skill_thunder"));

        assertThat(events()).hasSize(2);
        for (JsonNode e : events()) {
            assertThat(e.required("dodged").asBoolean()).isTrue();
            assertThat(e.required("crit").asBoolean()).isFalse();
            assertThat(e.required("damage").asInt()).isZero();
            assertThat(e.required("shieldAbsorbed").asInt()).isZero();
            assertThat(e.required("shieldBroken").asBoolean()).isFalse();
        }
        assertThat(enemy().required("hp").asInt()).isEqualTo(10_000);
        assertThat(player().required("hp").asInt()).isEqualTo(200);
        assertThat(player().required("shield").asInt()).isEqualTo(20);
        assertThat(player().required("mp").asInt()).isEqualTo(170);
        assertThat(skill.required("casts").asInt()).isOne();
        assertThat(skill.required("remainingCooldown").asInt()).isEqualTo(3);
    }

    @ParameterizedTest
    @CsvSource({"FIRE,56", "WOOD,53"})
    void criticalDamageUsesTheAttackersRootAndSpeed(String root, int damage) {
        player().put("spiritRoot", root);
        when(roll.random()).thenReturn(.03, .09, .5, .5, .04, .5);
        step(action("ATTACK"));
        assertThat(event(0).required("crit").asBoolean()).isTrue();
        assertThat(event(0).required("damage").asInt()).isEqualTo(damage);
        assertThat(event(1).required("crit").asBoolean()).isTrue();
        assertThat(event(1).required("damage").asInt()).isEqualTo(38);
    }

    @Test
    void criticalSkillIsReducedByShieldAndExactCritThresholdDoesNotTrigger() {
        equipSkill("skill_sword_qi");
        enemy().put("shield", 10).withArray("buffs").addObject().put("shield", 10).put("remainingRounds", 2);
        when(roll.random()).thenReturn(.5, .01, .5, .5, .05, .5);
        step(cast("skill_sword_qi"));
        assertThat(event(0).required("crit").asBoolean()).isTrue();
        assertThat(event(0).required("shieldAbsorbed").asInt()).isEqualTo(10);
        assertThat(event(0).required("damage").asInt()).isEqualTo(79);
        assertThat(event(1).required("crit").asBoolean()).isFalse();
    }

    @ParameterizedTest
    @CsvSource({"9,1", "10,2", "29,2", "30,3", "79,3", "80,4", "2147483647,4"})
    void proficiencyThresholdsAreInclusive(int proficiency, int level) {
        assertThat(BattleRoomManager.combatLevel(proficiency)).isEqualTo(level);
    }

    @ParameterizedTest
    @CsvSource({"WOOD,skill_thunder,2,99", "WOOD,skill_thunder,3,106", "WOOD,skill_thunder,4,114",
            "THUNDER,skill_thunder,4,126", "THUNDER,skill_sword_qi,1,59"})
    void rankScalesTheSkillMultiplierAndThunderOnlyBoostsLightning(String root, String code, int level, int damage) {
        player().put("spiritRoot", root);
        equipSkill(code).put("level", level);
        step(cast(code));
        assertThat(event(0).required("damage").asInt()).isEqualTo(damage);
    }

    @Test
    void woodAndSkillRankScaleHealingBeforeRoundingWhilePotionsHaveNoRank() {
        player().put("spiritRoot", "WOOD").put("hp", 1);
        equipSkill("skill_talisman_heal").put("level", 3);
        addItem("elixir_hp_small", 1, 1);
        when(roll.random()).thenReturn(.0);
        step(cast("skill_talisman_heal"));
        assertThat(event(0).required("healHp").asInt()).isEqualTo(76);
        assertThat(event(0).required("dodged").asBoolean()).isFalse();
        assertThat(event(0).required("crit").asBoolean()).isFalse();
        assertThat(event(1).required("dodged").asBoolean()).isTrue();
        step(use(1));
        assertThat(event(0).required("healHp").asInt()).isEqualTo(110);
        assertThat(player().required("hp").asInt()).isEqualTo(187);
    }

    @Test
    void iceAndRankIncreaseShieldButLeaveDamageReductionAndDurationAlone() {
        player().put("spiritRoot", "ICE");
        equipSkill("skill_qi_shield").put("level", 4);
        step(cast("skill_qi_shield"));
        assertThat(event(0).required("crit").asBoolean()).isFalse();
        assertThat(event(0).required("dodged").asBoolean()).isFalse();
        assertThat(event(1).required("shieldAbsorbed").asInt()).isEqualTo(15);
        assertThat(player().required("shield").asInt()).isEqualTo(18);
        assertThat(player().required("buffs").required(0).required("remainingRounds").asInt()).isOne();
    }

    @Test
    void successfulFleeSkipsBothAttacksAndDoesNotAdvanceRound() {
        state.putArray("lastTurnEvents").addObject().put("actionCode", "stale");
        player().put("spd", 1);
        ObjectNode flee = action("FLEE");
        engine.validate(state, flee);

        when(roll.random()).thenReturn(.46); // 9 speed behind: 47% escape.
        engine.advance(state, flee, monster, .65);

        assertThat(state.path("status").asText()).isEqualTo("FLED");
        assertThat(state.path("round").asInt()).isEqualTo(1);
        assertThat(player().path("hp").asInt()).isEqualTo(200);
        assertThat(enemy().path("hp").asInt()).isEqualTo(10_000);
        assertThat(logs()).hasSize(1);
        assertThat(logs().getFirst()).contains("成功脱身");
        assertThat(events()).hasSize(1);
        assertThat(event(0).path("seq").asInt()).isEqualTo(1);
        assertThat(event(0).path("actor").asText()).isEqualTo("player");
        assertThat(event(0).path("target").asText()).isEqualTo("player");
        assertThat(event(0).path("kind").asText()).isEqualTo("FLEE");
        assertThat(event(0).path("actionCode").asText()).isEqualTo("FLEE");
        assertThat(event(0).path("fleeSuccess").asBoolean()).isTrue();
    }

    @ParameterizedTest
    @ValueSource(ints = {20, 1})
    void fleeFailsWhenRollEqualsChanceAndEnemyStillAttacksInSpeedOrder(int speed) {
        player().put("spd", speed);
        ObjectNode flee = action("FLEE");
        engine.validate(state, flee);

        when(roll.random()).thenReturn(speed == 20 ? .70 : .35, .5);
        engine.advance(state, flee, monster, .5);

        assertThat(state.path("status").asText()).isEqualTo("ACTIVE");
        assertThat(state.path("round").asInt()).isEqualTo(2);
        assertThat(player().path("hp").asInt()).isEqualTo(175);
        assertThat(enemy().path("hp").asInt()).isEqualTo(10_000);
        assertThat(logs()).hasSize(2);
        assertThat(logs().get(speed >= 10 ? 0 : 1)).contains("脱身未成");
        assertThat(logs().get(speed >= 10 ? 1 : 0)).startsWith("妖兽使出");
        assertThat(events()).hasSize(2);
        assertThat(event(0).path("seq").asInt()).isEqualTo(1);
        assertThat(event(1).path("seq").asInt()).isEqualTo(2);
        assertThat(event(speed >= 10 ? 0 : 1).path("kind").asText()).isEqualTo("FLEE");
        assertThat(event(speed >= 10 ? 0 : 1).path("fleeSuccess").asBoolean()).isFalse();
        assertThat(event(speed >= 10 ? 1 : 0).path("actor").asText()).isEqualTo("enemy");
    }

    @Test
    void eventsAcceptLegacyStatesExposeCompleteDefaultsAndReplaceOnlyThePreviousTurn() throws IOException {
        assertThat(state.has("lastTurnEvents")).isFalse();

        step(action("ATTACK"));

        assertThat(event(0)).isEqualTo(json.readTree("""
                {"seq":1,"actor":"player","target":"enemy","kind":"ATTACK",
                 "actionCode":"ATTACK","actionName":"普攻","damage":35,"shieldAbsorbed":0,
                 "shieldBroken":false,"healHp":0,"restoreMp":0,"buffCode":null,
                 "fleeSuccess":false,"killed":false,"dodged":false,"crit":false}
                """));
        ArrayNode previous = events();
        equipSkill("skill_sword_qi");

        step(cast("skill_sword_qi"));

        assertThat(events()).hasSize(2).isNotSameAs(previous);
        assertThat(event(0).path("seq").asInt()).isEqualTo(1);
        assertThat(event(0).path("actionCode").asText()).isEqualTo("skill_sword_qi");
        assertThat(previous.get(0).path("actionCode").asText()).isEqualTo("ATTACK");
        assertThat(logs()).hasSize(4);
        assertThat(logs().getFirst()).isEqualTo("修士使出【普攻】，妖兽气血 -35");
    }

    @ParameterizedTest
    @CsvSource({"skill_sword_qi, 青锋剑气, 59", "skill_thunder, 九霄引雷诀, 91"})
    void damagingSkillsExposeTheirConfiguredIdentityAndDamage(String code, String name, int damage) {
        equipSkill(code);

        step(cast(code));

        assertThat(event(0).path("kind").asText()).isEqualTo("CAST_SKILL");
        assertThat(event(0).path("actionCode").asText()).isEqualTo(code);
        assertThat(event(0).path("actionName").asText()).isEqualTo(name);
        assertThat(event(0).path("target").asText()).isEqualTo("enemy");
        assertThat(event(0).path("damage").asInt()).isEqualTo(damage);
        assertThat(event(0).path("killed").asBoolean()).isFalse();
    }

    @Test
    void healingPotionEventReportsActualCappedRecoveryBeforeTheCounterattack() {
        addItem("elixir_hp_small", 1, 2);
        player().put("hp", 195);

        step(use(1));

        assertThat(event(0).path("healHp").asInt()).isEqualTo(5);
        assertThat(event(1).path("damage").asInt()).isEqualTo(25);
        assertThat(player().path("hp").asInt()).isEqualTo(175);
    }

    @Test
    void speedElixirChangesEffectiveSpeedAndCanTurnTheNextRoundOrder() {
        player().put("spd", 8);
        enemy().put("spd", 10);
        addItem("elixir_battle_spd", 1, 1);
        step(use(1));
        assertThat(player().required("buffs").get(0).path("spdBonusRatio").asDouble()).isEqualTo(.30);
        assertThat(BattleEngine.effectiveSpd(player())).isEqualTo(10);

        step(action("ATTACK"));

        assertThat(logs().get(2)).startsWith("修士使出【普攻】");
        assertThat(event(0).path("actor").asText()).isEqualTo("player");
    }

    @Test
    void berserkElixirAddsItsCritChanceAndAttackBonus() {
        addItem("elixir_battle_berserk", 1, 1);
        step(use(1));
        JsonNode buff = player().required("buffs").get(0);
        assertThat(buff.path("attackBonus").asDouble()).isEqualTo(.30);
        assertThat(buff.path("critBonus").asDouble()).isEqualTo(.12);

        when(roll.random()).thenReturn(.5, .21, .5, .5, .5, .5);
        step(action("ATTACK"));

        assertThat(event(0).path("crit").asBoolean()).isTrue();
        assertThat(logs().get(2)).contains("会心一击");
    }

    @Test
    void metalSwordArrayIgnoresConfiguredDefenseRatio() {
        enemy().put("def", 100);
        equipSkill("skill_metal_sword_array");

        step(cast("skill_metal_sword_array"));

        assertThat(event(0).path("damage").asInt()).isEqualTo(46);
    }

    @Test
    void damageSkillsApplyTheirConfiguredShieldAndRecoveryEffects() {
        enemy().put("atk", 0);
        player().put("spiritRoot", "EARTH");
        player().put("hp", 100).put("mp", 100);
        equipSkill("skill_earth_bastion");
        step(cast("skill_earth_bastion"));
        assertThat(events()).hasSize(2);
        assertThat(event(0).path("effectTarget").asText()).isEqualTo("player");
        assertThat(event(0).path("shieldAfter").asInt()).isEqualTo(36);
        assertThat(player().path("shield").asInt()).isEqualTo(35);
        assertThat(player().at("/buffs/0/damageReduction").asDouble()).isEqualTo(.2);

        state.withArray("skills").removeAll();
        player().put("spiritRoot", "WATER");
        equipSkill("skill_water_mirror");
        step(cast("skill_water_mirror"));
        assertThat(event(0).path("healHp").asInt()).isEqualTo(23);
        assertThat(event(0).path("restoreMp").asInt()).isEqualTo(34);
    }

    @Test
    void windBuffStartsAfterCastAndVoidCritIsInstant() {
        player().put("spiritRoot", "WIND");
        when(roll.random()).thenReturn(.15);
        equipSkill("skill_wind_blade");
        step(cast("skill_wind_blade"));
        assertThat(event(0).path("crit").asBoolean()).isFalse();
        assertThat(BattleEngine.effectiveSpd(player())).isEqualTo(24);
        assertThat(player().at("/buffs/0/critBonus").asDouble()).isEqualTo(.08);
        step(action("ATTACK"));
        assertThat(event(0).path("crit").asBoolean()).isTrue();
        assertThat(player().path("buffs")).isEmpty();
        equipSkill("skill_void_sword_fall");
        step(cast("skill_void_sword_fall"));
        assertThat(event(0).path("crit").asBoolean()).isTrue();
        assertThat(player().path("buffs")).isEmpty();
    }

    @Test
    void woodBloomHealsCasterEvenWhenTheHitIsDodged() {
        player().put("spiritRoot", "WOOD").put("hp", 100);
        equipSkill("skill_wood_vine_bloom");
        when(roll.random()).thenReturn(0.0);
        step(cast("skill_wood_vine_bloom"));
        assertThat(event(0).path("dodged").asBoolean()).isTrue();
        assertThat(event(0).path("healHp").asInt()).isEqualTo(41);
        assertThat(player().path("hp").asInt()).isEqualTo(141);
    }

    @Test
    void battleFuryIncreasesAttackAndCritForTheNextHitOnly() {
        addItem("elixir_battle_fury", 1, 2);
        step(use(1));
        assertThat(player().at("/buffs/0/attackBonus").asDouble()).isEqualTo(.40);
        assertThat(player().at("/buffs/0/critBonus").asDouble()).isEqualTo(.18);
        when(roll.random()).thenReturn(.5, .25, .5);
        step(action("ATTACK"));
        assertThat(event(0).path("damage").asInt()).isEqualTo(77);
        assertThat(player().path("buffs")).isEmpty();
    }

    @Test
    void battleShieldElixirWorksAtFullVitalsAndAppliesItsConfiguredDuration() {
        enemy().put("atk", 0);
        addItem("elixir_battle_shield", 1, 1);

        step(use(1));

        assertThat(event(0).path("shieldAfter").asInt()).isEqualTo(44);
        assertThat(player().path("shield").asInt()).isEqualTo(43);
        assertThat(player().at("/buffs/0/damageReduction").asDouble()).isEqualTo(.15);
        assertThat(player().at("/buffs/0/remainingRounds").asInt()).isEqualTo(1);
    }

    @Test
    void wolfSpecialExposesItsCodeInsteadOfBeingReportedAsAnOrdinaryAttack() {
        selectMonster("monster_demon_wolf");
        state.put("round", 3);

        step(action("ATTACK"));

        assertThat(event(1).path("actor").asText()).isEqualTo("enemy");
        assertThat(event(1).path("kind").asText()).isEqualTo("CAST_SKILL");
        assertThat(event(1).path("actionCode").asText()).isEqualTo("blood_howl_pounce");
        assertThat(event(1).path("damage").asInt()).isEqualTo(13);
    }

    @ParameterizedTest
    @CsvSource({"10, 15, true", "25, 0, true", "35, 0, false"})
    void shieldBreakIsRecordedAtImpactIncludingExactDepletion(int shield, int damage, boolean broken) {
        player().put("shield", shield);
        player().withArray("buffs").addObject().put("shield", shield).put("remainingRounds", 3);

        step(action("ATTACK"));

        assertThat(event(1).path("damage").asInt()).isEqualTo(damage);
        assertThat(event(1).path("shieldAbsorbed").asInt()).isEqualTo(Math.min(25, shield));
        assertThat(event(1).path("shieldBroken").asBoolean()).isEqualTo(broken);
    }

    @Test
    void depletingOneShieldDoesNotReportABreakWhileAnotherShieldRemains() {
        player().put("shield", 30);
        player().withArray("buffs").addObject().put("shield", 10).put("remainingRounds", 3);
        player().withArray("buffs").addObject().put("shield", 20).put("remainingRounds", 3);

        step(action("ATTACK"));

        assertThat(event(1).path("shieldAbsorbed").asInt()).isEqualTo(25);
        assertThat(event(1).path("shieldBroken").asBoolean()).isFalse();
        assertThat(player().path("shield").asInt()).isEqualTo(5);

        step(action("ATTACK"));

        assertThat(event(1).path("shieldAbsorbed").asInt()).isEqualTo(5);
        assertThat(event(1).path("shieldBroken").asBoolean()).isTrue();
        assertThat(event(1).path("damage").asInt()).isEqualTo(20);
    }

    @Test
    void lethalFasterEnemyPreventsARejectedFleeFromProducingAnUnexecutedEvent() {
        player().put("hp", 20).put("spd", 1);

        engine.advance(state, action("FLEE"), monster, .5);

        assertThat(events()).hasSize(1);
        assertThat(event(0).path("actor").asText()).isEqualTo("enemy");
        assertThat(event(0).path("killed").asBoolean()).isTrue();
        assertThat(state.path("status").asText()).isEqualTo("DEFEAT");
    }

    @Test
    void recentLogsRetainOnlyTheNewestFiftyEntriesAcrossRounds() {
        player().put("hp", 100_000).put("maxHp", 100_000);
        enemy().put("hp", 100_000).put("maxHp", 100_000);
        for (int i = 0; i < 50; i++) {
            state.withArray("recentLogs").addObject().put("round", 0).put("text", "seed-" + i);
        }

        for (int i = 0; i < 30; i++) step(action("ATTACK"));

        ArrayNode recent = state.withArray("recentLogs");
        assertThat(recent).hasSize(50);
        assertThat(logs()).noneMatch(text -> text.startsWith("seed-"));
        assertThat(state.path("round").asInt()).isEqualTo(31);
        for (int i = 0; i < 50; i++) {
            assertThat(recent.get(i).path("round").asInt()).isEqualTo(6 + i / 2);
        }
        assertThat(logs().getFirst()).startsWith("修士使出");
        assertThat(logs().getLast()).startsWith("妖兽使出");
        assertThat(events()).hasSize(2);
        assertThat(event(0).path("seq").asInt()).isEqualTo(1);
        assertThat(event(1).path("seq").asInt()).isEqualTo(2);
    }

    @Test void frostPrisonWeakensAttackForTwoRoundsWithoutProtectingTheEnemy() {
        equipSkill("skill_frost_prison");
        player().put("spiritRoot", "ICE");
        step(cast("skill_frost_prison"));
        assertThat(event(0).path("damage").asInt()).isEqualTo(83);
        assertThat(event(1).path("damage").asInt()).isEqualTo(19);
        assertThat(enemy().path("buffs").get(0).path("attackReduction").asDouble()).isEqualTo(.2);
        assertThat(enemy().path("buffs").get(0).path("damageReduction").asDouble()).isZero();
        step(action("ATTACK"));
        assertThat(event(1).path("damage").asInt()).isEqualTo(19);
        step(action("ATTACK"));
        assertThat(event(1).path("damage").asInt()).isEqualTo(25);
    }

    @Test void starAegisCombinesShieldResistanceAndAttackBonus() {
        player().put("mp", 100);
        equipSkill("skill_star_aegis");
        step(cast("skill_star_aegis"));
        assertThat(player().path("hp").asInt()).isEqualTo(200);
        assertThat(event(1).path("shieldAbsorbed").asInt()).isEqualTo(14);
        assertThat(player().path("shield").asInt()).isEqualTo(30);
        step(action("ATTACK"));
        assertThat(event(0).path("damage").asInt()).isEqualTo(42);
    }

    @ParameterizedTest
    @CsvSource({"elixir_battle_atk_mid,attackBonus,0.22", "elixir_battle_def_mid,damageReduction,0.35",
                "elixir_battle_spd_high,spdBonusRatio,0.45"})
    void advancedBuffPillsApplyForThreeRounds(String code, String field, double ratio) {
        var potion = addItem(code, 1, 3);
        step(use(1));
        assertThat(event(0).path("buffCode").asText()).isEqualTo(code);
        assertThat(player().at("/buffs/0/" + field).asDouble()).isEqualTo(ratio);
        assertThat(potion.path("quantity").asInt()).isEqualTo(2);
        assertRejectedWithoutMutation(use(1), 409, "冷却");
        step(action("ATTACK"));
        assertRejectedWithoutMutation(use(1), 409, "冷却");
        step(action("ATTACK"));
        step(use(1));
        assertThat(potion.path("used").asInt()).isEqualTo(2);
    }

    @Test void dualRecoveryBoostsOnlyWoodHealthAndReportsBothEffectiveGains() {
        var potion = addItem("elixir_dual_small", 1, 2);
        player().put("spiritRoot", "WOOD").put("maxHp", 1000).put("maxMp", 500).put("hp", 1000).put("mp", 500);
        assertRejectedWithoutMutation(use(1), 409, "气血与灵力已满");
        player().put("hp", 10).put("mp", 40);
        step(use(1));
        assertThat(event(0).path("healHp").asInt()).isEqualTo(275);
        assertThat(event(0).path("restoreMp").asInt()).isEqualTo(135);
        assertThat(player().path("mp").asInt()).isEqualTo(175);
        assertThat(potion.path("quantity").asInt()).isOne();
        assertRejectedWithoutMutation(use(1), 409, "冷却");
    }

    @Test void dualRecoveryWorksWithOnlyOneMissingVital() {
        addItem("elixir_dual_supreme", 1, 1);
        player().put("hp", 200).put("mp", 98).put("maxMp", 100);
        step(use(1));
        assertThat(event(0).path("healHp").asInt()).isZero();
        assertThat(event(0).path("restoreMp").asInt()).isEqualTo(2);
    }

    @Test void immortalTeaRestoresBothVitalsAndAddsTwoRoundBuff() {
        var tea = addItem("elixir_raid_immortal_tea", 1, 2);
        player().put("hp", 1).put("mp", 0);
        step(use(1));
        assertThat(event(0).path("healHp").asInt()).isEqualTo(100);
        assertThat(event(0).path("restoreMp").asInt()).isEqualTo(player().path("maxMp").asInt() / 2);
        assertThat(player().at("/buffs/0/attackBonus").asDouble()).isEqualTo(.25);
        assertThat(player().at("/buffs/0/damageReduction").asDouble()).isEqualTo(.20);
        assertThat(tea.path("remainingCooldown").asInt()).isEqualTo(3);
        assertThat(tea.path("used").asInt()).isOne();
    }

    private void step(ObjectNode action) {
        engine.validate(state, action);
        engine.advance(state, action, monster, .65);
    }

    private void assertRejectedWithoutMutation(ObjectNode action, int code, String message) {
        ObjectNode before = state.deepCopy();
        assertThatThrownBy(() -> engine.validate(state, action))
                .isInstanceOfSatisfying(BusinessException.class, exception -> {
                    assertThat(exception.getCode()).isEqualTo(code);
                    assertThat(exception.getMessage()).contains(message);
                });
        assertThat(state).isEqualTo(before);
    }

    private ObjectNode unit(String id, String name, int hp, int attack, int defense, int speed) {
        ObjectNode unit = json.createObjectNode().put("unitId", id).put("name", name)
                .put("hp", hp).put("maxHp", hp).put("mp", 200).put("maxMp", 200)
                .put("atk", attack).put("def", defense).put("spd", speed).put("shield", 0);
        unit.putArray("buffs");
        return unit;
    }

    private ObjectNode equipSkill(String code) {
        ObjectNode skill = configured(skills, code).put("remainingCooldown", 0).put("casts", 0);
        state.withArray("skills").add(skill);
        return skill;
    }

    private ObjectNode addItem(String code, long id, int quantity) {
        ObjectNode item = configured(items, code).put("itemCode", code).put("itemId", id)
                .put("quantity", quantity).put("used", 0).put("remainingCooldown", 0);
        state.withArray("items").add(item);
        return item;
    }

    private void selectMonster(String code) {
        monster = configured(monsters, code);
        JsonNode stats = monster.path("baseStats");
        enemy().put("name", monster.path("name").asText()).put("hp", stats.path("maxHp").asInt())
                .put("maxHp", stats.path("maxHp").asInt()).put("atk", stats.path("atk").asInt())
                .put("def", stats.path("def").asInt()).put("spd", stats.path("spd").asInt());
    }

    private JsonNode configuration(String file) throws IOException {
        try (InputStream input = getClass().getResourceAsStream("/game-data/" + file + ".json")) {
            assertThat(input).as("game-data/%s.json is on the test classpath", file).isNotNull();
            return json.readTree(input);
        }
    }

    private ObjectNode configured(JsonNode rows, String code) {
        for (JsonNode row : rows) if (code.equals(row.path("code").asText())) return row.deepCopy();
        throw new AssertionError("Missing actual game configuration: " + code);
    }

    private ObjectNode player() { return (ObjectNode) state.get("player"); }
    private ObjectNode enemy() { return (ObjectNode) state.get("enemy"); }
    private ObjectNode action(String type) { return json.createObjectNode().put("actionType", type); }
    private ObjectNode cast(String code) { return action("CAST_SKILL").put("skillCode", code); }
    private ObjectNode use(long id) { return action("USE_ITEM").put("itemId", id); }
    private ArrayNode events() { return (ArrayNode) state.required("lastTurnEvents"); }
    private JsonNode event(int index) { return events().required(index); }
    private List<String> logs() {
        return StreamSupport.stream(state.withArray("recentLogs").spliterator(), false)
                .map(log -> log.path("text").asText()).toList();
    }
}
