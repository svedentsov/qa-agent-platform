package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.api.dto.request.WeightRebalanceRequest;
import com.svedentsov.qa.agentops.api.dto.response.EvaluationModelValidationResponse;
import com.svedentsov.qa.agentops.domain.evaluation.entity.AgentOpsEvaluationModelGroupRule;
import com.svedentsov.qa.agentops.domain.evaluation.entity.AgentOpsEvaluationModelMetricRule;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationModelGroupRuleRepository;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationModelMetricRuleRepository;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationModelVersionRepository;
import com.svedentsov.qa.agentops.domain.scoring.model.MetricImpactMode;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class WeightRebalanceService {

    private static final BigDecimal TARGET_WEIGHT = BigDecimal.valueOf(100).setScale(3, RoundingMode.HALF_UP);
    private static final int SCALE = 3;

    private final AgentOpsEvaluationModelVersionRepository versionRepository;
    private final AgentOpsEvaluationModelMetricRuleRepository ruleRepository;
    private final AgentOpsEvaluationModelGroupRuleRepository groupRuleRepository;
    private final EvaluationModelValidationService validationService;
    private final ModelValidationRunService validationRunService;
    private final AgentOpsAuditService auditService;
    private final MetricsHubSnapshotService metricsHubSnapshotService;
    private final AgentOpsActorResolver actorResolver;

    public Mono<EvaluationModelValidationResponse> rebalance(UUID modelVersionId, WeightRebalanceRequest request) {
        WeightRebalanceRequest safeRequest = request == null
                ? WeightRebalanceRequest.builder().build()
                : request;
        String scope = scope(safeRequest);
        String strategy = strategy(safeRequest);

        return actorResolver.resolve(safeRequest.updatedBy())
                .flatMap(actor -> versionRepository.findById(modelVersionId)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Evaluation model version not found: " + modelVersionId)))
                .flatMap(version -> {
                    if ("published".equalsIgnoreCase(version.getStatus())) {
                        return Mono.error(new IllegalArgumentException("Published evaluation model versions cannot be rebalanced"));
                    }
                    Mono<Integer> updateMono = switch (scope) {
                        case "group_rules" -> rebalanceGroupRules(modelVersionId, strategy);
                        case "metric_rules_in_group" -> rebalanceMetricRules(modelVersionId, safeRequest.groupId(), strategy);
                        case "metric_rules" -> rebalanceMetricRules(modelVersionId, null, strategy);
                        default -> Mono.error(new IllegalArgumentException("Unsupported rebalance scope: " + scope));
                    };
                    return updateMono
                            .flatMap(updated -> validationService.validate(modelVersionId)
                                    .flatMap(validation -> validationRunService.recordValidation(validation, actor)
                                            .thenReturn(validation))
                                    .flatMap(validation -> auditService.record(
                                                    null,
                                                    "evaluation_model_version",
                                                    modelVersionId,
                                                    "rebalance_weights",
                                                    actor,
                                                    Map.of(
                                                            "scope", scope,
                                                            "strategy", strategy,
                                                            "updatedRules", updated
                                                    )
                                            )
                                            .then(metricsHubSnapshotService.invalidateAll())
                                            .thenReturn(validation)));
                }));
    }

    private Mono<Integer> rebalanceMetricRules(UUID modelVersionId, UUID groupId, String strategy) {
        return ruleRepository.findByModelVersionIdOrderBySortOrderAsc(modelVersionId)
                .collectList()
                .flatMap(rules -> {
                    List<AgentOpsEvaluationModelMetricRule> selected = rules.stream()
                            .filter(AgentOpsEvaluationModelMetricRule::isIncluded)
                            .filter(rule -> groupId == null || groupId.equals(rule.getGroupId()))
                            .filter(rule -> contributes(rule.getImpactMode()))
                            .toList();
                    if (selected.isEmpty()) {
                        return Mono.error(new IllegalArgumentException("No metric rules are eligible for weight rebalance"));
                    }
                    applyWeights(selected, strategy, AgentOpsEvaluationModelMetricRule::getWeightPercent, AgentOpsEvaluationModelMetricRule::setWeightPercent);
                    return ruleRepository.saveAll(selected).then(Mono.just(selected.size()));
                });
    }

    private Mono<Integer> rebalanceGroupRules(UUID modelVersionId, String strategy) {
        return groupRuleRepository.findByModelVersionIdOrderBySortOrderAsc(modelVersionId)
                .collectList()
                .flatMap(groupRules -> {
                    List<AgentOpsEvaluationModelGroupRule> selected = groupRules.stream()
                            .filter(AgentOpsEvaluationModelGroupRule::isIncluded)
                            .filter(rule -> contributes(rule.getImpactMode()))
                            .toList();
                    if (selected.isEmpty()) {
                        return Mono.error(new IllegalArgumentException("No group rules are eligible for weight rebalance"));
                    }
                    applyWeights(selected, strategy, AgentOpsEvaluationModelGroupRule::getWeightPercent, AgentOpsEvaluationModelGroupRule::setWeightPercent);
                    return groupRuleRepository.saveAll(selected).then(Mono.just(selected.size()));
                });
    }

    private <T> void applyWeights(
            List<T> items,
            String strategy,
            WeightGetter<T> getter,
            WeightSetter<T> setter
    ) {
        BigDecimal sourceTotal = items.stream()
                .map(item -> weight(getter.get(item)))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        boolean proportional = "proportional".equals(strategy) && sourceTotal.compareTo(BigDecimal.ZERO) > 0;

        BigDecimal assigned = BigDecimal.ZERO.setScale(SCALE, RoundingMode.HALF_UP);
        for (int index = 0; index < items.size(); index++) {
            T item = items.get(index);
            BigDecimal weight;
            if (index == items.size() - 1) {
                weight = TARGET_WEIGHT.subtract(assigned).setScale(SCALE, RoundingMode.HALF_UP);
            } else if (proportional) {
                weight = weight(getter.get(item))
                        .multiply(TARGET_WEIGHT)
                        .divide(sourceTotal, SCALE, RoundingMode.HALF_UP);
            } else {
                weight = TARGET_WEIGHT.divide(BigDecimal.valueOf(items.size()), SCALE, RoundingMode.HALF_UP);
            }
            setter.set(item, weight);
            assigned = assigned.add(weight).setScale(SCALE, RoundingMode.HALF_UP);
        }
    }

    private BigDecimal weight(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }

    private boolean contributes(String impactMode) {
        try {
            return MetricImpactMode.fromCode(impactMode).contributesToScore();
        } catch (IllegalArgumentException error) {
            return true;
        }
    }

    private String scope(WeightRebalanceRequest request) {
        if (request.scope() == null || request.scope().isBlank()) {
            return request.groupId() == null ? "metric_rules" : "metric_rules_in_group";
        }
        return request.scope().trim().toLowerCase(Locale.ROOT).replace('-', '_');
    }

    private String strategy(WeightRebalanceRequest request) {
        if (request.strategy() == null || request.strategy().isBlank()) {
            return "proportional";
        }
        String normalized = request.strategy().trim().toLowerCase(Locale.ROOT);
        if ("proportional".equals(normalized) || "equal".equals(normalized)) {
            return normalized;
        }
        throw new IllegalArgumentException("Unsupported rebalance strategy: " + request.strategy());
    }

    @FunctionalInterface
    private interface WeightGetter<T> {
        BigDecimal get(T item);
    }

    @FunctionalInterface
    private interface WeightSetter<T> {
        void set(T item, BigDecimal weight);
    }
}
