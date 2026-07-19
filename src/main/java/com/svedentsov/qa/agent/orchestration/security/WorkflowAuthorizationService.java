package com.svedentsov.qa.agent.orchestration.security;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.registry.model.AgentDefinition;
import com.svedentsov.qa.agent.registry.model.AgentPolicy;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

@Component
public class WorkflowAuthorizationService {

    private static final String AGENT_MODE = "AGENT";
    private static final Set<String> ADMIN_AUTHORITIES = Set.of("ROLE_ADMIN", "ADMIN", "AGENT_WORKFLOW_ADMIN");

    public Optional<String> denyReason(String agentName, AgentDefinition definition, AgentContext context) {
        if (!isAgentMode(context)) {
            return Optional.empty();
        }
        if (definition == null) {
            return Optional.of("Агент '" + agentName + "' не имеет актуального registry definition; выполнение запрещено.");
        }

        AgentPolicy policy = definition.policy();
        Set<String> authorities = authorities(context);
        Optional<String> boundaryReason = scopeBoundaryReason(agentName, context, authorities);
        if (boundaryReason.isPresent()) {
            return boundaryReason;
        }

        Optional<String> permissionReason = missingPermissions(agentName, definition, policy, authorities);
        if (permissionReason.isPresent()) {
            return permissionReason;
        }

        Optional<String> readScopeReason = missingScopes(
                agentName,
                policy.readScopes(),
                context.payload().get(WorkflowSecurityContextKeys.AUTHORIZED_READ_SCOPES),
                "read"
        );
        if (readScopeReason.isPresent()) {
            return readScopeReason;
        }

        if (isDryRun(context)) {
            return Optional.empty();
        }

        return missingScopes(
                agentName,
                policy.writeScopes(),
                context.payload().get(WorkflowSecurityContextKeys.AUTHORIZED_WRITE_SCOPES),
                "write"
        );
    }

    private Optional<String> scopeBoundaryReason(String agentName, AgentContext context, Set<String> authorities) {
        if (hasAdminAuthority(authorities)) {
            return Optional.empty();
        }

        Optional<String> projectReason = outOfBoundary(
                agentName,
                "project",
                context.payload().get("projectId"),
                context.payload().get(WorkflowSecurityContextKeys.AUTHORIZED_PROJECT_IDS)
        );
        if (projectReason.isPresent()) {
            return projectReason;
        }

        return outOfBoundary(
                agentName,
                "tenant",
                context.payload().get("tenantId"),
                context.payload().get(WorkflowSecurityContextKeys.AUTHORIZED_TENANT_IDS)
        );
    }

    private Optional<String> outOfBoundary(String agentName, String scopeType, Object requestedScope, Object authorizedScopes) {
        String requested = stringValue(requestedScope);
        if (requested == null) {
            return Optional.empty();
        }

        Set<String> authorized = normalizeIdentifiers(authorizedScopes);
        if (authorized.isEmpty()) {
            return Optional.of("Агент '" + agentName + "' запросил область доступа " + scopeType + "='" + requested
                    + "', но у текущего пользователя нет разрешенных областей этого типа.");
        }
        boolean allowed = authorized.stream().anyMatch(value -> value.equalsIgnoreCase(requested));
        if (allowed) {
            return Optional.empty();
        }
        return Optional.of("Агент '" + agentName + "' запросил область доступа " + scopeType + "='" + requested
                + "' вне разрешенных областей: " + String.join(", ", authorized));
    }

    private Optional<String> missingPermissions(
            String agentName,
            AgentDefinition definition,
            AgentPolicy policy,
            Set<String> authorities
    ) {
        Set<String> required = new LinkedHashSet<>();
        required.addAll(normalize(definition.permissions()));
        required.addAll(normalize(policy.permissions()));
        if (required.isEmpty() || hasAdminAuthority(authorities)) {
            return Optional.empty();
        }

        Set<String> missing = new LinkedHashSet<>(required);
        missing.removeAll(authorities);
        if (missing.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of("Агент '" + agentName + "' требует отсутствующие права: " + String.join(", ", missing));
    }

    private Optional<String> missingScopes(String agentName, List<String> requiredScopes, Object grantedScopes, String scopeType) {
        Set<String> required = normalize(requiredScopes);
        if (required.isEmpty()) {
            return Optional.empty();
        }

        Set<String> granted = normalizeObject(grantedScopes);
        Set<String> missing = new LinkedHashSet<>(required);
        missing.removeAll(granted);
        if (missing.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of("Агент '" + agentName + "' требует отсутствующие области " + scopeType + ": " + String.join(", ", missing));
    }

    private Set<String> authorities(AgentContext context) {
        Object identity = context.payload().get(WorkflowSecurityContextKeys.REQUEST_IDENTITY);
        Set<String> authorities = new LinkedHashSet<>();
        if (identity instanceof Map<?, ?> map) {
            authorities.addAll(normalizeObject(map.get("roles")));
            authorities.addAll(normalizeObject(map.get("permissions")));
        }
        authorities.addAll(normalizeObject(context.payload().get("roles")));
        authorities.addAll(normalizeObject(context.payload().get("permissions")));
        return authorities;
    }

    private Set<String> normalizeObject(Object value) {
        if (value instanceof Collection<?> collection) {
            return normalize(collection);
        }
        if (value instanceof String string) {
            return normalize(List.of(string.split("[,;\\s]+")));
        }
        return Set.of();
    }

    private Set<String> normalizeIdentifiers(Object value) {
        if (value instanceof Collection<?> collection) {
            return identifiers(collection);
        }
        if (value instanceof String string) {
            return identifiers(List.of(string.split("[,;\\s]+")));
        }
        return Set.of();
    }

    private Set<String> normalize(Collection<?> values) {
        if (values == null || values.isEmpty()) {
            return Set.of();
        }
        Set<String> normalized = new LinkedHashSet<>();
        for (Object value : values) {
            String text = Objects.toString(value, "").trim();
            if (!text.isBlank()) {
                normalized.add(text.toUpperCase(Locale.ROOT));
            }
        }
        return normalized;
    }

    private Set<String> identifiers(Collection<?> values) {
        if (values == null || values.isEmpty()) {
            return Set.of();
        }
        Set<String> normalized = new LinkedHashSet<>();
        for (Object value : values) {
            String text = Objects.toString(value, "").trim();
            if (!text.isBlank()) {
                normalized.add(text);
            }
        }
        return normalized;
    }

    private boolean hasAdminAuthority(Set<String> authorities) {
        for (String authority : authorities) {
            if (ADMIN_AUTHORITIES.contains(authority)) {
                return true;
            }
        }
        return false;
    }

    private boolean isAgentMode(AgentContext context) {
        Object mode = context.payload().get("mode");
        return mode != null && AGENT_MODE.equalsIgnoreCase(String.valueOf(mode));
    }

    private boolean isDryRun(AgentContext context) {
        Object dryRun = context.payload().get("dryRun");
        return dryRun instanceof Boolean bool ? bool : dryRun != null && Boolean.parseBoolean(String.valueOf(dryRun));
    }

    private String stringValue(Object value) {
        if (value == null) {
            return null;
        }
        String text = Objects.toString(value, "").trim();
        return text.isBlank() ? null : text;
    }
}
