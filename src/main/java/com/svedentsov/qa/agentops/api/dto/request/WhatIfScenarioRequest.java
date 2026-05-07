package com.svedentsov.qa.agentops.api.dto.request;

import lombok.Builder;

@Builder
public record WhatIfScenarioRequest(
        String name,
        WhatIfSimulationRequest simulation,
        String createdBy
) {
}
