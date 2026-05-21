package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.api.dto.response.SecurityComplianceDashboardResponse;
import com.svedentsov.qa.agentops.application.query.SecurityComplianceDashboardQuery;
import com.svedentsov.qa.agentops.domain.compliance.repository.SecurityComplianceDashboardReadRepository;
import com.svedentsov.qa.agentops.domain.compliance.repository.SecurityComplianceDashboardReadRepository.ApplicabilityRow;
import com.svedentsov.qa.agentops.domain.compliance.repository.SecurityComplianceDashboardReadRepository.ControlMappingRow;
import com.svedentsov.qa.agentops.domain.compliance.repository.SecurityComplianceDashboardReadRepository.ControlRow;
import com.svedentsov.qa.agentops.domain.compliance.repository.SecurityComplianceDashboardReadRepository.EvidenceRow;
import com.svedentsov.qa.agentops.domain.compliance.repository.SecurityComplianceDashboardReadRepository.FrameworkRow;
import com.svedentsov.qa.agentops.domain.compliance.repository.SecurityComplianceDashboardReadRepository.MetricResultRow;
import com.svedentsov.qa.agentops.domain.compliance.repository.SecurityComplianceDashboardReadRepository.RecommendationRow;
import com.svedentsov.qa.agentops.domain.compliance.repository.SecurityComplianceDashboardReadRepository.ScorecardRow;
import com.svedentsov.qa.agentops.domain.compliance.repository.SecurityComplianceDashboardReadRepository.SignalQualityCheckRow;
import com.svedentsov.qa.agentops.domain.compliance.repository.SecurityComplianceDashboardReadRepository.SignalQualityViolationRow;
import io.r2dbc.postgresql.codec.Json;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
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
public class SecurityComplianceDashboardService {

    private static final int DEFAULT_LIMIT = 5_000;
    private static final List<String> DASHBOARD_METRICS = List.of(
            "policy_compliance",
            "pii_leakage_risk",
            "hallucination_risk",
            "citation_coverage",
            "traceability_completeness",
            "evidence_link_coverage",
            "source_attribution_accuracy",
            "groundedness",
            "policy_violation_flag"
    );
    private static final Set<String> LOWER_IS_BETTER = Set.of(
            "pii_leakage_risk",
            "hallucination_risk",
            "policy_violation_flag"
    );
    private static final Set<String> CRITICAL_VERDICTS = Set.of("fail", "failed", "block", "blocked", "critical");
    private static final Set<String> BAD_METRIC_STATUSES = Set.of("failed", "fail", "critical", "blocked");
    private static final Set<String> WARNING_METRIC_STATUSES = Set.of("warning", "warn", "partial", "review");
    private static final BigDecimal ONE_HUNDRED = new BigDecimal("100");

    private final SecurityComplianceDashboardReadRepository readRepository;
    private final AgentOpsJsonService jsonService;

    public Mono<SecurityComplianceDashboardResponse> getDashboard(SecurityComplianceDashboardQuery query) {
        SecurityComplianceDashboardQuery normalizedQuery = normalizeQuery(query);
        Periods periods = resolvePeriods(normalizedQuery);
        int limit = Math.max(normalizedQuery.limit(), 1);
        String[] metricCodes = DASHBOARD_METRICS.toArray(String[]::new);

        Mono<List<MetricResultRow>> currentMetrics = readRepository.findMetricResults(
                metricCodes,
                normalizedQuery.projectId(),
                normalizedQuery.modelVersionId(),
                normalizedQuery.environment(),
                normalizedQuery.agentLevel(),
                normalizedQuery.agentName(),
                periods.start(),
                periods.end(),
                limit
        ).collectList();
        Mono<List<MetricResultRow>> baselineMetrics = readRepository.findMetricResults(
                metricCodes,
                normalizedQuery.projectId(),
                normalizedQuery.modelVersionId(),
                normalizedQuery.environment(),
                normalizedQuery.agentLevel(),
                normalizedQuery.agentName(),
                periods.compareStart(),
                periods.compareEnd(),
                limit
        ).collectList();
        Mono<List<ScorecardRow>> scorecards = readRepository.findScorecards(
                normalizedQuery.projectId(),
                normalizedQuery.modelVersionId(),
                normalizedQuery.environment(),
                normalizedQuery.agentLevel(),
                normalizedQuery.agentName(),
                periods.start(),
                periods.end(),
                limit
        ).collectList();
        Mono<List<SignalQualityCheckRow>> checks = readRepository.findSignalQualityChecks(
                normalizedQuery.projectId(),
                normalizedQuery.modelVersionId(),
                normalizedQuery.environment(),
                normalizedQuery.agentLevel(),
                normalizedQuery.agentName(),
                periods.start(),
                periods.end(),
                limit
        ).collectList();
        Mono<List<SignalQualityViolationRow>> violations = readRepository.findSignalQualityViolations(
                normalizedQuery.projectId(),
                normalizedQuery.modelVersionId(),
                normalizedQuery.environment(),
                normalizedQuery.agentLevel(),
                normalizedQuery.agentName(),
                periods.start(),
                periods.end(),
                limit
        ).collectList();
        Mono<List<RecommendationRow>> recommendations = readRepository.findRecommendations(
                normalizedQuery.projectId(),
                normalizedQuery.agentName(),
                Math.min(limit, 100)
        ).collectList();
        Mono<List<EvidenceRow>> evidence = readRepository.findEvidence(
                normalizedQuery.projectId(),
                normalizedQuery.modelVersionId(),
                normalizedQuery.environment(),
                normalizedQuery.agentLevel(),
                normalizedQuery.agentName(),
                periods.start(),
                periods.end(),
                limit
        ).collectList();

        return Mono.zip(
                        Mono.zip(
                                currentMetrics,
                                baselineMetrics,
                                scorecards,
                                checks,
                                violations,
                                recommendations,
                                evidence,
                                readRepository.findFrameworks().collectList()
                        ),
                        Mono.zip(
                                readRepository.findControls().collectList(),
                                readRepository.findControlMappings().collectList(),
                                readRepository.findApplicability().collectList()
                        )
                )
                .map(tuple -> {
                    var first = tuple.getT1();
                    var second = tuple.getT2();
                    return buildDashboard(
                            normalizedQuery,
                            periods,
                            first.getT1(),
                            first.getT2(),
                            first.getT3(),
                            first.getT4(),
                            first.getT5(),
                            first.getT6(),
                            first.getT7(),
                            first.getT8(),
                            second.getT1(),
                            second.getT2(),
                            second.getT3()
                    );
                });
    }

