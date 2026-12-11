package com.wangchen.idle;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;

class StaminaSettingsTest {
    private final ApplicationContextRunner context = new ApplicationContextRunner().withUserConfiguration(StaminaSettings.class);

    @Test
    void defaultsToTwelveAndReadsTheSharedProperty() {
        context.run(app -> assertThat(app.getBean(StaminaSettings.class).recoverySeconds()).isEqualTo(12));
        context.withPropertyValues("wangchen.game.stamina-recovery-seconds=7")
                .run(app -> assertThat(app.getBean(StaminaSettings.class).recoverySeconds()).isEqualTo(7));
    }

    @Test
    void rejectsNonpositiveConfigurationAtStartup() {
        context.withPropertyValues("wangchen.game.stamina-recovery-seconds=0")
                .run(app -> assertThat(app).hasFailed());
    }
}
