package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.api.dto.response.EvaluationModelValidationResponse;
import com.svedentsov.qa.agentops.domain.evaluation.entity.AgentOpsEvaluationModelGroupRule;
import com.svedentsov.qa.agentops.domain.evaluation.entity.AgentOpsEvaluationModelMetricRule;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationModelGroupRuleRepository;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationModelMetricRuleRepository;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationModelVersionRepository;
import com.svedentsov.qa.agentops.domain.metriccatalog.entity.AgentOpsMetricDefinition;
import com.svedentsov.qa.agentops.domain.metriccatalog.repository.AgentOpsMetricDefinitionRepository;
import com.svedentsov.qa.agentops.domain.scoring.model.MetricDirection;
import com.svedentsov.qa.agentops.domain.scoring.model.MetricImpactMode;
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
    private final AgentOpsEvaluationModelGroupRuleRepository groupRuleRepository;
    private final AgentOpsEvaluationModelMetricRuleRepository ruleRepository;
    private final AgentOpsMetricDefinitionRepository metricDefinitionRepository;
    private final AgentOpsJsonService jsonService;

    public Mono<EvaluationModelValidationResponse> validate(UUID modelVersionId) {
        return versionRepository.findById(modelVersionId)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Версия модели оценки не найдена: " + modelVersionId)))
                .then(Mono.zip(
                        groupRuleRepository.findByModelVersionIdOrderBySortOrderAsc(modelVersionId).collectList(),
                        ruleRepository.findByModelVersionIdOrderBySortOrderAsc(modelVersionId).collectList()
                ))
                .flatMap(tuple -> validateRules(modelVersionId, tuple.getT1(), tuple.getT2()));
    }

    private Mono<EvaluationModelValidationResponse> validateRules(
            UUID modelVersionId,
            List<AgentOpsEvaluationModelGroupRule> groupRules,
            List<AgentOpsEvaluationModelMetricRule> rules
    ) {
        List<String> errors = new ArrayList<>();
        List<String> warnings = new ArrayList<>();

        if (rules.isEmpty()) {
            errors.add("В версии модели нет правил метрик");
            return Mono.just(response(modelVersionId, BigDecimal.ZERO, errors, warnings));
        }

        List<AgentOpsEvaluationModelGroupRule> includedGroups = groupRules.stream()
                .filter(AgentOpsEvaluationModelGroupRule::isIncluded)
                .toList();
        boolean groupLevelEnabled = !groupRules.isEmpty();
        if (groupLevelEnabled && includedGroups.isEmpty()) {
            errors.add("В версии модели нет включенных групп метрик");
        }

        List<AgentOpsEvaluationModelMetricRule> includedRules = rules.stream()
                .filter(AgentOpsEvaluationModelMetricRule::isIncluded)
                .filter(rule -> !groupLevelEnabled || includedGroups.stream().anyMatch(group -> group.getGroupId().equals(rule.getGroupId())))
                .toList();
        if (includedRules.isEmpty()) {
            errors.add("В версии модели нет включенных правил метрик");
        }

        rules.stream()
                .filter(AgentOpsEvaluationModelMetricRule::isRequired)
                .filter(rule -> !rule.isIncluded())
                .forEach(rule -> errors.add("Обязательная метрика " + rule.getMetricId() + " не может быть выключена"));

        BigDecimal totalWeight;
        if (groupLevelEnabled) {
            List<AgentOpsEvaluationModelGroupRule> scoringGroups = includedGroups.stream()
                    .filter(rule -> impactMode(rule, errors).contributesToScore())
                    .toList();
            totalWeight = scoringGroups.stream()
                    .map(rule -> rule.getWeightPercent() == null ? BigDecimal.ZERO : rule.getWeightPercent())
                    .reduce(BigDecimal.ZERO, BigDecimal::add)
                    .setScale(3, RoundingMode.HALF_UP);
            if (totalWeight.compareTo(EXPECTED_WEIGHT) != 0) {
                errors.add("Сумма весов включенных групп должна быть 100.000%, сейчас: " + totalWeight);
            }
            validateGroups(includedGroups, includedRules, errors, warnings);
        } else {
            List<AgentOpsEvaluationModelMetricRule> scoringRules = includedRules.stream()
                    .filter(rule -> impactMode(rule, errors).contributesToScore())
                    .toList();

            totalWeight = scoringRules.stream()
                    .map(rule -> rule.getWeightPercent() == null ? BigDecimal.ZERO : rule.getWeightPercent())
                    .reduce(BigDecimal.ZERO, BigDecimal::add)
                    .setScale(3, RoundingMode.HALF_UP);
            if (totalWeight.compareTo(EXPECTED_WEIGHT) != 0) {
                errors.add("Сумма весов включенных метрик должна быть 100.000%, сейчас: " + totalWeight);
            }
        }

        HashSet<UUID> metricIds = new HashSet<>();
        for (AgentOpsEvaluationModelMetricRule rule : includedRules) {
            if (rule.getMetricId() == null) {
                errors.add("У правила метрики " + rule.getId() + " не указан metricId");
            } else if (!metricIds.add(rule.getMetricId())) {
                errors.add("Метрика " + rule.getMetricId() + " дублируется во включенных правилах");
            }
            if (rule.isHardGate() && rule.getFailThreshold() == null) {
                errors.add("Для жесткого правила метрики " + rule.getMetricId() + " должен быть задан критический порог");
            }
            validateHardGateMetadata("метрики " + rule.getMetricId(), rule.getHardGateAction(), rule.getSeverity(), errors);
            if (rule.getWeightPercent() == null || rule.getWeightPercent().compareTo(BigDecimal.ZERO) < 0) {
                errors.add("У метрики " + rule.getMetricId() + " некорректный вес");
            }
            if (!impactMode(rule, errors).contributesToScore()
                    && rule.getWeightPercent() != null
                    && rule.getWeightPercent().compareTo(BigDecimal.ZERO) > 0) {
                warnings.add("Метрика " + rule.getMetricId() + " используется только для наблюдения, но имеет положительный вес");
            }
            if (rule.getImpactWeightFactor() != null
                    && (rule.getImpactWeightFactor().compareTo(BigDecimal.ZERO) < 0
                    || rule.getImpactWeightFactor().compareTo(BigDecimal.ONE) > 0)) {
                errors.add("Коэффициент частичного влияния метрики " + rule.getMetricId() + " должен быть в диапазоне 0..1");
            }
            if (!jsonService.toStringList(rule.getScenarioTypes()).stream().allMatch(value -> value != null && !value.isBlank())) {
                errors.add("У метрики " + rule.getMetricId() + " есть пустой тип сценария");
            }
        }

        return metricDefinitionRepository.findAllById(metricIds)
                .collectMap(AgentOpsMetricDefinition::getId, Function.identity())
                .map(metrics -> {
                    validateThresholds(includedRules, metrics, errors, warnings);
                    return response(modelVersionId, totalWeight, errors, warnings);
                });
    }

    private void validateGroups(
            List<AgentOpsEvaluationModelGroupRule> includedGroups,
            List<AgentOpsEvaluationModelMetricRule> includedRules,
            List<String> errors,
            List<String> warnings
    ) {
        for (AgentOpsEvaluationModelGroupRule group : includedGroups) {
            List<AgentOpsEvaluationModelMetricRule> groupMetrics = includedRules.stream()
                    .filter(rule -> group.getGroupId().equals(rule.getGroupId()))
                    .filter(rule -> impactMode(rule, errors).contributesToScore())
                    .toList();
            if (groupMetrics.isEmpty()) {
                errors.add("Во включенной группе " + group.getGroupId() + " нет включенных метрик");
            }
            BigDecimal metricWeight = groupMetrics.stream()
                    .map(rule -> rule.getWeightPercent() == null ? BigDecimal.ZERO : rule.getWeightPercent())
                    .reduce(BigDecimal.ZERO, BigDecimal::add)
                    .setScale(3, RoundingMode.HALF_UP);
            if (!groupMetrics.isEmpty() && metricWeight.compareTo(EXPECTED_WEIGHT) != 0) {
                errors.add("Сумма весов метрик внутри группы " + group.getGroupId() + " должна быть 100.000%, сейчас: " + metricWeight);
            }
            if (group.isHardGate() && group.getFailThreshold() == null) {
                errors.add("Для жесткого правила группы " + group.getGroupId() + " должен быть задан критический порог");
            }
            validateHardGateMetadata("группы " + group.getGroupId(), group.getHardGateAction(), group.getSeverity(), errors);
            if (group.getWeightPercent() == null || group.getWeightPercent().compareTo(BigDecimal.ZERO) < 0) {
                errors.add("У группы " + group.getGroupId() + " некорректный вес");
            }
            if (!impactMode(group, errors).contributesToScore()
                    && group.getWeightPercent() != null
                    && group.getWeightPercent().compareTo(BigDecimal.ZERO) > 0) {
                warnings.add("Группа " + group.getGroupId() + " используется только для наблюдения, но имеет положительный вес");
            }
            if (group.getImpactWeightFactor() != null
                    && (group.getImpactWeightFactor().compareTo(BigDecimal.ZERO) < 0
                    || group.getImpactWeightFactor().compareTo(BigDecimal.ONE) > 0)) {
                errors.add("Коэффициент частичного влияния группы " + group.getGroupId() + " должен быть в диапазоне 0..1");
            }
            if (!jsonService.toStringList(group.getScenarioTypes()).stream().allMatch(value -> value != null && !value.isBlank())) {
                errors.add("У группы " + group.getGroupId() + " есть пустой тип сценария");
            }
            validateGroupThresholds(group, errors);
        }
    }

    private void validateGroupThresholds(AgentOpsEvaluationModelGroupRule group, List<String> errors) {
        BigDecimal target = group.getTargetValue();
        BigDecimal warn = group.getWarnThreshold();
        BigDecimal fail = group.getFailThreshold();
        if (target == null || fail == null) {
            errors.add("Для группы " + group.getGroupId() + " должны быть заданы цель и критический порог");
            return;
        }
        if (target.compareTo(fail) <= 0) {
            errors.add("Для группы " + group.getGroupId() + " цель должна быть больше критического порога");
        }
        if (warn != null && !(target.compareTo(warn) > 0 && warn.compareTo(fail) > 0)) {
            errors.add("Пороги группы " + group.getGroupId() + " должны соблюдать порядок: цель > предупреждение > критический");
        }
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
                errors.add("Описание метрики не найдено: " + rule.getMetricId());
                continue;
            }

            BigDecimal target = rule.getTargetValue();
            BigDecimal warn = rule.getWarnThreshold();
            BigDecimal fail = rule.getFailThreshold();
            if (target == null || fail == null) {
                errors.add("Для метрики " + metric.getCode() + " должны быть заданы цель и критический порог");
                continue;
            }

            MetricDirection direction = MetricDirection.fromCode(metric.getDirection());
            if (direction == MetricDirection.HIGHER_IS_BETTER && target.compareTo(fail) <= 0) {
                errors.add("Для метрики " + metric.getCode() + " цель должна быть больше критического порога");
            }
            if (direction == MetricDirection.LOWER_IS_BETTER && target.compareTo(fail) >= 0) {
                errors.add("Для метрики " + metric.getCode() + " цель должна быть меньше критического порога");
            }
            if (warn == null) {
                warnings.add("У метрики " + metric.getCode() + " нет порога предупреждения");
            } else if (direction == MetricDirection.HIGHER_IS_BETTER
                    && !(target.compareTo(warn) > 0 && warn.compareTo(fail) > 0)) {
                errors.add("Пороги метрики " + metric.getCode() + " должны соблюдать порядок: цель > предупреждение > критический");
            } else if (direction == MetricDirection.LOWER_IS_BETTER
                    && !(target.compareTo(warn) < 0 && warn.compareTo(fail) < 0)) {
                errors.add("Пороги метрики " + metric.getCode() + " должны соблюдать порядок: цель < предупреждение < критический");
            }
        }
    }

    private void validateHardGateMetadata(String entity, String action, String severity, List<String> errors) {
        String normalizedAction = action == null ? "" : action.trim().toLowerCase(java.util.Locale.ROOT);
        if (!("block".equals(normalizedAction)
                || "review".equals(normalizedAction)
                || "fail".equals(normalizedAction)
                || "escalate".equals(normalizedAction))) {
            errors.add("У " + entity + " неподдерживаемое действие hard gate: " + action);
        }
        String normalizedSeverity = severity == null ? "" : severity.trim().toLowerCase(java.util.Locale.ROOT);
        if (!("critical".equals(normalizedSeverity)
                || "high".equals(normalizedSeverity)
                || "medium".equals(normalizedSeverity)
                || "low".equals(normalizedSeverity))) {
            errors.add("У " + entity + " неподдерживаемая критичность hard gate: " + severity);
        }
    }

    private MetricImpactMode impactMode(AgentOpsEvaluationModelMetricRule rule, List<String> errors) {
        try {
            return MetricImpactMode.fromCode(rule.getImpactMode());
        } catch (IllegalArgumentException error) {
            errors.add("У метрики " + rule.getMetricId() + " неподдерживаемый режим влияния: " + rule.getImpactMode());
            return MetricImpactMode.FULL;
        }
    }

    private MetricImpactMode impactMode(AgentOpsEvaluationModelGroupRule rule, List<String> errors) {
        try {
            return MetricImpactMode.fromCode(rule.getImpactMode());
        } catch (IllegalArgumentException error) {
            errors.add("У группы " + rule.getGroupId() + " неподдерживаемый режим влияния: " + rule.getImpactMode());
            return MetricImpactMode.FULL;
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