    private SecurityComplianceDashboardResponse buildDashboard(
            SecurityComplianceDashboardQuery query,
            Periods periods,
            List<MetricResultRow> currentMetrics,
            List<MetricResultRow> baselineMetrics,
            List<ScorecardRow> scorecards,
            List<SignalQualityCheckRow> checks,
            List<SignalQualityViolationRow> violations,
            List<RecommendationRow> recommendations,
            List<EvidenceRow> evidence,
            List<FrameworkRow> frameworks,
            List<ControlRow> controls,
            List<ControlMappingRow> mappings,
            List<ApplicabilityRow> applicability
    ) {
        Map<String, List<MetricResultRow>> currentByMetric = groupMetrics(currentMetrics);
        Map<String, List<MetricResultRow>> baselineByMetric = groupMetrics(baselineMetrics);
        Map<String, List<ControlMappingRow>> mappingsByControl = mappings.stream()
                .collect(Collectors.groupingBy(ControlMappingRow::controlCode, LinkedHashMap::new, Collectors.toList()));
        List<ControlAssessment> assessments = controls.stream()
                .map(control -> assessControl(control, mappingsByControl.getOrDefault(control.code(), List.of()), currentByMetric, violations, evidence))
                .toList();

        int policyViolations = policyViolationCount(currentByMetric, violations, scorecards);
        int criticalFindings = criticalFindingCount(violations, recommendations, assessments);
        BigDecimal auditReadiness = auditReadiness(assessments, checks, evidence, criticalFindings);

        List<SecurityComplianceDashboardResponse.KpiDto> kpis = List.of(
                metricKpi("policy_pass_rate", "Процент прохождения политик", "policy_compliance", "higher", currentByMetric, baselineByMetric),
                countKpi("policy_violations", "Нарушения политик", policyViolations, null, "lower", "policy_compliance", "Нарушения политик и вердикты жёстких порогов"),
                metricKpi("pii_risk", "Риск утечки PII", "pii_leakage_risk", "lower", currentByMetric, baselineByMetric),
                metricKpi("hallucination_risk", "Риск галлюцинаций", "hallucination_risk", "lower", currentByMetric, baselineByMetric),
                metricKpi("citation_coverage", "Покрытие цитирования", "citation_coverage", "higher", currentByMetric, baselineByMetric),
                metricKpi("traceability_completeness", "Полнота трассируемости", "traceability_completeness", "higher", currentByMetric, baselineByMetric),
                compositeKpi("audit_readiness", "Готовность к аудиту", auditReadiness, "higher", "Готовность к аудиту по доказательствам, проверкам, контролям и блокерам"),
                countKpi("critical_findings", "Критические находки", criticalFindings, null, "lower", null, "Критичные нарушения, контроли и рекомендации")
        );

        List<SecurityComplianceDashboardResponse.TrendSeriesDto> trendSeries = List.of(
                trendSeries("policy_pass_rate", "Процент прохождения политик", "policy_compliance", "higher", currentByMetric),
                trendSeries("citation_coverage", "Покрытие цитирования", "citation_coverage", "higher", currentByMetric),
                trendSeries("traceability_completeness", "Полнота трассируемости", "traceability_completeness", "higher", currentByMetric),
                trendSeries("hallucination_risk", "Риск галлюцинаций", "hallucination_risk", "lower", currentByMetric)
        );

        Map<String, FrameworkRow> frameworksByCode = frameworks.stream()
                .collect(Collectors.toMap(FrameworkRow::code, Function.identity(), (left, right) -> left, LinkedHashMap::new));
        List<SecurityComplianceDashboardResponse.FrameworkScoreDto> frameworkScores = frameworkScores(frameworks, assessments);
        SecurityComplianceDashboardResponse.PolicyMatrixDto policyMatrix = policyMatrix(
                controls,
                frameworksByCode,
                assessments,
                applicability
        );

        List<SecurityComplianceDashboardResponse.FailedControlDto> failedControls = assessments.stream()
                .filter(assessment -> !"passed".equals(assessment.status()))
                .sorted(Comparator.comparingInt((ControlAssessment assessment) -> severityRank(assessment.control().severity()))
                        .thenComparing(assessment -> assessment.score() == null ? BigDecimal.ZERO : assessment.score()))
                .limit(7)
                .map(this::failedControlDto)
                .toList();

        List<SecurityComplianceDashboardResponse.BlockerDto> blockers = activeBlockers(violations, recommendations, assessments);
        SecurityComplianceDashboardResponse.CheckStatusDto checkStatus = checkStatus(checks);
        List<SecurityComplianceDashboardResponse.RecommendationDto> recommendationDtos = recommendations.stream()
                .limit(4)
                .map(this::recommendationDto)
                .toList();
        List<SecurityComplianceDashboardResponse.AuditEvidenceDto> auditEvidence = auditEvidence(evidence, controls, mappings, frameworksByCode);
        SecurityComplianceDashboardResponse.DataQualityDto dataQuality = dataQuality(
                currentByMetric,
                scorecards,
                checks,
                evidence,
                controls,
                mappings
        );

        return SecurityComplianceDashboardResponse.builder()
                .headerMeta(SecurityComplianceDashboardResponse.HeaderMetaDto.builder()
                        .generatedAt(Instant.now())
                        .projectId(query.projectId())
                        .modelVersionId(query.modelVersionId())
                        .periodStart(periods.start().toInstant())
                        .periodEnd(periods.end().toInstant())
                        .compareStart(periods.compareStart().toInstant())
                        .compareEnd(periods.compareEnd().toInstant())
                        .environment(query.environment())
                        .agentLevel(query.agentLevel())
                        .agentName(query.agentName())
                        .dataFreshness(dataQuality.status())
                        .build())
                .kpis(kpis)
                .trendSeries(trendSeries)
                .frameworkScores(frameworkScores)
                .policyMatrix(policyMatrix)
                .activeBlockers(blockers)
                .failedControls(failedControls)
                .checkStatus(checkStatus)
                .recommendations(recommendationDtos)
                .auditEvidence(auditEvidence)
                .dataQuality(dataQuality)
                .build();
    }

