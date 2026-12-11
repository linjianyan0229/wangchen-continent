package com.wangchen.battle;

import java.util.concurrent.ThreadLocalRandom;
import org.springframework.stereotype.Component;

@Component
public class BattleRoll {
    public double random() { return ThreadLocalRandom.current().nextDouble(); }
    public long between(long minimum, long maximum) {
        if (minimum < 0 || maximum < minimum) throw new IllegalArgumentException("Invalid reward interval");
        if (minimum == maximum) return minimum;
        if (maximum == Long.MAX_VALUE) return minimum == 0
                ? ThreadLocalRandom.current().nextLong() >>> 1
                : ThreadLocalRandom.current().nextLong(minimum - 1, maximum) + 1;
        return ThreadLocalRandom.current().nextLong(minimum, maximum + 1);
    }
}
