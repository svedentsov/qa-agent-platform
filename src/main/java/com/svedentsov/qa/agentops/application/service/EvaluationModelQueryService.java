package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.api.dto.response.EvaluationModelSummaryResponse;
import com.svedentsov.qa.agentops.api.dto.response.EvaluationModelRuleResponse;
import com.svedentsov.qa.agentops.api.dto.response.EvaluationModelVersionResponse;
import com.svedentsov.qa.agentops.domain.evaluation.entity.AgentOpsEvaluationModel;
import com.svedentsov.qa.agentops.domain.evaluation.entity.AgentOpsEvaluationModelMetricRule;
import com.svedentsov.qa.agentops.domain.evaluation.entity.AgentOpsEvaluationModelVersion;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationModelMetricRuleRepository;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationModelRepository;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationModelVersionRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

@Service
@RequiredArgsConstructor
public class EvaluationModelQueryService {

    private final AgentOpsEvaluationModelRepository modelRepository;
    private final AgentOpsEvaluationModelVersionRepository versionRepository;
    private final AgentOpsEvaluationModelMetricRuleRepository ruleRepository;

    public Flux<EvaluationModelSummaryResponse> getModels(UUID projectId) {
        return modelRepository.findAvailableForProject(projectId)
                .map(this::mapModel);
    }

    public Flux<EvaluationModelVersionResponse> getVersions(UUID modelId) {
        return versionRepository.findByModelIdOrderByCreatedAtDesc(modelId)
                .map(this::mapVersion);
    }

    public Flux<EvaluationModelRuleResponse> getRules(UUID modelVersionId) {
        return versionRepository.findById(modelVersionId)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Evaluation model version not found: " + modelVersionId)))
                .flatMapMany(ignored -> ruleRepository.findByModelVersionIdOrderBySortOrderAsc(modelVersionId))
                .map(this::mapRule);
    }

    private EvaluationModelSummaryResponse mapModel(AgentOpsEvaluationModel model) {
        return EvaluationModelSummaryResponse.builder()
                .id(model.getId())
                .projectId(model.getProjectId())
                .name(model.getName())
                .description(model.getDescription())
                .status(model.getStatus())
                .draftVersionId(model.getDraftVersionId())
                .publishedVersionId(model.getPublishedVersionId())
                .createdAt(model.getCreatedAt())
                .updatedAt(model.getUpdatedAt())
                .build();
    }

    private EvaluationModelVersionResponse mapVersion(AgentOpsEvaluationModelVersion version) {
        return EvaluationModelVersionResponse.builder()
                .id(version.getId())
                .modelId(version.getModelId())
                .version(version.getVersion())
                .status(version.getStatus())
                .formula(version.getFormula())
                .publishedAt(version.getPublishedAt())
                .createdAt(version.getCreatedAt())
                .updatedAt(version.getUpdatedAt())
                .build();
    }

    private EvaluationModelRuleResponse mapRule(AgentOpsEvaluationModelMetricRule rule) {
        return EvaluationModelRuleResponse.builder()
                .id(rule.getId())
                .modelVersionId(rule.getModelVersionId())
                .metricId(rule.getMetricId())
                .groupId(rule.getGroupId())
                .weightPercent(rule.getWeightPercent())
                .minValue(rule.getMinValue())
                .targetValue(rule.getTargetValue())
                .warnThreshold(rule.getWarnThreshold())
                .failThreshold(rule.getFailThreshold())
                .aggregation(rule.getAggregation())
                .hardGate(rule.isHardGate())
                .included(rule.isIncluded())
                .sortOrder(rule.getSortOrder())
                .build();
    }
}
