package com.wangchen.idle;

import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class StaminaRecoveryTest {
    private static final Instant START = Instant.parse("2026-12-10T00:00:00.123456Z");

    @Test
    void keepsRemainderAcrossRepeatedRecovery() {
        var first = StaminaRecovery.recover(40, 100, START, START.plusSeconds(26));
        assertThat(first.stamina()).isEqualTo(42);
        assertThat(first.updatedAt()).isEqualTo(START.plusSeconds(24));

        var second = StaminaRecovery.recover(first.stamina(), 100, first.updatedAt(),
                START.plusSeconds(36).minusNanos(1));
        assertThat(second).isEqualTo(first);
        var third = StaminaRecovery.recover(second.stamina(), 100, second.updatedAt(),
                START.plusSeconds(36));
        assertThat(third.stamina()).isEqualTo(43);
        assertThat(third.updatedAt()).isEqualTo(START.plusSeconds(36));
    }

    @Test
    void waitsForTwelveSecondsAndRecoversFivePointsPerMinute() {
        assertThat(StaminaRecovery.recover(0, 100, START, START.plusSeconds(11)))
                .isEqualTo(new StaminaRecovery.Recovery(0, START));
        assertThat(StaminaRecovery.recover(0, 100, START, START.plusSeconds(12).minusNanos(1)))
                .isEqualTo(new StaminaRecovery.Recovery(0, START));
        assertThat(StaminaRecovery.recover(0, 100, START, START.plusSeconds(12)))
                .isEqualTo(new StaminaRecovery.Recovery(1, START.plusSeconds(12)));
        assertThat(StaminaRecovery.recover(0, 100, START, START.plusSeconds(60)))
                .isEqualTo(new StaminaRecovery.Recovery(5, START.plusSeconds(60)));
    }

    @Test
    void clampsToMaximumAndDiscardsTimeSpentFull() {
        Instant now = START.plusSeconds(10_000);
        var filled = StaminaRecovery.recover(99, 100, START, now);
        assertThat(filled).isEqualTo(new StaminaRecovery.Recovery(100, now));
        var stillFull = StaminaRecovery.recover(100, 100, START, now);
        assertThat(stillFull).isEqualTo(filled);
        assertThat(StaminaRecovery.recover(95, 100, filled.updatedAt(), now.plusSeconds(11)))
                .isEqualTo(new StaminaRecovery.Recovery(95, now));
    }

    @Test
    void clockRollbackCannotMoveRecoveryTimeBackward() {
        assertThat(StaminaRecovery.recover(40, 100, START, START.minusSeconds(1)))
                .isEqualTo(new StaminaRecovery.Recovery(40, START));
    }

    @Test
    void configurableIntervalIsValidatedAndPreservesRemainder() {
        var settings = new StaminaSettings(7);
        assertThat(settings.recoverySeconds()).isEqualTo(7);
        assertThat(settings.recover(10, 100, START, START.plusSeconds(16)))
                .isEqualTo(new StaminaRecovery.Recovery(12, START.plusSeconds(14)));
        assertThatThrownBy(() -> new StaminaSettings(0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> StaminaRecovery.recover(10, 100, START, START, -1))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
