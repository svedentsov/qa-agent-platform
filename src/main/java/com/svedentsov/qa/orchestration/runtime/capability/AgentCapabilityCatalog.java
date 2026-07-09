package com.svedentsov.qa.orchestration.runtime.capability;

import com.svedentsov.qa.orchestration.runtime.CapabilityProfile;
import com.svedentsov.qa.orchestration.runtime.mode.AgentRuntimeModeSpec;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/**
 * Снимок возможностей, видимых планировщику агентской среды для конкретного профиля возможностей.
 *
 * <p>Catalog разделяет executable/visible возможности и deferrable возможности,
 * которые можно показать как недоступные или требующие конфигурации. Fingerprint
 * используется в trace, чтобы понимать, каким набором инструментов пользовался loop.</p>
 */
public record AgentCapabilityCatalog(
        long generation,
        CapabilityProfile profile,
        Instant builtAt,
        List<AgentCapability> visible,
        List<AgentCapability> deferrable,
        AgentToolsetRuntimeSnapshot toolsetSnapshot,
        AgentRuntimeModeSpec runtimeMode
) {

    public AgentCapabilityCatalog {
        profile = profile == null ? CapabilityProfile.AGENT : profile;
        builtAt = builtAt == null ? Instant.now() : builtAt;
        visible = List.copyOf(visible == null ? List.of() : visible);
        deferrable = List.copyOf(deferrable == null ? List.of() : deferrable);
        toolsetSnapshot = toolsetSnapshot == null
                ? AgentToolsetRuntimeSnapshot.from(
                        generation,
                        profile,
                        runtimeMode == null ? null : new AgentCapabilityCatalogRequest(profile, null, List.of(), runtimeMode),
                        visible,
                        deferrable,
                        0
                )
                : toolsetSnapshot;
    }

    public AgentCapabilityCatalog(
            long generation,
            CapabilityProfile profile,
            Instant builtAt,
            List<AgentCapability> visible,
            List<AgentCapability> deferrable,
            AgentToolsetRuntimeSnapshot toolsetSnapshot
    ) {
        this(generation, profile, builtAt, visible, deferrable, toolsetSnapshot, null);
    }

    public AgentCapabilityCatalog(
            long generation,
            CapabilityProfile profile,
            Instant builtAt,
            List<AgentCapability> visible,
            List<AgentCapability> deferrable
    ) {
        this(
                generation,
                profile,
                builtAt,
                visible,
                deferrable,
                AgentToolsetRuntimeSnapshot.from(generation, profile, null, visible, deferrable, 0),
                null
        );
    }

    public List<AgentCapability> allCapabilities() {
        return Stream.concat(visible.stream(), deferrable.stream()).toList();
    }

    public List<String> allCapabilityNames() {
        return allCapabilities().stream()
                .map(AgentCapability::name)
                .sorted()
                .toList();
    }

    public String toolsetFingerprint() {
        String payload = generation + "|" + profile + "|" + allCapabilities().stream()
                .map(capability -> String.join(
                        ":",
                        capability.name(),
                        capability.type().name(),
                        capability.availability().status().name(),
                        Boolean.toString(capability.requiresApproval())
                ))
                .sorted()
                .reduce((left, right) -> left + "|" + right)
                .orElse("");
        return sha256(payload);
    }

    public Map<String, Object> traceSummary() {
        return AgentCapabilityCatalogTraceSummary.from(this).toMap();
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
