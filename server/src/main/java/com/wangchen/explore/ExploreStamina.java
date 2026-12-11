package com.wangchen.explore;

import com.wangchen.idle.StaminaRecovery;
import java.time.Instant;

/** The timestamp tracks the unconsumed fraction of the recovery interval. */
record ExploreStamina(int value, int maximum, Instant updatedAt, long recoverySeconds) {
    static final long RECOVERY_SECONDS = StaminaRecovery.SECONDS_PER_POINT;

    static ExploreStamina recover(int value, int maximum, Instant updatedAt, Instant now) {
        return recover(value, maximum, updatedAt, now, RECOVERY_SECONDS);
    }

    static ExploreStamina recover(int value, int maximum, Instant updatedAt, Instant now, long recoverySeconds) {
        var recovered = StaminaRecovery.recover(value, maximum, updatedAt, now, recoverySeconds);
        return new ExploreStamina(recovered.stamina(), maximum, recovered.updatedAt(), recoverySeconds);
    }

    Instant nextRecoveryAt() {
        return value < maximum ? updatedAt.plusSeconds(recoverySeconds) : null;
    }
}
