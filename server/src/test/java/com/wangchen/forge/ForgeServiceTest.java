package com.wangchen.forge;

import static org.assertj.core.api.Assertions.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wangchen.common.BusinessException;
import com.wangchen.gamedata.GameDataRegistry;
import com.wangchen.item.EquipmentAffixGenerator;
import com.wangchen.player.PlayerStatCalculator;

import org.junit.jupiter.api.Test;
import org.springframework.core.io.DefaultResourceLoader;

class ForgeServiceTest {
    private final ObjectMapper json = new ObjectMapper();
    private final ForgeService forge = new ForgeService(null, null, json, null, null, null, null);
    private final JsonNode gear;

    ForgeServiceTest() {
        var data = new GameDataRegistry(json, new DefaultResourceLoader());
        data.initialize();
        gear = data.require("items", "equip_chaos_bell");
    }

    @Test
    void failuresKeepLevelAndReachGuaranteeAtEveryTier() {
        var extra = new EquipmentAffixGenerator(json).initialize(gear, null);
        int[] rates = {100, 90, 80, 70, 60, 50, 42, 34, 26, 20, 16, 12};
        int[] stones = {40, 70, 110, 180, 260, 380, 550, 780, 1100, 1550, 2100, 2800};
        for (int n = 1; n <= 12; n++) {
            int gain = n >= 10 ? 14 + 2 * (n - 10) : n > 6 ? 12 : 10;
            assertThat(ForgeService.enhanceCost(gear, n).spiritStones())
                    .isEqualTo(Math.round(stones[n - 1] * 2.2));
            for (int bonus = 0; rates[n - 1] + bonus < 100; bonus += gain) {
                assertThat(forge.attempt(gear, extra, 99)).isFalse();
                assertThat(extra.path("enhanceLevel").asInt()).isEqualTo(n - 1);
                assertThat(extra.path("enhanceBlessing").asInt()).isEqualTo(bonus + gain);
            }
            assertThat(forge.attempt(gear, extra, 99)).isTrue();
            assertThat(extra.path("enhanceLevel").asInt()).isEqualTo(n);
            assertThat(extra.path("enhanceBlessing").asInt()).isZero();
            assertThat(extra.path("affixes").size()).isEqualTo(n < 6 ? 1 : 2);
        }
        assertThatThrownBy(() -> forge.attempt(gear, extra, 0))
                .isInstanceOf(BusinessException.class);
        assertThat(ForgeService.enhanceCost(gear, 9).materials())
                .containsEntry("mat_chaos_crystal", 2)
                .containsEntry("mat_star_sand", 4);
    }

    @Test
    void midTierMaterialsFollowTheTargetLevel() {
        for (int i = 0; i < 2; i++) {
            assertThat(ForgeService.enhanceCost(gear, 4 + i).materials()).hasSize(2)
                    .containsEntry("mat_thunder_wood", 2 + i).containsEntry("mat_jade_marrow", 1 + i);
            assertThat(ForgeService.enhanceCost(gear, 6 + i).materials()).hasSize(2)
                    .containsEntry("mat_star_sand", 2 + i).containsEntry("mat_frost_lotus", 1 + i);
            assertThat(ForgeService.enhanceCost(gear, 8 + i).materials()).hasSize(3)
                    .containsEntry("mat_star_sand", 3 + i).containsEntry("mat_chaos_crystal", 1 + i)
                    .containsEntry("mat_phoenix_feather", 1 + i);
        }
    }

    @Test
    void previewPreservesEachLockAndRequiresSeparateConfirmation() {
        var extra = new EquipmentAffixGenerator(json).initialize(gear, null).put("enhanceLevel", 5);
        assertThatThrownBy(() -> forge.preview(gear, extra, 0))
                .isInstanceOf(BusinessException.class);
        forge.attempt(gear, extra, 0);
        for (int i = 0; i < 2; i++) {
            JsonNode before = extra.path("affixes").deepCopy();
            var pending = forge.preview(gear, extra, i);
            assertThat(extra.path("affixes")).isEqualTo(before);
            assertThat(pending.get(i)).isEqualTo(before.get(i));
            assertThat(pending.at("/0/code")).isNotEqualTo(pending.at("/1/code"));
            assertThatThrownBy(() -> forge.preview(gear, extra, null))
                    .isInstanceOf(BusinessException.class);
            assertThatThrownBy(() -> forge.attempt(gear, extra, 0))
                    .isInstanceOf(BusinessException.class);
            ForgeService.apply(extra, i == 1);
            assertThat(extra.path("affixes")).isEqualTo(i == 1 ? pending : before);
            assertThatThrownBy(() -> ForgeService.apply(extra, true))
                    .isInstanceOf(BusinessException.class);
        }
        assertThat(ForgeService.reforgeCost(gear, true).materials())
                .containsEntry("mat_reforge_stone", 3)
                .containsEntry("mat_chaos_crystal", 1);
    }

    @Test
    void scalesOnlyNonzeroBaseStatsWithPerLevelMinimum() {
        assertThat(PlayerStatCalculator.enhancedBase(0, 9)).isZero();
        assertThat(PlayerStatCalculator.enhancedBase(2, 6)).isEqualTo(8);
        assertThat(PlayerStatCalculator.enhancedBase(100, 9)).isEqualTo(172);
        assertThat(PlayerStatCalculator.enhancedBase(100, 12)).isEqualTo(196);
        assertThat(PlayerStatCalculator.enhancedBase(61, 3)).isEqualTo(76);
    }
}
