package com.svedentsov.qa.orchestration.runtime.approval;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeImmutableMaps;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Безопасная типизированная модель предпросмотра изменений для происхождения подтверждения без сырой полезной нагрузки.
 */
record AgentRuntimeApprovalDiffPreviewDetails(String raw) {

    private static final int PREVIEW_LIMIT = 1_000;

    static AgentRuntimeApprovalDiffPreviewDetails from(AgentRuntimeDecision decision) {
        return new AgentRuntimeApprovalDiffPreviewDetails(AgentRuntimeApprovalContextValues.firstNonBlank(
                AgentRuntimeApprovalContextValues.argument(decision, "diff"),
                AgentRuntimeApprovalContextValues.argument(decision, "patch"),
                AgentRuntimeApprovalContextValues.argument(decision, "preview"),
                AgentRuntimeApprovalContextValues.argument(decision, "newContent")
        ));
    }

    Map<String, Object> toMap() {
        Map<String, Object> preview = new LinkedHashMap<>();
        preview.put("available", raw != null);
        preview.put("rawPayloadIncluded", false);
        if (raw != null) {
            String safe = AgentRuntimeRedactor.redactText(raw);
            preview.put("length", raw.length());
            preview.put("preview", safe.length() <= PREVIEW_LIMIT ? safe : safe.substring(0, PREVIEW_LIMIT) + "...");
            preview.put("truncated", safe.length() > PREVIEW_LIMIT);
        }
        return AgentRuntimeImmutableMaps.copyNullableValues(preview);
    }
}
