package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.api.dto.response.EvaluationModelValidationResponse;
import com.svedentsov.qa.agentops.domain.evaluation.entity.AgentOpsEvaluationModelMetricRule;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationModelMetricRuleRepository;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationModelVersionRepository;
import com.svedentsov.qa.agentops.domain.metriccatalog.entity.AgentOpsMetricDefinition;
import com.svedentsov.qa.agentops.domain.metriccatalog.repository.AgentOpsMetricDefinitionRepository;
import com.svedentsov.qa.agentops.domain.scoring.model.MetricDirection;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;

@Service
@RequiredArgsConstructor
public class EvaluationModelValidationService {

    private static final BigDecimal EXPECTED_WEIGHT = BigDecimal.valueOf(100).setScale(3, RoundingMode.HALF_UP);

    private final AgentOpsEvaluationModelVersionRepository versionRepository;
    private final AgentOpsEvaluationModelMetricRuleRepository ruleRepository;
    private final AgentOpsMetricDefinitionRepository metricDefinitionRepository;

    public Mono<EvaluationModelValidationResponse> validate(UUID modelVersionId) {
        return versionRepository.findById(modelVersionId)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Evaluation model version not found: " + modelVersionId)))
                .then(ruleRepository.findByModelVersionIdOrderBySortOrderAsc(modelVersionId).collectList())
                .flatMap(rules -> validateRules(modelVersionId, rules));
    }

    private Mono<EvaluationModelValidationResponse> validateRules(UUID modelVersionId, List<AgentOpsEvaluationModelMetricRule> rules) {
        List<String> errors = new ArrayList<>();
        List<String> warnings = new ArrayList<>();

        if (rules.isEmpty()) {
            errors.add("Model version has no metric rules");
            return Mono.just(response(modelVersionId, BigDecimal.ZERO, errors, warnings));
        }

        List<AgentOpsEvaluationModelMetricRule> includedRules = rules.stream()
                .filter(AgentOpsEvaluationModelMetricRule::isIncluded)
                .toList();
        if (includedRules.isEmpty()) {
            errors.add("Model version has no included metric rules");
        }

        BigDecimal totalWeight = includedRules.stream()
                .map(rule -> rule.getWeightPercent() == null ? BigDecimal.ZERO : rule.getWeightPercent())
                .reduce(BigDecimal.ZERO, BigDecimal::add)
                .setScale(3, RoundingMode.HALF_UP);
        if (totalWeight.compareTo(EXPECTED_WEIGHT) != 0) {
            errors.add("Included metric weights must sum to 100.000%, actual: " + totalWeight);
        }

        HashSet<UUID> metricIds = new HashSet<>();
        for (AgentOpsEvaluationModelMetricRule rule : includedRules) {
            if (rule.getMetricId() == null) {
                errors.add("Metric rule " + rule.getId() + " has no metricId");
            } else if (!metricIds.add(rule.getMetricId())) {
                errors.add("Metric " + rule.getMetricId() + " is duplicated in included rules");
            }
            if (rule.isHardGate() && rule.getFailThreshold() == null) {
                errors.add("Hard gate metric " + rule.getMetricId() + " must define failThreshold");
            }
            if (rule.getWeightPercent() == null || rule.getWeightPercent().compareTo(BigDecimal.ZERO) < 0) {
                errors.add("Metric " + rule.getMetricId() + " has invalid weight");
            }
        }

        return metricDefinitionRepository.findAllById(metricIds)
                .collectMap(AgentOpsMetricDefinition::getId, Function.identity())
                .map(metrics -> {
                    validateThresholds(includedRules, metrics, errors, warnings);
                    return response(modelVersionId, totalWeight, errors, warnings);
                });
    }

    private void validateThresholds(
            List<AgentOpsEvaluationModelMetricRule> rules,
            Map<UUID, AgentOpsMetricDefinition> metrics,
            List<String> errors,
            List<String> warnings
    ) {
        for (AgentOpsEvaluationModelMetricRule rule : rules) {
            AgentOpsMetricDefinition metric = metrics.get(rule.getMetricId());
            if (metric == null) {
                errors.add("Metric definition not found: " + rule.getMetricId());
                continue;
            }

            BigDecimal target = rule.getTargetValue();
            BigDecimal warn = rule.getWarnThreshold();
            BigDecimal fail = rule.getFailThreshold();
            if (target == null || fail == null) {
                errors.add("Metric " + metric.getCode() + " must define targetValue and failThreshold");
                continue;
            }

            MetricDirection direction = MetricDirection.fromCode(metric.getDirection());
            if (direction == MetricDirection.HIGHER_IS_BETTER && target.compareTo(fail) <= 0) {
                errors.add("Metric " + metric.getCode() + " targetValue must be greater than failThreshold");
            }
            if (direction == MetricDirection.LOWER_IS_BETTER && target.compareTo(fail) >= 0) {
                errors.add("Metric " + metric.getCode() + " targetValue must be lower than failThreshold");
            }
            if (warn == null) {
                warnings.add("Metric " + metric.getCode() + " has no warnThreshold");
            }
        }
    }

    private EvaluationModelValidationResponse response(
            UUID modelVersionId,
            BigDecimal totalWeight,
            List<String> errors,
            List<String> warnings
    ) {
        return EvaluationModelValidationResponse.builder()
                .modelVersionId(modelVersionId)
                .status(errors.isEmpty() ? "valid" : "invalid")
                .totalWeightPercent(totalWeight)
                .errors(List.copyOf(errors))
                .warnings(List.copyOf(warnings))
                .build();
    }
}
