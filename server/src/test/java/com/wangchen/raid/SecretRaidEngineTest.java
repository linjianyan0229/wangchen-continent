package com.wangchen.raid;

import static com.wangchen.raid.SecretRaidSession.*;

import static org.assertj.core.api.Assertions.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wangchen.battle.BattleRoll;
import com.wangchen.common.BusinessException;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.List;

class SecretRaidEngineTest {
    private final ObjectMapper json = new ObjectMapper();
    private final ArrayDeque<Double> rolls = new ArrayDeque<>();
    private final SecretRaidEngine engine =
            new SecretRaidEngine(
                    new BattleRoll() {
                        @Override
                        public double random() {
                            return rolls.isEmpty() ? .99 : rolls.removeFirst();
                        }

                        @Override
                        public long between(long min, long max) {
                            return min;
                        }
                    });
    private static final Action HIT = new Action("ATTACK", null, null, null);
    private static final Action DEFEND = new Action("DEFEND", null, null, null);

    private JsonNode config(String table, String code) throws IOException {
        try (var stream = getClass().getResourceAsStream("/game-data/" + table + ".json")) {
            for (var row : json.readTree(stream))
                if (code.equals(row.path("code").asText())) return row;
            throw new AssertionError(code);
        }
    }

    private SecretRaidSession start(int size) throws IOException {
        var s = new SecretRaidSession();
        for (int i = 1; i <= size; i++) {
            var p = new Fighter();
            p.playerId = i;
            p.daoName = "道友" + i;
            p.spiritRoot = "WOOD";
            p.hp = p.maxHp = 1000;
            p.mp = p.maxMp = 100;
            p.atk = 60;
            s.members.add(p);
        }
        engine.begin(s, config("bosses", "boss_sword_sovereign"), 100);
        return s;
    }

    private Action equip(Fighter p, String code, Long target) throws IOException {
        boolean skill = code.startsWith("skill_");
        var slot = new Slot();
        slot.config = config(skill ? "skills" : "items", code);
        slot.quantity = 2;
        (skill ? p.skills : p.items).add(slot);
        return skill
                ? new Action("SKILL", code, null, target)
                : new Action("ITEM", null, code, target);
    }

    @Test
    void immortalTeaInRaidIsPersonalAndLimitedToOneDose() throws Exception {
        var s = start(2);
        var p = s.member(1);
        p.hp = 100;
        p.mp = 0;
        var tea = equip(p, "elixir_raid_immortal_tea", null);
        engine.submit(s, 1, tea, 110);
        engine.submit(s, 2, HIT, 115);
        assertThat(p.hp).isBetween(400, 600);
        assertThat(p.mp).isEqualTo(50);
        assertThat(p.buffs.getFirst().attack).isEqualTo(.25);
        assertThat(p.buffs.getFirst().reduction).isEqualTo(.2);
        assertThat(p.buffs.getFirst().until).isEqualTo(2);
        assertThatThrownBy(() -> engine.submit(s, 1, tea, 120)).isInstanceOf(BusinessException.class);
    }

    @Test
    void battleFuryElixirAppliesAttackAndCriticalBuffInRaid() throws Exception {
        var s = start(2);
        var p = s.member(1);
        var fury = equip(p, "elixir_battle_fury", null);

        engine.submit(s, 1, fury, 110);
        engine.submit(s, 2, HIT, 115);

        assertThat(p.buffs).singleElement().satisfies(buff -> {
            assertThat(buff.attack).isEqualTo(.40);
            assertThat(buff.crit).isEqualTo(.18);
            assertThat(buff.until).isEqualTo(2);
        });
    }

    @Test
    void shieldProtectsOnlyTheUserAndExpiresAfterTwoRounds() throws Exception {
        var s = start(2);
        var p = s.member(1);
        s.round = 3;
        var shield = equip(p, "elixir_battle_shield", null);
        engine.submit(s, 1, shield, 110);
        engine.submit(s, 2, HIT, 115);
        assertThat(p.buffs).singleElement().satisfies(b -> {
            assertThat(b.shield).isEqualTo(220);
            assertThat(b.reduction).isEqualTo(.15);
            assertThat(b.until).isEqualTo(4);
        });
        assertThat(s.member(2).buffs).isEmpty();
        assertThatThrownBy(() -> engine.submit(s, 1, shield, 120)).hasMessageContaining("冷却");
        engine.timeout(s, s.roundDeadlineAt);
        assertThat(p.buffs).isEmpty();
        assertThat(p.hp).isEqualTo(p.maxHp);
    }