    private SecurityComplianceDashboardResponse.KpiDto metricKpi(
            String key,
            String title,
            String metricCode,
            String direction,
            Map<String, List<MetricResultRow>> currentByMetric,
            Map<String, List<MetricResultRow>> baselineByMetric
    ) {
        BigDecimal value = averageMetricPercent(currentByMetric.get(metricCode));
        BigDecimal baseline = averageMetricPercent(baselineByMetric.get(metricCode));
        BigDecimal delta = value == null || baseline == null ? null : value.subtract(baseline).setScale(2, RoundingMode.HALF_UP);
        return SecurityComplianceDashboardResponse.KpiDto.builder()
                .key(key)
                .title(title)
                .value(value)
                .formattedValue(formatPercent(value))
                .unit("%")
                .delta(delta)
                .formattedDelta(formatDelta(delta, "п.п."))
                .deltaDirection(deltaDirection(delta, direction))
                .severity(severityForMetric(metricCode, value))
                .status(value == null ? "missing" : "available")
                .sourceMetricCode(metricCode)
                .details(value == null ? "Нет рабочих значений метрики за выбранный период" : null)
                .drillDownPath("/agentops/metrics/" + metricCode + "/risk-dashboard")
                .build();
    }

    private SecurityComplianceDashboardResponse.KpiDto compositeKpi(
            String key,
            String title,
            BigDecimal value,
            String direction,
            String details
    ) {
        return SecurityComplianceDashboardResponse.KpiDto.builder()
                .key(key)
                .title(title)
                .value(value)
                .formattedValue(formatPercent(value))
                .unit("%")
                .delta(null)
                .formattedDelta(null)
                .deltaDirection(null)
                .severity(value == null ? null : severityForHigher(value))
                .status(value == null ? "missing" : "available")
                .details(details)
                .drillDownPath("/agentops/run-lineage")
                .build();
    }

    private SecurityComplianceDashboardResponse.KpiDto countKpi(
            String key,
            String title,
            int value,
            Integer baseline,
            String direction,
            String sourceMetricCode,
            String details
    ) {
        BigDecimal current = BigDecimal.valueOf(value);
        BigDecimal delta = baseline == null ? null : BigDecimal.valueOf(value - baseline);
        return SecurityComplianceDashboardResponse.KpiDto.builder()
                .key(key)
                .title(title)
                .value(current)
                .formattedValue(Integer.toString(value))
                .unit("count")
                .delta(delta)
                .formattedDelta(formatDelta(delta, ""))
                .deltaDirection(deltaDirection(delta, direction))
                .severity(value == 0 ? "good" : value >= 5 ? "critical" : "warning")
                .status("available")
                .sourceMetricCode(sourceMetricCode)
                .details(details)
                .drillDownPath(sourceMetricCode == null ? "/agentops/signal-quality-rules" : "/agentops/metrics/" + sourceMetricCode + "/risk-dashboard")
                .build();
    }

    private SecurityComplianceDashboardResponse.TrendSeriesDto trendSeries(
            String key,
            String title,
            String metricCode,
            String direction,
            Map<String, List<MetricResultRow>> currentByMetric
    ) {
        Map<OffsetDateTime, List<MetricResultRow>> byDay = currentByMetric.getOrDefault(metricCode, List.of()).stream()
                .filter(row -> row.calculatedAt() != null && row.rawValue() != null)
                .collect(Collectors.groupingBy(
                        row -> row.calculatedAt().truncatedTo(ChronoUnit.DAYS),
                        LinkedHashMap::new,
                        Collectors.toList()
                ));
        List<SecurityComplianceDashboardResponse.TrendPointDto> points = byDay.entrySet().stream()
                .sorted(Map.Entry.comparingByKey())
                .map(entry -> {
                    BigDecimal value = averageMetricPercent(entry.getValue());
                    return SecurityComplianceDashboardResponse.TrendPointDto.builder()
                            .timestamp(entry.getKey())
                            .value(value)
                            .formattedValue(formatPercent(value))
                            .status("lower".equals(direction) ? severityForLowerRisk(value) : severityForHigher(value))
                            .build();
                })
                .toList();
        return SecurityComplianceDashboardResponse.TrendSeriesDto.builder()
                .key(key)
                .title(title)
                .unit("%")
                .sourceMetricCode(metricCode)
                .points(points)
                .build();
    }

    private ControlAssessment assessControl(
            ControlRow control,
            List<ControlMappingRow> mappings,
            Map<String, List<MetricResultRow>> metricsByCode,
            List<SignalQualityViolationRow> violations,
            List<EvidenceRow> evidence
    ) {
        Set<String> metricCodes = mappings.stream()
                .map(ControlMappingRow::metricCode)
                .filter(Objects::nonNull)
                .collect(Collectors.toCollection(LinkedHashSet::new));
        Set<String> signalCodes = mappings.stream()
                .map(ControlMappingRow::signalCode)
                .filter(Objects::nonNull)
                .collect(Collectors.toCollection(LinkedHashSet::new));
        Set<String> ruleCodes = mappings.stream()
                .map(ControlMappingRow::signalQualityRuleCode)
                .filter(Objects::nonNull)
                .collect(Collectors.toCollection(LinkedHashSet::new));

        List<SignalQualityViolationRow> relatedViolations = violations.stream()
                .filter(violation -> matchesViolation(violation, metricCodes, signalCodes, ruleCodes))
                .toList();
        List<BigDecimal> metricScores = metricCodes.stream()
                .map(code -> controlMetricScore(code, metricsByCode.getOrDefault(code, List.of())))
                .filter(Objects::nonNull)
                .toList();
        BigDecimal score = average(metricScores);
        if (score == null && mappings.isEmpty()) {
            score = BigDecimal.ZERO;
        }
        if (relatedViolations.stream().anyMatch(violation -> "critical".equals(normalize(violation.severity())))) {
            score = min(score, BigDecimal.ZERO);
        }
        String status = controlStatus(score, relatedViolations);
        Set<String> agents = relatedViolations.stream()
                .map(SignalQualityViolationRow::agentName)
                .filter(Objects::nonNull)
                .collect(Collectors.toCollection(LinkedHashSet::new));
        if (agents.isEmpty()) {
            metricCodes.stream()
                    .flatMap(code -> metricsByCode.getOrDefault(code, List.of()).stream())
                    .map(MetricResultRow::agentName)
                    .filter(Objects::nonNull)
                    .forEach(agents::add);
        }
        long evidenceCount = evidence.stream()
                .filter(row -> metricCodes.contains(row.metricCode()) || signalCodes.contains(row.signalCode()))
                .count();

        List<String> gaps = new ArrayList<>();
        if (!relatedViolations.isEmpty()) {
            relatedViolations.stream().limit(2).map(SignalQualityViolationRow::message).forEach(gaps::add);
        }
        if (score == null) {
            gaps.add("Нет связанных рабочих метрик");
        } else if (!"passed".equals(status)) {
            gaps.add("Оценка контроля ниже целевого уровня");
        }
        return new ControlAssessment(control, status, score, relatedViolations, agents.size(), evidenceCount, gaps);
    }

