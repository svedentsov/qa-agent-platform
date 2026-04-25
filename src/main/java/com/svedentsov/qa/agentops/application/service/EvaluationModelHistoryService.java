package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.api.dto.response.EvaluationModelHistoryResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.util.UUID;

@Service
@RequiredArgsConstructor
public class EvaluationModelHistoryService {

    private final ModelValidationRunService runService;
    private final AgentOpsAuditService auditService;

    public Mono<EvaluationModelHistoryResponse> getHistory(UUID modelVersionId, int limit) {
        int resolvedLimit = Math.max(limit, 1);
        return Mono.zip(
                runService.getRuns(modelVersionId).take(resolvedLimit).collectList(),
                auditService.getAuditEvents("evaluation_model_version", modelVersionId, resolvedLimit).collectList()
        ).map(tuple -> EvaluationModelHistoryResponse.builder()
                .runs(tuple.getT1())
                .auditEvents(tuple.getT2())
                .build());
    }
}