    @ParameterizedTest
    @CsvSource({"elixir_hp_large,2380,0", "elixir_hp_supreme,3900,0",
            "elixir_mp_large,0,2120", "elixir_mp_supreme,0,3200"})
    void highTierPotionsRestoreOnlyTheirConfiguredVital(String code, int hp, int mp) throws Exception {
        var s = start(2);
        s.round = 3;
        var p = s.member(1);
        p.maxMp = p.maxHp = 5000;
        p.mp = p.hp = 100;
        p.spiritRoot = "EARTH";
        var potion = equip(p, code, null);
        engine.submit(s, 1, potion, 110);
        engine.submit(s, 2, HIT, 115);
        assertThat(p.hp).isEqualTo(100 + hp);
        assertThat(p.mp).isEqualTo(100 + mp);
        assertThat(p.items.getFirst().quantity).isOne();
        assertThat(p.items.getFirst().availableRound).isEqualTo(5);
    }

    @Test
    void raidAttackAppliesDefensePenetrationAndWaterRestoresBothVitals() throws Exception {
        var s = start(2);
        s.round = 3;
        var p = s.member(1);
        p.spiritRoot = "METAL";
        var ally = s.member(2);
        ally.spiritRoot = "WATER";
        ally.hp = 500;
        engine.submit(s, 1, equip(p, "skill_metal_sword_array", null), 110);
        engine.submit(s, 2, equip(ally, "skill_water_mirror", null), 115);
        assertThat(p.damage).isEqualTo((int) Math.round(60 * 2.15 * 1.12 - s.boss.config.at("/baseStats/def").asDouble() * .4));
        assertThat(ally.hp).isEqualTo(615);
        assertThat(ally.mp).isEqualTo(85);
    }

    @Test
    void woodVineBloomHealsLowestHealthLivingRaidMember() throws Exception {
        var s = start(4);
        s.round = 3;
        s.member(4).hp = 0;
        var p = s.member(1);
        p.hp = 150;
        p.spiritRoot = "WOOD";
        s.member(2).hp = 700;
        s.member(3).hp = 300;
        var skill = equip(p, "skill_wood_vine_bloom", null);

        engine.submit(s, 1, skill, 110);
        engine.submit(s, 2, HIT, 115);
        engine.submit(s, 3, HIT, 120);

        assertThat(p.hp).isEqualTo(150);
        assertThat(p.healing).isEqualTo(207);
        assertThat(s.member(4).hp).isZero();
        assertThat(s.member(2).hp).isEqualTo(700);
        assertThat(s.member(3).hp).isEqualTo(507);
    }

    @ParameterizedTest
    @CsvSource({"2,2400", "3,3360", "4,4320"})
    void scalesHealthAndFillsOnlyMissingOrdersAtDeadline(int size, int hp) throws Exception {
        var s = start(size);
        assertThat(s.boss.maxHp).isEqualTo(hp);
        assertThat(s.roundDeadlineAt).isEqualTo(25100);
        s.member(1).mp = 0;
        engine.submit(s, 1, DEFEND, 200);
        var restored = json.readValue(json.writeValueAsBytes(s), SecretRaidSession.class);
        assertThatThrownBy(() -> engine.submit(restored, 1, HIT, 300))
                .isInstanceOf(BusinessException.class);
        engine.timeout(restored, 25099);
        assertThat(restored.round).isOne();
        engine.timeout(restored, 25100);
        assertThat(restored.round).isEqualTo(2);
        assertThat(restored.member(1).mp).isEqualTo(10);
        assertThat(restored.boss.hp).isEqualTo(hp - 50 * (size - 1));
        assertThat(restored.roundLogs.stream().filter(l -> l.contains("自动普攻"))).hasSize(size - 1);
        assertThat(restored.commands).isEmpty();
    }

