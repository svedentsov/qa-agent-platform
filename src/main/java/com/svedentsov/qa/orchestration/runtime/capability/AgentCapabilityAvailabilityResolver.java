package com.svedentsov.qa.orchestration.runtime.capability;

import com.svedentsov.qa.orchestration.config.AgentWorkflowProperties;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionArgumentsSnapshot;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeLogSanitizer;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Применяет проверки доступности возможностей и держит краткоживущий кэш результатов.
 */
final class AgentCapabilityAvailabilityResolver {

    private final List<CapabilityAvailabilityCheck> availabilityChecks;
    private final int cacheTtlSeconds;
    private final Map<String, CachedAvailability> availabilityCache = new ConcurrentHashMap<>();

    AgentCapabilityAvailabilityResolver(
            List<CapabilityAvailabilityCheck> availabilityChecks,
            AgentWorkflowProperties workflowProperties
    ) {
        this.availabilityChecks = List.copyOf(availabilityChecks == null ? List.of() : availabilityChecks);
        AgentWorkflowProperties properties = workflowProperties == null ? new AgentWorkflowProperties() : workflowProperties;
        this.cacheTtlSeconds = properties.getAvailabilityCacheTtlSeconds();
    }

    int cacheTtlSeconds() {
        return cacheTtlSeconds;
    }

    void clear() {
        availabilityCache.clear();
    }

    void invalidateIntegration(String integration) {
        String normalized = integration == null ? "" : integration.trim().toLowerCase();
        if (normalized.isBlank()) {
            clear();
            return;
        }
        availabilityCache.entrySet().removeIf(entry -> entry.getKey().contains("|integration:" + normalized + "|"));
    }

    AgentCapability apply(AgentCapability capability, AgentCapabilityCatalogRequest request, long generation) {
        if (capability == null || availabilityChecks.isEmpty()) {
            return capability;
        }
        CapabilityAvailability availability = cachedAvailability(capability, request, generation);
        return withAvailability(capability, availability);
    }

    private CapabilityAvailability cachedAvailability(
            AgentCapability capability,
            AgentCapabilityCatalogRequest request,
            long generation
    ) {
        if (cacheTtlSeconds <= 0) {
            return resolveAvailability(capability, request);
        }
        Instant now = Instant.now();
        String cacheKey = availabilityCacheKey(capability, request, generation);
        CachedAvailability cached = availabilityCache.get(cacheKey);
        if (cached != null && cached.expiresAt().isAfter(now)) {
            return cached.availability();
        }
        CapabilityAvailability availability = resolveAvailability(capability, request);
        availabilityCache.put(cacheKey, new CachedAvailability(availability, now.plusSeconds(cacheTtlSeconds)));
        return availability;
    }

    private CapabilityAvailability resolveAvailability(AgentCapability capability, AgentCapabilityCatalogRequest request) {
        return availabilityChecks.stream()
                .map(check -> checkAvailability(check, capability, request))
                .filter(result -> result != null && !result.isAvailable())
                .findFirst()
                .orElseGet(CapabilityAvailability::available);
    }

    private CapabilityAvailability checkAvailability(
            CapabilityAvailabilityCheck check,
            AgentCapability capability,
            AgentCapabilityCatalogRequest request
    ) {
        try {
            return check.check(new CapabilityAvailabilityRequest(
                    capability.name(),
                    request == null ? capability.profile() : request.profile(),
                    request == null ? null : request.isolationEnvelope(),
                    availabilityContext(capability)
            ));
        } catch (RuntimeException error) {
            return CapabilityAvailability.unavailable(
                    "Проверка доступности завершилась ошибкой: " + AgentRuntimeLogSanitizer.errorSummary(error)
            );
        }
    }

    private Map<String, Object> availabilityContext(AgentCapability capability) {
        Map<String, Object> context = new LinkedHashMap<>(capability.metadata());
        context.put("type", capability.type().name());
        context.put("requiresApproval", capability.requiresApproval());
        context.put("coreVisible", capability.coreVisible());
        context.put("deferrable", capability.deferrable());
        context.put("tags", capability.tags());
        return context;
    }

