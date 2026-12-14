package com.wangchen.player;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.wangchen.gamedata.GameDataRegistry;
import org.springframework.core.io.DefaultResourceLoader;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

class BreakthroughPillsTest {
    @Test void tiersDecayAtEveryBoundary() {
        assertThat(BreakthroughPills.bonus("elixir_breakthrough", 6)).isEqualByComparingTo(".20");
        assertThat(BreakthroughPills.bonus("elixir_breakthrough", 7)).isEqualByComparingTo(".10");
        assertThat(BreakthroughPills.bonus("elixir_breakthrough", 10)).isZero();
        assertThat(BreakthroughPills.bonus("elixir_yuanying", 9)).isEqualByComparingTo(".22");
        assertThat(BreakthroughPills.bonus("elixir_yuanying", 10)).isEqualByComparingTo(".10");
        assertThat(BreakthroughPills.bonus("elixir_yuanying", 13)).isZero();
        assertThat(BreakthroughPills.bonus("elixir_huashen", 12)).isEqualByComparingTo(".20");
        assertThat(BreakthroughPills.bonus("elixir_huashen", 13)).isEqualByComparingTo(".10");
        for (int order=1; order<=15; order++) assertThat(BreakthroughPills.bonus("elixir_dujie", order)).isEqualByComparingTo(".25");
    }
    @Test void ratesRespectRealmAndFinalCaps() {
        var data = new GameDataRegistry(new ObjectMapper(), new DefaultResourceLoader()); data.initialize();
        assertThat(BreakthroughPills.rate(data.require("realms", "LIANQI_1"), "elixir_breakthrough", 1)).isEqualByComparingTo("1");
        assertThat(BreakthroughPills.rate(data.require("realms", "LIANQI_4"), "elixir_dujie", 100)).isEqualByComparingTo(".95");
        assertThat(BreakthroughPills.rate(data.require("realms", "HUASHEN_2"), "elixir_dujie", 100)).isEqualByComparingTo(".52");
        assertThat(BreakthroughPills.rate(data.require("realms", "YUANYING_1"), "elixir_breakthrough", 100)).isEqualByComparingTo(".40");
    }
}
