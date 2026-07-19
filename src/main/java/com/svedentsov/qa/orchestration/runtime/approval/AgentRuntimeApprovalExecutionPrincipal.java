package com.svedentsov.qa.orchestration.runtime.approval;

import com.svedentsov.qa.agent.orchestration.security.WorkflowAclGrant;
import com.svedentsov.qa.agent.orchestration.security.WorkflowAclGrantResolver;
import com.svedentsov.qa.agent.orchestration.security.WorkflowSecurityContextKeys;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeImmutableMaps;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import com.svedentsov.qa.shared.security.RequestIdentity;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/** Durable snapshot of the original execution principal, distinct from the later approval reviewer. */
record AgentRuntimeApprovalExecutionPrincipal(
        String username,
        String userId,
        RequestIdentity.TrustLevel trustLevel,
        List<String> roles,
        List<String> basePermissions,
        WorkflowAclGrant originalGrant,
        List<String> projectIds,
        List<String> tenantIds
) {

    static final String CONTEXT_KEY = "executionPrincipal";

    AgentRuntimeApprovalExecutionPrincipal {
        trustLevel = trustLevel == null ? RequestIdentity.TrustLevel.CLIENT_ASSERTED : trustLevel;
        roles = normalized(roles);
        basePermissions = normalized(basePermissions);
        originalGrant = originalGrant == null ? WorkflowAclGrant.empty() : originalGrant;
        projectIds = identifiers(projectIds);
        tenantIds = identifiers(tenantIds);
    }

    static AgentRuntimeApprovalExecutionPrincipal from(AgentRuntimeState state) {
        Map<String, Object> payload = state == null || state.context() == null
                ? Map.of()
                : state.context().payload();
        Map<String, Object> identity = AgentRuntimeApprovalContextValues.mapValue(
                payload.get(WorkflowSecurityContextKeys.REQUEST_IDENTITY)
        );
        return new AgentRuntimeApprovalExecutionPrincipal(
                AgentRuntimeApprovalContextValues.stringValue(identity.get("username")),
                AgentRuntimeApprovalContextValues.stringValue(identity.get("userId")),
                trustLevel(identity.get("trustLevel")),
                stringList(identity.get("roles")),
                stringList(identity.containsKey("basePermissions")
                        ? identity.get("basePermissions")
                        : identity.get("permissions")),
                new WorkflowAclGrant(
                        stringList(identity.get("workflowGrantPermissions")),
                        stringList(payload.get(WorkflowSecurityContextKeys.AUTHORIZED_READ_SCOPES)),
                        stringList(payload.get(WorkflowSecurityContextKeys.AUTHORIZED_WRITE_SCOPES)),
                        stringList(identity.get("workflowAclGrantProvenance"))
                ),
                stringList(identity.get("projectIds")),
                stringList(identity.get("tenantIds"))
        );
    }

    static AgentRuntimeApprovalExecutionPrincipal from(Map<String, Object> values) {
        Map<String, Object> source = AgentRuntimeApprovalContextValues.mapValue(values);
        Map<String, Object> grant = AgentRuntimeApprovalContextValues.mapValue(source.get("workflowGrant"));
        return new AgentRuntimeApprovalExecutionPrincipal(
                AgentRuntimeApprovalContextValues.stringValue(source.get("username")),
                AgentRuntimeApprovalContextValues.stringValue(source.get("userId")),
                trustLevel(source.get("trustLevel")),
                stringList(source.get("roles")),
                stringList(source.get("basePermissions")),
                new WorkflowAclGrant(
                        stringList(grant.get("permissions")),
                        stringList(grant.get("readScopes")),
                        stringList(grant.get("writeScopes")),
                        stringList(grant.get("provenance"))
                ),
                stringList(source.get("projectIds")),
                stringList(source.get("tenantIds"))
        );
    }

    boolean present() {
        return hasText(username) || hasText(userId);
    }

    RequestIdentity identity() {
        return new RequestIdentity(username, userId, roles, basePermissions, projectIds, tenantIds, trustLevel);
    }

    RequestIdentity effectiveIdentity(WorkflowAclGrant effectiveGrant) {
        LinkedHashSet<String> permissions = new LinkedHashSet<>(basePermissions);
        if (effectiveGrant != null) {
            permissions.addAll(effectiveGrant.permissions());
        }
        return new RequestIdentity(
                username,
                userId,
                roles,
                List.copyOf(permissions),
                projectIds,
                tenantIds,
                trustLevel
        );
    }

    WorkflowAclGrant effectiveGrant(WorkflowAclGrantResolver resolver) {
        WorkflowAclGrant current = resolver == null ? WorkflowAclGrant.empty() : resolver.resolve(identity());
        return new WorkflowAclGrant(
                intersection(originalGrant.permissions(), current.permissions()),
                intersection(originalGrant.readScopes(), current.readScopes()),
                intersection(originalGrant.writeScopes(), current.writeScopes()),
                originalGrant.provenance().stream().filter(current.provenance()::contains).toList()
        );
    }

    Map<String, Object> toMap() {
        Map<String, Object> grant = new LinkedHashMap<>();
        grant.put("permissions", originalGrant.permissions());
        grant.put("readScopes", originalGrant.readScopes());
        grant.put("writeScopes", originalGrant.writeScopes());
        grant.put("provenance", originalGrant.provenance());
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("username", username);
        result.put("userId", userId);
        result.put("trustLevel", trustLevel.name());
        result.put("roles", roles);
        result.put("basePermissions", basePermissions);
        result.put("workflowGrant", grant);
        result.put("projectIds", projectIds);
        result.put("tenantIds", tenantIds);
        return AgentRuntimeImmutableMaps.copyNestedNullableValues(result);
    }

    private static List<String> intersection(Collection<String> first, Collection<String> second) {
        LinkedHashSet<String> allowed = new LinkedHashSet<>(normalized(second));
        return normalized(first).stream().filter(allowed::contains).toList();
    }

    private static List<String> stringList(Object value) {
        if (value instanceof Collection<?> collection) {
            return collection.stream()
                    .map(item -> Objects.toString(item, "").trim())
                    .filter(item -> !item.isBlank())
                    .toList();
        }
        if (value instanceof String string && !string.isBlank()) {
            return List.of(string.split("[,;\\s]+"));
        }
        return List.of();
    }

    private static List<String> normalized(Collection<String> values) {
        if (values == null) {
            return List.of();
        }
        return values.stream()
                .map(value -> Objects.toString(value, "").trim().toUpperCase(Locale.ROOT))
                .filter(value -> !value.isBlank())
                .distinct()
                .toList();
    }

    private static List<String> identifiers(Collection<String> values) {
        if (values == null) {
            return List.of();
        }
        return values.stream()
                .map(value -> Objects.toString(value, "").trim())
                .filter(value -> !value.isBlank())
                .distinct()
                .toList();
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private static RequestIdentity.TrustLevel trustLevel(Object value) {
        String text = Objects.toString(value, "").trim();
        if (text.isBlank()) {
            return RequestIdentity.TrustLevel.CLIENT_ASSERTED;
        }
        try {
            return RequestIdentity.TrustLevel.valueOf(text);
        } catch (IllegalArgumentException ignored) {
            return RequestIdentity.TrustLevel.CLIENT_ASSERTED;
        }
    }
}
