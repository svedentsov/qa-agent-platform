package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.domain.evaluation.entity.AgentOpsEvaluationModelMetricRule;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationModelMetricRuleRepository;
import com.svedentsov.qa.agentops.domain.metriccatalog.entity.AgentOpsMetricDefinition;
import com.svedentsov.qa.agentops.domain.metriccatalog.entity.AgentOpsMetricGroup;
import com.svedentsov.qa.agentops.domain.metriccatalog.repository.AgentOpsMetricDefinitionRepository;
import com.svedentsov.qa.agentops.domain.metriccatalog.repository.AgentOpsMetricGroupRepository;
import com.svedentsov.qa.agentops.domain.scoring.model.MetricDirection;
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
    private final AgentOpsMetricDefinitionRepository metricDefinitionRepository;
    private final AgentOpsMetricGroupRepository metricGroupRepository;

    public Mono<List<ScoringMetricRule>> resolve(UUID modelVersionId) {
        return ruleRepository.findByModelVersionIdAndIncludedTrueOrderBySortOrderAsc(modelVersionId)
                .collectList()
                .flatMap(this::buildRules);
    }

    private Mono<List<ScoringMetricRule>> buildRules(List<AgentOpsEvaluationModelMetricRule> rules) {
        if (rules.isEmpty()) {
            return Mono.error(new IllegalArgumentException("Evaluation model version has no included metric rules"));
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

    private ScoringMetricRule mapRule(
            AgentOpsEvaluationModelMetricRule rule,
            Map<UUID, AgentOpsMetricDefinition> metricDefinitions,
            Map<UUID, AgentOpsMetricGroup> groups
    ) {
        AgentOpsMetricDefinition metric = metricDefinitions.get(rule.getMetricId());
        if (metric == null) {
            throw new IllegalArgumentException("Metric definition not found for rule: " + rule.getId());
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
                .hardGate(rule.isHardGate())
                .sortOrder(rule.getSortOrder())
                .build();
    }

    private String displayGroupName(AgentOpsMetricGroup group) {
        if (group.getDisplayNameRu() != null && !group.getDisplayNameRu().isBlank()) {
            return group.getDisplayNameRu();
        }
        return group.getName();
    }
}
