package com.wangchen.skill;

import java.math.BigDecimal;

public final class CultivationLevel {
    private CultivationLevel() {}

    public static int level(int proficiency) {
        if (proficiency >= 120) return 4;
        if (proficiency >= 50) return 3;
        return proficiency >= 15 ? 2 : 1;
    }

    public static int percent(int level) {
        return 100 + 8 * (Math.clamp(level, 1, 4) - 1);
    }

    public static BigDecimal scaleBonus(BigDecimal base, int level) {
        return base.multiply(BigDecimal.valueOf(percent(level), 2));
    }

    public static long scaleFlat(long base, int level) {
        return Math.round(base * percent(level) / 100.0);
    }
}
