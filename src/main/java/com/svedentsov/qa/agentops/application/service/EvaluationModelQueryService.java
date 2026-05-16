package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.api.dto.response.EvaluationModelSummaryResponse;
import com.svedentsov.qa.agentops.api.dto.response.EvaluationModelGroupRuleResponse;
import com.svedentsov.qa.agentops.api.dto.response.EvaluationModelRuleResponse;
import com.svedentsov.qa.agentops.api.dto.response.EvaluationModelVersionResponse;
import com.svedentsov.qa.agentops.domain.evaluation.entity.AgentOpsEvaluationModel;
import com.svedentsov.qa.agentops.domain.evaluation.entity.AgentOpsEvaluationModelGroupRule;
import com.svedentsov.qa.agentops.domain.evaluation.entity.AgentOpsEvaluationModelMetricRule;
import com.svedentsov.qa.agentops.domain.evaluation.entity.AgentOpsEvaluationModelVersion;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationModelGroupRuleRepository;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationModelMetricRuleRepository;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationModelRepository;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationModelVersionRepository;
import com.svedentsov.qa.agentops.domain.metriccatalog.entity.AgentOpsMetricDefinition;
import com.svedentsov.qa.agentops.domain.metriccatalog.entity.AgentOpsMetricGroup;
import com.svedentsov.qa.agentops.domain.metriccatalog.repository.AgentOpsMetricDefinitionRepository;
import com.svedentsov.qa.agentops.domain.metriccatalog.repository.AgentOpsMetricGroupRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;

@Service
@RequiredArgsConstructor
public class EvaluationModelQueryService {