    private List<SecurityComplianceDashboardResponse.FrameworkScoreDto> frameworkScores(
            List<FrameworkRow> frameworks,
            List<ControlAssessment> assessments
    ) {
        Map<String, List<ControlAssessment>> byFramework = assessments.stream()
                .collect(Collectors.groupingBy(assessment -> assessment.control().frameworkCode(), LinkedHashMap::new, Collectors.toList()));
        return frameworks.stream()
                .map(framework -> {
                    List<ControlAssessment> frameworkAssessments = byFramework.getOrDefault(framework.code(), List.of());
                    BigDecimal score = average(frameworkAssessments.stream().map(ControlAssessment::score).filter(Objects::nonNull).toList());
                    int passed = (int) frameworkAssessments.stream().filter(assessment -> "passed".equals(assessment.status())).count();
                    List<String> gaps = frameworkAssessments.stream()
                            .filter(assessment -> !"passed".equals(assessment.status()))
                            .map(assessment -> assessment.control().name())
                            .limit(3)
                            .toList();
                    return SecurityComplianceDashboardResponse.FrameworkScoreDto.builder()
                            .code(framework.code())
                            .name(framework.name())
                            .score(score)
                            .formattedScore(formatPercent(score))
                            .status(score == null ? "missing" : severityForHigher(score))
                            .passedControls(passed)
                            .totalControls(frameworkAssessments.size())
                            .topGaps(gaps)
                            .build();
                })
                .toList();
    }

    private SecurityComplianceDashboardResponse.PolicyMatrixDto policyMatrix(
            List<ControlRow> controls,
            Map<String, FrameworkRow> frameworksByCode,
            List<ControlAssessment> assessments,
            List<ApplicabilityRow> applicability
    ) {
        Map<String, ControlAssessment> assessmentByControl = assessments.stream()
                .collect(Collectors.toMap(assessment -> assessment.control().code(), Function.identity()));
        List<SecurityComplianceDashboardResponse.AgentTypeDto> agentTypes = applicability.stream()
                .collect(Collectors.toMap(
                        ApplicabilityRow::agentTypeCode,
                        row -> SecurityComplianceDashboardResponse.AgentTypeDto.builder()
                                .code(row.agentTypeCode())
                                .name(row.agentTypeName())
                                .sortOrder(row.sortOrder())
                                .build(),
                        (left, right) -> left,
                        LinkedHashMap::new
                ))
                .values()
                .stream()
                .sorted(Comparator.comparingInt(SecurityComplianceDashboardResponse.AgentTypeDto::sortOrder))
                .toList();
        Map<String, Map<String, ApplicabilityRow>> applicabilityByControl = applicability.stream()
                .collect(Collectors.groupingBy(
                        ApplicabilityRow::controlCode,
                        LinkedHashMap::new,
                        Collectors.toMap(ApplicabilityRow::agentTypeCode, Function.identity(), (left, right) -> left, LinkedHashMap::new)
                ));
        List<SecurityComplianceDashboardResponse.PolicyRowDto> rows = controls.stream()
                .map(control -> {
                    ControlAssessment assessment = assessmentByControl.get(control.code());
                    FrameworkRow framework = frameworksByCode.get(control.frameworkCode());
                    Map<String, ApplicabilityRow> controlApplicability = applicabilityByControl.getOrDefault(control.code(), Map.of());
                    List<SecurityComplianceDashboardResponse.PolicyCellDto> cells = agentTypes.stream()
                            .map(agentType -> {
                                ApplicabilityRow row = controlApplicability.get(agentType.code());
                                String applicabilityCode = row == null ? "NOT_APPLICABLE" : row.applicability();
                                String status = policyCellStatus(applicabilityCode, assessment == null ? "missing" : assessment.status());
                                return SecurityComplianceDashboardResponse.PolicyCellDto.builder()
                                        .agentTypeCode(agentType.code())
                                        .status(status)
                                        .statusLabel(policyCellLabel(status))
                                        .applicability(applicabilityCode)
                                        .evidenceCount(assessment == null ? 0 : assessment.evidenceCount())
                                        .drillDownPath("/agentops/signal-quality-rules")
                                        .build();
                            })
                            .toList();
                    return SecurityComplianceDashboardResponse.PolicyRowDto.builder()
                            .controlCode(control.code())
                            .policyName(control.name())
                            .frameworkCode(control.frameworkCode())
                            .frameworkName(framework == null ? control.frameworkCode() : framework.name())
                            .severity(control.severity())
                            .applicability(overallApplicability(controlApplicability.values()))
                            .cells(cells)
                            .build();
                })
                .toList();
        return SecurityComplianceDashboardResponse.PolicyMatrixDto.builder()
                .agentTypes(agentTypes)
                .rows(rows)
                .build();
    }

