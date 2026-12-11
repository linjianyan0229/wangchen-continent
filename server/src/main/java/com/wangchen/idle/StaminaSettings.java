package com.wangchen.idle;

import java.time.Instant;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** Shared by all services that recover stamina or publish its recovery interval. */
@Component
public class StaminaSettings {
    private final long recoverySeconds;

    public StaminaSettings(@Value("${wangchen.game.stamina-recovery-seconds:"
            + StaminaRecovery.SECONDS_PER_POINT + "}") long recoverySeconds) {
        if (recoverySeconds <= 0) throw new IllegalArgumentException("精力恢复间隔必须为正整数");
        this.recoverySeconds = recoverySeconds;
    }

    public long recoverySeconds() { return recoverySeconds; }

    public StaminaRecovery.Recovery recover(int stamina, int maximum, Instant updatedAt, Instant now) {
        return StaminaRecovery.recover(stamina, maximum, updatedAt, now, recoverySeconds);
    }
}
