package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.api.dto.request.ScoringSimulationRequest;
import com.svedentsov.qa.agentops.api.dto.response.ScoringSimulationResponse;
import com.svedentsov.qa.agentops.application.mapper.ScoringSimulationResponseMapper;
import com.svedentsov.qa.agentops.domain.evaluation.entity.AgentOpsEvaluationModelVersion;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationModelVersionRepository;
import com.svedentsov.qa.agentops.domain.scoring.service.ScoringEngine;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.util.UUID;

@Service
@RequiredArgsConstructor
public class ScoringSimulationService {

    private final AgentOpsEvaluationModelVersionRepository versionRepository;
    private final ScoringRuleResolver scoringRuleResolver;
    private final ScoringEngine scoringEngine;
    private final ScoringSimulationResponseMapper responseMapper;
    private final ModelValidationRunService validationRunService;

    public Mono<ScoringSimulationResponse> simulate(UUID modelVersionId, ScoringSimulationRequest request) {
        if (request.metricValues() == null || request.metricValues().isEmpty()) {
            return Mono.error(new IllegalArgumentException("metricValues must contain at least one metric"));
        }

        Mono<AgentOpsEvaluationModelVersion> versionMono = versionRepository.findById(modelVersionId)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Evaluation model version not found: " + modelVersionId)));

        return versionMono.zipWith(scoringRuleResolver.resolve(modelVersionId))
                .map(tuple -> responseMapper.map(
                        tuple.getT1(),
                        scoringEngine.calculate(modelVersionId, tuple.getT2(), request.metricValues())
                ))
                .flatMap(response -> validationRunService.recordSimulation(modelVersionId, response, "system")
                        .thenReturn(response));
    }
}
