package com.svedentsov.qa.orchestration.runtime.mode;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeImmutableMaps;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Результат выбора режима для одного runtime turn или worker-задачи.
 *
 * <p>Resolution хранит запрошенный и эффективный режим, источник выбора, fingerprint
 * и причину fallback. Этот объект безопасно класть в {@code AgentContext}: он не содержит
 * prompt templates, секретов или пользовательских payloads.</p>
 */
public record AgentRuntimeModeResolution(
    String requestedModeId,
    AgentRuntimeModeSpec effectiveMode,
    AgentRuntimeModeSelectionSource selectedBy,
    String fallbackFrom,
    String fallbackReason,
    String fingerprint,
    boolean strictEnforcement
) {

    public AgentRuntimeModeResolution {
        requestedModeId = clean(requestedModeId);
        if (effectiveMode == null) {
            throw new IllegalArgumentException("Нужно указать эффективный режим агентской среды");
        }
        selectedBy = selectedBy == null ? AgentRuntimeModeSelectionSource.SYSTEM_DEFAULT : selectedBy;
        fallbackFrom = clean(fallbackFrom);
        fallbackReason = clean(fallbackReason);
        fingerprint = clean(fingerprint);
    }

    public Map<String, Object> traceSummary() {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("requested", requestedModeId);
        details.put("effective", effectiveMode.id());
        details.put("selectedBy", selectedBy.name());
        details.put("fingerprint", fingerprint);
        details.put("strictEnforcement", strictEnforcement);
        if (!fallbackFrom.isBlank()) {
            details.put("fallbackFrom", fallbackFrom);
        }
        if (!fallbackReason.isBlank()) {
            details.put("fallbackReason", fallbackReason);
        }
        details.put("policy", effectiveMode.traceSummary(fingerprint));
        return AgentRuntimeImmutableMaps.copyNestedNullableValues(details);
    }

    private static String clean(String value) {
        return value == null ? "" : value.trim();
    }
}
