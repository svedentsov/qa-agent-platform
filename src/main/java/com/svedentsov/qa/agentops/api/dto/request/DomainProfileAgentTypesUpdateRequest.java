package com.svedentsov.qa.agentops.api.dto.request;

import lombok.Builder;

import java.util.List;

@Builder
public record DomainProfileAgentTypesUpdateRequest(
        List<String> agentTypes,
        String updatedBy
) {
}
