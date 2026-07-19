package com.svedentsov.qa.iam.bootstrap;

import com.svedentsov.qa.iam.api.IamSelfController;
import com.svedentsov.qa.iam.config.IamSecurityConfiguration;
import com.svedentsov.qa.iam.security.SessionFreshnessWebFilter;
import com.svedentsov.qa.shared.security.JwtIdentitySecurityConfiguration;
import com.svedentsov.qa.shared.security.SessionIdentitySecurityConfiguration;
import com.svedentsov.qa.shared.security.auth.AuthController;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.security.web.server.SecurityWebFilterChain;

import static org.assertj.core.api.Assertions.assertThat;

class IamOfflineRecoveryWiringTest {

    @Test
    void nonWebRecoveryContextDoesNotCreateBrowserSecurityOrSessionControllers() {
        new ApplicationContextRunner()
                .withUserConfiguration(
                        SessionIdentitySecurityConfiguration.class,
                        JwtIdentitySecurityConfiguration.class,
                        IamSecurityConfiguration.class,
                        AuthController.class,
                        IamSelfController.class
                )
                .withPropertyValues(
                        "app.security.identity.jwt.enabled=false",
                        "app.security.iam.recovery.enabled=true"
                )
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).doesNotHaveBean(SecurityWebFilterChain.class);
                    assertThat(context).doesNotHaveBean(SessionFreshnessWebFilter.class);
                    assertThat(context).doesNotHaveBean(AuthController.class);
                    assertThat(context).doesNotHaveBean(IamSelfController.class);
                });
    }
}