    private final AgentOpsEvaluationModelRepository modelRepository;
    private final AgentOpsEvaluationModelVersionRepository versionRepository;
    private final AgentOpsEvaluationModelGroupRuleRepository groupRuleRepository;
    private final AgentOpsEvaluationModelMetricRuleRepository ruleRepository;
    private final AgentOpsMetricDefinitionRepository metricDefinitionRepository;
    private final AgentOpsMetricGroupRepository metricGroupRepository;
    private final AgentOpsJsonService jsonService;
    private final ScoreVerdictThresholdService verdictThresholdService;
    private final ScoringSettingsResolver scoringSettingsResolver;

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
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Версия модели оценки не найдена: " + modelVersionId)))
                .flatMapMany(ignored -> ruleRepository.findByModelVersionIdOrderBySortOrderAsc(modelVersionId))
                .collectList()
                .flatMap(this::mapRules)
                .flatMapMany(Flux::fromIterable);
    }

    public Flux<EvaluationModelGroupRuleResponse> getGroupRules(UUID modelVersionId) {
        return versionRepository.findById(modelVersionId)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Версия модели оценки не найдена: " + modelVersionId)))
                .flatMapMany(ignored -> groupRuleRepository.findByModelVersionIdOrderBySortOrderAsc(modelVersionId))
                .collectList()
                .flatMap(this::mapGroupRules)
                .flatMapMany(Flux::fromIterable);
    }

    Mono<List<EvaluationModelRuleResponse>> mapRules(List<AgentOpsEvaluationModelMetricRule> rules) {
        if (rules.isEmpty()) {
            return Mono.just(List.of());
        }
        List<UUID> metricIds = rules.stream()
                .map(AgentOpsEvaluationModelMetricRule::getMetricId)
                .filter(Objects::nonNull)
                .distinct()
                .toList();
        List<UUID> groupIds = rules.stream()
                .map(AgentOpsEvaluationModelMetricRule::getGroupId)
                .filter(Objects::nonNull)
                .distinct()
                .toList();

        Mono<Map<UUID, AgentOpsMetricDefinition>> metricsMono = metricDefinitionRepository.findAllById(metricIds)
                .collectMap(AgentOpsMetricDefinition::getId, Function.identity());
        Mono<Map<UUID, AgentOpsMetricGroup>> groupsMono = metricGroupRepository.findAllById(groupIds)
                .collectMap(AgentOpsMetricGroup::getId, Function.identity());

        return Mono.zip(metricsMono, groupsMono)
                .map(tuple -> rules.stream()
                        .map(rule -> mapRule(rule, tuple.getT1(), tuple.getT2()))
                        .toList());
    }

    Mono<List<EvaluationModelGroupRuleResponse>> mapGroupRules(List<AgentOpsEvaluationModelGroupRule> groupRules) {
        if (groupRules.isEmpty()) {
            return Mono.just(List.of());
        }
        List<UUID> groupIds = groupRules.stream()
                .map(AgentOpsEvaluationModelGroupRule::getGroupId)
                .filter(Objects::nonNull)
                .distinct()
                .toList();
        return metricGroupRepository.findAllById(groupIds)
                .collectMap(AgentOpsMetricGroup::getId, Function.identity())
                .map(groups -> groupRules.stream()
                        .map(rule -> mapGroupRule(rule, groups))
                        .toList());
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
                .profileCode(model.getProfileCode())
                .domainCode(model.getDomainCode())
                .inheritsFromModelId(model.getInheritsFromModelId())
                .baseProfile(model.isBaseProfile())
                .starred(model.isStarred())
                .overrideCount(model.getOverrideCountCache())
                .conflictCount(model.getConflictCountCache())
                .draftVersionId(model.getDraftVersionId())
                .publishedVersionId(model.getPublishedVersionId())
                .createdBy(model.getCreatedBy())
                .lastChangedBy(model.getLastChangedBy())
                .createdAt(model.getCreatedAt())
                .updatedAt(model.getUpdatedAt())
                .archivedAt(model.getArchivedAt())
                .build();
    }

    private EvaluationModelVersionResponse mapVersion(AgentOpsEvaluationModelVersion version) {
        var thresholds = verdictThresholdService.resolve(version.getVerdictThresholds());
        var scoringSettings = scoringSettingsResolver.resolve(version.getNormalizationConfig());
        return EvaluationModelVersionResponse.builder()
                .id(version.getId())
                .modelId(version.getModelId())
                .sourceVersionId(version.getSourceVersionId())
                .version(version.getVersion())
                .status(version.getStatus())
                .formula(version.getFormula())
                .verdictPassThreshold(thresholds.passThreshold())
                .verdictWarnThreshold(thresholds.warnThreshold())
                .verdictFailThreshold(thresholds.failThreshold())
                .verdictTargetThreshold(thresholds.targetThreshold())
                .verdictExcellentThreshold(thresholds.excellentThreshold())
                .scoringSettings(scoringSettingsResolver.toMap(scoringSettings))
                .publishedAt(version.getPublishedAt())
                .createdAt(version.getCreatedAt())
                .updatedAt(version.getUpdatedAt())
                .build();
    }

    private EvaluationModelRuleResponse mapRule(
            AgentOpsEvaluationModelMetricRule rule,
            Map<UUID, AgentOpsMetricDefinition> metricDefinitions,
            Map<UUID, AgentOpsMetricGroup> groups
    ) {
        AgentOpsMetricDefinition metric = metricDefinitions.get(rule.getMetricId());
        UUID groupId = rule.getGroupId();
        if (groupId == null && metric != null) {
            groupId = metric.getGroupId();
        }
        AgentOpsMetricGroup group = groups.get(groupId);
        return EvaluationModelRuleResponse.builder()
                .id(rule.getId())
                .modelVersionId(rule.getModelVersionId())
                .metricId(rule.getMetricId())
                .groupId(groupId)
                .metricCode(metric == null ? null : metric.getCode())
                .metricName(metric == null ? null : metric.getName())
                .metricDescription(metric == null ? null : metric.getDescription())
                .metricUnit(metric == null ? null : metric.getUnit())
                .metricDirection(metric == null ? null : metric.getDirection())
                .groupCode(group == null ? null : group.getCode())
                .groupName(group == null ? null : displayGroupName(group))
                .groupColor(group == null ? null : group.getColor())
                .groupIcon(group == null ? null : group.getIcon())
                .defaultAggregation(metric == null ? null : metric.getDefaultAggregation())
                .sourceType(metric == null ? null : metric.getSourceType())
                .normalization(metric == null ? null : metric.getNormalization())
                .weightPercent(rule.getWeightPercent())
                .minValue(rule.getMinValue())
                .targetValue(rule.getTargetValue())
                .warnThreshold(rule.getWarnThreshold())
                .failThreshold(rule.getFailThreshold())
                .aggregation(rule.getAggregation())
                .scenarioTypes(jsonService.toStringList(rule.getScenarioTypes()))
                .impactMode(rule.getImpactMode())
                .impactWeightFactor(rule.getImpactWeightFactor())
                .normalizationEnabled(rule.isNormalizationEnabled())
                .normalizationOverride(rule.getNormalizationOverride())
                .hardGate(rule.isHardGate())
                .gateMode(gateMode(rule.getGateMode()))
                .hardGateAction(hardGateAction(rule.getHardGateAction(), rule.getGateMode()))
                .severity(severity(rule.getSeverity(), rule.isHardGate()))
                .escalationTarget(rule.getEscalationTarget())
                .escalationPolicy(rule.getEscalationPolicy())
                .escalationSlaMinutes(rule.getEscalationSlaMinutes())
                .included(rule.isIncluded())
                .required(rule.isRequired())
                .requiredReason(rule.getRequiredReason())
                .sortOrder(rule.getSortOrder())
                .build();
    }

    private EvaluationModelGroupRuleResponse mapGroupRule(
            AgentOpsEvaluationModelGroupRule rule,
            Map<UUID, AgentOpsMetricGroup> groups
    ) {
        AgentOpsMetricGroup group = groups.get(rule.getGroupId());
        return EvaluationModelGroupRuleResponse.builder()
                .id(rule.getId())
                .modelVersionId(rule.getModelVersionId())
                .groupId(rule.getGroupId())
                .groupCode(group == null ? null : group.getCode())
                .groupName(group == null ? null : displayGroupName(group))
                .groupDescription(group == null ? null : group.getDescription())
                .groupColor(group == null ? null : group.getColor())
                .groupIcon(group == null ? null : group.getIcon())
                .weightPercent(rule.getWeightPercent())
                .minValue(rule.getMinValue())
                .targetValue(rule.getTargetValue())
                .warnThreshold(rule.getWarnThreshold())
                .failThreshold(rule.getFailThreshold())
                .aggregation(rule.getAggregation())
                .scenarioTypes(jsonService.toStringList(rule.getScenarioTypes()))
                .impactMode(rule.getImpactMode())
                .impactWeightFactor(rule.getImpactWeightFactor())
                .normalizationEnabled(rule.isNormalizationEnabled())
                .normalizationOverride(rule.getNormalizationOverride())
                .hardGate(rule.isHardGate())
                .gateMode(gateMode(rule.getGateMode()))
                .hardGateAction(hardGateAction(rule.getHardGateAction(), rule.getGateMode()))
                .severity(severity(rule.getSeverity(), rule.isHardGate()))
                .escalationTarget(rule.getEscalationTarget())
                .escalationPolicy(rule.getEscalationPolicy())
                .escalationSlaMinutes(rule.getEscalationSlaMinutes())
                .included(rule.isIncluded())
                .sortOrder(rule.getSortOrder())
                .build();
    }

    private String displayGroupName(AgentOpsMetricGroup group) {
        if (group.getDisplayNameRu() != null && !group.getDisplayNameRu().isBlank()) {
            return group.getDisplayNameRu();
        }
        if (group.getDisplayNameEn() != null && !group.getDisplayNameEn().isBlank()) {
            return group.getDisplayNameEn();
        }
        return group.getName();
    }

    private String gateMode(String value) {
        if (value == null || value.isBlank()) {
            return "blocking";
        }
        String normalized = value.trim().toLowerCase(java.util.Locale.ROOT);
        if ("conditional".equals(normalized) || "warning".equals(normalized)) {
            return normalized;
        }
        return "blocking";
    }

    private String hardGateAction(String action, String gateMode) {
        if (action != null && !action.isBlank()) {
            String normalizedAction = action.trim().toLowerCase(java.util.Locale.ROOT);
            if ("block".equals(normalizedAction)
                    || "review".equals(normalizedAction)
                    || "fail".equals(normalizedAction)
                    || "escalate".equals(normalizedAction)) {
                return normalizedAction;
            }
        }
        String normalizedGate = gateMode(gateMode);
        if ("conditional".equals(normalizedGate)) {
            return "review";
        }
        if ("warning".equals(normalizedGate)) {
            return "escalate";
        }
        return "block";
    }

    private String severity(String severity, boolean hardGate) {
        if (severity != null && !severity.isBlank()) {
            String normalized = severity.trim().toLowerCase(java.util.Locale.ROOT);
            if ("critical".equals(normalized) || "high".equals(normalized) || "medium".equals(normalized) || "low".equals(normalized)) {
                return normalized;
            }
        }
        return hardGate ? "critical" : "medium";
    }
}
