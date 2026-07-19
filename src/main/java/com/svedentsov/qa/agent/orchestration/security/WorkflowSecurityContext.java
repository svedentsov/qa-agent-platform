package com.svedentsov.qa.agent.orchestration.security;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.assistant.contract.AssistantContextKeys;
import com.svedentsov.qa.shared.security.RequestIdentity;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** Security-boundary helpers for removing untrusted authority and applying server-owned grants. */
public final class WorkflowSecurityContext {

    private static final Set<String> RESERVED_KEYS = Set.of(
            "mode",
            "roles",
            "permissions",
            WorkflowSecurityContextKeys.REQUEST_IDENTITY,
            WorkflowSecurityContextKeys.AUTHORIZED_READ_SCOPES,
            WorkflowSecurityContextKeys.AUTHORIZED_WRITE_SCOPES,
            WorkflowSecurityContextKeys.AUTHORIZED_PROJECT_IDS,
            WorkflowSecurityContextKeys.AUTHORIZED_TENANT_IDS,
            AssistantContextKeys.CONTEXT_PACKET,
            AssistantContextKeys.ISOLATION_ENVELOPE,
            AssistantContextKeys.ALLOWED_TOOLSETS,
            AssistantContextKeys.CORRELATION_IDS,
            "approvalId",
            "approvedBy",
            "agentRuntimeApprovalResume",
            AssistantContextKeys.DELEGATED_APPROVAL_SATISFIED,
            AssistantContextKeys.DELEGATED_APPROVAL_TARGET,
            AssistantContextKeys.DELEGATED_APPROVAL_ID,
            "idempotencyKey",
            "workflowStepIdempotencyKey",
            "executedIdempotencyKeys"
    );

    private WorkflowSecurityContext() {
    }

    public static AgentContext applyAuthoritativeIdentity(
            AgentContext baseContext,
            RequestIdentity identity,
            WorkflowAclGrant grant
    ) {
        AgentContext source = baseContext == null ? new AgentContext(Map.of()) : baseContext;
        Map<String, Object> payload = applyAuthoritativeIdentity(source.payload(), identity, grant);
        return new AgentContext(source.sessionId(), source.traceId(), payload);
    }

    public static Map<String, Object> applyAuthoritativeIdentity(
            Map<String, Object> source,
            RequestIdentity identity,
            WorkflowAclGrant grant
    ) {
        Map<String, Object> payload = withoutReserved(source);
        if (identity == null) {
            return payload;
        }
        boolean trusted = identity.trustedForWorkflow();
        WorkflowAclGrant effectiveGrant = trusted && grant != null ? grant : WorkflowAclGrant.empty();
        List<String> baseRoles = trusted ? normalize(identity.roles()) : List.of();
        List<String> basePermissions = trusted ? normalize(identity.permissions()) : List.of();
        List<String> projectIds = trusted ? identity.projectIds() : List.of();
        List<String> tenantIds = trusted ? identity.tenantIds() : List.of();
        LinkedHashSet<String> effectivePermissions = new LinkedHashSet<>(basePermissions);
        effectivePermissions.addAll(normalize(effectiveGrant.permissions()));

        Map<String, Object> identityPayload = new LinkedHashMap<>();
        putIfPresent(identityPayload, "username", identity.username());
        putIfPresent(identityPayload, "userId", identity.userId());
        identityPayload.put("trustLevel", identity.trustLevel().name());
        identityPayload.put("roles", baseRoles);
        identityPayload.put("basePermissions", basePermissions);
        identityPayload.put("workflowGrantPermissions", normalize(effectiveGrant.permissions()));
        identityPayload.put("permissions", List.copyOf(effectivePermissions));
        identityPayload.put("projectIds", projectIds);
        identityPayload.put("tenantIds", tenantIds);
        identityPayload.put("workflowAclGrantProvenance", effectiveGrant.provenance());

        payload.put(WorkflowSecurityContextKeys.REQUEST_IDENTITY, Map.copyOf(identityPayload));
        putScope(payload, "projectId", WorkflowSecurityContextKeys.AUTHORIZED_PROJECT_IDS, projectIds);
        putScope(payload, "tenantId", WorkflowSecurityContextKeys.AUTHORIZED_TENANT_IDS, tenantIds);
        putGrant(payload, WorkflowSecurityContextKeys.AUTHORIZED_READ_SCOPES, effectiveGrant.readScopes());
        putGrant(payload, WorkflowSecurityContextKeys.AUTHORIZED_WRITE_SCOPES, effectiveGrant.writeScopes());
        return payload;
    }

    public static Map<String, Object> withoutReserved(Map<String, Object> source) {
        Map<String, Object> result = new LinkedHashMap<>();
        if (source == null) {
            return result;
        }
        source.forEach((key, value) -> {
            if (!isReserved(key)) {
                result.put(key, value);
            }
        });
        return result;
    }

    public static List<String> reservedKeys(Map<String, ?> values) {
        if (values == null || values.isEmpty()) {
            return List.of();
        }
        return values.keySet().stream()
                .filter(WorkflowSecurityContext::isReserved)
                .sorted(String.CASE_INSENSITIVE_ORDER)
                .toList();
    }

    public static boolean isReserved(String key) {
        if (key == null) {
            return false;
        }
        return RESERVED_KEYS.stream().anyMatch(candidate -> candidate.equalsIgnoreCase(key.trim()));
    }

    private static void putGrant(Map<String, Object> payload, String key, Collection<String> values) {
        List<String> normalized = normalize(values);
        if (!normalized.isEmpty()) {
            payload.put(key, normalized);
        }
    }

    private static void putScope(
            Map<String, Object> payload,
            String selectedKey,
            String authorizedKey,
            List<String> values
    ) {
        if (values == null || values.isEmpty()) {
            return;
        }
        payload.put(authorizedKey, List.copyOf(values));
        payload.putIfAbsent(selectedKey, values.getFirst());
    }

    private static List<String> normalize(Collection<String> values) {
        if (values == null || values.isEmpty()) {
            return List.of();
        }
        LinkedHashSet<String> normalized = new LinkedHashSet<>();
        for (Object value : values) {
            String text = Objects.toString(value, "").trim();
            if (!text.isBlank()) {
                normalized.add(text.toUpperCase(Locale.ROOT));
            }
        }
        return List.copyOf(normalized);
    }

    private static void putIfPresent(Map<String, Object> target, String key, String value) {
        if (value != null && !value.isBlank()) {
            target.put(key, value.trim());
        }
    }
}
