package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.api.dto.response.EvaluationModelConfigurationResponse;
import com.svedentsov.qa.agentops.api.dto.response.EvaluationModelGroupRuleResponse;
import com.svedentsov.qa.agentops.api.dto.response.EvaluationModelHistoryResponse;
import com.svedentsov.qa.agentops.api.dto.response.EvaluationModelRuleResponse;
import com.svedentsov.qa.agentops.api.dto.response.EvaluationModelValidationResponse;
import com.svedentsov.qa.agentops.domain.evaluation.entity.AgentOpsEvaluationModel;
import com.svedentsov.qa.agentops.domain.evaluation.entity.AgentOpsEvaluationModelGroupRule;
import com.svedentsov.qa.agentops.domain.evaluation.entity.AgentOpsEvaluationModelMetricRule;
import com.svedentsov.qa.agentops.domain.evaluation.entity.AgentOpsEvaluationModelVersion;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationModelGroupRuleRepository;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationModelMetricRuleRepository;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationModelRepository;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationModelVersionRepository;
import com.svedentsov.qa.agentops.domain.scoring.model.ScoreVerdictThresholds;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class EvaluationModelConfigurationService {

    private static final BigDecimal ONE_HUNDRED = BigDecimal.valueOf(100);

    private final AgentOpsEvaluationModelRepository modelRepository;
    private final AgentOpsEvaluationModelVersionRepository versionRepository;
    private final AgentOpsEvaluationModelGroupRuleRepository groupRuleRepository;
    private final AgentOpsEvaluationModelMetricRuleRepository ruleRepository;
    private final EvaluationModelQueryService queryService;
    private final EvaluationModelValidationService validationService;
    private final EvaluationModelHistoryService historyService;
    private final ScoreVerdictThresholdService verdictThresholdService;
    private final ScoringSettingsResolver scoringSettingsResolver;

    public Mono<EvaluationModelConfigurationResponse> getConfiguration(UUID modelVersionId) {
        Mono<AgentOpsEvaluationModelVersion> versionMono = versionRepository.findById(modelVersionId)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Версия модели оценки не найдена: " + modelVersionId)));

        return versionMono.flatMap(version -> {
            Mono<AgentOpsEvaluationModel> modelMono = modelRepository.findById(version.getModelId())
                    .switchIfEmpty(Mono.error(new IllegalArgumentException("Модель оценки не найдена: " + version.getModelId())));
            Mono<List<AgentOpsEvaluationModelMetricRule>> rawRulesMono = ruleRepository.findByModelVersionIdOrderBySortOrderAsc(modelVersionId)
                    .collectList()
                    .cache();
            Mono<List<EvaluationModelRuleResponse>> enrichedRulesMono = rawRulesMono.flatMap(queryService::mapRules);
            Mono<List<AgentOpsEvaluationModelGroupRule>> rawGroupRulesMono = groupRuleRepository.findByModelVersionIdOrderBySortOrderAsc(modelVersionId)
                    .collectList()
                    .cache();
            Mono<List<EvaluationModelGroupRuleResponse>> enrichedGroupRulesMono = rawGroupRulesMono.flatMap(queryService::mapGroupRules);
            Mono<EvaluationModelValidationResponse> validationMono = validationService.validate(modelVersionId);
            Mono<EvaluationModelHistoryResponse> historyMono = historyService.getHistory(modelVersionId, 10);

            return Mono.zip(modelMono, rawRulesMono, enrichedRulesMono, rawGroupRulesMono, enrichedGroupRulesMono, validationMono, historyMono)
                    .map(tuple -> buildResponse(
                            version,
                            tuple.getT1(),
                            tuple.getT2(),
                            tuple.getT3(),
                            tuple.getT4(),
                            tuple.getT5(),
                            tuple.getT6(),
                            tuple.getT7()
                    ));
        });
    }

    private EvaluationModelConfigurationResponse buildResponse(
            AgentOpsEvaluationModelVersion version,
            AgentOpsEvaluationModel model,
            List<AgentOpsEvaluationModelMetricRule> rawRules,
            List<EvaluationModelRuleResponse> rules,
            List<AgentOpsEvaluationModelGroupRule> rawGroupRules,
            List<EvaluationModelGroupRuleResponse> groupRules,
            EvaluationModelValidationResponse validation,
            EvaluationModelHistoryResponse history
    ) {
        ScoreVerdictThresholds thresholds = verdictThresholdService.resolve(version.getVerdictThresholds());
        var scoringSettings = scoringSettingsResolver.resolve(version.getNormalizationConfig());
        return EvaluationModelConfigurationResponse.builder()
                .model(mapModel(model))
                .version(mapVersion(version, thresholds))
                .groupRules(groupRules)
                .rules(rules)
                .weightTree(buildWeightTree(rules, groupRules))
                .formulaPreview(buildFormulaPreview(version, rawRules, rawGroupRules))
                .scoringSettings(scoringSettingsResolver.toDto(scoringSettings))
                .verdictRanges(buildVerdictRanges(thresholds))
                .validation(validation)
                .latestSimulation(latestSimulation(history))
                .historySummary(EvaluationModelConfigurationResponse.HistorySummaryDto.builder()
                        .runs(history.runs())
                        .auditEvents(history.auditEvents())
                        .build())
                .build();
    }

    private EvaluationModelConfigurationResponse.ModelDto mapModel(AgentOpsEvaluationModel model) {
        return EvaluationModelConfigurationResponse.ModelDto.builder()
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

    private EvaluationModelConfigurationResponse.VersionDto mapVersion(
            AgentOpsEvaluationModelVersion version,
            ScoreVerdictThresholds thresholds
    ) {
        return EvaluationModelConfigurationResponse.VersionDto.builder()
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
                .scoringSettings(scoringSettingsResolver.toDto(scoringSettingsResolver.resolve(version.getNormalizationConfig())))
                .publishedAt(version.getPublishedAt())
                .createdAt(version.getCreatedAt())
                .updatedAt(version.getUpdatedAt())
                .build();
    }

    private EvaluationModelConfigurationResponse.WeightTreeDto buildWeightTree(
            List<EvaluationModelRuleResponse> rules,
            List<EvaluationModelGroupRuleResponse> groupRules
    ) {
        List<EvaluationModelRuleResponse> includedRules = rules.stream()
                .filter(EvaluationModelRuleResponse::included)
                .toList();
        boolean hasGroupRules = groupRules != null && !groupRules.isEmpty();
        BigDecimal totalWeight = (hasGroupRules ? groupRules.stream()
                .filter(EvaluationModelGroupRuleResponse::included)
                .map(rule -> valueOrZero(rule.weightPercent())) : includedRules.stream()
                .map(rule -> valueOrZero(rule.weightPercent())))
                .reduce(BigDecimal.ZERO, BigDecimal::add)
                .setScale(3, RoundingMode.HALF_UP);

        Map<String, List<EvaluationModelRuleResponse>> grouped = includedRules.stream()
                .collect(Collectors.groupingBy(
                        this::groupKey,
                        LinkedHashMap::new,
                        Collectors.toList()
                ));

        List<EvaluationModelConfigurationResponse.WeightGroupDto> groups = new ArrayList<>();
        Map<UUID, EvaluationModelGroupRuleResponse> groupRuleById = hasGroupRules
                ? groupRules.stream().collect(Collectors.toMap(EvaluationModelGroupRuleResponse::groupId, Function.identity(), (left, right) -> left))
                : Map.of();
        for (List<EvaluationModelRuleResponse> metricGroupRules : grouped.values()) {
            EvaluationModelRuleResponse first = metricGroupRules.get(0);
            EvaluationModelGroupRuleResponse groupRule = groupRuleById.get(first.groupId());
            BigDecimal groupWeight = groupRule == null
                    ? metricGroupRules.stream()
                    .map(rule -> valueOrZero(rule.weightPercent()))
                    .reduce(BigDecimal.ZERO, BigDecimal::add)
                    .setScale(3, RoundingMode.HALF_UP)
                    : valueOrZero(groupRule.weightPercent()).setScale(3, RoundingMode.HALF_UP);
            groups.add(EvaluationModelConfigurationResponse.WeightGroupDto.builder()
                    .groupId(first.groupId())
                    .groupCode(first.groupCode())
                    .groupName(first.groupName())
                    .groupColor(first.groupColor())
                    .groupIcon(first.groupIcon())
                    .weightPercent(groupWeight)
                    .metrics(metricGroupRules.stream()
                            .sorted(Comparator.comparingInt(EvaluationModelRuleResponse::sortOrder))
                            .map(rule -> EvaluationModelConfigurationResponse.WeightMetricDto.builder()
                                    .metricId(rule.metricId())
                                    .metricCode(rule.metricCode())
                                    .metricName(rule.metricName())
                                    .weightPercent(valueOrZero(rule.weightPercent()))
                                    .hardGateAction(rule.hardGateAction())
                                    .severity(rule.severity())
                                    .hardGate(rule.hardGate())
                                    .included(rule.included())
                                    .build())
                            .toList())
                    .build());
        }

        return EvaluationModelConfigurationResponse.WeightTreeDto.builder()
                .totalWeightPercent(totalWeight)
                .groups(groups)
                .build();
    }

    private EvaluationModelConfigurationResponse.FormulaPreviewDto buildFormulaPreview(
            AgentOpsEvaluationModelVersion version,
            List<AgentOpsEvaluationModelMetricRule> rules,
            List<AgentOpsEvaluationModelGroupRule> groupRules
    ) {
        String expression = version.getFormula();
        if (expression == null || expression.isBlank()) {
            expression = "Итоговый балл = сумма(вес_i * нормализованный_балл_i)";
        }
        long includedCount = rules.stream().filter(AgentOpsEvaluationModelMetricRule::isIncluded).count();
        long includedGroupCount = groupRules.stream().filter(AgentOpsEvaluationModelGroupRule::isIncluded).count();
        return EvaluationModelConfigurationResponse.FormulaPreviewDto.builder()
                .expression(expression)
                .description("Двухуровневая взвешенная сумма по " + includedGroupCount + " группам и " + includedCount + " включенным метрикам. Серверная часть возвращает балл 0..100; интерфейс показывает долю от 100.")
                .scoreScale("percent_and_ratio")
                .build();
    }

    private List<EvaluationModelConfigurationResponse.VerdictRangeDto> buildVerdictRanges(ScoreVerdictThresholds thresholds) {
        return List.of(
                EvaluationModelConfigurationResponse.VerdictRangeDto.builder()
                        .verdict("excellent")
                        .minInclusive(thresholds.excellentThreshold())
                        .maxExclusive(null)
                        .rule("балл >= отличный порог")
                        .build(),
                EvaluationModelConfigurationResponse.VerdictRangeDto.builder()
                        .verdict("target")
                        .minInclusive(thresholds.targetThreshold())
                        .maxExclusive(thresholds.excellentThreshold())
                        .rule("целевой порог <= балл < отличный порог")
                        .build(),
                EvaluationModelConfigurationResponse.VerdictRangeDto.builder()
                        .verdict("pass")
                        .minInclusive(thresholds.passThreshold())
                        .maxExclusive(thresholds.targetThreshold())
                        .rule("балл >= порог прохождения")
                        .build(),
                EvaluationModelConfigurationResponse.VerdictRangeDto.builder()
                        .verdict("warn")
                        .minInclusive(thresholds.warnThreshold())
                        .maxExclusive(thresholds.passThreshold())
                        .rule("порог предупреждения <= балл < порог прохождения")
                        .build(),
                EvaluationModelConfigurationResponse.VerdictRangeDto.builder()
                        .verdict("fail")
                        .minInclusive(BigDecimal.ZERO)
                        .maxExclusive(thresholds.warnThreshold())
                        .rule("балл < порог предупреждения")
                        .build(),
                EvaluationModelConfigurationResponse.VerdictRangeDto.builder()
                        .verdict("blocked")
                        .minInclusive(null)
                        .maxExclusive(null)
                        .rule("любое жесткое правило нарушено")
                        .build(),
                EvaluationModelConfigurationResponse.VerdictRangeDto.builder()
                        .verdict("no_data")
                        .minInclusive(null)
                        .maxExclusive(null)
                        .rule("значения метрик не переданы")
                        .build()
        );
    }

    private EvaluationModelConfigurationResponse.LatestSimulationDto latestSimulation(EvaluationModelHistoryResponse history) {
        return history.runs().stream()
                .filter(run -> "simulation".equalsIgnoreCase(run.runType()))
                .findFirst()
                .map(run -> EvaluationModelConfigurationResponse.LatestSimulationDto.builder()
                        .runId(run.id())
                        .totalScorePercent(run.totalScore())
                        .totalScoreRatio(toRatio(run.totalScore()))
                        .verdict(run.verdict())
                        .status(run.status())
                        .createdAt(run.createdAt())
                        .build())
                .orElse(null);
    }

    private String groupKey(EvaluationModelRuleResponse rule) {
        if (rule.groupCode() != null && !rule.groupCode().isBlank()) {
            return rule.groupCode();
        }
        return String.valueOf(rule.groupId());
    }

    private BigDecimal valueOrZero(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }

    private BigDecimal toRatio(BigDecimal score) {
        if (score == null) {
            return null;
        }
        return score.divide(ONE_HUNDRED, 4, RoundingMode.HALF_UP);
    }
}
