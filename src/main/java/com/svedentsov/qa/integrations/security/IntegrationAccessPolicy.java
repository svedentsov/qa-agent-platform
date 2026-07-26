package com.svedentsov.qa.integrations.security;

import com.svedentsov.qa.integrations.domain.IntegrationConfig;
import com.svedentsov.qa.shared.security.RequestIdentity;
import org.springframework.stereotype.Component;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

@Component
public class IntegrationAccessPolicy {

    private static final Set<String> ALL_AUTHENTICATED = Set.of(
            "*",
            "ALL",
            "ALL_USERS",
            "ВСЕ",
            "ВСЕ_СОТРУДНИКИ"
    );

    public boolean canAccess(IntegrationConfig config, RequestIdentity identity) {
        if (config == null || identity == null || !identity.trustedForWorkflow()) {
            return false;
        }
        Set<String> roles = normalized(identity.roles());
        if (roles.contains("ADMIN") || roles.contains("ROLE_ADMIN")) {
            return true;
        }
        Set<String> allowed = normalizedAccessRoles(config.getAccessRoles());
        if (allowed.stream().anyMatch(ALL_AUTHENTICATED::contains)) {
            return true;
        }
        for (String role : roles) {
            String unprefixed = role.startsWith("ROLE_") ? role.substring("ROLE_".length()) : role;
            if (allowed.contains(role) || allowed.contains(unprefixed) || allowed.contains("ROLE_" + unprefixed)) {
                return true;
            }
        }
        return false;
    }

    private Set<String> normalizedAccessRoles(String value) {
        if (value == null || value.isBlank()) {
            return Set.of();
        }
        String normalizedPhrase = value.trim()
                .replaceAll("\\s+", "_")
                .toUpperCase(Locale.ROOT);
        LinkedHashSet<String> result = new LinkedHashSet<>();
        result.add(normalizedPhrase);
        result.addAll(normalized(List.of(value.split("[,;\\s]+"))));
        return Set.copyOf(result);
    }

    private Set<String> normalized(List<String> values) {
        LinkedHashSet<String> result = new LinkedHashSet<>();
        if (values == null) {
            return result;
        }
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                result.add(value.trim().toUpperCase(Locale.ROOT));
            }
        }
        return result;
    }
}
