package com.wangchen.alchemy;

import java.util.concurrent.ThreadLocalRandom;
import org.springframework.stereotype.Component;

@Component
class AlchemyRoll {
    boolean hit(int percent) { return ThreadLocalRandom.current().nextInt(100) < percent; }
}
