package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.api.dto.request.EvaluationModelGroupRulesUpdateRequest;
import com.svedentsov.qa.agentops.domain.evaluation.entity.AgentOpsEvaluationModelMetricRule;
import com.svedentsov.qa.agentops.api.dto.request.EvaluationModelRulesUpdateRequest;
import com.svedentsov.qa.agentops.domain.evaluation.entity.AgentOpsEvaluationModelGroupRule;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationModelGroupRuleRepository;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationModelMetricRuleRepository;
import com.svedentsov.qa.agentops.domain.metriccatalog.entity.AgentOpsMetricDefinition;
import com.svedentsov.qa.agentops.domain.metriccatalog.entity.AgentOpsMetricGroup;
import com.svedentsov.qa.agentops.domain.metriccatalog.repository.AgentOpsMetricDefinitionRepository;
import com.svedentsov.qa.agentops.domain.metriccatalog.repository.AgentOpsMetricGroupRepository;
import com.svedentsov.qa.agentops.domain.scoring.model.MetricDirection;
import com.svedentsov.qa.agentops.domain.scoring.model.ScoringGroupRule;
import com.svedentsov.qa.agentops.domain.scoring.model.ScoringMetricRule;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;

@Service
@RequiredArgsConstructor
public class ScoringRuleResolver {

    private final AgentOpsEvaluationModelMetricRuleRepository ruleRepository;
    private final AgentOpsEvaluationModelGroupRuleRepository groupRuleRepository;
    private final AgentOpsMetricDefinitionRepository metricDefinitionRepository;
    private final AgentOpsMetricGroupRepository metricGroupRepository;
    private final AgentOpsJsonService jsonService;

    public Mono<List<ScoringMetricRule>> resolve(UUID modelVersionId) {
        return ruleRepository.findByModelVersionIdAndIncludedTrueOrderBySortOrderAsc(modelVersionId)
                .collectList()
                .flatMap(this::buildRules);
    }

    public Mono<List<ScoringMetricRule>> resolveOverrides(List<EvaluationModelRulesUpdateRequest.MetricRuleRequest> rules) {
        if (rules == null || rules.isEmpty()) {
            return Mono.error(new IllegalArgumentException("Правила симуляции не переданы"));
        }
        return buildRules(rules.stream()
                .filter(rule -> rule.included() == null || rule.included())
                .map(this::mapOverrideRule)
                .toList());
    }

    public Mono<List<ScoringGroupRule>> resolveGroupRules(UUID modelVersionId) {
        return groupRuleRepository.findByModelVersionIdAndIncludedTrueOrderBySortOrderAsc(modelVersionId)
                .collectList()
                .flatMap(this::buildGroupRules);
    }

    public Mono<List<ScoringGroupRule>> resolveGroupOverrides(List<EvaluationModelGroupRulesUpdateRequest.GroupRuleRequest> groupRules) {
        if (groupRules == null || groupRules.isEmpty()) {
            return Mono.just(List.of());
        }
        return buildGroupRules(groupRules.stream()
                .filter(rule -> rule.included() == null || rule.included())
                .map(this::mapOverrideGroupRule)
                .toList());
    }

    private AgentOpsEvaluationModelMetricRule mapOverrideRule(EvaluationModelRulesUpdateRequest.MetricRuleRequest request) {
        return AgentOpsEvaluationModelMetricRule.builder()
                .metricId(request.metricId())
                .groupId(request.groupId())
                .weightPercent(request.weightPercent())
                .minValue(request.minValue())
                .targetValue(request.targetValue())
                .warnThreshold(request.warnThreshold())
                .failThreshold(request.failThreshold())
                .aggregation(request.aggregation())
                .scenarioTypes(jsonService.toJson(request.scenarioTypes() == null ? List.of() : request.scenarioTypes()))
                .impactMode(request.impactMode() == null ? "FULL" : request.impactMode())
                .impactWeightFactor(request.impactWeightFactor())
                .normalizationEnabled(request.normalizationEnabled() == null || request.normalizationEnabled())
                .normalizationOverride(request.normalizationOverride())
                .hardGate(request.hardGate())
                .gateMode(gateMode(request.gateMode(), request.hardGateAction()))
                .hardGateAction(hardGateAction(request.hardGateAction(), request.gateMode()))
                .severity(severity(request.severity(), request.hardGate()))
                .included(request.included() == null || request.included())
                .sortOrder(request.sortOrder())
                .build();
    }

    private AgentOpsEvaluationModelGroupRule mapOverrideGroupRule(EvaluationModelGroupRulesUpdateRequest.GroupRuleRequest request) {
        return AgentOpsEvaluationModelGroupRule.builder()
                .groupId(request.groupId())
                .weightPercent(request.weightPercent())
                .minValue(request.minValue())
                .targetValue(request.targetValue())
                .warnThreshold(request.warnThreshold())
                .failThreshold(request.failThreshold())
                .aggregation(request.aggregation() == null ? "average" : request.aggregation())
                .scenarioTypes(jsonService.toJson(request.scenarioTypes() == null ? List.of() : request.scenarioTypes()))
                .impactMode(request.impactMode() == null ? "FULL" : request.impactMode())
                .impactWeightFactor(request.impactWeightFactor())
                .normalizationEnabled(request.normalizationEnabled() == null || request.normalizationEnabled())
                .normalizationOverride(request.normalizationOverride())
                .hardGate(request.hardGate())
                .gateMode(gateMode(request.gateMode(), request.hardGateAction()))
                .hardGateAction(hardGateAction(request.hardGateAction(), request.gateMode()))
                .severity(severity(request.severity(), request.hardGate()))
                .included(request.included() == null || request.included())
                .sortOrder(request.sortOrder())
                .build();
    }

