package com.svedentsov.qa.agentops.api.dto.request;

import lombok.Builder;

import java.util.List;
import java.util.UUID;

@Builder
public record DomainProfileCreateRequest(
        UUID projectId,
        String domainCode,
        String profileCode,
        String name,
        String description,
        UUID inheritsFromModelId,
        Boolean baseProfile,
        List<String> supportedAgentTypes,
        String createdBy
) {
}
