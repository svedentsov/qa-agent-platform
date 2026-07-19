package com.svedentsov.qa.assistant.contract;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/** Stable workflow result projected at the assistant boundary. */
public record AssistantWorkflowResult(
        String assistantName,
        Status status,
        String summary,
        Map<String, Object> details
) {
    public enum Status {
        SUCCESS,
        FAILURE,
        PENDING
    }

    public AssistantWorkflowResult {
        if (status == null) {
            throw new IllegalArgumentException("status is required");
        }
        assistantName = assistantName == null ? "" : assistantName;
        summary = summary == null ? "" : summary;
        details = details == null
                ? Map.of()
                : Collections.unmodifiableMap(new LinkedHashMap<>(details));
    }
}
