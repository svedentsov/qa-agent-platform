package com.svedentsov.qa.agentops.api.dto.request;

import jakarta.validation.constraints.NotBlank;
import lombok.Builder;

import java.util.Map;

@Builder
public record ObservabilityDashboardPresetRequest(
        @NotBlank String name,
        Map<String, Object> filterConfig,
        Map<String, Object> layoutConfig,
        Boolean isDefault
) {
}
