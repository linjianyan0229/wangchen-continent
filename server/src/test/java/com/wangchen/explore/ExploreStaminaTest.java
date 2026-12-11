package com.wangchen.explore;

import java.time.Instant;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ExploreStaminaTest {
    private static final Instant START = Instant.parse("2026-12-10T12:00:00.123456Z");

    @Test
    void recoveryUsesTwelveSecondIntervalsAndPreservesTheRemainder() {
        assertThat(ExploreStamina.recover(10, 100, START, START.plusSeconds(11)).value()).isEqualTo(10);
        ExploreStamina recovered = ExploreStamina.recover(10, 100, START, START.plusSeconds(26));
        assertThat(recovered.value()).isEqualTo(12);
        assertThat(recovered.updatedAt()).isEqualTo(START.plusSeconds(24));
        assertThat(recovered.nextRecoveryAt()).isEqualTo(START.plusSeconds(36));
        assertThat(ExploreStamina.recover(recovered.value(), 100, recovered.updatedAt(),
                START.plusSeconds(36)).value()).isEqualTo(13);
        assertThat(ExploreStamina.recover(10, 100, START, START.plusSeconds(60)).value()).isEqualTo(15);
    }

    @Test
    void fullStaminaDiscardsBankedTimeAndCannotImmediatelyRecoverAfterConsumption() {
        Instant now = START.plusSeconds(90_000);
        ExploreStamina full = ExploreStamina.recover(99, 100, START, now);
        assertThat(full.value()).isEqualTo(100);
        assertThat(full.updatedAt()).isEqualTo(now);
        assertThat(full.nextRecoveryAt()).isNull();
        assertThat(ExploreStamina.recover(95, 100, full.updatedAt(), now.plusSeconds(11)).value())
                .isEqualTo(95);
        assertThat(ExploreStamina.recover(100, 100, START, now).updatedAt()).isEqualTo(now);
    }

    @Test
    void clockMovingBackDoesNotMintStaminaOrRewindTheCursor() {
        ExploreStamina recovered = ExploreStamina.recover(8, 100, START, START.minusSeconds(600));
        assertThat(recovered.value()).isEqualTo(8);
        assertThat(recovered.updatedAt()).isEqualTo(START);
    }

    @Test
    void nextRecoveryUsesTheConfiguredInterval() {
        ExploreStamina recovered = ExploreStamina.recover(10, 100, START, START.plusSeconds(16), 7);
        assertThat(recovered.value()).isEqualTo(12);
        assertThat(recovered.updatedAt()).isEqualTo(START.plusSeconds(14));
        assertThat(recovered.nextRecoveryAt()).isEqualTo(START.plusSeconds(21));
    }
}
