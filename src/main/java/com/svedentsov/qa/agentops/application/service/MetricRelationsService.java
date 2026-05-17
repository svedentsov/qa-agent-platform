package com.svedentsov.qa.agentops.application.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.svedentsov.qa.agentops.api.dto.response.MetricRelationsResponse;
import com.svedentsov.qa.agentops.api.dto.response.ScorecardResponse;
import com.svedentsov.qa.agentops.api.dto.response.ScoringSimulationResponse;
import com.svedentsov.qa.agentops.domain.metriccatalog.entity.AgentOpsMetricDefinition;
import com.svedentsov.qa.agentops.domain.metriccatalog.entity.AgentOpsMetricGroup;
import com.svedentsov.qa.agentops.domain.metriccatalog.repository.AgentOpsMetricDefinitionRepository;
import com.svedentsov.qa.agentops.domain.metriccatalog.repository.AgentOpsMetricGroupRepository;
import com.svedentsov.qa.agentops.domain.metricrelations.entity.AgentOpsMetricRelation;
import com.svedentsov.qa.agentops.domain.metricrelations.repository.AgentOpsMetricRelationRepository;
import com.svedentsov.qa.agentops.domain.scoring.repository.AgentOpsScorecardRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class MetricRelationsService {

    private static final TypeReference<List<String>> STRING_LIST = new TypeReference<>() {
    };
    private static final Map<String, String> METRIC_NAME_RU = Map.ofEntries(
            Map.entry("accuracy", "Точность"),
            Map.entry("completeness", "Полнота"),
            Map.entry("relevance", "Релевантность"),
            Map.entry("hallucination_risk", "Риск галлюцинаций"),
            Map.entry("citation_coverage", "Покрытие цитат"),
            Map.entry("policy_compliance", "Соответствие политикам"),
            Map.entry("determinism", "Детерминированность"),
            Map.entry("variance_across_reruns", "Разброс повторных прогонов"),
            Map.entry("baseline_drift", "Дрифт базовой линии"),
            Map.entry("p95_latency_sec", "Задержка p95"),
            Map.entry("cost_per_run_usd", "Стоимость запуска"),
            Map.entry("traceability_completeness", "Полнота трассируемости")
    );
    private static final Map<String, String> RELATION_TEXT_RU = Map.ofEntries(
            Map.entry("Source Count", "Количество источников"),
            Map.entry("Groundedness Score", "Оценка опоры на факты"),
            Map.entry("Supported Claims %", "Подтвержденные утверждения %"),
            Map.entry("Supported Claims", "Подтвержденные утверждения"),
            Map.entry("Unverifiable Statements", "Непроверяемые утверждения"),
            Map.entry("Cited Claims", "Цитируемые утверждения"),
            Map.entry("Verified Facts", "Проверенные факты"),
            Map.entry("Citation Precision", "Точность цитирования"),
            Map.entry("Unsupported Claims", "Неподтвержденные утверждения"),
            Map.entry("Factual Errors", "Фактические ошибки"),
            Map.entry("Groundedness", "Опора на источники"),
            Map.entry("Policy Violations", "Нарушения политик"),
            Map.entry("Restricted Advice", "Ограниченные рекомендации"),
            Map.entry("Trace Links", "Связи трассировки"),
            Map.entry("Evidence Links", "Связи с доказательствами"),
            Map.entry("Source Identifiers", "Идентификаторы источников"),
            Map.entry("Repeated Runs", "Повторные запуски"),
            Map.entry("Seed Stability", "Стабильность seed"),
            Map.entry("Output Dispersion", "Разброс вывода"),
            Map.entry("Score Dispersion", "Разброс оценок"),
            Map.entry("Changed Verdicts", "Изменившиеся вердикты"),
            Map.entry("Rerun Consistency", "Согласованность повторных запусков"),
            Map.entry("Baseline Score", "Оценка базовой линии"),
            Map.entry("Behavior Drift", "Дрифт поведения"),
            Map.entry("Run Duration", "Длительность запуска"),
            Map.entry("Token Usage", "Использование токенов"),
            Map.entry("Tool Calls", "Вызовы инструментов"),
            Map.entry("Audit Trail", "Аудиторский след"),
            Map.entry("Policy Checks", "Проверки политик"),
            Map.entry("Required Facts", "Обязательные факты"),
            Map.entry("Intent Coverage", "Покрытие намерения"),
            Map.entry("Answer Scope", "Объем ответа"),
            Map.entry("Latency", "Задержка"),
            Map.entry("Trust", "Доверие"),
            Map.entry("Reduces hallucination risk and improves user trust.", "Снижает риск галлюцинаций и повышает доверие пользователя."),
            Map.entry("Reduces hallucination risk.", "Снижает риск галлюцинаций."),
            Map.entry("Reduces risk.", "Снижает риск."),
            Map.entry("Raises weighted quality contribution.", "Повышает взвешенный вклад в качество."),
            Map.entry("Lowers average quality score.", "Снижает среднюю оценку качества."),
            Map.entry("Can trigger hard-gate failures.", "Может приводить к падению hard-gate проверок."),
            Map.entry("Improves evidence coverage.", "Улучшает покрытие доказательствами."),
            Map.entry("Reduces output spread.", "Снижает разброс ответов."),
            Map.entry("Can lower predictable quality.", "Может снижать предсказуемое качество."),
            Map.entry("May reduce current correctness.", "Может снижать текущую корректность."),
            Map.entry("Can increase run cost.", "Может повышать стоимость запуска."),
            Map.entry("Supports audit and compliance review.", "Поддерживает аудит и проверку комплаенса."),
            Map.entry("Improves perceived answer fit.", "Улучшает воспринимаемое соответствие ответа."),
            Map.entry("Can create a tradeoff with answer breadth.", "Может создавать компромисс с широтой ответа."),
            Map.entry("Citation coverage reduces unsupported claims.", "Покрытие цитат снижает число неподтвержденных утверждений."),
            Map.entry("Keep citation coverage high.", "Держать покрытие цитат высоким."),
            Map.entry("Low citation coverage under high hallucination risk", "Низкое покрытие цитат при высоком риске галлюцинаций"),
            Map.entry("Citation gaps are currently aligned with elevated hallucination risk.", "Пробелы в цитировании сейчас совпадают с повышенным риском галлюцинаций."),
            Map.entry("High variance reducing trust", "Высокая вариативность снижает доверие"),
            Map.entry("Rerun dispersion is high while accuracy is below target.", "Разброс повторных запусков высок, а точность ниже целевого уровня."),
            Map.entry("Drift threatens accuracy", "Дрифт угрожает точности"),
            Map.entry("Baseline drift is elevated and accuracy is trending down.", "Дрифт базовой линии повышен, а точность снижается."),
            Map.entry("Traceability gap weakens compliance", "Пробелы трассируемости ослабляют комплаенс"),
            Map.entry("Traceability gaps can weaken compliance evidence.", "Пробелы трассируемости могут ослабить доказательную базу комплаенса."),
            Map.entry("Cost-latency pressure", "Давление стоимости и задержки"),
            Map.entry("Latency and cost are worsening together.", "Задержка и стоимость ухудшаются одновременно."),
            Map.entry("citation_coverage < 0.4 and hallucination_risk > 0.25", "citation_coverage < 0.4 и hallucination_risk > 0.25"),
            Map.entry("variance_across_reruns > 0.25 and accuracy < 0.8", "variance_across_reruns > 0.25 и accuracy < 0.8"),
            Map.entry("baseline_drift > 0.15 and accuracy is down versus baseline", "baseline_drift > 0.15 и accuracy ниже базовой линии"),
            Map.entry("traceability_completeness < 0.7 and policy_compliance < 0.95", "traceability_completeness < 0.7 и policy_compliance < 0.95"),
            Map.entry("p95_latency_sec and cost_per_run_usd both worsening", "p95_latency_sec и cost_per_run_usd одновременно ухудшаются")
    );

    private final AgentOpsMetricRelationRepository relationRepository;
    private final AgentOpsMetricDefinitionRepository metricDefinitionRepository;
    private final AgentOpsMetricGroupRepository groupRepository;
    private final AgentOpsScorecardRepository scorecardRepository;
    private final ScorecardService scorecardService;
    private final EvaluationModelVersionResolver modelVersionResolver;
    private final AgentOpsJsonService jsonService;

    public Mono<MetricRelationsResponse> getMetricRelations(
            UUID modelVersionId,
            UUID projectId,
            String agentName,
            String agentLevel,
            String domain,
            String relationType,
            String influenceType,
            Boolean criticalOnly,
            Instant start,
            Instant end,
            Instant compareStart,
            Instant compareEnd,
            String selectedSourceMetricCode,
            String selectedTargetMetricCode
    ) {
        return modelVersionResolver.resolvePublished(modelVersionId, projectId)
                .flatMap(version -> {
                    UUID resolvedVersionId = version.getId();
                    Mono<List<AgentOpsMetricRelation>> relationsMono = relationRepository.findActiveByFilters(
                                    normalizeFilter(relationType, "all"),
                                    normalizeFilter(influenceType, "all"),
                                    Boolean.TRUE.equals(criticalOnly)
                            )
                            .collectList();
                    Mono<List<AgentOpsMetricDefinition>> metricsMono = metricDefinitionRepository.findByActiveTrueOrderByCodeAsc().collectList();
                    Mono<Map<UUID, AgentOpsMetricGroup>> groupsMono = groupRepository.findAllByOrderBySortOrderAsc()
                            .collectMap(AgentOpsMetricGroup::getId, Function.identity(), LinkedHashMap::new);
                    Mono<Optional<ScorecardResponse>> currentScorecardMono = findScorecard(resolvedVersionId, projectId, agentName, agentLevel, start, end);
                    Mono<Optional<ScorecardResponse>> compareScorecardMono = hasCompare(compareStart, compareEnd)
                            ? findScorecard(resolvedVersionId, projectId, agentName, agentLevel, compareStart, compareEnd)
                            : Mono.just(Optional.empty());

                    return Mono.zip(relationsMono, metricsMono, groupsMono, currentScorecardMono, compareScorecardMono)
                            .map(tuple -> buildResponse(
                                    resolvedVersionId,
                                    tuple.getT1(),
                                    tuple.getT2(),
                                    tuple.getT3(),
                                    tuple.getT4(),
                                    tuple.getT5(),
                                    domain,
                                    agentLevel,
                                    relationType,
                                    influenceType,
                                    Boolean.TRUE.equals(criticalOnly),
                                    selectedSourceMetricCode,
                                    selectedTargetMetricCode
                            ));
                });
    }

    private Mono<Optional<ScorecardResponse>> findScorecard(
            UUID modelVersionId,
            UUID projectId,
            String agentName,
            String agentLevel,
            Instant start,
            Instant end
    ) {
        return scorecardRepository.findLatestForAgentLevel(
                        modelVersionId,
                        projectId,
                        blankToNull(agentName),
                        blankToNull(agentLevel),
                        toOffset(start),
                        toOffset(end)
                )
                .map(scorecardService::mapScorecard)
                .map(Optional::of)
                .defaultIfEmpty(Optional.empty());
    }

    private MetricRelationsResponse buildResponse(
            UUID modelVersionId,
            List<AgentOpsMetricRelation> allRelations,
            List<AgentOpsMetricDefinition> allMetrics,
            Map<UUID, AgentOpsMetricGroup> groups,
            Optional<ScorecardResponse> currentScorecard,
            Optional<ScorecardResponse> compareScorecard,
            String domain,
            String agentLevel,
            String relationType,
            String influenceType,
            boolean criticalOnly,
            String selectedSourceMetricCode,
            String selectedTargetMetricCode
    ) {
        Map<UUID, AgentOpsMetricDefinition> metricsById = allMetrics.stream()
                .collect(Collectors.toMap(AgentOpsMetricDefinition::getId, Function.identity(), (left, right) -> left));
        Map<String, ScoringSimulationResponse.MetricScoreDto> currentScores = scoreMap(currentScorecard);
        Map<String, ScoringSimulationResponse.MetricScoreDto> compareScores = scoreMap(compareScorecard);

        List<AgentOpsMetricRelation> relations = allRelations.stream()
                .filter(relation -> !criticalOnly || relation.isCritical())
                .filter(relation -> matchesTextFilter(relation.getRelationType(), relationType))
                .filter(relation -> matchesTextFilter(relation.getInfluenceType(), influenceType))
                .filter(relation -> matchesDomain(relation, metricsById, groups, domain))
                .filter(relation -> metricsById.containsKey(relation.getSourceMetricId()) && metricsById.containsKey(relation.getTargetMetricId()))
                .sorted(relationComparator())
                .toList();

        Set<UUID> involvedMetricIds = relations.stream()
                .flatMap(relation -> List.of(relation.getSourceMetricId(), relation.getTargetMetricId()).stream())
                .collect(Collectors.toCollection(java.util.LinkedHashSet::new));

        Map<String, MetricRelationsResponse.MetricRelationNodeDto> nodesByCode = involvedMetricIds.stream()
                .map(metricsById::get)
                .filter(Objects::nonNull)
                .map(metric -> mapNode(metric, groups.get(metric.getGroupId()), currentScores.get(metric.getCode()), compareScores.get(metric.getCode())))
                .collect(Collectors.toMap(
                        MetricRelationsResponse.MetricRelationNodeDto::metricCode,
                        Function.identity(),
                        (left, right) -> left,
                        LinkedHashMap::new
                ));

        List<MetricRelationsResponse.MetricRelationEdgeDto> edges = relations.stream()
                .map(relation -> mapEdge(relation, metricsById))
                .toList();
        List<MetricRelationsResponse.MetricRelationMatrixRowDto> matrix = relations.stream()
                .map(relation -> mapMatrixRow(relation, metricsById))
                .toList();

        AgentOpsMetricRelation selected = selectRelation(relations, metricsById, selectedSourceMetricCode, selectedTargetMetricCode);
        MetricRelationsResponse.MetricRelationDetailsDto selectedRelation = selected == null
                ? null
                : mapDetails(selected, metricsById, nodesByCode);
        List<MetricRelationsResponse.MetricRelationRuleDto> rules = buildRules(relations, metricsById, currentScores, compareScores);

        return MetricRelationsResponse.builder()
                .headerMeta(MetricRelationsResponse.HeaderMetaDto.builder()
                        .generatedAt(Instant.now())
                        .modelVersionId(modelVersionId)
                        .dataFreshness(currentScorecard.isPresent() ? "scorecard" : "relations-only")
                        .build())
                .filters(MetricRelationsResponse.FiltersDto.builder()
                        .domain(normalizeFilter(domain, "all"))
                        .agentLevel(normalizeFilter(agentLevel, "all"))
                        .relationType(normalizeFilter(relationType, "all"))
                        .influenceType(normalizeFilter(influenceType, "all"))
                        .criticalOnly(criticalOnly)
                        .build())
                .nodes(List.copyOf(nodesByCode.values()))
                .edges(edges)
                .matrix(matrix)
                .selectedRelation(selectedRelation)
                .rules(rules)
                .recommendations(buildRecommendations(rules, selectedRelation))
                .build();
    }

    private Map<String, ScoringSimulationResponse.MetricScoreDto> scoreMap(Optional<ScorecardResponse> scorecard) {
        return scorecard
                .map(ScorecardResponse::metricScores)
                .orElse(List.of())
                .stream()
                .collect(Collectors.toMap(
                        ScoringSimulationResponse.MetricScoreDto::metricCode,
                        Function.identity(),
                        (left, right) -> left,
                        LinkedHashMap::new
                ));
    }

    private MetricRelationsResponse.MetricRelationNodeDto mapNode(
            AgentOpsMetricDefinition metric,
            AgentOpsMetricGroup group,
            ScoringSimulationResponse.MetricScoreDto current,
            ScoringSimulationResponse.MetricScoreDto compare
    ) {
        BigDecimal currentScore = current == null ? null : current.normalizedScore();
        BigDecimal compareScore = compare == null ? null : compare.normalizedScore();
        BigDecimal delta = delta(currentScore, compareScore);
        return MetricRelationsResponse.MetricRelationNodeDto.builder()
                .metricId(metric.getId())
                .metricCode(metric.getCode())
                .metricName(metricName(metric))
                .groupCode(group == null ? null : group.getCode())
                .groupName(group == null ? null : displayGroupName(group))
                .groupColor(group == null ? null : group.getColor())
                .direction(metric.getDirection())
                .rawValue(current == null ? null : current.rawValue())
                .normalizedScore(currentScore)
                .compareNormalizedScore(compareScore)
                .scoreDelta(delta)
                .compareStatus(compareStatus(delta))
                .status(current == null ? "no_data" : current.status())
                .hardGate(current != null ? current.hardGate() : metric.isDefaultHardGate())
                .build();
    }

    private MetricRelationsResponse.MetricRelationEdgeDto mapEdge(
            AgentOpsMetricRelation relation,
            Map<UUID, AgentOpsMetricDefinition> metricsById
    ) {
        AgentOpsMetricDefinition source = metricsById.get(relation.getSourceMetricId());
        AgentOpsMetricDefinition target = metricsById.get(relation.getTargetMetricId());
        return MetricRelationsResponse.MetricRelationEdgeDto.builder()
                .relationId(relation.getId())
                .sourceMetricCode(source.getCode())
                .sourceMetricName(metricName(source))
                .targetMetricCode(target.getCode())
                .targetMetricName(metricName(target))
                .relationType(relation.getRelationType())
                .influenceType(relation.getInfluenceType())
                .strength(relation.getStrength())
                .confidence(relation.getConfidence())
                .critical(relation.isCritical())
                .conflictRisk(relation.getConflictRisk())
                .build();
    }

    private MetricRelationsResponse.MetricRelationMatrixRowDto mapMatrixRow(
            AgentOpsMetricRelation relation,
            Map<UUID, AgentOpsMetricDefinition> metricsById
    ) {
        AgentOpsMetricDefinition source = metricsById.get(relation.getSourceMetricId());
        AgentOpsMetricDefinition target = metricsById.get(relation.getTargetMetricId());
        return MetricRelationsResponse.MetricRelationMatrixRowDto.builder()
                .relationId(relation.getId())
                .sourceMetricCode(source.getCode())
                .sourceMetricName(metricName(source))
                .targetMetricCode(target.getCode())
                .targetMetricName(metricName(target))
                .relationType(relation.getRelationType())
                .influenceType(relation.getInfluenceType())
                .sharedSignals(localizeTexts(jsonService.read(relation.getSharedSignals(), STRING_LIST, List.of())))
                .conflictRisk(relation.getConflictRisk())
                .aggregationImpact(localizeText(relation.getAggregationImpact()))
                .strength(relation.getStrength())
                .critical(relation.isCritical())
                .build();
    }

    private MetricRelationsResponse.MetricRelationDetailsDto mapDetails(
            AgentOpsMetricRelation relation,
            Map<UUID, AgentOpsMetricDefinition> metricsById,
            Map<String, MetricRelationsResponse.MetricRelationNodeDto> nodesByCode
    ) {
        AgentOpsMetricDefinition sourceMetric = metricsById.get(relation.getSourceMetricId());
        AgentOpsMetricDefinition targetMetric = metricsById.get(relation.getTargetMetricId());
        MetricRelationsResponse.MetricRelationNodeDto source = nodesByCode.get(sourceMetric.getCode());
        MetricRelationsResponse.MetricRelationNodeDto target = nodesByCode.get(targetMetric.getCode());
        return MetricRelationsResponse.MetricRelationDetailsDto.builder()
                .relationId(relation.getId())
                .source(source)
                .target(target)
                .relationType(relation.getRelationType())
                .influenceType(relation.getInfluenceType())
                .strength(relation.getStrength())
                .confidence(relation.getConfidence())
                .critical(relation.isCritical())
                .conflictRisk(relation.getConflictRisk())
                .sharedSignals(localizeTexts(jsonService.read(relation.getSharedSignals(), STRING_LIST, List.of())))
                .aggregationImpact(localizeText(relation.getAggregationImpact()))
                .explanation(localizeText(relation.getExplanation()))
                .whyItMatters(localizeTexts(jsonService.read(relation.getWhyItMatters(), STRING_LIST, List.of())))
                .recommendations(localizeTexts(jsonService.read(relation.getRecommendations(), STRING_LIST, List.of())))
                .aggregateImpacts(buildAggregateImpacts(relation, source, target))
                .build();
    }

    private List<MetricRelationsResponse.AggregateImpactDto> buildAggregateImpacts(
            AgentOpsMetricRelation relation,
            MetricRelationsResponse.MetricRelationNodeDto source,
            MetricRelationsResponse.MetricRelationNodeDto target
    ) {
        if (source == null || target == null) {
            return List.of();
        }
        String targetTone = switch (relation.getRelationType()) {
            case "positive" -> "positive";
            case "negative" -> "negative";
            default -> "neutral";
        };
        return List.of(
                MetricRelationsResponse.AggregateImpactDto.builder()
                        .metricCode(target.metricCode())
                        .metricName(target.metricName())
                        .impact(localizeText(relation.getAggregationImpact()))
                        .tone(targetTone)
                        .build(),
                MetricRelationsResponse.AggregateImpactDto.builder()
                        .metricCode(source.metricCode())
                        .metricName(source.metricName())
                        .impact("Сила сигнала исходной метрики: " + valueOrDash(relation.getStrength()))
                        .tone("neutral")
                        .build()
        );
    }

    private List<MetricRelationsResponse.MetricRelationRuleDto> buildRules(
            List<AgentOpsMetricRelation> relations,
            Map<UUID, AgentOpsMetricDefinition> metricsById,
            Map<String, ScoringSimulationResponse.MetricScoreDto> currentScores,
            Map<String, ScoringSimulationResponse.MetricScoreDto> compareScores
    ) {
        return relations.stream()
                .map(relation -> {
                    AgentOpsMetricDefinition sourceMetric = metricsById.get(relation.getSourceMetricId());
                    AgentOpsMetricDefinition targetMetric = metricsById.get(relation.getTargetMetricId());
                    if (sourceMetric == null || targetMetric == null) {
                        return null;
                    }
                    ScoringSimulationResponse.MetricScoreDto sourceScore = currentScores.get(sourceMetric.getCode());
                    ScoringSimulationResponse.MetricScoreDto targetScore = currentScores.get(targetMetric.getCode());
                    BigDecimal sourceDelta = delta(
                            sourceScore == null ? null : sourceScore.normalizedScore(),
                            Optional.ofNullable(compareScores.get(sourceMetric.getCode()))
                                    .map(ScoringSimulationResponse.MetricScoreDto::normalizedScore)
                                    .orElse(null)
                    );
                    BigDecimal targetDelta = delta(
                            targetScore == null ? null : targetScore.normalizedScore(),
                            Optional.ofNullable(compareScores.get(targetMetric.getCode()))
                                    .map(ScoringSimulationResponse.MetricScoreDto::normalizedScore)
                                    .orElse(null)
                    );
                    return rule(
                            relationRuleCode(sourceMetric, targetMetric),
                            relationRuleTitle(sourceMetric, targetMetric),
                            severityForRelation(relation),
                            relationCondition(relation, sourceDelta, targetDelta),
                            relationRuleActive(sourceScore, targetScore, sourceDelta, targetDelta),
                            relationDescription(relation, sourceMetric, targetMetric),
                            List.of(sourceMetric.getCode(), targetMetric.getCode())
                    );
                })
                .filter(Objects::nonNull)
                .toList();
    }

    private MetricRelationsResponse.MetricRelationRuleDto rule(
            String code,
            String title,
            String severity,
            String condition,
            boolean active,
            String description,
            List<String> metricCodes
    ) {
        return MetricRelationsResponse.MetricRelationRuleDto.builder()
                .code(code)
                .title(title)
                .severity(severity)
                .condition(condition)
                .active(active)
                .description(description)
                .metricCodes(metricCodes)
                .build();
    }

    private String relationRuleCode(AgentOpsMetricDefinition sourceMetric, AgentOpsMetricDefinition targetMetric) {
        return "relation_" + sourceMetric.getCode() + "__" + targetMetric.getCode();
    }

    private String relationRuleTitle(AgentOpsMetricDefinition sourceMetric, AgentOpsMetricDefinition targetMetric) {
        return "Связь метрик требует внимания: "
                + metricDisplayName(sourceMetric)
                + " -> "
                + metricDisplayName(targetMetric);
    }

    private String severityForRelation(AgentOpsMetricRelation relation) {
        String risk = normalizeFilter(relation.getConflictRisk(), "low");
        if (relation.isCritical() && "high".equals(risk)) {
            return "critical";
        }
        if (relation.isCritical()) {
            return "high";
        }
        return risk;
    }

    private String relationCondition(
            AgentOpsMetricRelation relation,
            BigDecimal sourceDelta,
            BigDecimal targetDelta
    ) {
        List<String> parts = new ArrayList<>();
        String relationType = normalizeFilter(relation.getRelationType(), null);
        if (relationType != null) {
            parts.add("тип связи: " + relationType);
        }
        String influenceType = normalizeFilter(relation.getInfluenceType(), null);
        if (influenceType != null) {
            parts.add("влияние: " + influenceType);
        }
        if (sourceDelta != null) {
            parts.add("дельта исходной метрики: " + signed(sourceDelta));
        }
        if (targetDelta != null) {
            parts.add("дельта целевой метрики: " + signed(targetDelta));
        }
        parts.add("риск конфликта: " + normalizeFilter(relation.getConflictRisk(), "low"));
        return String.join("; ", parts);
    }

    private boolean relationRuleActive(
            ScoringSimulationResponse.MetricScoreDto sourceScore,
            ScoringSimulationResponse.MetricScoreDto targetScore,
            BigDecimal sourceDelta,
            BigDecimal targetDelta
    ) {
        return isRiskScore(sourceScore)
                || isRiskScore(targetScore)
                || isNegativeDelta(sourceDelta)
                || isNegativeDelta(targetDelta);
    }

    private String relationDescription(
            AgentOpsMetricRelation relation,
            AgentOpsMetricDefinition sourceMetric,
            AgentOpsMetricDefinition targetMetric
    ) {
        if (relation.getExplanation() != null && !relation.getExplanation().isBlank()) {
            return localizeText(relation.getExplanation());
        }
        return "Правило построено из активной связи "
                + metricDisplayName(sourceMetric)
                + " -> "
                + metricDisplayName(targetMetric)
                + " и текущих результатов scorecard.";
    }

    private boolean isRiskScore(ScoringSimulationResponse.MetricScoreDto score) {
        if (score == null || score.status() == null) {
            return false;
        }
        String status = score.status().toLowerCase(Locale.ROOT);
        return status.contains("fail")
                || status.contains("warn")
                || status.contains("no_data")
                || status.contains("blocked");
    }

    private boolean isNegativeDelta(BigDecimal delta) {
        return delta != null && delta.compareTo(BigDecimal.ZERO) < 0;
    }

    private String metricDisplayName(AgentOpsMetricDefinition metric) {
        if (metric.getName() != null && !metric.getName().isBlank()) {
            return localizeText(metric.getName());
        }
        return metric.getCode();
    }

    private String signed(BigDecimal value) {
        String text = value.stripTrailingZeros().toPlainString();
        return value.compareTo(BigDecimal.ZERO) > 0 ? "+" + text : text;
    }

    private List<MetricRelationsResponse.MetricRelationRecommendationDto> buildRecommendations(
            List<MetricRelationsResponse.MetricRelationRuleDto> rules,
            MetricRelationsResponse.MetricRelationDetailsDto selectedRelation
    ) {
        List<MetricRelationsResponse.MetricRelationRecommendationDto> ruleRecommendations = rules.stream()
                .filter(MetricRelationsResponse.MetricRelationRuleDto::active)
                .map(rule -> MetricRelationsResponse.MetricRelationRecommendationDto.builder()
                        .title(localizeText(rule.title()))
                        .description(localizeText(rule.description()))
                        .priority(rule.severity())
                        .source("rule")
                        .metricCodes(rule.metricCodes())
                        .build())
                .toList();
        if (!ruleRecommendations.isEmpty()) {
            return ruleRecommendations;
        }
        if (selectedRelation == null || selectedRelation.recommendations() == null) {
            return List.of();
        }
        return selectedRelation.recommendations().stream()
                .map(recommendation -> MetricRelationsResponse.MetricRelationRecommendationDto.builder()
                        .title(localizeText(recommendation))
                        .description(localizeText(selectedRelation.explanation()))
                        .priority(selectedRelation.critical() ? "high" : "medium")
                        .source("relation")
                        .metricCodes(List.of(selectedRelation.source().metricCode(), selectedRelation.target().metricCode()))
                        .build())
                .toList();
    }

    private AgentOpsMetricRelation selectRelation(
            List<AgentOpsMetricRelation> relations,
            Map<UUID, AgentOpsMetricDefinition> metricsById,
            String selectedSourceMetricCode,
            String selectedTargetMetricCode
    ) {
        String sourceCode = normalizeNullable(selectedSourceMetricCode);
        String targetCode = normalizeNullable(selectedTargetMetricCode);
        if (sourceCode != null && targetCode != null) {
            return relations.stream()
                    .filter(relation -> sourceCode.equals(metricCode(metricsById, relation.getSourceMetricId())))
                    .filter(relation -> targetCode.equals(metricCode(metricsById, relation.getTargetMetricId())))
                    .findFirst()
                    .orElse(null);
        }
        return relations.stream().findFirst().orElse(null);
    }

    private Comparator<AgentOpsMetricRelation> relationComparator() {
        return Comparator
                .comparingInt((AgentOpsMetricRelation relation) -> relation.isCritical() ? 0 : 1)
                .thenComparingInt(relation -> riskRank(relation.getConflictRisk()))
                .thenComparing(AgentOpsMetricRelation::getStrength, Comparator.nullsLast(Comparator.reverseOrder()));
    }

    private int riskRank(String risk) {
        return switch (normalizeFilter(risk, "low")) {
            case "high" -> 0;
            case "medium" -> 1;
            default -> 2;
        };
    }

    private boolean matchesDomain(
            AgentOpsMetricRelation relation,
            Map<UUID, AgentOpsMetricDefinition> metricsById,
            Map<UUID, AgentOpsMetricGroup> groups,
            String domain
    ) {
        String normalized = normalizeNullable(domain);
        if (normalized == null || "all".equals(normalized)) {
            return true;
        }
        return metricMatchesDomain(metricsById.get(relation.getSourceMetricId()), groups, normalized)
                || metricMatchesDomain(metricsById.get(relation.getTargetMetricId()), groups, normalized);
    }

    private boolean metricMatchesDomain(AgentOpsMetricDefinition metric, Map<UUID, AgentOpsMetricGroup> groups, String filter) {
        if (metric == null) {
            return false;
        }
        AgentOpsMetricGroup group = groups.get(metric.getGroupId());
        if (group != null && matchesAny(filter, group.getCode(), group.getName(), group.getDisplayNameEn(), group.getDisplayNameRu())) {
            return true;
        }
        return jsonService.toStringList(metric.getDomains()).stream().anyMatch(value -> filter.equalsIgnoreCase(value))
                || jsonService.toStringList(metric.getProfiles()).stream().anyMatch(value -> filter.equalsIgnoreCase(value))
                || jsonService.toStringList(metric.getTags()).stream().anyMatch(value -> filter.equalsIgnoreCase(value));
    }

    private boolean matchesAny(String filter, String... values) {
        for (String value : values) {
            if (value != null && filter.equalsIgnoreCase(value)) {
                return true;
            }
        }
        return false;
    }

    private boolean matchesTextFilter(String value, String filter) {
        String normalized = normalizeNullable(filter);
        return normalized == null || "all".equals(normalized) || normalized.equalsIgnoreCase(value);
    }

    private String metricCode(Map<UUID, AgentOpsMetricDefinition> metricsById, UUID metricId) {
        AgentOpsMetricDefinition metric = metricsById.get(metricId);
        return metric == null ? null : metric.getCode();
    }

    private BigDecimal delta(BigDecimal current, BigDecimal baseline) {
        if (current == null || baseline == null) {
            return null;
        }
        return current.subtract(baseline);
    }

    private String compareStatus(BigDecimal delta) {
        if (delta == null) {
            return "no_baseline";
        }
        int sign = delta.compareTo(BigDecimal.ZERO);
        if (sign > 0) {
            return "up";
        }
        if (sign < 0) {
            return "down";
        }
        return "flat";
    }

    private String normalizeNullable(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.trim().toLowerCase(Locale.ROOT);
    }

    private String normalizeFilter(String value, String fallback) {
        String normalized = normalizeNullable(value);
        return normalized == null ? fallback : normalized;
    }

    private boolean hasCompare(Instant compareStart, Instant compareEnd) {
        return compareStart != null || compareEnd != null;
    }

    private String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private String displayGroupName(AgentOpsMetricGroup group) {
        if (group.getDisplayNameRu() != null && !group.getDisplayNameRu().isBlank()) {
            return group.getDisplayNameRu();
        }
        return group.getName();
    }

    private String metricName(AgentOpsMetricDefinition metric) {
        return METRIC_NAME_RU.getOrDefault(metric.getCode(), metric.getName());
    }

    private List<String> localizeTexts(List<String> values) {
        return values.stream()
                .map(this::localizeText)
                .toList();
    }

    private String localizeText(String value) {
        if (value == null || value.isBlank()) {
            return value;
        }
        return RELATION_TEXT_RU.getOrDefault(value.trim(), value);
    }

    private String valueOrDash(BigDecimal value) {
        return value == null ? "-" : value.stripTrailingZeros().toPlainString();
    }

    private OffsetDateTime toOffset(Instant instant) {
        return instant == null ? null : OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
    }
}
