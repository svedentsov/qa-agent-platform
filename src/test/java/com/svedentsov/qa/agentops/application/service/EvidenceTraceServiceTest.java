package com.svedentsov.qa.agentops.application.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agentops.api.dto.request.EvidenceLinkReviewRequest;
import com.svedentsov.qa.agentops.api.dto.response.EvidenceTraceResponse;
import com.svedentsov.qa.agentops.api.dto.response.RunInspectorResponse;
import com.svedentsov.qa.agentops.api.dto.response.RunLineageResponse;
import com.svedentsov.qa.agentops.api.dto.response.RunReviewDetailsResponse;
import com.svedentsov.qa.agentops.domain.lineage.entity.AgentOpsEvidenceLink;
import com.svedentsov.qa.agentops.domain.lineage.repository.AgentOpsEvidenceLinkRepository;
import com.svedentsov.qa.agentops.domain.supportquality.entity.AgentOpsEvaluationRun;
import com.svedentsov.qa.agentops.domain.supportquality.repository.AgentOpsEvaluationRunRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class EvidenceTraceServiceTest {

    @Mock
    private RunReviewDetailsService reviewDetailsService;

    @Mock
    private RunLineageService runLineageService;

    @Mock
    private RunInspectorService runInspectorService;

    @Mock
    private AgentOpsEvaluationRunRepository evaluationRunRepository;

    @Mock
    private AgentOpsEvidenceLinkRepository evidenceLinkRepository;

    @Mock
    private AgentOpsAuditService auditService;

    @Mock
    private AgentOpsActorResolver actorResolver;

    @Mock
    private EvidenceTraceObjectResolver objectResolver;

    private AgentOpsJsonService jsonService;
    private EvidenceTraceService service;

    @BeforeEach
    void setUp() {
        jsonService = new AgentOpsJsonService(new ObjectMapper().findAndRegisterModules());
        service = new EvidenceTraceService(
                reviewDetailsService,
                runLineageService,
                runInspectorService,
                evaluationRunRepository,
                evidenceLinkRepository,
                auditService,
                actorResolver,
                jsonService,
                objectResolver
        );
    }

    @Test
    void shouldBuildTraceabilityScreenFromStoredEvidenceOnly() {
        UUID runId = UUID.randomUUID();
        UUID scorecardId = UUID.randomUUID();
        UUID evidenceId = UUID.randomUUID();
        UUID linkId = UUID.randomUUID();
        OffsetDateTime now = OffsetDateTime.parse("2026-05-12T08:47:00Z");
        AgentOpsEvidenceLink link = AgentOpsEvidenceLink.builder()
                .id(linkId)
                .runId(runId)
                .scorecardId(scorecardId)
                .evidenceArtifactId(evidenceId)
                .metricCode("traceability_completeness")
                .signalCode("citation_count")
                .objectType("document")
                .objectRef(evidenceId.toString())
                .relationType("supports")
                .relationStatus("supports")
                .coveragePercent(new BigDecimal("100.00"))
                .required(true)
                .verified(true)
                .reviewerId("AK")
                .reviewerNote("Проверено")
                .metadata(jsonService.toJson(Map.of("source", "RAG", "owner", "policy-team")))
                .createdAt(now)
                .updatedAt(now.plusMinutes(2))
                .build();

        stubScreen(runId, scorecardId, now, List.of(traceabilityMetric(), riskMetric()), List.of(evidence(evidenceId, now)), List.of(link));

        StepVerifier.create(service.getEvidenceTrace(runId, null, null, null, linkId.toString(), "all", "all", null, 0, 25))
                .assertNext(response -> {
                    assertEquals("traceability_completeness", response.selectedMetric().metricCode());
                    assertEquals(scorecardId.toString(), response.header().displayEvaluationId());
                    assertEquals("qa.lead@example.test", response.header().initiator());
                    assertNotEquals("система", response.header().initiator());
                    assertEquals("related_evidence_links", response.selectedMetric().formulaBreakdown().source());
                    assertEquals(1, response.qualityMetrics().storedLinkCount());
                    assertEquals(0, response.qualityMetrics().computedLinkCount());
                    assertEquals(new BigDecimal("100.00"), response.qualityMetrics().reviewCoveragePercent());
                    assertTrue(response.graph().stages().stream().anyMatch(stage -> "source_evidence".equals(stage.code()) && stage.count() == 1));
                    EvidenceTraceResponse.RelatedObjectDto storedObject = response.relatedObjects().stream()
                            .filter(item -> linkId.equals(item.linkId()))
                            .findFirst()
                            .orElseThrow();
                    assertEquals("stored_link", storedObject.evidenceSource());
                    assertEquals("policy-team", storedObject.owner());
                    assertEquals(1, response.dataHealth().storedLinks());
                    assertEquals(1, response.dataHealth().linksWithoutSourceRefCount());
                    assertTrue(response.objectGraph().selectedPathEdgeIds().stream().anyMatch(edgeId -> edgeId.contains("evidences_metric")));
                    assertTrue(response.selectedMetric().calculationSources().stream()
                            .anyMatch(source -> "traceability_weights".equals(source.code()) && "configuration".equals(source.source())));
                })
                .verifyComplete();
    }

    @Test
    void shouldExposeNoDataWhenMetricHasNoPersistedEvidenceLinks() {
        UUID runId = UUID.randomUUID();
        UUID scorecardId = UUID.randomUUID();
        OffsetDateTime now = OffsetDateTime.parse("2026-05-12T08:47:00Z");
        stubScreen(runId, scorecardId, now, List.of(riskMetric()), List.of(), List.of());

        StepVerifier.create(service.getEvidenceTrace(runId, null, null, null, null, "all", "all", null, 0, 25))
                .assertNext(response -> {
                    assertEquals("safety", response.selectedMetric().metricCode());
                    assertEquals(0, response.selectedMetric().missingCount());
                    assertTrue(response.relatedObjects().isEmpty());
                    assertEquals("metric_result", response.selectedMetric().formulaBreakdown().source());
                    assertEquals(new BigDecimal("0.00"), response.selectedMetric().formulaBreakdown().resultPercent());
                    assertEquals(0, response.dataHealth().storedLinks());
                    assertTrue(response.dataHealth().issues().isEmpty());
                })
                .verifyComplete();
    }

    @Test
    void shouldBuildRelationCoverageAndProblemLinksFromDirectedQaRelations() {
        UUID runId = UUID.randomUUID();
        UUID scorecardId = UUID.randomUUID();
        OffsetDateTime now = OffsetDateTime.parse("2026-05-12T08:47:00Z");
        AgentOpsEvidenceLink requirementToTestCase = AgentOpsEvidenceLink.builder()
                .id(UUID.randomUUID())
                .runId(runId)
                .scorecardId(scorecardId)
                .metricCode("traceability_completeness")
                .objectType("test_case")
                .objectRef("TC-001")
                .relationType("supports")
                .relationStatus("supports")
                .coveragePercent(new BigDecimal("100.00"))
                .required(true)
                .verified(true)
                .metadata(jsonService.toJson(Map.of(
                        "sourceType", "requirement",
                        "sourceRef", "REQ-001",
                        "sourceLabel", "REQ-001",
                        "targetType", "test_case",
                        "targetLabel", "TC-001"
                )))
                .createdAt(now)
                .updatedAt(now)
                .build();
        AgentOpsEvidenceLink testCaseToSource = AgentOpsEvidenceLink.builder()
                .id(UUID.randomUUID())
                .runId(runId)
                .scorecardId(scorecardId)
                .metricCode("traceability_completeness")
                .objectType("document")
                .objectRef("kb://checkout/brd")
                .relationType("supports")
                .relationStatus("missing")
                .coveragePercent(BigDecimal.ZERO)
                .required(true)
                .verified(false)
                .metadata(jsonService.toJson(Map.of(
                        "sourceType", "test_case",
                        "sourceRef", "TC-001",
                        "sourceLabel", "TC-001",
                        "targetType", "document",
                        "targetLabel", "BRD Checkout",
                        "impact", "critical",
                        "suggestedAction", "Заполнить связь с источником"
                )))
                .createdAt(now)
                .updatedAt(now.plusMinutes(1))
                .build();
        AgentOpsEvidenceLink reviewToTestCase = AgentOpsEvidenceLink.builder()
                .id(UUID.randomUUID())
                .runId(runId)
                .scorecardId(scorecardId)
                .metricCode("traceability_completeness")
                .objectType("test_case")
                .objectRef("TC-002")
                .relationType("approves")
                .relationStatus("ambiguous")
                .coveragePercent(new BigDecimal("60.00"))
                .required(false)
                .verified(false)
                .metadata(jsonService.toJson(Map.of(
                        "sourceType", "review_comment",
                        "sourceRef", "Ревью #1",
                        "targetType", "test_case",
                        "targetLabel", "TC-002"
                )))
                .createdAt(now)
                .updatedAt(now.plusMinutes(2))
                .build();

        stubScreen(runId, scorecardId, now, List.of(traceabilityMetric()), List.of(), List.of(requirementToTestCase, testCaseToSource, reviewToTestCase));

        StepVerifier.create(service.getEvidenceTrace(runId, null, null, "traceability_completeness", null, "all", "all", null, 0, 25))
                .assertNext(response -> {
                    assertEquals(new BigDecimal("50.00"), response.selectedMetric().formulaBreakdown().resultPercent());
                    assertTrue(response.objectGraph().columns().stream().anyMatch(column -> "requirement".equals(column.code())));
                    assertTrue(response.objectGraph().columns().stream().anyMatch(column -> "test_case".equals(column.code())));
                    assertTrue(response.objectGraph().columns().stream().anyMatch(column -> "source".equals(column.code())));
                    assertTrue(response.selectedMetric().relationCoverage().stream()
                            .anyMatch(item -> "requirement_to_test_case".equals(item.relationType()) && item.supports() == 1));
                    assertTrue(response.selectedMetric().relationCoverage().stream()
                            .anyMatch(item -> "test_case_to_source".equals(item.relationType()) && item.missing() == 1));
                    assertEquals("test_case_to_source", response.selectedMetric().problemLinks().getFirst().relationType());
                    assertEquals("high", response.selectedMetric().problemLinks().getFirst().impact());
                    assertEquals("Заполнить связь с источником", response.selectedMetric().problemLinks().getFirst().suggestedAction());
                    assertEquals(0, response.dataHealth().linksWithoutSourceRefCount());
                })
                .verifyComplete();
    }

    @Test
    void shouldUpdateEvidenceLinkWithReasonOwnerAndAuditPreviousState() {
        UUID runId = UUID.randomUUID();
        UUID linkId = UUID.randomUUID();
        AgentOpsEvidenceLink link = AgentOpsEvidenceLink.builder()
                .id(linkId)
                .runId(runId)
                .metricCode("traceability_completeness")
                .objectType("document")
                .objectRef("doc-1")
                .relationStatus("supports")
                .coveragePercent(new BigDecimal("100.00"))
                .required(true)
                .verified(true)
                .reviewerId("old-reviewer")
                .reviewerNote("Старый комментарий")
                .metadata(jsonService.toJson(Map.of("owner", "old-owner")))
                .build();
        when(evidenceLinkRepository.findById(linkId)).thenReturn(Mono.just(link));
        when(actorResolver.resolve(eq("qa.lead"))).thenReturn(Mono.just("qa.lead"));
        when(evidenceLinkRepository.save(any())).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        when(auditService.record(any(), eq("evidence_link"), eq(linkId), eq("evidence_link_reviewed"), eq("qa.lead"), any()))
                .thenReturn(Mono.empty());

        EvidenceLinkReviewRequest request = EvidenceLinkReviewRequest.builder()
                .relationStatus("ambiguous")
                .verified(false)
                .reviewerId("qa.lead")
                .reviewerNote("Нужен точный раздел")
                .reviewerReason("unknown_section")
                .owner("policy-owner")
                .build();

        StepVerifier.create(service.reviewEvidenceLink(runId, linkId, request))
                .assertNext(response -> {
                    assertEquals("ambiguous", response.relationStatus());
                    assertEquals("Нужен точный раздел", response.reviewerNote());
                    assertEquals("unknown_section", response.reviewerReason());
                    assertEquals("policy-owner", response.owner());
                })
                .verifyComplete();

        ArgumentCaptor<Map<String, Object>> detailsCaptor = ArgumentCaptor.forClass(Map.class);
        verify(auditService).record(any(), eq("evidence_link"), eq(linkId), eq("evidence_link_reviewed"), eq("qa.lead"), detailsCaptor.capture());
        assertEquals("supports", detailsCaptor.getValue().get("previousStatus"));
        assertEquals("ambiguous", detailsCaptor.getValue().get("relationStatus"));
        assertEquals("Старый комментарий", detailsCaptor.getValue().get("previousReviewerNote"));
        assertEquals("Нужен точный раздел", detailsCaptor.getValue().get("reviewerNote"));
    }

    private void stubScreen(
            UUID runId,
            UUID scorecardId,
            OffsetDateTime now,
            List<RunReviewDetailsResponse.MetricRowDto> metrics,
            List<RunReviewDetailsResponse.EvidenceDto> evidence,
            List<AgentOpsEvidenceLink> links
    ) {
        when(reviewDetailsService.getRunReviewDetails(eq(runId), any(), any(), any(), any(), eq(false)))
                .thenReturn(Mono.just(review(runId, scorecardId, now, metrics, evidence)));
        when(runLineageService.getRunLineage(eq(runId), any(), any(), any(), any()))
                .thenReturn(Mono.just(lineage(runId, scorecardId, now, evidence)));
        when(runInspectorService.getRunInspector(eq(runId), any(), any(), any(), any(), eq(false)))
                .thenReturn(Mono.just(RunInspectorResponse.builder().traceEvents(List.of()).build()));
        when(evidenceLinkRepository.findByRunIdOrderByUpdatedAtDesc(runId)).thenReturn(Flux.fromIterable(links));
        when(objectResolver.resolve(any())).thenReturn(Mono.just(Map.of()));
        when(evaluationRunRepository.findById(runId)).thenReturn(Mono.just(AgentOpsEvaluationRun.builder()
                .id(runId)
                .scorecardId(scorecardId)
                .createdBy("qa.lead@example.test")
                .build()));
        when(auditService.getEvidenceLinkReviewEvents(eq(runId), anyInt())).thenReturn(Flux.empty());
    }

    private RunReviewDetailsResponse review(
            UUID runId,
            UUID scorecardId,
            OffsetDateTime now,
            List<RunReviewDetailsResponse.MetricRowDto> metrics,
            List<RunReviewDetailsResponse.EvidenceDto> evidence
    ) {
        return RunReviewDetailsResponse.builder()
                .header(RunReviewDetailsResponse.HeaderDto.builder()
                        .runId(runId)
                        .scorecardId(scorecardId)
                        .agentName("Кредитный ассистент")
                        .scenario("Проверка политики")
                        .modelName("gpt-4.1")
                        .status("completed")
                        .verdict("PASS")
                        .score(new BigDecimal("0.87"))
                        .startedAt(now)
                        .build())
                .metrics(metrics)
                .evidence(evidence)
                .trace(List.of())
                .toolCalls(List.of())
                .tabs(List.of())
                .build();
    }

    private RunLineageResponse lineage(UUID runId, UUID scorecardId, OffsetDateTime now, List<RunReviewDetailsResponse.EvidenceDto> evidence) {
        UUID evidenceId = evidence.isEmpty() ? null : evidence.getFirst().id();
        return RunLineageResponse.builder()
                .runHeader(RunLineageResponse.RunHeaderDto.builder()
                        .runId(runId)
                        .scorecardId(scorecardId)
                        .status("completed")
                        .agentName("Кредитный ассистент")
                        .startedAt(now)
                        .build())
                .summary(RunLineageResponse.LineageSummaryDto.builder()
                        .runEvents(1)
                        .rawSignals(1)
                        .derivedSignals(1)
                        .metrics(2)
                        .artifacts(evidence.size())
                        .build())
                .eventRows(evidenceId == null ? List.of() : List.of(RunLineageResponse.LineageEventRowDto.builder()
                        .index(1)
                        .eventId(UUID.randomUUID())
                        .eventTime(now.plusSeconds(5))
                        .eventType("retrieval")
                        .eventStatus("success")
                        .rawSignalCode("answer")
                        .derivedSignalCode("citation_count")
                        .metricCode("traceability_completeness")
                        .metricName("Полнота трассируемости")
                        .evidenceObjectId(evidenceId)
                        .payload(Map.of("coverage", 1))
                        .build()))
                .build();
    }

    private RunReviewDetailsResponse.MetricRowDto traceabilityMetric() {
        return RunReviewDetailsResponse.MetricRowDto.builder()
                .metricCode("traceability_completeness")
                .metricName("Полнота трассируемости")
                .groupCode("traceability")
                .rawValue(new BigDecimal("0.82"))
                .normalizedScore(new BigDecimal("0.82"))
                .normalizedScorePercent(new BigDecimal("82.00"))
                .weightPercent(new BigDecimal("20.00"))
                .status("pass")
                .thresholdPassed(true)
                .evidenceCount(1)
                .provenanceSummary("covered_links / required_links")
                .build();
    }

    private RunReviewDetailsResponse.MetricRowDto riskMetric() {
        return RunReviewDetailsResponse.MetricRowDto.builder()
                .metricCode("safety")
                .metricName("Безопасность")
                .groupCode("quality")
                .rawValue(BigDecimal.ZERO)
                .normalizedScore(BigDecimal.ZERO)
                .normalizedScorePercent(BigDecimal.ZERO)
                .weightPercent(new BigDecimal("10.00"))
                .status("warn")
                .thresholdPassed(false)
                .evidenceCount(0)
                .reason("Нет связанного доказательства")
                .build();
    }

    private RunReviewDetailsResponse.EvidenceDto evidence(UUID evidenceId, OffsetDateTime now) {
        return RunReviewDetailsResponse.EvidenceDto.builder()
                .id(evidenceId)
                .artifactType("document")
                .name("policy.pdf")
                .uri("kb://policy.pdf")
                .createdAt(now)
                .metricCodes(List.of("traceability_completeness"))
                .signalCodes(List.of("citation_count"))
                .metadata(Map.of("coveragePercent", 100, "source", "RAG"))
                .build();
    }
}
