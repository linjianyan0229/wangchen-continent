package com.wangchen.idle;

import java.time.Duration;
import java.time.Instant;

/** Pure lazy recovery; callers must persist the result under their player lock. */
public final class StaminaRecovery {
    public static final long SECONDS_PER_POINT = 300;

    private StaminaRecovery() { }

    public static Recovery recover(int stamina, int maximum, Instant updatedAt, Instant now) {
        if (!now.isAfter(updatedAt)) {
            return new Recovery(stamina, updatedAt);
        }
        if (stamina >= maximum) {
            // Time spent full cannot be banked for the next stamina consumption.
            return new Recovery(maximum, now);
        }
        long points = Duration.between(updatedAt, now).getSeconds() / SECONDS_PER_POINT;
        int recovered = stamina + (int) Math.min(points, (long) maximum - stamina);
        // Preserve the incomplete interval while below cap, including nanoseconds.
        Instant nextUpdatedAt = recovered == maximum
                ? now : updatedAt.plusSeconds(points * SECONDS_PER_POINT);
        return new Recovery(recovered, nextUpdatedAt);
    }

    public record Recovery(int stamina, Instant updatedAt) { }
}
