package com.svedentsov.qa.orchestration.runtime.postrun;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeImmutableMaps;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;

import java.util.List;
import java.util.Map;

/**
 * Хранит компактный набор данных Post Run Reviewer Decision, передаваемый внутри контура post-run анализа agent runtime.
 */
public record PostRunReviewerDecision(
        PostRunReviewDecisionType type,
        String targetRef,
        String title,
        String summary,
        String rationale,
        Map<String, Object> patch,
        Map<String, Object> risk,
        double confidence,
        List<String> evidenceRefs,
        List<String> tags
) {
    public PostRunReviewerDecision {
        if (type == null) {
            throw new IllegalArgumentException("type is required");
        }
        targetRef = AgentRuntimeRedactor.redactText(targetRef);
        title = AgentRuntimeRedactor.redactText(title);
        summary = AgentRuntimeRedactor.redactText(summary);
        rationale = AgentRuntimeRedactor.redactText(rationale);
        patch = AgentRuntimeImmutableMaps.copyNestedNullableValues(AgentRuntimeRedactor.redactNullableMap(patch));
        risk = AgentRuntimeImmutableMaps.copyNestedNullableValues(AgentRuntimeRedactor.redactNullableMap(risk));
        evidenceRefs = evidenceRefs == null ? List.of() : evidenceRefs.stream()
                .filter(value -> value != null && !value.isBlank())
                .map(AgentRuntimeRedactor::redactText)
                .toList();
        tags = tags == null ? List.of() : tags.stream()
                .filter(value -> value != null && !value.isBlank())
                .map(AgentRuntimeRedactor::redactText)
                .toList();
    }
}
