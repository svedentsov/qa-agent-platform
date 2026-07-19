package com.svedentsov.qa.orchestration.runtime.loop;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionType;
import com.svedentsov.qa.orchestration.runtime.source.SourceHandle;

import java.util.*;
import java.util.regex.Pattern;

import static com.svedentsov.qa.orchestration.runtime.loop.SourceRequestPolicy.*;

/** Selects explicitly named bound sources. */
final class BoundSourceSelector {

    static AgentRuntimeDecision boundSourceDecision(String query, List<SourceHandle> sources) {
        if (sources.size() > 1) {
            List<SourceHandle> explicitlyNamed = explicitlyNamedSources(query, sources);
            if (explicitlyNamed.size() == 1 && !explicitlyRequestsAllBoundSources(query)) {
                return boundSourceDecision(query, explicitlyNamed);
            }
            if (explicitlyRequestsAllBoundSources(query)
                || explicitlyNamed.size() > 1
                || (explicitlyNamed.isEmpty() && explicitlyRequestsMultipleSources(query))) {
                return boundSourceListDecision(sources);
            }
            return AgentRuntimeDecision.controlledStopWithAnswer(
                ambiguousSourceClarification(sources),
                "Multiple accepted source versions need explicit user disambiguation before evidence retrieval."
            );
        }
        SourceHandle source = sources.getFirst();
        Map<String, Object> arguments = new LinkedHashMap<>();
        arguments.put("sourceId", source.sourceId().toString());
        arguments.put("versionId", source.versionId().toString());
        arguments.put("expectedContentHash", source.contentHash());
        arguments.put("maxBytes", 16_000);
        arguments.put("maxTokens", 1_000);
        if (prefersBoundSourceRead(query)) {
            arguments.put("offset", 0);
            return new AgentRuntimeDecision(
                AgentRuntimeDecisionType.SOURCE_READ,
                AgentRuntimeDecisionType.SOURCE_READ.name(),
                arguments,
                "Read the exact immutable accepted source version before model planning."
            );
        }
        arguments.put("query", query);
        arguments.put("method", "AUTO");
        arguments.put("limit", 5);
        return new AgentRuntimeDecision(
            AgentRuntimeDecisionType.SOURCE_SEARCH,
            AgentRuntimeDecisionType.SOURCE_SEARCH.name(),
            arguments,
            "Search the exact immutable accepted source version before model planning."
        );
    }

    static AgentRuntimeDecision boundSourceListDecision(List<SourceHandle> sources) {
        return new AgentRuntimeDecision(
            AgentRuntimeDecisionType.SOURCE_LIST,
            AgentRuntimeDecisionType.SOURCE_LIST.name(),
            Map.of("limit", Math.min(50, sources.size())),
            "Multiple explicitly requested source versions require deterministic discovery before resolution."
        );
    }

    static List<SourceHandle> explicitlyNamedSources(String query, List<SourceHandle> sources) {
        if (query == null || query.isBlank() || sources == null || sources.isEmpty()) {
            return List.of();
        }
        Map<SourceHandle, Integer> matchLengths = new LinkedHashMap<>();
        int longest = 0;
        for (SourceHandle source : sources) {
            int matchLength = sourceIdentityMatchLength(query, source);
            if (matchLength > 0) {
                matchLengths.put(source, matchLength);
                longest = Math.max(longest, matchLength);
            }
        }
        int longestMatch = longest;
        return matchLengths.entrySet().stream()
            .filter(entry -> entry.getValue() == longestMatch)
            .map(Map.Entry::getKey)
            .toList();
    }

    static int sourceIdentityMatchLength(String query, SourceHandle source) {
        if (source == null) {
            return 0;
        }
        List<String> identities = new ArrayList<>();
        identities.add(source.displayName());
        identities.add(source.sourceId().toString());
        identities.add(source.versionId().toString());
        if (source.aliases() != null) {
            identities.addAll(source.aliases());
        }
        return identities.stream()
            .filter(value -> value != null && !value.isBlank())
            .map(String::trim)
            .filter(identity -> Pattern.compile(
                "(?<![\\p{L}\\p{N}_.-])"
                    + Pattern.quote(identity)
                    + "(?![\\p{L}\\p{N}_.-])",
                Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE
            ).matcher(query).find())
            .mapToInt(String::length)
            .max()
            .orElse(0);
    }
}
