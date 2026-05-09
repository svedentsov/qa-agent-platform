package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.api.dto.response.EvaluationModelHistoryResponse;
import com.svedentsov.qa.agentops.api.dto.response.EvaluationModelValidationResponse;
import com.svedentsov.qa.agentops.api.dto.response.ScoringSimulationResponse;
import com.svedentsov.qa.agentops.domain.evaluation.entity.AgentOpsModelValidationRun;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsModelValidationRunRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class ModelValidationRunService {

    private final AgentOpsModelValidationRunRepository runRepository;
    private final AgentOpsJsonService jsonService;
    private final AgentOpsActorResolver actorResolver;

    public Mono<Void> recordValidation(EvaluationModelValidationResponse validation, String createdBy) {
        List<String> issues = new ArrayList<>();
        if (validation.errors() != null) {
            issues.addAll(validation.errors());
        }
        if (validation.warnings() != null) {
            issues.addAll(validation.warnings());
        }
        return actorResolver.resolve(createdBy)
                .flatMap(actor -> {
                    AgentOpsModelValidationRun run = AgentOpsModelValidationRun.builder()
                            .modelVersionId(validation.modelVersionId())
                            .runType("validation")
                            .status(validation.valid() ? "valid" : "invalid")
                            .totalWeightPercent(validation.totalWeightPercent())
                            .issues(jsonService.toJson(issues))
                            .details(jsonService.toJson(Map.of(
                                    "errors", validation.errors() == null ? List.of() : validation.errors(),
                                    "warnings", validation.warnings() == null ? List.of() : validation.warnings()
                            )))
                            .createdBy(actor)
                            .build();
                    return runRepository.save(run).then();
                });
    }

    public Mono<Void> recordSimulation(UUID modelVersionId, ScoringSimulationResponse simulation, String createdBy) {
        return actorResolver.resolve(createdBy)
                .flatMap(actor -> {
                    AgentOpsModelValidationRun run = AgentOpsModelValidationRun.builder()
                            .modelVersionId(modelVersionId)
                            .runType("simulation")
                            .status("completed")
                            .totalScore(simulation.totalScore())
                            .verdict(simulation.verdict())
                            .issues(jsonService.toJson(List.of()))
                            .details(jsonService.toJson(Map.of(
                                    "agentMetricCount", simulation.metricScores() == null ? 0 : simulation.metricScores().size(),
                                    "hardGateCount", simulation.hardGateResults() == null ? 0 : simulation.hardGateResults().size()
                            )))
                            .createdBy(actor)
                            .build();
                    return runRepository.save(run).then();
                });
    }

    public Flux<EvaluationModelHistoryResponse.ModelRunDto> getRuns(UUID modelVersionId) {
        return runRepository.findByModelVersionIdOrderByCreatedAtDesc(modelVersionId)
                .map(this::mapRun);
    }

    private EvaluationModelHistoryResponse.ModelRunDto mapRun(AgentOpsModelValidationRun run) {
        return EvaluationModelHistoryResponse.ModelRunDto.builder()
                .id(run.getId())
                .modelVersionId(run.getModelVersionId())
                .runType(run.getRunType())
                .status(run.getStatus())
                .totalWeightPercent(run.getTotalWeightPercent())
                .totalScore(run.getTotalScore())
                .verdict(run.getVerdict())
                .issues(jsonService.toStringList(run.getIssues()))
                .details(jsonService.toMap(run.getDetails()))
                .createdBy(run.getCreatedBy())
                .createdAt(run.getCreatedAt())
                .build();
    }

}