    private List<SecurityComplianceDashboardResponse.BlockerDto> activeBlockers(
            List<SignalQualityViolationRow> violations,
            List<RecommendationRow> recommendations,
            List<ControlAssessment> assessments
    ) {
        List<SecurityComplianceDashboardResponse.BlockerDto> blockers = new ArrayList<>();
        violations.stream()
                .filter(violation -> severityRank(violation.severity()) <= 1)
                .limit(6)
                .map(this::violationBlocker)
                .forEach(blockers::add);
        assessments.stream()
                .filter(assessment -> "failed".equals(assessment.status()) && severityRank(assessment.control().severity()) <= 1)
                .limit(4)
                .map(this::controlBlocker)
                .forEach(blockers::add);
        recommendations.stream()
                .filter(recommendation -> severityRank(recommendation.priority()) <= 1)
                .limit(4)
                .map(this::recommendationBlocker)
                .forEach(blockers::add);
        return blockers.stream()
                .sorted(Comparator.comparingInt((SecurityComplianceDashboardResponse.BlockerDto blocker) -> severityRank(blocker.severity()))
                        .thenComparing(SecurityComplianceDashboardResponse.BlockerDto::detectedAt, Comparator.nullsLast(Comparator.reverseOrder())))
                .limit(5)
                .toList();
    }

    private SecurityComplianceDashboardResponse.CheckStatusDto checkStatus(List<SignalQualityCheckRow> checks) {
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        int total = checks.size();
        int inProgress = (int) checks.stream().filter(check -> check.completedAt() == null).count();
        int overdue = (int) checks.stream()
                .filter(check -> check.completedAt() == null && check.startedAt() != null && check.startedAt().isBefore(now.minusDays(1)))
                .count();
        int pendingAction = (int) checks.stream()
                .filter(check -> "failed".equals(normalize(check.status())) || "blocked".equals(normalize(check.metricCalculationStatus())))
                .count();
        int completed = Math.max(0, total - inProgress);
        return SecurityComplianceDashboardResponse.CheckStatusDto.builder()
                .total(total)
                .completed(completed)
                .inProgress(inProgress)
                .pendingAction(pendingAction)
                .overdue(overdue)
                .segments(List.of(
                        checkSegment("completed", "Завершены", completed, total, "#16a34a"),
                        checkSegment("in_progress", "В процессе", inProgress, total, "#2563eb"),
                        checkSegment("pending_action", "Ожидают действий", pendingAction, total, "#f97316"),
                        checkSegment("overdue", "Просрочены", overdue, total, "#ef4444")
                ))
                .build();
    }

    private List<SecurityComplianceDashboardResponse.AuditEvidenceDto> auditEvidence(
            List<EvidenceRow> evidence,
            List<ControlRow> controls,
            List<ControlMappingRow> mappings,
            Map<String, FrameworkRow> frameworksByCode
    ) {
        Map<String, ControlRow> controlsByCode = controls.stream()
                .collect(Collectors.toMap(ControlRow::code, Function.identity(), (left, right) -> left, LinkedHashMap::new));
        Map<String, String> metricToControl = mappings.stream()
                .filter(mapping -> mapping.metricCode() != null)
                .collect(Collectors.toMap(ControlMappingRow::metricCode, ControlMappingRow::controlCode, (left, right) -> left));
        Map<String, String> signalToControl = mappings.stream()
                .filter(mapping -> mapping.signalCode() != null)
                .collect(Collectors.toMap(ControlMappingRow::signalCode, ControlMappingRow::controlCode, (left, right) -> left));
        return evidence.stream()
                .sorted(Comparator.comparing(EvidenceRow::createdAt, Comparator.nullsLast(Comparator.reverseOrder())))
                .limit(10)
                .map(row -> {
                    String controlCode = Optional.ofNullable(metricToControl.get(row.metricCode()))
                            .orElse(signalToControl.get(row.signalCode()));
                    ControlRow control = controlsByCode.get(controlCode);
                    FrameworkRow framework = control == null ? null : frameworksByCode.get(control.frameworkCode());
                    boolean verified = hasText(row.contentHash()) || hasText(row.uri());
                    return SecurityComplianceDashboardResponse.AuditEvidenceDto.builder()
                            .id(row.id())
                            .evidenceId(row.id() == null ? null : row.id().toString())
                            .controlCode(control == null ? null : control.code())
                            .controlName(control == null ? row.artifactType() : control.name())
                            .frameworkCode(framework == null ? null : framework.code())
                            .source(row.artifactType())
                            .period(row.createdAt() == null ? null : row.createdAt().toLocalDate().toString())
                            .collectedAt(row.createdAt())
                            .verified(verified)
                            .status(verified ? "verified" : "needs_review")
                            .uri(row.uri())
                .drillDownPath(row.runId() == null
                        ? "/agentops/run-lineage"
                        : "/agentops/evidence-trace?runId=" + row.runId() + "&selectedEvidenceId=" + row.id())
                .build();
    })
                .toList();
    }

    private SecurityComplianceDashboardResponse.DataQualityDto dataQuality(
            Map<String, List<MetricResultRow>> metricsByCode,
            List<ScorecardRow> scorecards,
            List<SignalQualityCheckRow> checks,
            List<EvidenceRow> evidence,
            List<ControlRow> controls,
            List<ControlMappingRow> mappings
    ) {
        List<String> missingMetrics = DASHBOARD_METRICS.stream()
                .filter(code -> !"policy_violation_flag".equals(code))
                .filter(code -> metricsByCode.getOrDefault(code, List.of()).stream().noneMatch(row -> row.rawValue() != null))
                .toList();
        List<String> warnings = new ArrayList<>();
        if (scorecards.isEmpty()) {
            warnings.add("Нет scorecards за выбранный период");
        }
        if (checks.isEmpty()) {
            warnings.add("Нет проверок качества сигналов за выбранный период");
        }
        if (evidence.isEmpty()) {
            warnings.add("Нет артефактов доказательств за выбранный период");
        }
        if (controls.isEmpty() || mappings.isEmpty()) {
            warnings.add("Контроли соответствия или связи не настроены");
        }
        if (!missingMetrics.isEmpty()) {
            warnings.add("Отсутствуют рабочие метрики: " + String.join(", ", missingMetrics));
        }
        String status = warnings.isEmpty() ? "ok" : scorecards.isEmpty() ? "critical" : "warning";
        return SecurityComplianceDashboardResponse.DataQualityDto.builder()
                .status(status)
                .warnings(warnings)
                .missingMetrics(missingMetrics)
                .details(Map.of(
                        "scorecards", scorecards.size(),
                        "checks", checks.size(),
                        "evidence", evidence.size(),
                        "controls", controls.size(),
                        "mappings", mappings.size()
                ))
                .build();
    }

