package com.wangchen.battle;

import java.util.concurrent.ThreadLocalRandom;
import org.springframework.stereotype.Component;

@Component
public class BattleRoll {
    public double random() { return ThreadLocalRandom.current().nextDouble(); }

    static double fleeChance(double base, int playerSpd, int enemySpd) {
        return Math.clamp(base + ((long) playerSpd - enemySpd) * .02, .35, .95);
    }

    static double dodgeChance(int attackerSpd, int defenderSpd) {
        return Math.clamp(.03 + ((long) defenderSpd - attackerSpd) * .012, .03, .25);
    }

    static double critChance(int attackerSpd, int defenderSpd) {
        return Math.clamp(.05 + ((long) attackerSpd - defenderSpd) * .005, .05, .20);
    }

    public long between(long minimum, long maximum) {
        if (minimum < 0 || maximum < minimum) throw new IllegalArgumentException("Invalid reward interval");
        if (minimum == maximum) return minimum;
        if (maximum == Long.MAX_VALUE) return minimum == 0
                ? ThreadLocalRandom.current().nextLong() >>> 1
                : ThreadLocalRandom.current().nextLong(minimum - 1, maximum) + 1;
        return ThreadLocalRandom.current().nextLong(minimum, maximum + 1);
    }
}
