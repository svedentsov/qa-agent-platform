package com.svedentsov.qa.shared.security.auth;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;

class AuthAuditLoggerNonWebWiringTest {

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withUserConfiguration(AuthAuditLogger.class);

    @Test
    void staysOutOfTheWeblessEmergencyRecoveryContext() {
        contextRunner.run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context).doesNotHaveBean(AuthAuditLogger.class);
        });
    }
}
