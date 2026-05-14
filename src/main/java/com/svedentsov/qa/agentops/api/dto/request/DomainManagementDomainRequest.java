package com.svedentsov.qa.agentops.api.dto.request;

import lombok.Builder;

import java.util.List;
import java.util.UUID;

@Builder
public record DomainManagementDomainRequest(
        UUID projectId,
        String code,
        String name,
        String description,
        String parentCode,
        String domainType,
        Integer sortOrder,
        String status,
        Boolean createProfile,
        String profileCode,
        String profileName,
        String profileDescription,
        UUID inheritsFromModelId,
        Boolean baseProfile,
        List<String> supportedAgentTypes,
        String updatedBy
) {
}
