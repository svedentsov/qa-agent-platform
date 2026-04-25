package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.api.dto.request.EvaluationModelRequest;
import com.svedentsov.qa.agentops.api.dto.request.EvaluationModelRulesUpdateRequest;
import com.svedentsov.qa.agentops.api.dto.request.EvaluationModelVersionRequest;
import com.svedentsov.qa.agentops.api.dto.response.EvaluationModelSummaryResponse;
import com.svedentsov.qa.agentops.api.dto.response.EvaluationModelValidationResponse;
import com.svedentsov.qa.agentops.api.dto.response.EvaluationModelVersionResponse;
import com.svedentsov.qa.agentops.domain.evaluation.entity.AgentOpsEvaluationModel;
import com.svedentsov.qa.agentops.domain.evaluation.entity.AgentOpsEvaluationModelMetricRule;
import com.svedentsov.qa.agentops.domain.evaluation.entity.AgentOpsEvaluationModelVersion;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationModelMetricRuleRepository;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationModelRepository;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationModelVersionRepository;
import io.r2dbc.postgresql.codec.Json;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class EvaluationModelCommandService {

    private final AgentOpsEvaluationModelRepository modelRepository;
    private final AgentOpsEvaluationModelVersionRepository versionRepository;
    private final AgentOpsEvaluationModelMetricRuleRepository ruleRepository;
    private final EvaluationModelValidationService validationService;
    private final AgentOpsAuditService auditService;
    private final ModelValidationRunService validationRunService;
    private final MetricsHubSnapshotService metricsHubSnapshotService;

    public Mono<EvaluationModelSummaryResponse> createModel(EvaluationModelRequest request) {
        if (request.name() == null || request.name().isBlank()) {
            return Mono.error(new IllegalArgumentException("Model name is required"));
        }

        AgentOpsEvaluationModel model = AgentOpsEvaluationModel.builder()
                .projectId(request.projectId())
                .name(request.name().trim())
                .description(request.description())
                .status("draft")
                .createdBy(defaultUser(request.createdBy()))
                .build();

        return modelRepository.save(model)
                .flatMap(saved -> {
                    AgentOpsEvaluationModelVersion version = draftVersion(saved.getId(), "0.1.0", request.createdBy());
                    return versionRepository.save(version)
                            .flatMap(savedVersion -> {
                                saved.setDraftVersionId(savedVersion.getId());
                                return modelRepository.save(saved);
                            });
                })
                .map(this::mapModel)
                .flatMap(response -> auditService.record(
                                response.projectId(),
                                "evaluation_model",
                                response.id(),
                                "create",
                                request.createdBy(),
                                java.util.Map.of("name", response.name())
                        )
                        .thenReturn(response));
    }

    public Mono<EvaluationModelVersionResponse> createVersion(UUID modelId, EvaluationModelVersionRequest request) {
        return modelRepository.findById(modelId)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Evaluation model not found: " + modelId)))
                .flatMap(model -> {
                    String versionName = request.version() == null || request.version().isBlank()
                            ? nextDraftVersionName()
                            : request.version().trim();
                    AgentOpsEvaluationModelVersion version = draftVersion(modelId, versionName, request.createdBy());
                    return versionRepository.save(version)
                            .flatMap(savedVersion -> copyRulesIfRequested(request.sourceVersionId(), savedVersion.getId())
                                    .then(Mono.defer(() -> {
                                        model.setDraftVersionId(savedVersion.getId());
                                        model.setStatus("draft");
                                        return modelRepository.save(model).thenReturn(savedVersion);
                                    })));
                })
                .map(this::mapVersion)
                .flatMap(response -> auditService.record(
                                null,
                                "evaluation_model_version",
                                response.id(),
                                "create_version",
                                request.createdBy(),
                                java.util.Map.of("modelId", modelId.toString(), "version", response.version())
                        )
                        .thenReturn(response));
    }

    public Mono<EvaluationModelValidationResponse> updateRules(UUID modelVersionId, EvaluationModelRulesUpdateRequest request) {
        if (request.rules() == null) {
            return Mono.error(new IllegalArgumentException("rules must not be null"));
        }

        return versionRepository.findById(modelVersionId)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Evaluation model version not found: " + modelVersionId)))
                .flatMap(version -> {
                    if ("published".equalsIgnoreCase(version.getStatus())) {
                        return Mono.error(new IllegalArgumentException("Published model versions are immutable"));
                    }
                    List<AgentOpsEvaluationModelMetricRule> rules = request.rules().stream()
                            .map(rule -> mapRule(modelVersionId, rule))
                            .toList();
                    return ruleRepository.deleteByModelVersionId(modelVersionId)
                            .thenMany(ruleRepository.saveAll(rules))
                            .then(validate(modelVersionId))
                            .flatMap(validation -> auditService.record(
                                            null,
                                            "evaluation_model_version",
                                            modelVersionId,
                                            "update_rules",
                                            "system",
                                            java.util.Map.of("rulesCount", rules.size())
                                    )
                                    .thenReturn(validation));
                });
    }

    public Mono<EvaluationModelValidationResponse> validate(UUID modelVersionId) {
        return validationService.validate(modelVersionId)
                .flatMap(validation -> validationRunService.recordValidation(validation, "system")
                        .thenReturn(validation));
    }

    public Mono<EvaluationModelVersionResponse> publish(UUID modelVersionId) {
        return validate(modelVersionId)
                .flatMap(validation -> {
                    if (!validation.valid()) {
                        return Mono.error(new IllegalArgumentException("Model version is invalid: " + validation.errors()));
                    }
                    return versionRepository.findById(modelVersionId);
                })
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Evaluation model version not found: " + modelVersionId)))
                .flatMap(version -> {
                    version.setStatus("published");
                    version.setPublishedAt(OffsetDateTime.now(ZoneOffset.UTC));
                    return versionRepository.save(version)
                            .flatMap(savedVersion -> modelRepository.findById(savedVersion.getModelId())
                                    .flatMap(model -> {
                                        model.setStatus("active");
                                        model.setPublishedVersionId(savedVersion.getId());
                                        if (savedVersion.getId().equals(model.getDraftVersionId())) {
                                            model.setDraftVersionId(null);
                                        }
                                        return modelRepository.save(model).thenReturn(savedVersion);
                                    }));
                })
                .flatMap(version -> auditService.record(
                                null,
                                "evaluation_model_version",
                                version.getId(),
                                "publish",
                                version.getCreatedBy(),
                                java.util.Map.of("modelId", version.getModelId().toString(), "version", version.getVersion())
                        )
                        .then(metricsHubSnapshotService.invalidateAll())
                        .thenReturn(version))
                .map(this::mapVersion);
    }

    private Mono<Void> copyRulesIfRequested(UUID sourceVersionId, UUID targetVersionId) {
        if (sourceVersionId == null) {
            return Mono.empty();
        }
        return ruleRepository.findByModelVersionIdOrderBySortOrderAsc(sourceVersionId)
                .map(rule -> copyRule(rule, targetVersionId))
                .collectList()
                .flatMapMany(ruleRepository::saveAll)
                .then();
    }

    private AgentOpsEvaluationModelVersion draftVersion(UUID modelId, String version, String createdBy) {
        return AgentOpsEvaluationModelVersion.builder()
                .modelId(modelId)
                .version(version)
                .status("draft")
                .formula("weighted_sum")
                .normalizationConfig(Json.of("{}"))
                .verdictThresholds(Json.of("{\"pass\":80,\"warn\":60,\"fail\":40}"))
                .createdBy(defaultUser(createdBy))
                .build();
    }

    private AgentOpsEvaluationModelMetricRule mapRule(
            UUID modelVersionId,
            EvaluationModelRulesUpdateRequest.MetricRuleRequest request
    ) {
        return AgentOpsEvaluationModelMetricRule.builder()
                .modelVersionId(modelVersionId)
                .metricId(request.metricId())
                .groupId(request.groupId())
                .weightPercent(request.weightPercent())
                .minValue(request.minValue())
                .targetValue(request.targetValue())
                .warnThreshold(request.warnThreshold())
                .failThreshold(request.failThreshold())
                .aggregation(request.aggregation() == null ? "average" : request.aggregation())
                .hardGate(request.hardGate())
                .included(request.included() == null || request.included())
                .sortOrder(request.sortOrder())
                .build();
    }

    private AgentOpsEvaluationModelMetricRule copyRule(AgentOpsEvaluationModelMetricRule source, UUID targetVersionId) {
        return AgentOpsEvaluationModelMetricRule.builder()
                .modelVersionId(targetVersionId)
                .metricId(source.getMetricId())
                .groupId(source.getGroupId())
                .weightPercent(source.getWeightPercent())
                .minValue(source.getMinValue())
                .targetValue(source.getTargetValue())
                .warnThreshold(source.getWarnThreshold())
                .failThreshold(source.getFailThreshold())
                .aggregation(source.getAggregation())
                .hardGate(source.isHardGate())
                .included(source.isIncluded())
                .sortOrder(source.getSortOrder())
                .build();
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

    private String defaultUser(String user) {
        return user == null || user.isBlank() ? "system" : user.trim();
    }

    private String nextDraftVersionName() {
        return "draft-" + OffsetDateTime.now(ZoneOffset.UTC).toEpochSecond();
    }
}
