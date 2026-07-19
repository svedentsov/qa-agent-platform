package com.svedentsov.qa.orchestration.runtime.loop;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;

import java.util.Optional;

import static com.svedentsov.qa.orchestration.runtime.loop.TmsEvidencePolicy.*;
import static com.svedentsov.qa.orchestration.runtime.loop.BoundSourceSelector.*;
import static com.svedentsov.qa.orchestration.runtime.loop.SourceRequestPolicy.*;

/** Ordered decision rule: explicit-source-evidence. */
final class ExplicitSourceEvidenceDecisionRule implements AgentRuntimeDecisionRule {

    @Override
    public String id() {
        return "explicit-source-evidence";
    }

    @Override
    public Optional<AgentRuntimeDecision> evaluate(AgentRuntimeState state) {
        String query = state.request().query();
        if (!hasExplicitSource(state) || !shouldInspectExplicitSourceBeforeModelPlanning(query)) {
            return Optional.empty();
        }
        java.util.List<com.svedentsov.qa.orchestration.runtime.source.SourceHandle> boundSources = boundSources(state);
        if (!boundSources.isEmpty()) {
            return Optional.of(boundSourceDecision(query, boundSources));
        }
        java.util.Map<String, Object> arguments = new java.util.LinkedHashMap<>();
        arguments.put("query", query);
        arguments.put("requiredEvidence", true);
        arguments.put("policyOverride", "EXPLICIT_SOURCE_REQUIRES_RAG_BEFORE_MODEL_PLANNING");
        return Optional.of(AgentRuntimeDecision.callRag(
            arguments,
            "Explicit source context should be inspected before model planning."
        ));
    }
}
