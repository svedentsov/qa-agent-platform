package com.svedentsov.qa.orchestration.runtime.postrun;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;

/**
 * Хранит компактный набор данных Post Run Candidate Ref, передаваемый внутри контура post-run анализа agent runtime.
 */
public record PostRunCandidateRef(
        String refType,
        String refId,
        String decisionType,
        String targetRef,
        String status,
        String message
) {
    public PostRunCandidateRef {
        refType = clean(refType);
        refId = clean(refId);
        decisionType = clean(decisionType);
        targetRef = AgentRuntimeRedactor.redactText(targetRef);
        status = clean(status);
        message = AgentRuntimeRedactor.redactText(message);
    }

    public boolean success() {
        return "CREATED".equals(status) || "DUPLICATE".equals(status);
    }

    private static String clean(String value) {
        return value == null || value.isBlank() ? "" : value.trim();
    }
}
