package com.svedentsov.qa.orchestration.runtime.capability;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeIsolationEnvelope;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeImmutableMaps;
import com.svedentsov.qa.orchestration.runtime.CapabilityProfile;
import com.svedentsov.qa.orchestration.runtime.mode.AgentRuntimeModeFingerprintService;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/**
 * Снимок трассы наборов инструментов и области доступа, из которых был собран каталог возможностей.
 *
 * <p>Снимок хранит хэш области доступа вместо сырой пользовательской области доступа,
 * чтобы diagnostics/trajectory могли сравнивать каталоги без раскрытия tenant/project details.</p>
 */
public record AgentToolsetRuntimeSnapshot(
        long generation,
        CapabilityProfile profile,
        Instant capturedAt,
        String requestSource,
        String mode,
        String runtimeModeId,
        String runtimeModeFingerprint,
        String runtimeModeSelectedBy,
        String sessionId,
        int availabilityCacheTtlSeconds,
        String scopeHash,
        List<String> toolsets,
        int visibleCapabilities,
        int deferrableCapabilities
) {

    private static final AgentRuntimeModeFingerprintService MODE_FINGERPRINT_SERVICE =
            new AgentRuntimeModeFingerprintService();

    public AgentToolsetRuntimeSnapshot {
        profile = profile == null ? CapabilityProfile.AGENT : profile;
        capturedAt = capturedAt == null ? Instant.now() : capturedAt;
        requestSource = hasText(requestSource) ? requestSource.trim() : "universal";
        mode = hasText(mode) ? mode.trim() : "";
        runtimeModeId = hasText(runtimeModeId) ? runtimeModeId.trim() : "";
        runtimeModeFingerprint = hasText(runtimeModeFingerprint) ? runtimeModeFingerprint.trim() : "";
        runtimeModeSelectedBy = hasText(runtimeModeSelectedBy) ? runtimeModeSelectedBy.trim() : "";
        sessionId = hasText(sessionId) ? sessionId.trim() : "";
        availabilityCacheTtlSeconds = Math.max(0, availabilityCacheTtlSeconds);
        scopeHash = hasText(scopeHash) ? scopeHash.trim() : sha256("scope:" + generation + ":" + profile + ":" + sessionId);
        toolsets = List.copyOf(toolsets == null ? List.of() : toolsets);
        visibleCapabilities = Math.max(0, visibleCapabilities);
        deferrableCapabilities = Math.max(0, deferrableCapabilities);
    }

    public static AgentToolsetRuntimeSnapshot from(
            long generation,
            CapabilityProfile profile,
            AgentCapabilityCatalogRequest request,
            List<AgentCapability> visible,
            List<AgentCapability> deferrable,
            int availabilityCacheTtlSeconds
    ) {
        AgentRuntimeIsolationEnvelope envelope = request == null ? null : request.isolationEnvelope();
        List<AgentCapability> visibleSafe = visible == null ? List.of() : visible;
        List<AgentCapability> deferrableSafe = deferrable == null ? List.of() : deferrable;
        CapabilityProfile resolvedProfile = profile == null ? CapabilityProfile.AGENT : profile;
        String sessionId = envelope == null || envelope.sessionId() == null ? "" : envelope.sessionId().toString();
        String mode = envelope == null || envelope.mode() == null ? "" : envelope.mode().name();
        String requestSource = envelope == null ? "universal" : envelope.requestSource();
        String runtimeModeId = runtimeModeId(request, envelope);
        String runtimeModeFingerprint = runtimeModeFingerprint(request, envelope);
        String runtimeModeSelectedBy = envelope == null ? "" : envelope.runtimeModeSelectedBy();
        String scopePayload = scopePayload(generation, resolvedProfile, envelope);
        return new AgentToolsetRuntimeSnapshot(
                generation,
                resolvedProfile,
                Instant.now(),
                requestSource,
                mode,
                runtimeModeId,
                runtimeModeFingerprint,
                runtimeModeSelectedBy,
                sessionId,
                availabilityCacheTtlSeconds,
                sha256(scopePayload),
                resolvedToolsets(visibleSafe, deferrableSafe),
                visibleSafe.size(),
                deferrableSafe.size()
        );
    }

    public Map<String, Object> traceSummary() {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("generation", generation);
        details.put("profile", profile.name());
        details.put("capturedAt", capturedAt.toString());
        details.put("requestSource", requestSource);
        details.put("mode", mode);
        details.put("runtimeModeId", runtimeModeId);
        details.put("runtimeModeFingerprint", runtimeModeFingerprint);
        details.put("runtimeModeSelectedBy", runtimeModeSelectedBy);
        details.put("selectedBy", runtimeModeSelectedBy);
        details.put("sessionScoped", !sessionId.isBlank());
        details.put("scopeHash", scopeHash);
        details.put("availabilityCacheTtlSeconds", availabilityCacheTtlSeconds);
        details.put("toolsets", toolsets);
        details.put("visibleCapabilities", visibleCapabilities);
        details.put("deferrableCapabilities", deferrableCapabilities);
        return AgentRuntimeImmutableMaps.copyNestedNullableValues(details);
    }

    private static List<String> resolvedToolsets(List<AgentCapability> visible, List<AgentCapability> deferrable) {
        return Stream.concat(visible.stream(), deferrable.stream())
                .filter(capability -> capability != null)
                .map(AgentToolsetRuntimeSnapshot::toolsetName)
                .distinct()
                .sorted()
                .toList();
    }

    private static String toolsetName(AgentCapability capability) {
        Object source = capability.metadata().get("source");
        if (source != null && !source.toString().isBlank()) {
            return source.toString().trim();
        }
        return switch (capability.type()) {
            case RUNTIME_ACTION -> "runtime-core";
            case SYSTEM_AGENT -> "system-agents";
            case TOOL_AGENT -> "tool-agents";
            case CUSTOM_AGENT -> "custom-agents";
            case PIPELINE -> "pipelines";
            case SKILL -> "skills";
            case RAG -> "rag";
        };
    }

    private static String scopePayload(
            long generation,
            CapabilityProfile profile,
            AgentRuntimeIsolationEnvelope envelope
    ) {
        if (envelope == null) {
            return generation + "|" + profile + "|anonymous";
        }
        return String.join("|",
                Long.toString(generation),
                profile == null ? "" : profile.name(),
                envelope.sessionId() == null ? "" : envelope.sessionId().toString(),
                empty(envelope.tenantId()),
                empty(envelope.projectId()),
                empty(envelope.userId()),
                String.join(",", envelope.roles()),
                String.join(",", envelope.permissions()),
                String.join(",", envelope.authorizedTenantIds()),
                String.join(",", envelope.authorizedProjectIds()),
                envelope.mode() == null ? "" : envelope.mode().name(),
                empty(envelope.requestSource()),
                empty(envelope.runtimeModeId()),
                empty(envelope.runtimeModeFingerprint()),
                empty(envelope.runtimeModeSelectedBy())
        );
    }

    private static String runtimeModeId(
            AgentCapabilityCatalogRequest request,
            AgentRuntimeIsolationEnvelope envelope
    ) {
        if (request != null && request.runtimeMode() != null) {
            return request.runtimeMode().id();
        }
        return envelope == null ? "" : envelope.runtimeModeId();
    }

    private static String runtimeModeFingerprint(
            AgentCapabilityCatalogRequest request,
            AgentRuntimeIsolationEnvelope envelope
    ) {
        String fromEnvelope = envelope == null ? "" : envelope.runtimeModeFingerprint();
        if (hasText(fromEnvelope)) {
            return fromEnvelope;
        }
        if (request != null && request.runtimeMode() != null) {
            return MODE_FINGERPRINT_SERVICE.fingerprint(request.runtimeMode());
        }
        return "";
    }

    private static String empty(String value) {
        return value == null ? "" : value.trim();
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private static String sha256(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder result = new StringBuilder(digest.length * 2);
            for (byte item : digest) {
                result.append(String.format("%02x", item));
            }
            return result.toString();
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException("SHA-256 недоступен", error);
        }
    }
}