    private String availabilityCacheKey(
            AgentCapability capability,
            AgentCapabilityCatalogRequest request,
            long generation
    ) {
        StringBuilder key = new StringBuilder();
        key.append(generation).append('|');
        key.append(capability.name()).append('|');
        key.append(request == null ? capability.profile() : request.profile()).append('|');
        key.append("integration:").append(integrationKey(capability)).append('|');
        if (request != null && request.isolationEnvelope() != null) {
            key.append(nullToEmpty(request.isolationEnvelope().sessionId() == null
                    ? null
                    : request.isolationEnvelope().sessionId().toString())).append('|');
            key.append(nullToEmpty(request.isolationEnvelope().tenantId())).append('|');
            key.append(nullToEmpty(request.isolationEnvelope().projectId())).append('|');
            key.append(nullToEmpty(request.isolationEnvelope().userId())).append('|');
            key.append(String.join(",", request.isolationEnvelope().roles())).append('|');
            key.append(String.join(",", request.isolationEnvelope().permissions())).append('|');
            key.append(String.join(",", request.isolationEnvelope().authorizedTenantIds())).append('|');
            key.append(String.join(",", request.isolationEnvelope().authorizedProjectIds())).append('|');
            key.append(request.isolationEnvelope().mode() == null ? "" : request.isolationEnvelope().mode().name()).append('|');
            key.append(nullToEmpty(request.isolationEnvelope().requestSource()));
        }
        return key.toString();
    }

    private String integrationKey(AgentCapability capability) {
        if (capability == null) {
            return "";
        }
        String explicit = normalizedMetadataText(capability.metadata().get("requiredIntegration"));
        if (!explicit.isBlank()) {
            return explicit;
        }
        Object policy = capability.metadata().get("policy");
        if (policy instanceof Map<?, ?> policyMap) {
            Object integrations = policyMap.get("externalIntegrations");
            String key = firstIntegration(integrations);
            if (!key.isBlank()) {
                return key;
            }
        }
        for (String tag : capability.tags()) {
            String normalized = tag == null ? "" : tag.trim().toLowerCase();
            if (isIntegrationTag(normalized)) {
                return normalized;
            }
        }
        Object category = capability.metadata().get("category");
        if ("integrations".equals(normalizedMetadataText(category))) {
            return capability.name().split("-", 2)[0].toLowerCase();
        }
        return "";
    }

    private String firstIntegration(Object value) {
        if (value instanceof Iterable<?> iterable) {
            for (Object item : iterable) {
                String normalized = normalizedMetadataText(item);
                if (!normalized.isBlank()) {
                    return normalized;
                }
            }
            return "";
        }
        return normalizedMetadataText(value);
    }

    private String normalizedMetadataText(Object value) {
        String text = AgentRuntimeDecisionArgumentsSnapshot.stringValueOrNull(value);
        return text == null || text.isBlank() ? "" : text.trim().toLowerCase();
    }

    private boolean isIntegrationTag(String tag) {
        return tag.equals("jira")
                || tag.equals("confluence")
                || tag.equals("github")
                || tag.equals("jenkins")
                || tag.equals("slack")
                || tag.equals("cicd")
                || tag.equals("ci")
                || tag.equals("cd");
    }

    private AgentCapability withAvailability(AgentCapability capability, CapabilityAvailability availability) {
        return new AgentCapability(
                capability.name(),
                capability.type(),
                capability.description(),
                capability.profile(),
                capability.coreVisible(),
                capability.deferrable(),
                capability.requiresApproval(),
                availability,
                capability.metadata(),
                capability.tags()
        );
    }

    private String nullToEmpty(String value) {
        return value == null ? "" : value;
    }

    /**
     * Хранит компактный набор данных Cached Availability, передаваемый внутри контура каталога возможностей agent runtime.
     */
    private record CachedAvailability(CapabilityAvailability availability, Instant expiresAt) {
    }
}