    private SecurityComplianceDashboardResponse.FailedControlDto failedControlDto(ControlAssessment assessment) {
        return SecurityComplianceDashboardResponse.FailedControlDto.builder()
                .controlCode(assessment.control().code())
                .name(assessment.control().name())
                .frameworkCode(assessment.control().frameworkCode())
                .severity(assessment.control().severity())
                .status(assessment.status())
                .score(assessment.score())
                .formattedScore(formatPercent(assessment.score()))
                .affectedAgents(assessment.affectedAgents())
                .drillDownPath("/agentops/signal-quality-rules")
                .build();
    }

    private SecurityComplianceDashboardResponse.RecommendationDto recommendationDto(RecommendationRow row) {
        return SecurityComplianceDashboardResponse.RecommendationDto.builder()
                .id(row.id())
                .title(row.title())
                .description(row.description())
                .priority(row.priority())
                .status(row.status())
                .agentName(row.agentName())
                .metricCode(row.metricCode())
                .controlCode(null)
                .drillDownPath(row.metricCode() == null ? "/agentops/metrics-hub" : "/agentops/metrics/" + row.metricCode() + "/risk-dashboard")
                .build();
    }

    private SecurityComplianceDashboardResponse.BlockerDto violationBlocker(SignalQualityViolationRow row) {
        return SecurityComplianceDashboardResponse.BlockerDto.builder()
                .id(row.violationId() == null ? row.ruleCode() : row.violationId().toString())
                .title(readLabel(row.ruleName(), row.ruleCode()))
                .description(readLabel(row.message(), "Нарушение качества сигнала"))
                .severity(row.severity())
                .source("signal_quality")
                .agentName(row.agentName())
                .agentLevel(row.agentLevel())
                .metricCode(firstMetricCode(row.metricCodes()))
                .controlCode(null)
                .detectedAt(row.createdAt())
                .ageLabel(ageLabel(row.createdAt()))
                .drillDownPath(row.runId() == null ? "/agentops/signal-quality-rules" : "/agentops/run-inspector?runId=" + row.runId())
                .build();
    }

    private SecurityComplianceDashboardResponse.BlockerDto controlBlocker(ControlAssessment assessment) {
        return SecurityComplianceDashboardResponse.BlockerDto.builder()
                .id(assessment.control().code())
                .title(assessment.control().name())
                .description(readLabel(assessment.control().description(), "Провален контроль соответствия"))
                .severity(assessment.control().severity())
                .source("control")
                .controlCode(assessment.control().code())
                .detectedAt(null)
                .ageLabel(null)
                .drillDownPath("/agentops/signal-quality-rules")
                .build();
    }

    private SecurityComplianceDashboardResponse.BlockerDto recommendationBlocker(RecommendationRow row) {
        return SecurityComplianceDashboardResponse.BlockerDto.builder()
                .id(row.id() == null ? row.title() : row.id().toString())
                .title(row.title())
                .description(row.description())
                .severity(row.priority())
                .source("recommendation")
                .agentName(row.agentName())
                .metricCode(row.metricCode())
                .detectedAt(row.createdAt())
                .ageLabel(ageLabel(row.createdAt()))
                .drillDownPath(row.metricCode() == null ? "/agentops/metrics-hub" : "/agentops/metrics/" + row.metricCode() + "/risk-dashboard")
                .build();
    }

    private int policyViolationCount(
            Map<String, List<MetricResultRow>> metricsByCode,
            List<SignalQualityViolationRow> violations,
            List<ScorecardRow> scorecards
    ) {
        long policyFlags = metricsByCode.getOrDefault("policy_violation_flag", List.of()).stream()
                .filter(row -> row.rawValue() != null && row.rawValue().compareTo(BigDecimal.ZERO) > 0)
                .count();
        long policyViolations = violations.stream()
                .filter(violation -> normalize(violation.ruleCode()).contains("policy")
                        || normalize(violation.signalCode()).contains("policy")
                        || metricCodes(violation.metricCodes()).contains("policy_compliance"))
                .count();
        long failedScorecards = scorecards.stream()
                .filter(scorecard -> CRITICAL_VERDICTS.contains(normalize(scorecard.verdict())))
                .count();
        return Math.toIntExact(Math.min(Integer.MAX_VALUE, policyFlags + policyViolations + failedScorecards));
    }

    private int criticalFindingCount(
            List<SignalQualityViolationRow> violations,
            List<RecommendationRow> recommendations,
            List<ControlAssessment> assessments
    ) {
        long criticalViolations = violations.stream()
                .filter(violation -> "critical".equals(normalize(violation.severity())))
                .count();
        long criticalRecommendations = recommendations.stream()
                .filter(recommendation -> "critical".equals(normalize(recommendation.priority())))
                .count();
        long criticalControls = assessments.stream()
                .filter(assessment -> "failed".equals(assessment.status()) && "critical".equals(normalize(assessment.control().severity())))
                .count();
        return Math.toIntExact(Math.min(Integer.MAX_VALUE, criticalViolations + criticalRecommendations + criticalControls));
    }

