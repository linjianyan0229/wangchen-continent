package com.wangchen.skill;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.wangchen.gamedata.GameDataRegistry;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.DefaultResourceLoader;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class CultivationEffectsTest {
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private CultivationEffects effects;

    @BeforeEach
    void setUp() {
        GameDataRegistry registry = new GameDataRegistry(new ObjectMapper(), new DefaultResourceLoader());
        registry.initialize();
        effects = new CultivationEffects(jdbc, registry);
    }

    @Test
    void absentMainUsesOneIncludingUnstubbedJdbcMocks() {
        assertThat(effects.idleExpMultiplier(42L)).isEqualByComparingTo("1");
    }

    @Test
    void readsOnlyTheRequestedPlayersMainAndAddsBonusToOne() {
        when(jdbc.query(anyString(), org.mockito.ArgumentMatchers.<RowMapper<CultivationEffects.Main>>any(), eq(42L)))
                .thenAnswer(invocation -> {
                    assertThat((String) invocation.getArgument(0))
                            .contains("WHERE player_id = ? AND is_main_cultivation = TRUE");
                    return List.of(new CultivationEffects.Main("cult_azure_cloud", 1));
                });
        assertThat(effects.idleExpMultiplier(42L)).isEqualByComparingTo("1.12");
        assertThat(effects.idleExpMultiplier(43L)).isEqualByComparingTo("1");
    }

    @Test
    void basicCultivationAlsoContributesItsConfiguredBonus() {
        when(jdbc.query(anyString(), org.mockito.ArgumentMatchers.<RowMapper<CultivationEffects.Main>>any(), eq(42L)))
                .thenReturn(List.of(new CultivationEffects.Main("cult_basic_breath", 1)));
        assertThat(effects.idleExpMultiplier(42L)).isEqualByComparingTo("1.05");
    }
}
