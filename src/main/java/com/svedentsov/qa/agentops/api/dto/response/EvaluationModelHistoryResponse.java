package com.svedentsov.qa.agentops.api.dto.response;

import lombok.Builder;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Builder
public record EvaluationModelHistoryResponse(
        List<ModelRunDto> runs,
        List<AgentOpsAuditEventResponse> auditEvents
) {

    @Builder
    public record ModelRunDto(
            UUID id,
            UUID modelVersionId,
            String runType,
            String status,
            BigDecimal totalWeightPercent,
            BigDecimal totalScore,
            String verdict,
            List<String> issues,
            Map<String, Object> details,
            String createdBy,
            OffsetDateTime createdAt
    ) {
    }
}
