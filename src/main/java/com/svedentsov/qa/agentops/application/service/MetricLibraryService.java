package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.api.dto.request.MetricTemplateApplyRequest;
import com.svedentsov.qa.agentops.api.dto.request.MetricTemplateCloneRequest;
import com.svedentsov.qa.agentops.api.dto.response.EvaluationModelSummaryResponse;
import com.svedentsov.qa.agentops.api.dto.response.MetricLibraryTemplateComparisonResponse;
import com.svedentsov.qa.agentops.api.dto.response.MetricLibraryTemplateResponse;
import com.svedentsov.qa.agentops.domain.evaluation.entity.AgentOpsEvaluationModel;
import com.svedentsov.qa.agentops.domain.evaluation.entity.AgentOpsEvaluationModelMetricRule;
import com.svedentsov.qa.agentops.domain.evaluation.entity.AgentOpsEvaluationModelVersion;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationModelMetricRuleRepository;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationModelRepository;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationModelVersionRepository;
import com.svedentsov.qa.agentops.domain.metriclibrary.entity.AgentOpsMetricLibraryTemplate;
import com.svedentsov.qa.agentops.domain.metriclibrary.repository.AgentOpsMetricLibraryTemplateRepository;
import com.svedentsov.qa.agentops.domain.scoring.model.ScoreVerdictThresholds;
import io.r2dbc.postgresql.codec.Json;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class MetricLibraryService {

    private static final String SOURCE_MODEL_VERSION_ID = "sourceModelVersionId";

    private final AgentOpsMetricLibraryTemplateRepository templateRepository;
    private final AgentOpsEvaluationModelRepository modelRepository;
    private final AgentOpsEvaluationModelVersionRepository versionRepository;
    private final AgentOpsEvaluationModelMetricRuleRepository ruleRepository;
    private final AgentOpsJsonService jsonService;
    private final AgentOpsAuditService auditService;
    private final AgentOpsActorResolver actorResolver;
    private final ScoreVerdictThresholdService verdictThresholdService;

    @Value("${agentops.scoring.default-formula}")
    private String defaultScoringFormula;

    public Flux<MetricLibraryTemplateResponse> getTemplates() {
        return templateRepository.findByStatusOrderByRecommendedDescUpdatedAtDesc("active")
                .map(this::mapTemplate);
    }

    public Mono<MetricLibraryTemplateResponse> getTemplate(UUID templateId) {
        return templateRepository.findById(templateId)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Metric library template not found: " + templateId)))
                .map(this::mapTemplate);
    }

    public Mono<EvaluationModelSummaryResponse> applyTemplate(UUID templateId, MetricTemplateApplyRequest request) {
        return templateRepository.findById(templateId)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Metric library template not found: " + templateId)))
                .flatMap(template -> {
                    Map<String, Object> config = jsonService.toMap(template.getTemplateConfig());
                    UUID sourceVersionId = UUID.fromString(String.valueOf(config.get(SOURCE_MODEL_VERSION_ID)));
                    return createModelFromSource(template, sourceVersionId, request);
                });
    }

    public Mono<MetricLibraryTemplateResponse> cloneTemplate(UUID templateId, MetricTemplateCloneRequest request) {
        return actorResolver.resolve(request.createdBy())
                .flatMap(actor -> templateRepository.findById(templateId)
                        .switchIfEmpty(Mono.error(new IllegalArgumentException("Metric library template not found: " + templateId)))
                        .flatMap(source -> {
                            AgentOpsMetricLibraryTemplate clone = AgentOpsMetricLibraryTemplate.builder()
                                    .code(defaultCloneCode(source, request.code()))
                                    .name(defaultCloneName(source, request.name()))
                                    .description(defaultCloneDescription(source, request.description()))
                                    .status("active")
                                    .version(nextPatchVersion(source.getVersion()))
                                    .recommended(false)
                                    .supportedAgentTypes(source.getSupportedAgentTypes())
                                    .templateConfig(source.getTemplateConfig())
                                    .build();
                            return templateRepository.save(clone)
                                    .flatMap(saved -> auditService.record(
                                                    null,
                                                    "metric_library_template",
                                                    saved.getId(),
                                                    "clone",
                                                    actor,
                                                    Map.of("sourceTemplateId", templateId.toString())
                                            )
                                            .thenReturn(saved));
                        })
                        .map(this::mapTemplate));
    }

    public Mono<MetricLibraryTemplateComparisonResponse> compareTemplates(UUID leftTemplateId, UUID rightTemplateId) {
        if (leftTemplateId == null || rightTemplateId == null) {
            return Mono.error(new IllegalArgumentException("Both template ids are required"));
        }
        return Mono.zip(getTemplate(leftTemplateId), getTemplate(rightTemplateId))
                .map(tuple -> compare(tuple.getT1(), tuple.getT2()));
    }

    private Mono<EvaluationModelSummaryResponse> createModelFromSource(
            AgentOpsMetricLibraryTemplate template,
            UUID sourceVersionId,
            MetricTemplateApplyRequest request
    ) {
        String modelName = request.modelName() == null || request.modelName().isBlank()
                ? template.getName()
                : request.modelName().trim();
        String status = request.publish() ? "active" : "draft";

        return actorResolver.resolve(request.createdBy())
                .flatMap(actor -> {
                    AgentOpsEvaluationModel model = AgentOpsEvaluationModel.builder()
                            .projectId(request.projectId())
                            .name(modelName)
                            .description(template.getDescription())
                            .status(status)
                            .createdBy(actor)
                            .build();

                    return modelRepository.save(model)
                            .flatMap(savedModel -> {
                                ScoreVerdictThresholds thresholds = verdictThresholdService.defaults();
                AgentOpsEvaluationModelVersion version = AgentOpsEvaluationModelVersion.builder()
                                        .modelId(savedModel.getId())
                                        .sourceVersionId(sourceVersionId)
                                        .version(template.getVersion())
                                        .status(request.publish() ? "published" : "draft")
                                        .formula(defaultScoringFormula)
                                        .normalizationConfig(Json.of("{}"))
                                        .verdictThresholds(jsonService.toJson(Map.of(
                                                "pass", thresholds.passThreshold(),
                                                "warn", thresholds.warnThreshold(),
                                                "fail", thresholds.failThreshold(),
                                                "target", thresholds.targetThreshold(),
                                                "excellent", thresholds.excellentThreshold()
                                        )))
                                        .createdBy(actor)
                                        .publishedAt(request.publish() ? OffsetDateTime.now(ZoneOffset.UTC) : null)
                                        .build();
                                return versionRepository.save(version)
                                        .flatMap(savedVersion -> copyRules(sourceVersionId, savedVersion.getId())
                                                .then(Mono.defer(() -> {
                                                    if (request.publish()) {
                                                        savedModel.setPublishedVersionId(savedVersion.getId());
                                                    } else {
                                                        savedModel.setDraftVersionId(savedVersion.getId());
                                                    }
                                                    return modelRepository.save(savedModel);
                                                })));
                            })
                            .map(this::mapModel)
                            .flatMap(response -> auditService.record(
                                            response.projectId(),
                                            "metric_library_template",
                                            template.getId(),
                                            "apply",
                                            actor,
                                            Map.of(
                                                    "modelId", response.id().toString(),
                                                    "publish", request.publish()
                                            )
                                    )
                                    .thenReturn(response));
                });
    }

    private Mono<Void> copyRules(UUID sourceVersionId, UUID targetVersionId) {
        return ruleRepository.findByModelVersionIdOrderBySortOrderAsc(sourceVersionId)
                .map(rule -> copyRule(rule, targetVersionId))
                .collectList()
                .flatMapMany(ruleRepository::saveAll)
                .then();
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
                .scenarioTypes(source.getScenarioTypes())
                .impactMode(source.getImpactMode())
                .impactWeightFactor(source.getImpactWeightFactor())
                .normalizationEnabled(source.isNormalizationEnabled())
                .normalizationOverride(source.getNormalizationOverride())
                .hardGate(source.isHardGate())
                .gateMode(source.getGateMode())
                .hardGateAction(source.getHardGateAction())
                .severity(source.getSeverity())
                .included(source.isIncluded())
                .sortOrder(source.getSortOrder())
                .build();
    }

    private MetricLibraryTemplateResponse mapTemplate(AgentOpsMetricLibraryTemplate template) {
        return MetricLibraryTemplateResponse.builder()
                .id(template.getId())
                .code(template.getCode())
                .name(template.getName())
                .description(template.getDescription())
                .status(template.getStatus())
                .version(template.getVersion())
                .recommended(template.isRecommended())
                .supportedAgentTypes(jsonService.toStringList(template.getSupportedAgentTypes()))
                .templateConfig(jsonService.toMap(template.getTemplateConfig()))
                .createdAt(template.getCreatedAt())
                .updatedAt(template.getUpdatedAt())
                .build();
    }

    private EvaluationModelSummaryResponse mapModel(AgentOpsEvaluationModel model) {
        return EvaluationModelSummaryResponse.builder()
                .id(model.getId())
                .projectId(model.getProjectId())
                .name(model.getName())
                .description(model.getDescription())
                .status(model.getStatus())
                .applicabilityScope(model.getApplicabilityScope())
                .responseLanguage(model.getResponseLanguage())
                .profileKind(model.getProfileKind())
                .starred(model.isStarred())
                .draftVersionId(model.getDraftVersionId())
                .publishedVersionId(model.getPublishedVersionId())
                .createdAt(model.getCreatedAt())
                .updatedAt(model.getUpdatedAt())
                .archivedAt(model.getArchivedAt())
                .build();
    }

    private MetricLibraryTemplateComparisonResponse compare(
            MetricLibraryTemplateResponse left,
            MetricLibraryTemplateResponse right
    ) {
        Map<String, Object> leftConfig = left.templateConfig() == null ? Map.of() : left.templateConfig();
        Map<String, Object> rightConfig = right.templateConfig() == null ? Map.of() : right.templateConfig();

        Set<String> weightKeys = new LinkedHashSet<>();
        weightKeys.addAll(extractGroupWeights(leftConfig).keySet());
        weightKeys.addAll(extractGroupWeights(rightConfig).keySet());

        List<MetricLibraryTemplateComparisonResponse.GroupWeightDiffDto> weightDiffs = weightKeys.stream()
                .map(key -> {
                    double leftWeight = extractGroupWeights(leftConfig).getOrDefault(key, 0d);
                    double rightWeight = extractGroupWeights(rightConfig).getOrDefault(key, 0d);
                    return MetricLibraryTemplateComparisonResponse.GroupWeightDiffDto.builder()
                            .groupCode(key)
                            .leftWeight(leftWeight)
                            .rightWeight(rightWeight)
                            .delta(rightWeight - leftWeight)
                            .build();
                })
                .toList();

        Set<String> agentTypes = new LinkedHashSet<>();
        agentTypes.addAll(left.supportedAgentTypes());
        agentTypes.addAll(right.supportedAgentTypes());
        List<String> typeDiffs = agentTypes.stream()
                .filter(type -> !Objects.equals(left.supportedAgentTypes().contains(type), right.supportedAgentTypes().contains(type)))
                .toList();

        Set<String> configKeys = new HashSet<>();
        configKeys.addAll(leftConfig.keySet());
        configKeys.addAll(rightConfig.keySet());
        List<String> configDiffKeys = configKeys.stream()
                .filter(key -> !Objects.equals(leftConfig.get(key), rightConfig.get(key)))
                .sorted()
                .toList();

        return MetricLibraryTemplateComparisonResponse.builder()
                .leftTemplate(left)
                .rightTemplate(right)
                .groupWeightDiffs(weightDiffs)
                .supportedAgentTypeDiffs(typeDiffs)
                .configDiffKeys(configDiffKeys)
                .build();
    }

    private Map<String, Double> extractGroupWeights(Map<String, Object> config) {
        Object weights = config.get("groupWeights");
        if (!(weights instanceof Map<?, ?> map)) {
            return Map.of();
        }
        return map.entrySet().stream()
                .collect(java.util.stream.Collectors.toMap(
                        entry -> String.valueOf(entry.getKey()),
                        entry -> {
                            Object value = entry.getValue();
                            return value instanceof Number number ? number.doubleValue() : 0d;
                        }
                ));
    }

    private String defaultCloneCode(AgentOpsMetricLibraryTemplate source, String code) {
        return code == null || code.isBlank()
                ? source.getCode() + "_clone_" + OffsetDateTime.now(ZoneOffset.UTC).toEpochSecond()
                : code.trim();
    }

    private String defaultCloneName(AgentOpsMetricLibraryTemplate source, String name) {
        return name == null || name.isBlank() ? source.getName() + " Copy" : name.trim();
    }

    private String defaultCloneDescription(AgentOpsMetricLibraryTemplate source, String description) {
        return description == null || description.isBlank() ? source.getDescription() : description.trim();
    }

    private String nextPatchVersion(String version) {
        if (version == null || version.isBlank()) {
            return "1.0.0";
        }
        String[] parts = version.split("\\.");
        if (parts.length != 3) {
            return version + "-clone";
        }
        try {
            return parts[0] + "." + parts[1] + "." + (Integer.parseInt(parts[2]) + 1);
        } catch (NumberFormatException ignored) {
            return version + "-clone";
        }
    }
}
