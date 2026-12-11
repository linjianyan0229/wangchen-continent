package com.wangchen.idle;

import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class StaminaRecoveryTest {
    private static final Instant START = Instant.parse("2026-12-10T00:00:00.123456Z");

    @Test
    void keepsRemainderAcrossRepeatedRecovery() {
        var first = StaminaRecovery.recover(40, 100, START, START.plusSeconds(650));
        assertThat(first.stamina()).isEqualTo(42);
        assertThat(first.updatedAt()).isEqualTo(START.plusSeconds(600));

        var second = StaminaRecovery.recover(first.stamina(), 100, first.updatedAt(),
                START.plusSeconds(899));
        assertThat(second).isEqualTo(first);
        var third = StaminaRecovery.recover(second.stamina(), 100, second.updatedAt(),
                START.plusSeconds(900));
        assertThat(third.stamina()).isEqualTo(43);
        assertThat(third.updatedAt()).isEqualTo(START.plusSeconds(900));
    }

    @Test
    void waitsForTheFullThreeHundredSeconds() {
        assertThat(StaminaRecovery.recover(0, 100, START, START.plusSeconds(300).minusNanos(1)))
                .isEqualTo(new StaminaRecovery.Recovery(0, START));
        assertThat(StaminaRecovery.recover(0, 100, START, START.plusSeconds(300)))
                .isEqualTo(new StaminaRecovery.Recovery(1, START.plusSeconds(300)));
    }

    @Test
    void clampsToMaximumAndDiscardsTimeSpentFull() {
        Instant now = START.plusSeconds(10_000);
        var filled = StaminaRecovery.recover(99, 100, START, now);
        assertThat(filled).isEqualTo(new StaminaRecovery.Recovery(100, now));
        var stillFull = StaminaRecovery.recover(100, 100, START, now);
        assertThat(stillFull).isEqualTo(filled);
        assertThat(StaminaRecovery.recover(95, 100, filled.updatedAt(), now.plusSeconds(299)))
                .isEqualTo(new StaminaRecovery.Recovery(95, now));
    }

    @Test
    void clockRollbackCannotMoveRecoveryTimeBackward() {
        assertThat(StaminaRecovery.recover(40, 100, START, START.minusSeconds(1)))
                .isEqualTo(new StaminaRecovery.Recovery(40, START));
    }
}
