package com.wangchen.skill;

import static org.assertj.core.api.Assertions.assertThat;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class CultivationLevelTest {
    @ParameterizedTest
    @CsvSource({"0,1", "14,1", "15,2", "49,2", "50,3", "119,3", "120,4", "2147483647,4"})
    void proficiencyThresholds(int proficiency, int level) {
        assertThat(CultivationLevel.level(proficiency)).isEqualTo(level);
        assertThat(CultivationLevel.percent(level)).isEqualTo(100 + (level - 1) * 8);
    }

    @Test
    void scaleOnlyTheBonusAndClampRank() {
        assertThat(CultivationLevel.percent(0)).isEqualTo(100);
        assertThat(CultivationLevel.percent(5)).isEqualTo(124);
        assertThat(CultivationLevel.scaleBonus(new BigDecimal("0.48"), 4)).isEqualByComparingTo("0.5952");
        assertThat(CultivationLevel.scaleFlat(55, 4)).isEqualTo(68);
        assertThat(CultivationLevel.scaleFlat(520, 4)).isEqualTo(645);
    }
}
