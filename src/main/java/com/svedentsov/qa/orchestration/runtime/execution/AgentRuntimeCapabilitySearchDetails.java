package com.svedentsov.qa.orchestration.runtime.execution;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeImmutableMaps;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapability;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityDiscovery;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Typed, redacted details for a deterministic capability-search result. */
public record AgentRuntimeCapabilitySearchDetails(
        String query,
        String type,
        String tag,
        String domain,
        String scope,
        List<AgentCapabilityDiscovery.RankedMatch> rankedMatches,
        Map<String, Object> ranking,
        int requestedLimit
) {

    public AgentRuntimeCapabilitySearchDetails {
        query = normalizeAndRedact(query);
        type = normalizeAndRedact(type);
        tag = normalizeAndRedact(tag);
        domain = normalizeAndRedact(domain);
        scope = normalizeAndRedact(scope);
        rankedMatches = List.copyOf(rankedMatches == null ? List.of() : rankedMatches);
        ranking = AgentRuntimeImmutableMaps.copyNestedNullableValues(ranking);
        requestedLimit = Math.max(1, Math.min(requestedLimit <= 0 ? 10 : requestedLimit, 10));
    }

    public AgentRuntimeCapabilitySearchDetails(
            String query,
            String type,
            String tag,
            List<AgentCapability> matches
    ) {
        this(
                query,
                type,
                tag,
                null,
                null,
                (matches == null ? List.<AgentCapability>of() : matches).stream()
                        .map(capability -> new AgentCapabilityDiscovery.RankedMatch(capability, 0, List.of()))
                        .toList(),
                Map.of(),
                10
        );
    }

    public Map<String, Object> toMap() {
        Map<String, Object> details = new LinkedHashMap<>();
        putIfPresent(details, "query", query);
        putIfPresent(details, "type", type);
        putIfPresent(details, "tag", tag);
        putIfPresent(details, "domain", domain);
        putIfPresent(details, "scope", scope);
        details.put("count", rankedMatches.size());
        details.put("limit", requestedLimit);
        details.put("matches", rankedMatches.stream()
                .map(this::searchMatch)
                .toList());
        if (!ranking.isEmpty()) {
            details.put("ranking", ranking);
        }
        return AgentRuntimeImmutableMaps.copyNestedNullableValues(details);
    }

    private Map<String, Object> searchMatch(AgentCapabilityDiscovery.RankedMatch match) {
        Map<String, Object> result = new LinkedHashMap<>(
                AgentRuntimeCapabilityDetails.searchMatch(match.capability()).toMap()
        );
        result.put("score", match.score());
        result.put("rankingSignals", match.signals());
        result.put("schemaLoaded", false);
        result.put("describeRequiredBeforeExecute", true);
        return AgentRuntimeImmutableMaps.copyNestedNullableValues(result);
    }

    private static String normalize(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private static String normalizeAndRedact(String value) {
        String normalized = normalize(value);
        return normalized == null ? null : AgentRuntimeRedactor.redactText(normalized);
    }

    private static void putIfPresent(Map<String, Object> target, String key, Object value) {
        if (value != null) {
            target.put(key, value);
        }
    }
}
