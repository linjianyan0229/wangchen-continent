package com.wangchen.player;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.wangchen.gamedata.GameDataRegistry;
import java.util.List;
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
            "elixir_breakthrough,.20,.10,0,0,0,0",
            "elixir_yuanying,.22,.22,.10,0,0,0",
            "elixir_huashen,.20,.20,.20,.10,0,0",
            "elixir_dujie,.25,.25,.25,.25,.10,0",
            "elixir_breakthrough_supreme,.30,.30,.30,.30,.18,.08",
            "elixir_dujie_ascend,.24,.24,.24,.24,.24,.12",
            "elixir_feisheng_supreme,.28,.28,.28,.28,.28,.28"
    })
    void eachOfTheSevenPillsDecaysAtTheDesignedRealmBoundaries(String code, String first, String second,
                                                               String third, String fourth, String fifth, String sixth) {
        List<String> bonuses = List.of(first, second, third, fourth, fifth, sixth);
        int[] limits = {6, 9, 12, 15, 20, 23};
        for (int tier = 0, order = 1; tier < limits.length; tier++) {
            for (; order <= limits[tier]; order++) {
                assertThat(BreakthroughPills.bonus(code, order)).as("%s at order %s", code, order)
                        .isEqualByComparingTo(bonuses.get(tier));
            }
        }
        assertThat(DATA.require("items", code).path("breakthroughTier").asInt())
                .isEqualTo(BreakthroughPills.CODES.indexOf(code) + 1);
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
}
