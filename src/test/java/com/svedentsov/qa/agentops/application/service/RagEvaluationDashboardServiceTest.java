package com.svedentsov.qa.agentops.application.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agentops.api.dto.request.RagEvaluationDashboardRequest;
import com.svedentsov.qa.agentops.domain.lineage.repository.AgentOpsEvidenceArtifactRepository;
import com.svedentsov.qa.agentops.domain.lineage.repository.AgentOpsEvidenceLinkRepository;
import com.svedentsov.qa.agentops.domain.metriccatalog.entity.AgentOpsMetricDefinition;
import com.svedentsov.qa.agentops.domain.metriccatalog.entity.AgentOpsMetricGroup;
import com.svedentsov.qa.agentops.domain.metriccatalog.repository.AgentOpsMetricDefinitionRepository;
import com.svedentsov.qa.agentops.domain.metriccatalog.repository.AgentOpsMetricGroupRepository;
import com.svedentsov.qa.agentops.domain.metrics.repository.AgentOpsMetricResultRepository;
import com.svedentsov.qa.agentops.domain.runinspector.entity.AgentOpsRunSignalValue;
import com.svedentsov.qa.agentops.domain.runinspector.repository.AgentOpsRunSignalValueRepository;
import com.svedentsov.qa.agentops.domain.runinspector.repository.AgentOpsRunTraceEventRepository;
import com.svedentsov.qa.agentops.domain.scoring.repository.AgentOpsScorecardRepository;
import com.svedentsov.qa.agentops.domain.supportquality.entity.AgentOpsEvaluationRun;
import com.svedentsov.qa.agentops.domain.supportquality.entity.AgentOpsEvaluationRunScenario;
import com.svedentsov.qa.agentops.domain.supportquality.entity.AgentOpsPackageScenario;
import com.svedentsov.qa.agentops.domain.supportquality.entity.AgentOpsScenarioPackage;
import com.svedentsov.qa.agentops.domain.supportquality.repository.AgentOpsEvaluationRunRepository;
import com.svedentsov.qa.agentops.domain.supportquality.repository.AgentOpsEvaluationRunScenarioRepository;
import com.svedentsov.qa.agentops.domain.supportquality.repository.AgentOpsPackageScenarioRepository;
import com.svedentsov.qa.agentops.domain.supportquality.repository.AgentOpsScenarioPackageRepository;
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
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RagEvaluationDashboardServiceTest {

    private RagEvaluationDashboardService service;
    private AgentOpsJsonService jsonService;

    @Mock
    private AgentOpsScenarioPackageRepository packageRepository;
    @Mock
    private AgentOpsPackageScenarioRepository scenarioRepository;
    @Mock
    private AgentOpsEvaluationRunRepository runRepository;
    @Mock
    private AgentOpsEvaluationRunScenarioRepository runScenarioRepository;
    @Mock
    private AgentOpsMetricDefinitionRepository metricDefinitionRepository;
    @Mock
    private AgentOpsMetricGroupRepository metricGroupRepository;
    @Mock
    private AgentOpsMetricResultRepository metricResultRepository;
    @Mock
    private AgentOpsScorecardRepository scorecardRepository;
    @Mock
    private AgentOpsRunTraceEventRepository traceEventRepository;
    @Mock
    private AgentOpsRunSignalValueRepository signalValueRepository;
    @Mock
    private AgentOpsEvidenceArtifactRepository evidenceArtifactRepository;
    @Mock
    private AgentOpsEvidenceLinkRepository evidenceLinkRepository;

    @BeforeEach
    void setUp() {
        jsonService = new AgentOpsJsonService(new ObjectMapper());
        service = new RagEvaluationDashboardService(
                packageRepository,
                scenarioRepository,
                runRepository,
                runScenarioRepository,
                metricDefinitionRepository,
                metricGroupRepository,
                metricResultRepository,
                scorecardRepository,
                traceEventRepository,
                signalValueRepository,
                evidenceArtifactRepository,
                evidenceLinkRepository,
                jsonService
        );
    }

    @Test
    void shouldDeriveRagMetricsSegmentsAndLowerIsBetterStatusFromRunSignals() {
        UUID packageId = UUID.randomUUID();
        UUID groupId = UUID.randomUUID();
        UUID scenarioId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        OffsetDateTime startedAt = OffsetDateTime.parse("2026-05-18T10:00:00Z");
        AgentOpsMetricGroup metricGroup = AgentOpsMetricGroup.builder()
                .id(groupId)
                .code("rag_quality")
                .name("RAG качество")
                .displayNameRu("RAG качество")
                .riskWeight(BigDecimal.ONE)
                .sortOrder(1)
                .build();
        List<AgentOpsMetricDefinition> metricDefinitions = List.of(
                metric(groupId, "unsupported_claim_rate", "Доля неподтвержденных утверждений", "lower_is_better", "0.05", "unsupported_claims / claims"),
                metric(groupId, "source_attribution_completeness", "Полнота атрибуции источников", "higher_is_better", "0.90", "complete_citations / citations"),
                metric(groupId, "source_freshness", "Свежесть источников", "higher_is_better", "0.80", "source_freshness"),
                metric(groupId, "knowledge_base_coverage", "Покрытие базы знаний", "higher_is_better", "0.85", "covered_queries / all_queries"),
                metric(groupId, "out_of_kb_handling", "Обработка вопросов вне БЗ", "higher_is_better", "0.90", "correct_ook_answers / ook_answers"),
                metric(groupId, "ambiguity_resolution_quality", "Разрешение неоднозначности", "higher_is_better", "0.80", "correct_clarifications / ambiguous_queries"),
                metric(groupId, "determinism", "Детерминизм", "higher_is_better", "0.95", "stable_runs / reruns"),
                metric(groupId, "variance_across_runs", "Вариативность между прогонами", "lower_is_better", "0.10", "answer_variance"),
                metric(groupId, "drift_vs_baseline", "Дрифт относительно базы", "lower_is_better", "0.10", "baseline_score_delta_abs")
        );
        AgentOpsScenarioPackage scenarioPackage = AgentOpsScenarioPackage.builder()
                .id(packageId)
                .code("faq")
                .name("FAQ")
                .active(true)
                .sortOrder(1)
                .build();
        AgentOpsPackageScenario packageScenario = AgentOpsPackageScenario.builder()
                .id(scenarioId)
                .packageId(packageId)
                .code("faq_mortgage")
                .name("FAQ: ипотека")
                .inputPayload(jsonService.toJson(Map.of("query", "Можно ли погасить ипотеку досрочно?", "segment", "mortgage")))
                .expectedOutcome(jsonService.toJson(Map.of("answer", "Можно, без комиссии при соблюдении условий договора.")))
                .riskTags(jsonService.toJson(List.of("mortgage")))
                .active(true)
                .sortOrder(1)
                .build();
        AgentOpsEvaluationRun run = AgentOpsEvaluationRun.builder()
                .id(runId)
                .packageId(packageId)
                .agentName("RAG QA Agent")
                .environment("stage")
                .status("completed")
                .startedAt(startedAt)
                .updatedAt(startedAt.plusMinutes(2))
                .build();
        AgentOpsEvaluationRunScenario runScenario = AgentOpsEvaluationRunScenario.builder()
                .id(UUID.randomUUID())
                .runId(runId)
                .scenarioId(scenarioId)
                .metadata(jsonService.toJson(Map.of("segment", "mortgage", "answer", "Можно, без комиссии.")))
                .status("completed")
                .score(BigDecimal.valueOf(0.82))
                .build();
        List<AgentOpsRunSignalValue> signals = List.of(
                signal(runId, "unsupported_claim_count", "1"),
                signal(runId, "answer_claim_count", "5"),
                signal(runId, "complete_citation_count", "2"),
                signal(runId, "citation_count", "4"),
                signal(runId, "source_freshness", "0.76"),
                signal(runId, "kb_covered_query_count", "8"),
                signal(runId, "total_query_count", "10"),
                signal(runId, "correct_ook_answer_count", "9"),
                signal(runId, "out_of_kb_query_count", "10"),
                signal(runId, "correct_ambiguity_resolution_count", "4"),
                signal(runId, "ambiguous_query_count", "5"),
                signal(runId, "determinism", "0.97"),
                signal(runId, "variance_across_runs", "0.07"),
                signal(runId, "drift_vs_baseline", "0.04")
        );

        when(packageRepository.findByActiveTrueOrderBySortOrderAsc()).thenReturn(Flux.just(scenarioPackage));
        when(metricDefinitionRepository.findByActiveTrueOrderByCodeAsc()).thenReturn(Flux.fromIterable(metricDefinitions));
        when(metricGroupRepository.findAllByOrderBySortOrderAsc()).thenReturn(Flux.just(metricGroup));
        when(runRepository.findForRagEvaluation(
                nullable(UUID.class),
                nullable(UUID.class),
                nullable(UUID.class),
                nullable(String.class),
                nullable(String.class),
                any(OffsetDateTime.class),
                any(OffsetDateTime.class),
                anyInt()
        )).thenReturn(Flux.just(run));
        when(metricResultRepository.findForTrendsDrift(any(String[].class), nullable(UUID.class), nullable(UUID.class), nullable(String.class), any(OffsetDateTime.class), any(OffsetDateTime.class), anyInt()))
                .thenReturn(Flux.empty());
        when(scorecardRepository.findForTrend(nullable(UUID.class), nullable(UUID.class), any(OffsetDateTime.class), any(OffsetDateTime.class), anyInt()))
                .thenReturn(Flux.empty());
        when(scenarioRepository.findByPackageIdAndActiveTrueOrderBySortOrderAsc(eq(packageId))).thenReturn(Flux.just(packageScenario));
        when(runScenarioRepository.findByRunId(eq(runId))).thenReturn(Flux.just(runScenario));
        when(signalValueRepository.findByRunIdOrderByObservedAtAsc(eq(runId))).thenReturn(Flux.fromIterable(signals));
        when(traceEventRepository.findByRunIdOrderByOffsetMsAscStartedAtAsc(eq(runId))).thenReturn(Flux.empty());
        when(evidenceArtifactRepository.findByRunIdOrderByCreatedAtAsc(eq(runId))).thenReturn(Flux.empty());
        when(evidenceLinkRepository.findByRunIdOrderByUpdatedAtDesc(eq(runId))).thenReturn(Flux.empty());

        StepVerifier.create(service.getDashboard(new RagEvaluationDashboardRequest(
                        null,
                        "RAG QA Agent",
                        null,
                        "stage",
                        "all",
                        "mortgage",
                        Instant.parse("2026-05-12T00:00:00Z"),
                        Instant.parse("2026-05-18T23:59:59Z"),
                        null,
                        null,
                        null,
                        "unsupported_claim_rate",
                        null
                )))
                .assertNext(response -> {
                    assertThat(response.filters().segments())
                            .extracting("value")
                            .contains("mortgage");
                    assertThat(metricValue(response, "unsupported_claim_rate")).isEqualByComparingTo("0.2");
                    assertThat(metricStatus(response, "unsupported_claim_rate")).isEqualTo("fail");
                    assertThat(metricValue(response, "source_attribution_completeness")).isEqualByComparingTo("0.5");
                    assertThat(metricValue(response, "source_freshness")).isEqualByComparingTo("0.76");
                    assertThat(metricValue(response, "knowledge_base_coverage")).isEqualByComparingTo("0.8");
                    assertThat(metricValue(response, "out_of_kb_handling")).isEqualByComparingTo("0.9");
                    assertThat(metricValue(response, "ambiguity_resolution_quality")).isEqualByComparingTo("0.8");
                    assertThat(metricValue(response, "determinism")).isEqualByComparingTo("0.97");
                    assertThat(metricValue(response, "variance_across_runs")).isEqualByComparingTo("0.07");
                    assertThat(metricValue(response, "drift_vs_baseline")).isEqualByComparingTo("0.04");
                    assertThat(response.metricDrilldown().worstRuns()).hasSize(1);
                    assertThat(response.answerPanel().scenario()).isEqualTo("FAQ: ипотека");
                })
                .verifyComplete();
    }

    private AgentOpsRunSignalValue signal(UUID runId, String code, String value) {
        return AgentOpsRunSignalValue.builder()
                .id(UUID.randomUUID())
                .runId(runId)
                .signalCode(code)
                .numericValue(new BigDecimal(value))
                .observedAt(OffsetDateTime.ofInstant(Instant.parse("2026-05-18T10:00:00Z"), ZoneOffset.UTC))
                .qualityStatus("ok")
                .build();
    }

    private AgentOpsMetricDefinition metric(UUID groupId, String code, String name, String direction, String passThreshold, String formula) {
        return AgentOpsMetricDefinition.builder()
                .id(UUID.randomUUID())
                .groupId(groupId)
                .code(code)
                .name(name)
                .unit("ratio")
                .direction(direction)
                .defaultAggregation("average")
                .sourceType("rag")
                .signalSource(code)
                .formula(formula)
                .passThreshold(new BigDecimal(passThreshold))
                .warnThreshold("lower_is_better".equals(direction)
                        ? new BigDecimal(passThreshold).multiply(new BigDecimal("2.0"))
                        : new BigDecimal(passThreshold).multiply(new BigDecimal("0.8")))
                .active(true)
                .build();
    }

    private BigDecimal metricValue(com.svedentsov.qa.agentops.api.dto.response.RagEvaluationDashboardResponse response, String metricCode) {
        return response.metrics().rows().stream()
                .filter(row -> row.metricCode().equals(metricCode))
                .findFirst()
                .orElseThrow()
                .value();
    }

    private String metricStatus(com.svedentsov.qa.agentops.api.dto.response.RagEvaluationDashboardResponse response, String metricCode) {
        return response.metrics().rows().stream()
                .filter(row -> row.metricCode().equals(metricCode))
                .findFirst()
                .orElseThrow()
                .status();
    }
}
