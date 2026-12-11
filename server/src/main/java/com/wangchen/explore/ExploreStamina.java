package com.wangchen.explore;

import java.time.Duration;
import java.time.Instant;

/** The timestamp tracks the unconsumed fraction of the recovery interval. */
record ExploreStamina(int value, int maximum, Instant updatedAt) {
    static final long RECOVERY_SECONDS = 300;

    static ExploreStamina recover(int value, int maximum, Instant updatedAt, Instant now) {
        if (now.isBefore(updatedAt)) {
            return new ExploreStamina(value, maximum, updatedAt);
        }
        // A full bar cannot bank recovery time for the next exploration.
        if (value >= maximum) {
            return new ExploreStamina(maximum, maximum, now);
        }
        long points = Duration.between(updatedAt, now).getSeconds() / RECOVERY_SECONDS;
        if (points >= maximum - value) {
            return new ExploreStamina(maximum, maximum, now);
        }
        return new ExploreStamina(value + (int) points, maximum,
                updatedAt.plusSeconds(points * RECOVERY_SECONDS));
    }

    Instant nextRecoveryAt() {
        return value < maximum ? updatedAt.plusSeconds(RECOVERY_SECONDS) : null;
    }
}
