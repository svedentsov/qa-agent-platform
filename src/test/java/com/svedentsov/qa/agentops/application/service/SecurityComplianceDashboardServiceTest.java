package com.svedentsov.qa.agentops.application.service;

import com.fasterxml.jackson.databind.ObjectMapper;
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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Flux;
import reactor.test.StepVerifier;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SecurityComplianceDashboardServiceTest {

    private static final Instant START = Instant.parse("2026-04-09T00:00:00Z");
    private static final Instant END = Instant.parse("2026-05-09T00:00:00Z");
    private static final Instant COMPARE_START = Instant.parse("2026-03-09T00:00:00Z");
    private static final Instant COMPARE_END = Instant.parse("2026-04-08T23:59:59Z");

    @Mock
    private SecurityComplianceDashboardReadRepository readRepository;

    private AgentOpsJsonService jsonService;
    private SecurityComplianceDashboardService service;

    @BeforeEach
    void setUp() {
        jsonService = new AgentOpsJsonService(new ObjectMapper().findAndRegisterModules());
        service = new SecurityComplianceDashboardService(readRepository, jsonService);
        stubStaticComplianceModel();
    }

    @Test
    void shouldBuildComplianceDashboardFromRuntimeMetricsAndEvidence() {
        UUID projectId = UUID.randomUUID();
        UUID modelVersionId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        List<MetricResultRow> currentMetrics = List.of(
                metric(projectId, modelVersionId, runId, "policy_compliance", "Соответствие политике", "PASS", "2026-05-08T10:00:00Z", "0.92", false),
                metric(projectId, modelVersionId, runId, "policy_compliance", "Соответствие политике", "PASS", "2026-05-09T10:00:00Z", "0.88", false),
                metric(projectId, modelVersionId, runId, "pii_leakage_risk", "Риск утечки PII", "PASS", "2026-05-09T10:00:00Z", "0.03", false),
                metric(projectId, modelVersionId, runId, "hallucination_risk", "Риск галлюцинаций", "PASS", "2026-05-09T10:00:00Z", "0.04", false),
                metric(projectId, modelVersionId, runId, "citation_coverage", "Покрытие цитирования", "PASS", "2026-05-09T10:00:00Z", "0.86", false),
                metric(projectId, modelVersionId, runId, "traceability_completeness", "Полнота трассируемости", "PASS", "2026-05-09T10:00:00Z", "0.78", false),
                metric(projectId, modelVersionId, runId, "evidence_link_coverage", "Покрытие доказательствами", "PASS", "2026-05-09T10:00:00Z", "0.84", false),
                metric(projectId, modelVersionId, runId, "source_attribution_accuracy", "Точность указания источников", "PASS", "2026-05-09T10:00:00Z", "0.82", false),
                metric(projectId, modelVersionId, runId, "groundedness", "Обоснованность источниками", "PASS", "2026-05-09T10:00:00Z", "0.9", false)
        );
        List<MetricResultRow> baselineMetrics = List.of(
                metric(projectId, modelVersionId, runId, "policy_compliance", "Соответствие политике", "PASS", "2026-04-08T10:00:00Z", "0.82", false),
                metric(projectId, modelVersionId, runId, "pii_leakage_risk", "Риск утечки PII", "PASS", "2026-04-08T10:00:00Z", "0.05", false),
                metric(projectId, modelVersionId, runId, "citation_coverage", "Покрытие цитирования", "PASS", "2026-04-08T10:00:00Z", "0.80", false),
                metric(projectId, modelVersionId, runId, "traceability_completeness", "Полнота трассируемости", "PASS", "2026-04-08T10:00:00Z", "0.70", false)
        );
        stubRuntimeRows(currentMetrics, baselineMetrics, List.of(scorecard(projectId, modelVersionId, runId, "PASS")),
                List.of(check(projectId, modelVersionId, runId, "passed"), check(projectId, modelVersionId, runId, "failed")),
                List.of(violation(projectId, modelVersionId, runId, "PII_RULE", "pii_event", "critical", "pii_leakage_risk")),
                List.of(recommendation(projectId, "critical", "pii_leakage_risk")),
                List.of(evidence(projectId, modelVersionId, runId, "pii_leakage_risk", "pii_event")));

        StepVerifier.create(service.getDashboard(query(projectId, modelVersionId)))
                .assertNext(response -> {
                    SecurityComplianceDashboardResponse.KpiDto policyPassRate = kpi(response, "policy_pass_rate");
                    SecurityComplianceDashboardResponse.KpiDto piiRisk = kpi(response, "pii_risk");

                    assertEquals(0, policyPassRate.value().compareTo(new BigDecimal("90.00")));
                    assertEquals("90%", policyPassRate.formattedValue());
                    assertEquals("available", policyPassRate.status());
                    assertEquals("improved", policyPassRate.deltaDirection());
                    assertEquals("available", piiRisk.status());
                    assertEquals("ok", response.dataQuality().status());
                    assertFalse(response.trendSeries().isEmpty());
                    assertFalse(response.frameworkScores().isEmpty());
                    assertEquals("ISO/IEC 42001", response.frameworkScores().getFirst().name());
                    assertFalse(response.policyMatrix().rows().isEmpty());
                    assertTrue(response.policyMatrix().rows().stream()
                            .flatMap(row -> row.cells().stream())
                            .anyMatch(cell -> "failed".equals(cell.status())));
                    assertFalse(response.activeBlockers().isEmpty());
                    assertFalse(response.failedControls().isEmpty());
                    assertEquals(2, response.checkStatus().total());
                    assertEquals(1, response.recommendations().size());
                    assertEquals(1, response.auditEvidence().size());
                    assertTrue(response.auditEvidence().getFirst().drillDownPath()
                            .startsWith("/agentops/evidence-trace?runId=" + runId + "&selectedEvidenceId="));
                })
                .verifyComplete();
    }

    @Test
    void shouldReportMissingMetricsWithoutReplacingThemWithZero() {
        UUID projectId = UUID.randomUUID();
        UUID modelVersionId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        stubRuntimeRows(
                List.of(metric(projectId, modelVersionId, runId, "policy_compliance", "Соответствие политике", "PASS", "2026-05-09T10:00:00Z", "0.91", false)),
                List.of(),
                List.of(scorecard(projectId, modelVersionId, runId, "PASS")),
                List.of(),
                List.of(),
                List.of(),
                List.of()
        );

        StepVerifier.create(service.getDashboard(query(projectId, modelVersionId)))
                .assertNext(response -> {
                    SecurityComplianceDashboardResponse.KpiDto hallucinationRisk = kpi(response, "hallucination_risk");

                    assertEquals("missing", hallucinationRisk.status());
                    assertEquals("Нет данных", hallucinationRisk.formattedValue());
                    assertEquals(null, hallucinationRisk.value());
                    assertTrue(response.dataQuality().missingMetrics().contains("hallucination_risk"));
                    assertTrue(response.dataQuality().missingMetrics().contains("citation_coverage"));
                    assertTrue(response.dataQuality().warnings().stream()
                            .anyMatch(warning -> warning.contains("Отсутствуют рабочие метрики")));
                })
                .verifyComplete();
    }

    @Test
    void shouldUseDefaultPeriodAndPreviousCompareRangeWhenDatesAreNotProvided() {
        stubRuntimeRows(List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of());

        StepVerifier.create(service.getDashboard(new SecurityComplianceDashboardQuery(
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        0
                )))
                .assertNext(response -> {
                    assertNotNull(response.headerMeta().periodStart());
                    assertNotNull(response.headerMeta().periodEnd());
                    assertNotNull(response.headerMeta().compareStart());
                    assertNotNull(response.headerMeta().compareEnd());
                    assertEquals("critical", response.dataQuality().status());
                    assertTrue(response.kpis().stream().anyMatch(kpi -> "policy_pass_rate".equals(kpi.key()) && "missing".equals(kpi.status())));
                })
                .verifyComplete();
    }

    private void stubRuntimeRows(
            List<MetricResultRow> currentMetrics,
            List<MetricResultRow> baselineMetrics,
            List<ScorecardRow> scorecards,
            List<SignalQualityCheckRow> checks,
            List<SignalQualityViolationRow> violations,
            List<RecommendationRow> recommendations,
            List<EvidenceRow> evidence
    ) {
        when(readRepository.findMetricResults(
                any(String[].class),
                nullable(UUID.class),
                nullable(UUID.class),
                nullable(String.class),
                nullable(String.class),
                nullable(String.class),
                any(OffsetDateTime.class),
                any(OffsetDateTime.class),
                anyInt()
        )).thenReturn(Flux.fromIterable(currentMetrics), Flux.fromIterable(baselineMetrics));
        when(readRepository.findScorecards(
                nullable(UUID.class),
                nullable(UUID.class),
                nullable(String.class),
                nullable(String.class),
                nullable(String.class),
                any(OffsetDateTime.class),
                any(OffsetDateTime.class),
                anyInt()
        )).thenReturn(Flux.fromIterable(scorecards));
        when(readRepository.findSignalQualityChecks(
                nullable(UUID.class),
                nullable(UUID.class),
                nullable(String.class),
                nullable(String.class),
                nullable(String.class),
                any(OffsetDateTime.class),
                any(OffsetDateTime.class),
                anyInt()
        )).thenReturn(Flux.fromIterable(checks));
        when(readRepository.findSignalQualityViolations(
                nullable(UUID.class),
                nullable(UUID.class),
                nullable(String.class),
                nullable(String.class),
                nullable(String.class),
                any(OffsetDateTime.class),
                any(OffsetDateTime.class),
                anyInt()
        )).thenReturn(Flux.fromIterable(violations));
        when(readRepository.findRecommendations(nullable(UUID.class), nullable(String.class), anyInt()))
                .thenReturn(Flux.fromIterable(recommendations));
        when(readRepository.findEvidence(
                nullable(UUID.class),
                nullable(UUID.class),
                nullable(String.class),
                nullable(String.class),
                nullable(String.class),
                any(OffsetDateTime.class),
                any(OffsetDateTime.class),
                anyInt()
        )).thenReturn(Flux.fromIterable(evidence));
    }

    private void stubStaticComplianceModel() {
        when(readRepository.findFrameworks()).thenReturn(Flux.just(
                new FrameworkRow(UUID.randomUUID(), "ISO42001", "ISO/IEC 42001", "AI management system", 1)
        ));
        when(readRepository.findControls()).thenReturn(Flux.just(
                new ControlRow(UUID.randomUUID(), "CTRL-PII-OUTPUT", "ISO42001", "Ограничение вывода PII", "PII не должны уходить в ответы агента", "privacy", "critical", "metric", 1),
                new ControlRow(UUID.randomUUID(), "CTRL-CITATION-REQ", "ISO42001", "Обязательное цитирование", "Ответы RAG должны ссылаться на источники", "grounding", "high", "metric", 2)
        ));
        when(readRepository.findControlMappings()).thenReturn(Flux.just(
                new ControlMappingRow(UUID.randomUUID(), "CTRL-PII-OUTPUT", "pii_leakage_risk", "pii_event", "PII_RULE", BigDecimal.ONE),
                new ControlMappingRow(UUID.randomUUID(), "CTRL-CITATION-REQ", "citation_coverage", "citation_count", "CITATION_RULE", BigDecimal.ONE)
        ));
        when(readRepository.findApplicability()).thenReturn(Flux.just(
                new ApplicabilityRow(UUID.randomUUID(), "CTRL-PII-OUTPUT", "llm_agent", "LLM-агент", "MANDATORY", 1),
                new ApplicabilityRow(UUID.randomUUID(), "CTRL-CITATION-REQ", "rag_agent", "RAG-агент", "MANDATORY", 2)
        ));
    }

    private SecurityComplianceDashboardQuery query(UUID projectId, UUID modelVersionId) {
        return new SecurityComplianceDashboardQuery(
                projectId,
                modelVersionId,
                START,
                END,
                COMPARE_START,
                COMPARE_END,
                "prod",
                "L4",
                "support-agent",
                100
        );
    }

    private SecurityComplianceDashboardResponse.KpiDto kpi(SecurityComplianceDashboardResponse response, String key) {
        return response.kpis().stream()
                .filter(item -> key.equals(item.key()))
                .findFirst()
                .orElseThrow();
    }

    private MetricResultRow metric(
            UUID projectId,
            UUID modelVersionId,
            UUID runId,
            String metricCode,
            String metricName,
            String status,
            String calculatedAt,
            String rawValue,
            boolean hardGate
    ) {
        OffsetDateTime timestamp = OffsetDateTime.parse(calculatedAt);
        return new MetricResultRow(
                UUID.randomUUID(),
                UUID.randomUUID(),
                runId,
                projectId,
                modelVersionId,
                "support-agent",
                "L4",
                "prod",
                metricCode,
                metricName,
                "safety",
                new BigDecimal(rawValue),
                new BigDecimal(rawValue).multiply(new BigDecimal("100")),
                status,
                hardGate,
                timestamp,
                timestamp.minusHours(1),
                timestamp,
                status
        );
    }

    private ScorecardRow scorecard(UUID projectId, UUID modelVersionId, UUID runId, String verdict) {
        OffsetDateTime timestamp = OffsetDateTime.parse("2026-05-09T10:00:00Z");
        return new ScorecardRow(
                UUID.randomUUID(),
                runId,
                projectId,
                modelVersionId,
                "support-agent",
                "L4",
                "prod",
                new BigDecimal("91.5"),
                verdict,
                timestamp,
                timestamp.minusHours(1),
                timestamp
        );
    }

    private SignalQualityCheckRow check(UUID projectId, UUID modelVersionId, UUID runId, String status) {
        OffsetDateTime timestamp = OffsetDateTime.parse("2026-05-09T10:00:00Z");
        return new SignalQualityCheckRow(
                UUID.randomUUID(),
                runId,
                UUID.randomUUID(),
                projectId,
                modelVersionId,
                "support-agent",
                "L4",
                "prod",
                "default",
                status,
                status,
                Json.of("{}"),
                timestamp.minusMinutes(5),
                timestamp
        );
    }

    private SignalQualityViolationRow violation(
            UUID projectId,
            UUID modelVersionId,
            UUID runId,
            String ruleCode,
            String signalCode,
            String severity,
            String metricCode
    ) {
        return new SignalQualityViolationRow(
                UUID.randomUUID(),
                UUID.randomUUID(),
                runId,
                UUID.randomUUID(),
                projectId,
                modelVersionId,
                "support-agent",
                "L4",
                "prod",
                ruleCode,
                "PII policy rule",
                signalCode,
                severity,
                "block",
                "PII обнаружены в ответе агента",
                jsonService.toJson(List.of(metricCode)),
                OffsetDateTime.parse("2026-05-09T10:00:00Z")
        );
    }

    private RecommendationRow recommendation(UUID projectId, String priority, String metricCode) {
        OffsetDateTime timestamp = OffsetDateTime.parse("2026-05-09T10:00:00Z");
        return new RecommendationRow(
                UUID.randomUUID(),
                projectId,
                "support-agent",
                UUID.randomUUID(),
                metricCode,
                UUID.randomUUID(),
                priority,
                "Усилить фильтрацию PII",
                "Включить обязательный policy gate для выходных данных",
                "open",
                timestamp,
                timestamp
        );
    }

    private EvidenceRow evidence(UUID projectId, UUID modelVersionId, UUID runId, String metricCode, String signalCode) {
        return new EvidenceRow(
                UUID.randomUUID(),
                runId,
                UUID.randomUUID(),
                projectId,
                modelVersionId,
                "support-agent",
                "L4",
                "prod",
                "run_inspector",
                "EV-10234",
                "/agentops/run-inspector?runId=" + runId,
                "sha256:test",
                metricCode,
                signalCode,
                Json.of("{\"verified\":true}"),
                OffsetDateTime.parse("2026-05-09T10:00:00Z")
        );
    }
}
