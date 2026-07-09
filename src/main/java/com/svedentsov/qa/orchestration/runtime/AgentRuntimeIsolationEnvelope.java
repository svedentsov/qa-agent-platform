package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.orchestration.dto.InteractionMode;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import com.svedentsov.qa.orchestration.runtime.mode.AgentRuntimeModeResolution;
import com.svedentsov.qa.shared.security.RequestIdentity;

import java.util.List;
import java.util.UUID;

/**
 * Снимок пользовательской и проектной изоляции для одного агентского запуска.
 *
 * <p>Envelope переносит session/user/role/tenant/project границы из HTTP/request
 * слоя в сервисах агентской среды, проверках доступности и доске задач. Списки копируются,
 * чтобы дочерние сервисы не могли расширить область доступа через мутацию исходного request.</p>
 */
public record AgentRuntimeIsolationEnvelope(
        UUID sessionId,
        String username,
        String userId,
        List<String> roles,
        List<String> permissions,
        String tenantId,
        String projectId,
        List<String> authorizedTenantIds,
        List<String> authorizedProjectIds,
        InteractionMode mode,
        CapabilityProfile capabilityProfile,
        String requestSource,
        String runtimeModeId,
        String runtimeModeFingerprint,
        String runtimeModeSelectedBy
) {

    public AgentRuntimeIsolationEnvelope {
        roles = List.copyOf(roles == null ? List.of() : roles);
        permissions = List.copyOf(permissions == null ? List.of() : permissions);
        authorizedTenantIds = List.copyOf(authorizedTenantIds == null ? List.of() : authorizedTenantIds);
        authorizedProjectIds = List.copyOf(authorizedProjectIds == null ? List.of() : authorizedProjectIds);
        capabilityProfile = capabilityProfile == null ? CapabilityProfile.CHAT : capabilityProfile;
        requestSource = hasText(requestSource) ? requestSource.trim() : "universal";
        runtimeModeId = hasText(runtimeModeId) ? runtimeModeId.trim() : "";
        runtimeModeFingerprint = hasText(runtimeModeFingerprint) ? runtimeModeFingerprint.trim() : "";
        runtimeModeSelectedBy = hasText(runtimeModeSelectedBy) ? runtimeModeSelectedBy.trim() : "";
    }

    public AgentRuntimeIsolationEnvelope(
            UUID sessionId,
            String username,
            String userId,
            List<String> roles,
            List<String> permissions,
            String tenantId,
            String projectId,
            List<String> authorizedTenantIds,
            List<String> authorizedProjectIds,
            InteractionMode mode,
            CapabilityProfile capabilityProfile,
            String requestSource
    ) {
        this(
                sessionId,
                username,
                userId,
                roles,
                permissions,
                tenantId,
                projectId,
                authorizedTenantIds,
                authorizedProjectIds,
                mode,
                capabilityProfile,
                requestSource,
                "",
                "",
                ""
        );
    }

    public static AgentRuntimeIsolationEnvelope from(UniversalRequest request, RequestIdentity identity) {
        CapabilityProfile profile = CapabilityProfile.from(request);
        List<String> tenantIds = identity == null ? List.of() : identity.tenantIds();
        List<String> projectIds = identity == null ? List.of() : identity.projectIds();
        return new AgentRuntimeIsolationEnvelope(
                request == null ? null : request.sessionId(),
                identity == null ? null : identity.username(),
                identity == null ? null : identity.userId(),
                identity == null ? List.of() : identity.roles(),
                identity == null ? List.of() : identity.permissions(),
                firstOrNull(tenantIds),
                firstOrNull(projectIds),
                tenantIds,
                projectIds,
                request == null ? null : request.mode(),
                profile,
                "universal",
                "",
                "",
                ""
        );
    }

    public AgentRuntimeIsolationEnvelope withRuntimeMode(AgentRuntimeModeResolution resolution) {
        if (resolution == null) {
            return this;
        }
        return new AgentRuntimeIsolationEnvelope(
                sessionId,
                username,
                userId,
                roles,
                permissions,
                tenantId,
                projectId,
                authorizedTenantIds,
                authorizedProjectIds,
                mode,
                resolution.effectiveMode().compatibilityProfile(),
                requestSource,
                resolution.effectiveMode().id(),
                resolution.fingerprint(),
                resolution.selectedBy().name()
        );
    }

    private static String firstOrNull(List<String> values) {
        return values == null || values.isEmpty() ? null : values.getFirst();
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
