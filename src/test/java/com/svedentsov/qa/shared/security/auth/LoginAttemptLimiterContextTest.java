package com.svedentsov.qa.shared.security.auth;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;

class LoginAttemptLimiterContextTest {

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withUserConfiguration(LoginAttemptLimiter.class);

    @Test
    void excludesLoginThrottleFromNonWebRecoveryContext() {
        contextRunner.run(context -> assertThat(context)
                .doesNotHaveBean(LoginAttemptLimiter.class));
    }
}