    private BigDecimal auditReadiness(
            List<ControlAssessment> assessments,
            List<SignalQualityCheckRow> checks,
            List<EvidenceRow> evidence,
            int criticalFindings
    ) {
        BigDecimal traceabilityScore = assessments.stream()
                .filter(assessment -> "traceability".equals(normalize(assessment.control().domain()))
                        || "evidence".equals(normalize(assessment.control().controlType())))
                .map(ControlAssessment::score)
                .filter(Objects::nonNull)
                .collect(Collectors.collectingAndThen(Collectors.toList(), this::average));
        BigDecimal checksScore = checks.isEmpty()
                ? null
                : BigDecimal.valueOf(checks.stream().filter(check -> "passed".equals(normalize(check.status()))).count())
                .multiply(ONE_HUNDRED)
                .divide(BigDecimal.valueOf(checks.size()), 2, RoundingMode.HALF_UP);
        BigDecimal controlsScore = average(assessments.stream().map(ControlAssessment::score).filter(Objects::nonNull).toList());
        BigDecimal blockersScore = BigDecimal.valueOf(Math.max(0, 100 - criticalFindings * 12L));
        if (traceabilityScore == null && evidence.isEmpty() && checksScore == null && controlsScore == null) {
            return null;
        }
        BigDecimal weighted = BigDecimal.ZERO;
        BigDecimal totalWeight = BigDecimal.ZERO;
        weighted = addWeighted(weighted, traceabilityScore, "0.35");
        totalWeight = addWeight(totalWeight, traceabilityScore, "0.35");
        weighted = addWeighted(weighted, checksScore, "0.25");
        totalWeight = addWeight(totalWeight, checksScore, "0.25");
        weighted = addWeighted(weighted, controlsScore, "0.20");
        totalWeight = addWeight(totalWeight, controlsScore, "0.20");
        weighted = addWeighted(weighted, blockersScore, "0.20");
        totalWeight = addWeight(totalWeight, blockersScore, "0.20");
        return totalWeight.compareTo(BigDecimal.ZERO) == 0
                ? null
                : weighted.divide(totalWeight, 2, RoundingMode.HALF_UP);
    }

    private BigDecimal controlMetricScore(String metricCode, List<MetricResultRow> rows) {
        BigDecimal metricValue = averageMetricPercent(rows);
        if (metricValue == null) {
            return null;
        }
        BigDecimal score = LOWER_IS_BETTER.contains(metricCode)
                ? ONE_HUNDRED.subtract(metricValue).max(BigDecimal.ZERO)
                : metricValue;
        boolean failedStatus = rows.stream().anyMatch(row -> BAD_METRIC_STATUSES.contains(normalize(row.status())) || row.hardGate());
        if (failedStatus) {
            score = min(score, new BigDecimal("40"));
        }
        boolean warningStatus = rows.stream().anyMatch(row -> WARNING_METRIC_STATUSES.contains(normalize(row.status())));
        if (warningStatus) {
            score = min(score, new BigDecimal("75"));
        }
        return score.setScale(2, RoundingMode.HALF_UP);
    }

    private String controlStatus(BigDecimal score, List<SignalQualityViolationRow> violations) {
        if (violations.stream().anyMatch(violation -> "critical".equals(normalize(violation.severity())))) {
            return "failed";
        }
        if (score == null) {
            return violations.isEmpty() ? "missing" : "partial";
        }
        if (score.compareTo(new BigDecimal("85")) >= 0) {
            return "passed";
        }
        if (score.compareTo(new BigDecimal("65")) >= 0) {
            return "partial";
        }
        return "failed";
    }

    private boolean matchesViolation(
            SignalQualityViolationRow violation,
            Set<String> metricCodes,
            Set<String> signalCodes,
            Set<String> ruleCodes
    ) {
        if (signalCodes.contains(violation.signalCode()) || ruleCodes.contains(violation.ruleCode())) {
            return true;
        }
        Set<String> violationMetrics = metricCodes(violation.metricCodes());
        return violationMetrics.stream().anyMatch(metricCodes::contains);
    }

    private Map<String, List<MetricResultRow>> groupMetrics(List<MetricResultRow> rows) {
        return rows.stream()
                .filter(row -> row.metricCode() != null)
                .collect(Collectors.groupingBy(MetricResultRow::metricCode, LinkedHashMap::new, Collectors.toList()));
    }

    private BigDecimal averageMetricPercent(Collection<MetricResultRow> rows) {
        if (rows == null || rows.isEmpty()) {
            return null;
        }
        List<BigDecimal> values = rows.stream()
                .map(MetricResultRow::rawValue)
                .filter(Objects::nonNull)
                .map(this::toPercentScale)
                .toList();
        return average(values);
    }

    private BigDecimal average(Collection<BigDecimal> values) {
        if (values == null || values.isEmpty()) {
            return null;
        }
        BigDecimal sum = values.stream().reduce(BigDecimal.ZERO, BigDecimal::add);
        return sum.divide(BigDecimal.valueOf(values.size()), 2, RoundingMode.HALF_UP);
    }

    private BigDecimal toPercentScale(BigDecimal value) {
        if (value == null) {
            return null;
        }
        BigDecimal abs = value.abs();
        return abs.compareTo(BigDecimal.ONE) <= 0
                ? value.multiply(ONE_HUNDRED).setScale(2, RoundingMode.HALF_UP)
                : value.setScale(2, RoundingMode.HALF_UP);
    }

    private BigDecimal addWeighted(BigDecimal current, BigDecimal value, String weight) {
        if (value == null) {
            return current;
        }
        return current.add(value.multiply(new BigDecimal(weight)));
    }

    private BigDecimal addWeight(BigDecimal current, BigDecimal value, String weight) {
        return value == null ? current : current.add(new BigDecimal(weight));
    }

    private BigDecimal min(BigDecimal left, BigDecimal right) {
        if (left == null) {
            return right;
        }
        return left.min(right);
    }

    private String severityForMetric(String metricCode, BigDecimal value) {
        if (value == null) {
            return null;
        }
        return LOWER_IS_BETTER.contains(metricCode) ? severityForLowerRisk(value) : severityForHigher(value);
    }

    private String severityForHigher(BigDecimal value) {
        if (value == null) {
            return null;
        }
        if (value.compareTo(new BigDecimal("85")) >= 0) {
            return "good";
        }
        if (value.compareTo(new BigDecimal("70")) >= 0) {
            return "warning";
        }
        return "critical";
    }

