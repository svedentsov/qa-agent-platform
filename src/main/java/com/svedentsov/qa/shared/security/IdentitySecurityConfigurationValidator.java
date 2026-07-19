package com.svedentsov.qa.shared.security;

import org.springframework.beans.factory.InitializingBean;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
public class IdentitySecurityConfigurationValidator implements InitializingBean {

    private final boolean fixedPrincipalEnabled;
    private final boolean jwtEnabled;
    private final List<String> fallbackRoles;
    private final List<String> fallbackPermissions;
    private final List<String> fallbackProjectIds;
    private final List<String> fallbackTenantIds;

    public IdentitySecurityConfigurationValidator(
            @Value("${app.security.identity.fixed-principal-enabled:false}") boolean fixedPrincipalEnabled,
            @Value("${app.security.identity.jwt.enabled:false}") boolean jwtEnabled,
            @Value("${app.security.identity.fallback-roles:}") List<String> fallbackRoles,
            @Value("${app.security.identity.fallback-permissions:}") List<String> fallbackPermissions,
            @Value("${app.security.identity.fallback-project-ids:}") List<String> fallbackProjectIds,
            @Value("${app.security.identity.fallback-tenant-ids:}") List<String> fallbackTenantIds
    ) {
        this.fixedPrincipalEnabled = fixedPrincipalEnabled;
        this.jwtEnabled = jwtEnabled;
        this.fallbackRoles = fallbackRoles;
        this.fallbackPermissions = fallbackPermissions;
        this.fallbackProjectIds = fallbackProjectIds;
        this.fallbackTenantIds = fallbackTenantIds;
    }

    @Override
    public void afterPropertiesSet() {
        if (fixedPrincipalEnabled && jwtEnabled) {
            throw new IllegalStateException("Configure either JWT identity or a fixed server principal, not both");
        }
        if (!fixedPrincipalEnabled && hasAnyFallbackAuthorityOrScope()) {
            throw new IllegalStateException(
                    "Unsigned fallback roles, permissions, project scopes and tenant scopes require fixed-principal-enabled=true"
            );
        }
    }

    private boolean hasAnyFallbackAuthorityOrScope() {
        return hasText(fallbackRoles)
                || hasText(fallbackPermissions)
                || hasText(fallbackProjectIds)
                || hasText(fallbackTenantIds);
    }

    private boolean hasText(List<String> values) {
        return values != null && values.stream().anyMatch(value -> value != null && !value.isBlank());
    }
}
