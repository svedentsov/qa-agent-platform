package com.svedentsov.qa.orchestration.runtime.postrun;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeImmutableMaps;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;

import java.util.List;
import java.util.Map;

/**
 * Хранит компактный набор данных Post Run Reviewer Output, передаваемый внутри контура post-run анализа agent runtime.
 */
public record PostRunReviewerOutput(
        PostRunReviewOutcome outcome,
        List<PostRunReviewerDecision> decisions,
        String summary,
        String rationale,
        String reviewerVersion,
        Map<String, Object> metadata
) {
    public PostRunReviewerOutput {
        outcome = outcome == null ? PostRunReviewOutcome.NO_OP : outcome;
        decisions = decisions == null ? List.of() : List.copyOf(decisions);
        summary = AgentRuntimeRedactor.redactText(summary);
        rationale = AgentRuntimeRedactor.redactText(rationale);
        reviewerVersion = reviewerVersion == null || reviewerVersion.isBlank() ? "" : reviewerVersion.trim();
        metadata = AgentRuntimeImmutableMaps.copyNestedNullableValues(AgentRuntimeRedactor.redactNullableMap(metadata));
    }
}
