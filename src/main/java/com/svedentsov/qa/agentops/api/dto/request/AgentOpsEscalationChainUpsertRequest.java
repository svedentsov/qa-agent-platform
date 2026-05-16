package com.svedentsov.qa.agentops.api.dto.request;

import lombok.Builder;

import java.util.List;
import java.util.UUID;

@Builder
public record AgentOpsEscalationChainUpsertRequest(
        UUID projectId,
        UUID modelVersionId,
        String code,
        String name,
        String description,
        String ownerTeam,
        String primaryChannel,
        Boolean primary,
        Boolean active,
        List<EscalationStepRequest> steps,
        String actor
) {

    @Builder
    public record EscalationStepRequest(
            UUID id,
            int stepNumber,
            String title,
            String targetType,
            String target,
            Integer waitMinutes,
            String actionType,
            Boolean terminal,
            int sortOrder
    ) {
    }
}
