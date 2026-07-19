package com.svedentsov.qa.shared.security;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class IdentitySecurityConfigurationValidatorTest {

    @Test
    void acceptsFailClosedDefaults() {
        IdentitySecurityConfigurationValidator validator = validator(false, false, List.of(), List.of(), List.of(), List.of());

        assertThatCode(validator::afterPropertiesSet).doesNotThrowAnyException();
    }

    @Test
    void rejectsUnsignedFallbackAuthorityAndScope() {
        IdentitySecurityConfigurationValidator validator = validator(
                false,
                false,
                List.of("ROLE_ADMIN"),
                List.of("AGENTOPS_MANAGE"),
                List.of("all-projects"),
                List.of("all-tenants")
        );

        assertThatThrownBy(validator::afterPropertiesSet)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("require fixed-principal-enabled=true");
    }

    @Test
    void rejectsAmbiguousJwtAndFixedPrincipalConfiguration() {
        IdentitySecurityConfigurationValidator validator = validator(true, true, List.of(), List.of(), List.of(), List.of());

        assertThatThrownBy(validator::afterPropertiesSet)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("not both");
    }

    private IdentitySecurityConfigurationValidator validator(
            boolean fixed,
            boolean jwt,
            List<String> roles,
            List<String> permissions,
            List<String> projects,
            List<String> tenants
    ) {
        return new IdentitySecurityConfigurationValidator(fixed, jwt, roles, permissions, projects, tenants);
    }
}
