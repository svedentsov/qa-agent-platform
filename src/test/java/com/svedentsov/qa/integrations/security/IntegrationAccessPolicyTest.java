package com.svedentsov.qa.integrations.security;

import com.svedentsov.qa.integrations.domain.IntegrationConfig;
import com.svedentsov.qa.shared.security.RequestIdentity;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class IntegrationAccessPolicyTest {

    private final IntegrationAccessPolicy policy = new IntegrationAccessPolicy();

    @Test
    void grantsAdminAndMatchingRoleButDeniesMissingOrMismatchedRoles() {
        IntegrationConfig config = new IntegrationConfig();
        config.setAccessRoles("QA,ROLE_SUPPORT");

        assertThat(policy.canAccess(config, identity("ADMIN"))).isTrue();
        assertThat(policy.canAccess(config, identity("QA"))).isTrue();
        assertThat(policy.canAccess(config, identity("SUPPORT"))).isTrue();
        assertThat(policy.canAccess(config, identity("USER"))).isFalse();

        config.setAccessRoles("");
        assertThat(policy.canAccess(config, identity("USER"))).isFalse();
    }

    @Test
    void supportsExplicitAllAuthenticatedMarker() {
        IntegrationConfig config = new IntegrationConfig();
        config.setAccessRoles("Все сотрудники");

        assertThat(policy.canAccess(config, identity("USER"))).isTrue();
    }

    private RequestIdentity identity(String role) {
        return RequestIdentity.authenticated(
                "user",
                "user-1",
                List.of(role),
                List.of(),
                List.of(),
                List.of()
        );
    }
}
