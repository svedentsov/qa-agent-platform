package com.svedentsov.qa.agentops.api.dto.request;

import java.util.Map;

public record SignalContractValidationRequest(
        Map<String, Object> payload,
        Map<String, Object> context,
        String createdBy
) {
}
