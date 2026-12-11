package com.wangchen.idle;

import java.time.Duration;
import java.time.Instant;

/** Pure lazy recovery; callers must persist the result under their player lock. */
public final class StaminaRecovery {
    public static final long SECONDS_PER_POINT = 12;

    private StaminaRecovery() { }

    public static Recovery recover(int stamina, int maximum, Instant updatedAt, Instant now) {
        return recover(stamina, maximum, updatedAt, now, SECONDS_PER_POINT);
    }

    public static Recovery recover(int stamina, int maximum, Instant updatedAt, Instant now, long secondsPerPoint) {
        if (secondsPerPoint <= 0) throw new IllegalArgumentException("精力恢复间隔必须为正整数");
        if (!now.isAfter(updatedAt)) {
            return new Recovery(stamina, updatedAt);
        }
        if (stamina >= maximum) {
            // Time spent full cannot be banked for the next stamina consumption.
            return new Recovery(maximum, now);
        }
        long points = Duration.between(updatedAt, now).getSeconds() / secondsPerPoint;
        int recovered = stamina + (int) Math.min(points, (long) maximum - stamina);
        // Preserve the incomplete interval while below cap, including nanoseconds.
        Instant nextUpdatedAt = recovered == maximum
                ? now : updatedAt.plusSeconds(points * secondsPerPoint);
        return new Recovery(recovered, nextUpdatedAt);
    }

    public record Recovery(int stamina, Instant updatedAt) { }
}
