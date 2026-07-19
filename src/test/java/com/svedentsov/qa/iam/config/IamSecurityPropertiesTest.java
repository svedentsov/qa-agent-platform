package com.svedentsov.qa.iam.config;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class IamSecurityPropertiesTest {

    @Test
    void securityDefaultsMatchTheApprovedSessionPolicy() {
        IamSecurityProperties properties = new IamSecurityProperties();

        assertThat(properties.getAbsoluteSessionTimeout()).isEqualTo(Duration.ofHours(8));
        assertThat(properties.getAuthorizationLease()).isEqualTo(Duration.ofSeconds(30));
        assertThat(properties.getTemporaryCredentialTtl()).isEqualTo(Duration.ofHours(24));
        assertThat(properties.getAudit().getRetentionDays()).isEqualTo(365);
    }

    @Test
    void rejectsAuthorizationLeaseOutsideTheRevocationSla() {
        IamSecurityProperties properties = new IamSecurityProperties();

        assertThatThrownBy(() -> properties.setAuthorizationLease(Duration.ofSeconds(31)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("must not exceed 30 seconds");
    }

    @Test
    void applicationConfigurationDoesNotOverrideTheApprovedAbsoluteTimeout() throws Exception {
        String application = Files.readString(Path.of("src/main/resources/application.yml"));

        assertThat(application)
                .contains("absolute-session-timeout: ${APP_SECURITY_IAM_ABSOLUTE_SESSION_TIMEOUT:8h}")
                .doesNotContain("APP_SECURITY_IAM_ABSOLUTE_SESSION_TIMEOUT:12h");
    }
}
