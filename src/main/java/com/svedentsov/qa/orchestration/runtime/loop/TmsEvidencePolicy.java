package com.svedentsov.qa.orchestration.runtime.loop;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeObservation;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;
import com.svedentsov.qa.orchestration.runtime.evidence.AgentRuntimeGroundedFinalGate;

import java.util.*;

import static com.svedentsov.qa.orchestration.runtime.loop.DecisionRuleText.*;
import static com.svedentsov.qa.orchestration.runtime.loop.SourceRequestPolicy.*;

/** Read-only TMS evidence requirements. */
final class TmsEvidencePolicy {

    static AgentRuntimeDecision tmsTitleEvidenceDecision(AgentRuntimeState state, String rationale, String policyOverride) {
        Map<String, Object> arguments = new LinkedHashMap<>();
        arguments.put("query", state.request().query());
        arguments.put("topK", 20);
        arguments.put("domain", "TMS");
        arguments.put("intent", "test_case_title_lookup");
        arguments.put("requiredEvidence", true);
        arguments.put("policyOverride", policyOverride);
        return AgentRuntimeDecision.callRag(arguments, rationale);
    }

    static boolean requiresTmsTitleEvidence(AgentRuntimeState state) {
        String query = state == null || state.request() == null ? null : state.request().query();
        if (query == null || query.isBlank()) {
            return false;
        }
        String normalized = query.toLowerCase(Locale.ROOT);
        boolean mentionsTests = containsAny(normalized,
            "тест", "test", "test-case", "test case", "tms");
        boolean asksForNamesOrList = containsAny(normalized,
            "назв", "список", "перечень", "все ", "all ", "names", "titles", "list");
        boolean asksForRelatedFunctionality = containsAny(normalized,
            "функциональ", "связан", "related", "feature", "functionality", "по ");
        return mentionsTests && asksForNamesOrList && asksForRelatedFunctionality;
    }

    static boolean hasTmsEvidenceObservation(AgentRuntimeState state) {
        if (state == null || state.observations() == null || state.observations().isEmpty()) {
            return false;
        }
        return state.observations().stream().anyMatch(observation ->
                SourceRequestPolicy.isTmsEvidenceObservation(observation)
                        && observation.status() == AgentRuntimeObservation.Status.SUCCESS
                        && observation.details() != null
                        && Boolean.TRUE.equals(observation.details().get(
                                AgentRuntimeGroundedFinalGate.OBSERVATION_REGISTRY_EVIDENCE_VALIDATED
                        ))
        );
    }

    static boolean hasExplicitSource(AgentRuntimeState state) {
        if (state == null || state.request() == null) {
            return false;
        }
        return (state.request().fileIds() != null && !state.request().fileIds().isEmpty())
            || (state.request().knowledgePageIds() != null && !state.request().knowledgePageIds().isEmpty())
            || !boundSources(state).isEmpty();
    }
}