    private Mono<List<ScoringMetricRule>> buildRules(List<AgentOpsEvaluationModelMetricRule> rules) {
        if (rules.isEmpty()) {
            return Mono.error(new IllegalArgumentException("В версии модели нет включенных правил метрик"));
        }

        List<UUID> metricIds = rules.stream()
                .map(AgentOpsEvaluationModelMetricRule::getMetricId)
                .distinct()
                .toList();
        List<UUID> groupIds = rules.stream()
                .map(AgentOpsEvaluationModelMetricRule::getGroupId)
                .distinct()
                .toList();

        Mono<Map<UUID, AgentOpsMetricDefinition>> metricsMono = metricDefinitionRepository.findAllById(metricIds)
                .collectMap(AgentOpsMetricDefinition::getId, Function.identity());
        Mono<Map<UUID, AgentOpsMetricGroup>> groupsMono = metricGroupRepository.findAllById(groupIds)
                .collectMap(AgentOpsMetricGroup::getId, Function.identity());

        return metricsMono.zipWith(groupsMono)
                .map(tuple -> rules.stream()
                        .map(rule -> mapRule(rule, tuple.getT1(), tuple.getT2()))
                        .toList());
    }

    private Mono<List<ScoringGroupRule>> buildGroupRules(List<AgentOpsEvaluationModelGroupRule> groupRules) {
        if (groupRules.isEmpty()) {
            return Mono.just(List.of());
        }
        List<UUID> groupIds = groupRules.stream()
                .map(AgentOpsEvaluationModelGroupRule::getGroupId)
                .distinct()
                .toList();
        return metricGroupRepository.findAllById(groupIds)
                .collectMap(AgentOpsMetricGroup::getId, Function.identity())
                .map(groups -> groupRules.stream()
                        .map(rule -> mapGroupRule(rule, groups))
                        .toList());
    }

    private ScoringMetricRule mapRule(
            AgentOpsEvaluationModelMetricRule rule,
            Map<UUID, AgentOpsMetricDefinition> metricDefinitions,
            Map<UUID, AgentOpsMetricGroup> groups
    ) {
        AgentOpsMetricDefinition metric = metricDefinitions.get(rule.getMetricId());
        if (metric == null) {
            throw new IllegalArgumentException("Метрика для правила не найдена: " + rule.getMetricId());
        }

        AgentOpsMetricGroup group = groups.get(rule.getGroupId());
        return ScoringMetricRule.builder()
                .ruleId(rule.getId())
                .metricId(rule.getMetricId())
                .groupId(rule.getGroupId())
                .metricCode(metric.getCode())
                .metricName(metric.getName())
                .groupCode(group == null ? null : group.getCode())
                .groupName(group == null ? null : displayGroupName(group))
                .unit(metric.getUnit())
                .direction(MetricDirection.fromCode(metric.getDirection()))
                .weightPercent(rule.getWeightPercent())
                .minValue(rule.getMinValue())
                .targetValue(rule.getTargetValue())
                .warnThreshold(rule.getWarnThreshold())
                .failThreshold(rule.getFailThreshold())
                .aggregation(rule.getAggregation())
                .normalization(metric.getNormalization())
                .scenarioTypes(jsonService.toStringList(rule.getScenarioTypes()))
                .impactMode(rule.getImpactMode())
                .impactWeightFactor(rule.getImpactWeightFactor())
                .normalizationEnabled(rule.isNormalizationEnabled())
                .normalizationOverride(rule.getNormalizationOverride())
                .hardGate(rule.isHardGate())
                .gateMode(gateMode(rule.getGateMode(), rule.getHardGateAction()))
                .hardGateAction(hardGateAction(rule.getHardGateAction(), rule.getGateMode()))
                .sortOrder(rule.getSortOrder())
                .build();
    }

    private ScoringGroupRule mapGroupRule(
            AgentOpsEvaluationModelGroupRule rule,
            Map<UUID, AgentOpsMetricGroup> groups
    ) {
        AgentOpsMetricGroup group = groups.get(rule.getGroupId());
        if (group == null) {
            throw new IllegalArgumentException("Группа метрик для правила не найдена: " + rule.getGroupId());
        }
        return ScoringGroupRule.builder()
                .ruleId(rule.getId())
                .groupId(rule.getGroupId())
                .groupCode(group.getCode())
                .groupName(displayGroupName(group))
                .groupColor(group.getColor())
                .groupIcon(group.getIcon())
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
                .gateMode(gateMode(rule.getGateMode(), rule.getHardGateAction()))
                .hardGateAction(hardGateAction(rule.getHardGateAction(), rule.getGateMode()))
                .sortOrder(rule.getSortOrder())
                .build();
    }

    private String displayGroupName(AgentOpsMetricGroup group) {
        if (group.getDisplayNameRu() != null && !group.getDisplayNameRu().isBlank()) {
            return group.getDisplayNameRu();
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

    private String gateMode(String gateMode, String action) {
        if (action != null && !action.isBlank()) {
            String normalizedAction = action.trim().toLowerCase(java.util.Locale.ROOT);
            if ("review".equals(normalizedAction)) {
                return "conditional";
            }
            if ("escalate".equals(normalizedAction)) {
                return "warning";
            }
            return "blocking";
        }
        return gateMode(gateMode);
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