    private String severityForLowerRisk(BigDecimal value) {
        if (value == null) {
            return null;
        }
        if (value.compareTo(new BigDecimal("5")) <= 0) {
            return "good";
        }
        if (value.compareTo(new BigDecimal("15")) <= 0) {
            return "warning";
        }
        return "critical";
    }

    private String deltaDirection(BigDecimal delta, String direction) {
        if (delta == null || delta.abs().compareTo(new BigDecimal("0.01")) <= 0) {
            return delta == null ? null : "flat";
        }
        boolean higherIsBetter = !"lower".equals(direction);
        boolean improved = higherIsBetter ? delta.compareTo(BigDecimal.ZERO) > 0 : delta.compareTo(BigDecimal.ZERO) < 0;
        return improved ? "improved" : "degraded";
    }

    private SecurityComplianceDashboardResponse.CheckStatusSegmentDto checkSegment(
            String key,
            String label,
            int count,
            int total,
            String color
    ) {
        BigDecimal percent = total <= 0
                ? BigDecimal.ZERO
                : BigDecimal.valueOf(count).multiply(ONE_HUNDRED).divide(BigDecimal.valueOf(total), 2, RoundingMode.HALF_UP);
        return SecurityComplianceDashboardResponse.CheckStatusSegmentDto.builder()
                .key(key)
                .label(label)
                .count(count)
                .percent(percent)
                .color(color)
                .build();
    }

    private String policyCellStatus(String applicability, String controlStatus) {
        String normalizedApplicability = normalize(applicability);
        if ("not_applicable".equals(normalizedApplicability)) {
            return "not_applicable";
        }
        if ("missing".equals(controlStatus)) {
            return "missing";
        }
        if ("failed".equals(controlStatus)) {
            return "failed";
        }
        if ("partial".equals(controlStatus)) {
            return "partial";
        }
        return "passed";
    }

    private String policyCellLabel(String status) {
        return switch (status) {
            case "passed" -> "Соответствует";
            case "partial" -> "Частично соответствует";
            case "failed" -> "Не соответствует";
            case "not_applicable" -> "Не применимо";
            default -> "Нет данных";
        };
    }

    private String overallApplicability(Collection<ApplicabilityRow> rows) {
        if (rows == null || rows.isEmpty()) {
            return "NOT_APPLICABLE";
        }
        if (rows.stream().anyMatch(row -> "MANDATORY".equalsIgnoreCase(row.applicability()))) {
            return "MANDATORY";
        }
        if (rows.stream().anyMatch(row -> "RECOMMENDED".equalsIgnoreCase(row.applicability()))) {
            return "RECOMMENDED";
        }
        return rows.iterator().next().applicability();
    }

    private Set<String> metricCodes(Json json) {
        return new HashSet<>(jsonService.toStringList(json));
    }

    private String firstMetricCode(Json json) {
        List<String> codes = jsonService.toStringList(json);
        return codes.isEmpty() ? null : codes.get(0);
    }

    private String formatPercent(BigDecimal value) {
        return value == null ? "Нет данных" : value.setScale(1, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString() + "%";
    }

    private String formatDelta(BigDecimal value, String unit) {
        if (value == null) {
            return null;
        }
        String prefix = value.compareTo(BigDecimal.ZERO) > 0 ? "+" : "";
        String suffix = hasText(unit) ? " " + unit : "";
        return prefix + value.setScale(1, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString() + suffix;
    }

    private String ageLabel(OffsetDateTime timestamp) {
        if (timestamp == null) {
            return null;
        }
        Duration duration = Duration.between(timestamp, OffsetDateTime.now(ZoneOffset.UTC)).abs();
        long minutes = duration.toMinutes();
        if (minutes < 60) {
            return minutes + " мин назад";
        }
        long hours = duration.toHours();
        if (hours < 24) {
            return hours + " ч назад";
        }
        return duration.toDays() + " дн назад";
    }

    private int severityRank(String severity) {
        return switch (normalize(severity)) {
            case "critical" -> 0;
            case "high" -> 1;
            case "medium", "warning", "warn" -> 2;
            case "low" -> 3;
            default -> 4;
        };
    }

    private String normalize(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT).replace('-', '_');
    }

    private String readLabel(String value, String fallback) {
        return hasText(value) ? value : fallback;
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private SecurityComplianceDashboardQuery normalizeQuery(SecurityComplianceDashboardQuery query) {
        if (query == null) {
            return new SecurityComplianceDashboardQuery(null, null, null, null, null, null, null, null, null, DEFAULT_LIMIT);
        }
        return new SecurityComplianceDashboardQuery(
                query.projectId(),
                query.modelVersionId(),
                query.start(),
                query.end(),
                query.compareStart(),
                query.compareEnd(),
                blankToNull(query.environment()),
                blankToNull(query.agentLevel()),
                blankToNull(query.agentName()),
                query.limit() <= 0 ? DEFAULT_LIMIT : Math.min(query.limit(), 20_000)
        );
    }

    private Periods resolvePeriods(SecurityComplianceDashboardQuery query) {
        Instant end = query.end() == null ? Instant.now() : query.end();
        Instant start = query.start() == null ? end.minus(30, ChronoUnit.DAYS) : query.start();
        if (start.isAfter(end)) {
            Instant swap = start;
            start = end;
            end = swap;
        }
        Duration duration = Duration.between(start, end);
        if (duration.isZero() || duration.isNegative()) {
            duration = Duration.ofDays(1);
        }
        Instant compareEnd = query.compareEnd() == null ? start.minusMillis(1) : query.compareEnd();
        Instant compareStart = query.compareStart() == null ? compareEnd.minus(duration) : query.compareStart();
        return new Periods(toOffset(start), toOffset(end), toOffset(compareStart), toOffset(compareEnd));
    }

    private OffsetDateTime toOffset(Instant instant) {
        return OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
    }

    private String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private record Periods(
            OffsetDateTime start,
            OffsetDateTime end,
            OffsetDateTime compareStart,
            OffsetDateTime compareEnd
    ) {
    }

    private record ControlAssessment(
            ControlRow control,
            String status,
            BigDecimal score,
            List<SignalQualityViolationRow> violations,
            int affectedAgents,
            long evidenceCount,
            List<String> gaps
    ) {
    }
}
