package com.wangchen.player;

import java.security.SecureRandom;
import org.springframework.stereotype.Component;

/** Injectable randomness keeps success and failure paths deterministic in tests. */
@Component
public class BreakthroughRoll {
    private final SecureRandom random = new SecureRandom();
    public double nextDouble() { return random.nextDouble(); }
}
