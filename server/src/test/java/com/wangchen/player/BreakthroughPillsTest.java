package com.wangchen.player;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wangchen.gamedata.GameDataRegistry;
import java.math.BigDecimal;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.core.io.DefaultResourceLoader;

import static org.assertj.core.api.Assertions.assertThat;

class BreakthroughPillsTest {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final GameDataRegistry DATA = new GameDataRegistry(JSON, new DefaultResourceLoader());

    @BeforeAll
    static void loadGameData() { DATA.initialize(); }

    @ParameterizedTest
    @CsvSource({
            "elixir_breakthrough,1,6,.20,9,.10,0",
            "elixir_bt_zhuji,1,6,.22,8,.10,0",
            "elixir_bt_jindan,2,9,.24,12,.12,0",
            "elixir_yuanying,2,9,.22,12,.10,0",
            "elixir_huashen,3,12,.20,15,.10,0",
            "elixir_dujie,4,15,.25,20,.10,0",
            "elixir_bt_lianxu,4,16,.26,20,.12,0",
            "elixir_breakthrough_supreme,5,15,.30,20,.18,.08",
            "elixir_dujie_ascend,6,20,.24,23,.12,.12",
            "elixir_bt_dacheng,6,20,.26,23,.14,.14",
            "elixir_bt_zhenxian,7,22,.28,23,.18,.18",
            "elixir_feisheng_supreme,7,23,.28,23,.28,.28",
            "elixir_bt_jinxian,7,23,.30,23,.30,.30"
    })
    void eachPillDecaysAtTheDesignedRealmBoundaries(String code, int tier, int firstLimit, String first,
                                                   int secondLimit, String second, String last) {
        assertThat(DATA.require("items", code).path("breakthroughTier").asInt()).isEqualTo(tier);
        for (int order = 1; order <= 23; order++) {
            assertThat(BreakthroughPills.bonus(code, order)).as("%s at order %s", code, order)
                    .isEqualByComparingTo(order <= firstLimit ? first : order <= secondLimit ? second : last);
        }
    }

    @ParameterizedTest
    @CsvSource({"3,1.00", "4,.90", "14,.90", "15,.85", "23,.85"})
    void finalRateCeilingChangesAtTheTierBoundaries(int order, String expected) {
        var realm = JSON.createObjectNode().put("order", order).put("breakthroughRate", .8).put("pillBonusCap", .5);
        assertThat(BreakthroughPills.rate(realm, "elixir_feisheng_supreme", 2)).isEqualByComparingTo(expected);
    }

    @ParameterizedTest
    @CsvSource({
            "LIANQI_1,elixir_breakthrough,1,1.00",
            "LIANQI_4,elixir_breakthrough,2,.90",
            "HUASHEN_2,elixir_breakthrough_supreme,1,.40",
            "DUJIE_1,elixir_dujie_ascend,2,.46",
            "YUANYING_1,elixir_breakthrough,100,.32",
            "ZHENXIAN_2,elixir_feisheng_supreme,1,.27"
    })
    void liveRealmRatesRespectBothCaps(String realm, String code, int count, String expected) {
        assertThat(BreakthroughPills.rate(DATA.require("realms", realm), code, count)).isEqualByComparingTo(expected);
    }

    @Test
    void goldenImmortalRatesShowThePartialThirdDoseWithoutInventory() {
        var preview = preview("JINXIAN_1", "elixir_breakthrough_supreme", 0, true);
        assertThat(preview.available()).isTrue();
        assertThat(preview.unavailableReason()).isEqualTo(BreakthroughPills.UnavailableReason.OUT_OF_STOCK);
        assertThat(preview.effectivePills()).isEqualTo(3);
        assertThat(preview.maxPills()).isZero();
        assertThat(preview.rates()).usingElementComparator(BigDecimal::compareTo)
                .containsExactly(new BigDecimal(".08"), new BigDecimal(".16"), new BigDecimal(".24"), new BigDecimal(".26"));
        assertThat(preview.firstDoseBonus()).isEqualByComparingTo(".08");
        assertThat(preview.effectiveBonusCap()).isEqualByComparingTo(".18");
        assertThat(preview.shieldMaxHpRatio()).isZero();
    }

    @ParameterizedTest
    @CsvSource({"LIANQI_1,elixir_dujie,REALM_TOO_LOW", "ZHENXIAN_1,elixir_dujie,INEFFECTIVE",
            "FEISHENG_1,elixir_feisheng_supreme,HIGHEST_REALM"})
    void unavailablePillsAreNotSelectableEvenInStock(String realm, String code, BreakthroughPills.UnavailableReason reason) {
        var preview = preview(realm, code, 5, !realm.equals("FEISHENG_1"));
        assertThat(preview.available()).isFalse();
        assertThat(preview.unavailableReason()).isEqualTo(reason);
        assertThat(preview.effectivePills()).isZero();
        assertThat(preview.maxPills()).isZero();
        assertThat(preview.rates()).hasSize(1);
        assertThat(preview.shieldMaxHpRatio()).isZero();
    }

    @Test
    void distinctCapsAndGateShieldsShareTheDoseLimit() {
        var basic = preview("LIANQI_1", "elixir_breakthrough", 5, true);
        assertThat(basic.maxPills()).isEqualTo(1);
        assertThat(basic.firstDoseBonus()).isEqualByComparingTo(".08");
        var supreme = preview("HUASHEN_2", "elixir_breakthrough_supreme", 5, true);
        assertThat(supreme.maxPills()).isEqualTo(1);
        assertThat(supreme.firstDoseBonus()).isEqualByComparingTo(".22");
        assertThat(supreme.shieldMaxHpRatio()).isEqualByComparingTo(".25");
        assertThat(preview("HUASHEN_2", "elixir_dujie", 5, true).shieldMaxHpRatio()).isEqualByComparingTo(".20");
        JsonNode capped = JSON.createObjectNode().put("order", 1).put("breakthroughRate", 1).put("pillBonusCap", .2);
        var noMore = BreakthroughPills.preview(capped, DATA.require("items", basic.code()), basic.code(), 5, true);
        assertThat(noMore.unavailableReason()).isEqualTo(BreakthroughPills.UnavailableReason.RATE_CAPPED);
        assertThat(noMore.maxPills()).isZero();
    }

    private static BreakthroughPills.Preview preview(String realm, String code, long owned, boolean hasNext) {
        return BreakthroughPills.preview(DATA.require("realms", realm), DATA.require("items", code), code, owned, hasNext);
    }
}
