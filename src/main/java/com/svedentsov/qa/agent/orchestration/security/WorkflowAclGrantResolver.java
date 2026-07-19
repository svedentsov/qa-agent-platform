package com.svedentsov.qa.agent.orchestration.security;

import com.svedentsov.qa.shared.security.RequestIdentity;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** Resolves grants from server configuration only; capability requirements are deliberately not an input. */
@Component
public class WorkflowAclGrantResolver {

    private final WorkflowAclProperties properties;

    public WorkflowAclGrantResolver(WorkflowAclProperties properties) {
        this.properties = Objects.requireNonNull(properties, "properties");
    }

    public WorkflowAclGrant resolve(RequestIdentity identity) {
        if (identity == null || !identity.trustedForWorkflow()) {
            return WorkflowAclGrant.empty();
        }
        Set<String> subjects = identifiers(Arrays.asList(identity.username(), identity.userId()));
        if (subjects.isEmpty()) {
            return WorkflowAclGrant.empty();
        }
        Map<String, WorkflowAclProperties.GrantRule> configuredGrants = properties.getGrants();
        if (configuredGrants == null || configuredGrants.isEmpty()) {
            return WorkflowAclGrant.empty();
        }
        Set<String> authorities = normalized(identity.authorities());
        LinkedHashSet<String> permissions = new LinkedHashSet<>();
        LinkedHashSet<String> readScopes = new LinkedHashSet<>();
        LinkedHashSet<String> writeScopes = new LinkedHashSet<>();
        LinkedHashSet<String> provenance = new LinkedHashSet<>();

        configuredGrants.forEach((ruleId, rule) -> {
            if (ruleId == null || ruleId.isBlank() || rule == null || !matches(rule, subjects, authorities)) {
                return;
            }
            permissions.addAll(normalized(rule.getPermissions()));
            readScopes.addAll(normalized(rule.getReadScopes()));
            writeScopes.addAll(normalized(rule.getWriteScopes()));
            provenance.add(ruleId);
        });
        return new WorkflowAclGrant(
                List.copyOf(permissions),
                List.copyOf(readScopes),
                List.copyOf(writeScopes),
                List.copyOf(provenance)
        );
    }

    private boolean matches(
            WorkflowAclProperties.GrantRule rule,
            Set<String> subjects,
            Set<String> authorities
    ) {
        Set<String> requiredSubjects = identifiers(rule.getSubjects());
        Set<String> requiredAuthorities = normalized(rule.getAuthorities());
        if (requiredSubjects.isEmpty() && requiredAuthorities.isEmpty()) {
            return false;
        }
        if (!requiredSubjects.isEmpty() && requiredSubjects.stream().noneMatch(subjects::contains)) {
            return false;
        }
        return requiredAuthorities.isEmpty() || requiredAuthorities.stream().anyMatch(authorities::contains);
    }

    private Set<String> normalized(Collection<?> values) {
        LinkedHashSet<String> result = new LinkedHashSet<>();
        if (values == null) {
            return result;
        }
        for (Object value : values) {
            String text = Objects.toString(value, "").trim();
            if (!text.isBlank()) {
                result.add(text.toUpperCase(Locale.ROOT));
            }
        }
        return result;
    }

    private Set<String> identifiers(Collection<?> values) {
        LinkedHashSet<String> result = new LinkedHashSet<>();
        if (values == null) {
            return result;
        }
        for (Object value : values) {
            String text = Objects.toString(value, "").trim();
            if (!text.isBlank()) {
                result.add(text.toLowerCase(Locale.ROOT));
            }
        }
        return result;
    }
}
