package com.svedentsov.qa.agentops.api.dto.request;

import java.util.List;
import java.util.Map;
import java.util.UUID;

public record SignalUpsertRequest(
        String code,
        String displayName,
        String category,
        String signalType,
        String status,
        UUID sourceId,
        String dataType,
        String unit,
        String frequency,
        Boolean required,
        String description,
        String owner,
        List<String> domains,
        List<String> derivedSignalCodes,
        List<String> sourceSignalCodes,
        String formula,
        Map<String, Object> formulaConfig,
        Map<String, Object> qualityThresholds,
        String changedBy
) {
}