    @Test
    void finalOrderAdvancesImmediatelyAndTelegraphLastsAFullTurn() throws Exception {
        var s = start(2);
        s.boss.hp = 1640;
        engine.submit(s, 1, HIT, 110);
        engine.submit(s, 2, HIT, 120);
        assertThat(s.boss.phase).isOne();
        assertThat(s.roundDeadlineAt).isEqualTo(25120);
        s.boss.hp = 840;
        engine.timeout(s, s.roundDeadlineAt);
        assertThat(s.boss.phase).isEqualTo(2);
        assertThat(s.telegraph).contains("万剑归宗");
        engine.submit(s, 1, DEFEND, s.roundDeadlineAt - 1);
        assertThat(s.telegraph).isNotNull();
        engine.timeout(s, s.roundDeadlineAt);
        assertThat(s.effects).contains("vfx_boss_ten_thousand_swords");
        assertThat(s.telegraph).isNull();
        assertThat(s.member(1).hp).isGreaterThan(s.member(2).hp);
    }

    @Test
    void lotusHealsSurvivorsAndRevivesOnlyOneWithoutGivingAnExtraTurn() throws Exception {
        var s = start(3);
        s.round = 3; // The boss charges instead of attacking.
        var p = s.member(1);
        p.hp = 300;
        s.member(2).hp = s.member(3).hp = 0;
        var rain = equip(p, "skill_lotus_rain", null);
        assertThatThrownBy(() -> engine.submit(s, 2, HIT, 110))
                .isInstanceOf(BusinessException.class);
        engine.submit(s, 1, rain, 120);
        assertThat(p.hp).isEqualTo(608);
        assertThat(p.mp).isEqualTo(66);
        assertThat(p.healing).isEqualTo(583);
        assertThat(s.member(2).hp).isEqualTo(275);
        assertThat(s.member(2).revived).isTrue();
        assertThat(s.member(3).alive()).isFalse();
        assertThat(s.boss.hp).isEqualTo(s.boss.maxHp);
        assertThatThrownBy(() -> engine.submit(s, 1, rain, 140))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void dualRecoveryRestoresOnlyTheOwnerAndTracksHealing() throws Exception {
        var s = start(2);
        var p = s.member(1);
        var dose = equip(p, "elixir_dual_small", null);
        assertThatThrownBy(() -> engine.submit(s, 1, dose, 110)).hasMessageContaining("气血与灵力已满");
        p.hp = 100;
        p.mp = 0;
        engine.submit(s, 1, dose, 111);
        engine.submit(s, 2, HIT, 115);
        assertThat(p.healing).isEqualTo(275);
        assertThat(p.mp).isEqualTo(71);
        assertThat(p.items.getFirst().quantity).isOne();
        assertThatThrownBy(() -> engine.submit(s, 1, dose, 120)).hasMessageContaining("冷却");
    }

    @Test
    void dualRecoveryOmitsSpiritLogWhenManaWasAlreadyFull() throws Exception {
        var s = start(2);
        var p = s.member(1);
        p.hp = 100;
        var dose = equip(p, "elixir_dual_small", null);

        engine.submit(s, 1, dose, 110);
        engine.submit(s, 2, HIT, 115);

        assertThat(p.hp).isGreaterThan(100);
        assertThat(p.mp).isEqualTo(p.maxMp);
        assertThat(s.roundLogs).noneMatch(line -> line.contains("恢复灵力 +0"));
    }

    @Test
    void supremeReviveRescuesOrHealsOneAlly() throws Exception {
        for (boolean down : List.of(true, false)) {
            var s = start(3);
            s.round = 3;
            s.member(2).hp = down ? 0 : 100;
            var dose = equip(s.member(1), "elixir_revive_supreme", 2L);
            engine.submit(s, 1, dose, 110);
            if (!down) engine.submit(s, 2, HIT, 115);
            engine.submit(s, 3, HIT, 120);
            assertThat(s.member(1).healing).isEqualTo(down ? 700 : 650);
            assertThat(s.member(2).revived).isEqualTo(down);
        }
    }

    @Test
    void dewPrioritizesDownedAlliesAndEnforcesBothReviveAndItemLimits() throws Exception {
        var s = start(3);
        s.round = 3;
        s.member(2).hp = 0;
        var dew = equip(s.member(1), "elixir_revive_dew", 2L);
        var other = equip(s.member(3), "elixir_revive_dew", 2L);
        assertThatThrownBy(
                        () ->
                                engine.submit(
                                        s, 3, new Action("ITEM", null, other.itemCode(), 1L), 110))
                .isInstanceOf(BusinessException.class);
        engine.submit(s, 1, dew, 120);
        engine.submit(s, 3, HIT, 125);
        assertThat(s.member(2).hp).isEqualTo(450);
        assertThat(s.member(2).revived).isTrue();
        assertThat(s.snapshot(3, 130).members().getFirst().items()).isEmpty();
        assertThatThrownBy(() -> engine.submit(s, 1, dew, 140))
                .isInstanceOf(BusinessException.class);
        s.member(2).hp = 0;
        assertThatThrownBy(() -> engine.submit(s, 3, other, 150))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void targetedHealingAndIceShieldCountOnlyEffectiveHealingAndAbsorptionForAllies()
            throws Exception {
        var s = start(2);
        var p = s.member(1);
        p.spiritRoot = "ICE";
        s.member(2).hp = 900;
        engine.submit(s, 1, equip(p, "skill_xuanwu_array", null), 120);
        engine.submit(s, 2, equip(s.member(2), "skill_talisman_heal", 2L), 130);
        assertThat(s.member(2).healing).isEqualTo(100);
        assertThat(s.member(2).hp).isEqualTo(1000);
        assertThat(p.absorbed).isEqualTo(39);
        assertThat(s.member(2).buffs.getFirst().shield).isEqualTo(202 - 39);
        engine.timeout(s, s.roundDeadlineAt);
        assertThat(p.absorbed).isEqualTo(39);
        assertThat(p.buffs).noneMatch(b -> b.shield > 0 || b.reduction > 0);
    }

    @Test
    void wipeEjectsAllWithTenPercentAndNoRewards() throws Exception {
        var s = start(2);
        s.members.forEach(p -> p.hp = 1);
        s.telegraph = "万剑归宗";
        engine.timeout(s, s.roundDeadlineAt);
        assertThat(s.status).isEqualTo("DEFEAT");
        assertThat(s.members).allMatch(p -> p.hp == 100);
        assertThat(s.rewards).isEmpty();
        assertThat(s.scores).noneMatch(Score::mvp);
    }

    @Test
    void supportCanEarnMvpWithPrivateIndependentLootAndTwentyPercentBonus() throws Exception {
        var s = start(2);
        s.boss.hp = 50;
        s.member(2).healing = 40;
        s.member(2).absorbed = 3;
        rolls.addAll(List.of(.99, .01, .99, .99, .99, .99, .01, .99, .99));
        engine.submit(s, 1, HIT, 110);
        engine.submit(s, 2, DEFEND, 115);
        assertThat(s.status).isEqualTo("VICTORY");
        assertThat(s.scores.getFirst().contribution()).isEqualTo(51);
        assertThat(s.scores.getFirst().mvp()).isTrue();
        var mvp = s.snapshot(2, 120).settlement().reward();
        var ally = s.snapshot(1, 120).settlement().reward();
        assertThat(mvp.exp()).isEqualTo(900);
        assertThat(mvp.spiritStones()).isEqualTo(144);
        assertThat(ally.exp()).isEqualTo(750);
        assertThat(ally.spiritStones()).isEqualTo(120);
        assertThat(mvp.drops())
                .extracting(Drop::itemCode)
                .containsExactly("book_lotus_rain", "mat_thunder_wood", "book_metal_sword_array");
        assertThat(ally.drops())
                .extracting(Drop::itemCode)
                .containsExactly("mat_thunder_wood");
    }
}
