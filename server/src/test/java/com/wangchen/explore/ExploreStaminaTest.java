package com.wangchen.explore;

import java.time.Instant;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ExploreStaminaTest {
    private static final Instant START = Instant.parse("2026-12-10T12:00:00.123456Z");

    @Test
    void recoveryUsesWholeFiveMinuteIntervalsAndPreservesTheRemainder() {
        assertThat(ExploreStamina.recover(10, 100, START, START.plusSeconds(299)).value()).isEqualTo(10);
        ExploreStamina recovered = ExploreStamina.recover(10, 100, START, START.plusSeconds(650));
        assertThat(recovered.value()).isEqualTo(12);
        assertThat(recovered.updatedAt()).isEqualTo(START.plusSeconds(600));
        assertThat(recovered.nextRecoveryAt()).isEqualTo(START.plusSeconds(900));
        assertThat(ExploreStamina.recover(recovered.value(), 100, recovered.updatedAt(),
                START.plusSeconds(900)).value()).isEqualTo(13);
    }

    @Test
    void fullStaminaDiscardsBankedTimeAndCannotImmediatelyRecoverAfterConsumption() {
        Instant now = START.plusSeconds(90_000);
        ExploreStamina full = ExploreStamina.recover(99, 100, START, now);
        assertThat(full.value()).isEqualTo(100);
        assertThat(full.updatedAt()).isEqualTo(now);
        assertThat(full.nextRecoveryAt()).isNull();
        assertThat(ExploreStamina.recover(95, 100, full.updatedAt(), now.plusSeconds(299)).value())
                .isEqualTo(95);
        assertThat(ExploreStamina.recover(100, 100, START, now).updatedAt()).isEqualTo(now);
    }

    @Test
    void clockMovingBackDoesNotMintStaminaOrRewindTheCursor() {
        ExploreStamina recovered = ExploreStamina.recover(8, 100, START, START.minusSeconds(600));
        assertThat(recovered.value()).isEqualTo(8);
        assertThat(recovered.updatedAt()).isEqualTo(START);
    }
}
