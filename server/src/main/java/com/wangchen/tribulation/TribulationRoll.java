package com.wangchen.tribulation;

import java.security.SecureRandom;
import org.springframework.stereotype.Component;

/** Injectable randomness keeps lightning damage deterministic in tests. */
@Component
public class TribulationRoll {
    private final SecureRandom random = new SecureRandom();

    public double nextDouble() {
        return random.nextDouble();
    }
}
