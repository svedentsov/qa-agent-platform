package com.svedentsov.qa.agentops.e2e;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agentops.api.controller.EvidenceTraceController;
import com.svedentsov.qa.agentops.api.dto.response.RunInspectorResponse;
import com.svedentsov.qa.agentops.api.dto.response.RunLineageResponse;
import com.svedentsov.qa.agentops.api.dto.response.RunReviewDetailsResponse;
import com.svedentsov.qa.agentops.application.service.AgentOpsActorResolver;
import com.svedentsov.qa.agentops.application.service.AgentOpsAuditService;
import com.svedentsov.qa.agentops.application.service.AgentOpsJsonService;
import com.svedentsov.qa.agentops.application.service.AgentOpsPermissionService;
import com.svedentsov.qa.agentops.application.service.EvidenceTraceObjectResolver;
import com.svedentsov.qa.agentops.application.service.EvidenceTraceService;
import com.svedentsov.qa.agentops.application.service.RunInspectorService;
import com.svedentsov.qa.agentops.application.service.RunLineageService;
import com.svedentsov.qa.agentops.application.service.RunReviewDetailsService;
import com.svedentsov.qa.agentops.domain.lineage.entity.AgentOpsEvidenceLink;
import com.svedentsov.qa.agentops.domain.lineage.repository.AgentOpsEvidenceLinkRepository;
import com.svedentsov.qa.agentops.domain.supportquality.entity.AgentOpsEvaluationRun;
import com.svedentsov.qa.agentops.domain.supportquality.repository.AgentOpsEvaluationRunRepository;
import com.svedentsov.qa.testsupport.DataR2dbcSliceSupportConfig;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.data.r2dbc.DataR2dbcTest;
import org.springframework.context.annotation.Import;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

@DataR2dbcTest
@Import(DataR2dbcSliceSupportConfig.class)
@Testcontainers(disabledWithoutDocker = true)
class EvidenceTraceEndpointDbSmokeTest {

    @Container
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("qa_agent_platform")
            .withUsername("qa")
            .withPassword("qa");

    @DynamicPropertySource
    static void configure(DynamicPropertyRegistry registry) {
        registry.add("spring.r2dbc.url", () ->
                "r2dbc:postgresql://%s:%d/%s".formatted(
                        postgres.getHost(), postgres.getFirstMappedPort(), postgres.getDatabaseName()));
        registry.add("spring.r2dbc.username", postgres::getUsername);
        registry.add("spring.r2dbc.password", postgres::getPassword);
    }

    @Autowired
    private AgentOpsEvidenceLinkRepository evidenceLinkRepository;

    @Autowired
    private DatabaseClient databaseClient;

    private AgentOpsJsonService jsonService;
    private RunReviewDetailsService reviewDetailsService;
    private RunLineageService runLineageService;
    private RunInspectorService runInspectorService;
    private AgentOpsEvaluationRunRepository evaluationRunRepository;
    private AgentOpsAuditService auditService;
    private AgentOpsPermissionService permissionService;
    private WebTestClient webTestClient;

    @BeforeEach
    void setUp() {
        databaseClient.sql("""
                CREATE TABLE IF NOT EXISTS agentops_evidence_links (
                    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
                    run_id UUID NOT NULL,
                    scorecard_id UUID,
                    evidence_artifact_id UUID,
                    metric_code VARCHAR(160),
                    signal_code VARCHAR(160),
                    object_type VARCHAR(80) NOT NULL,
                    object_ref VARCHAR(255) NOT NULL,
                    relation_type VARCHAR(80) NOT NULL DEFAULT 'supports',
                    relation_status VARCHAR(40) NOT NULL DEFAULT 'unverified',
                    coverage_percent NUMERIC(6, 2),
                    required BOOLEAN NOT NULL DEFAULT TRUE,
                    verified BOOLEAN NOT NULL DEFAULT FALSE,
                    reviewer_id VARCHAR(160),
                    reviewer_note TEXT,
                    metadata JSONB NOT NULL DEFAULT '{}'::jsonb,
                    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
                    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
                )
                """).then().block();
        databaseClient.sql("DELETE FROM agentops_evidence_links").then().block();

        jsonService = new AgentOpsJsonService(new ObjectMapper().findAndRegisterModules());
        reviewDetailsService = Mockito.mock(RunReviewDetailsService.class);
        runLineageService = Mockito.mock(RunLineageService.class);
        runInspectorService = Mockito.mock(RunInspectorService.class);
        evaluationRunRepository = Mockito.mock(AgentOpsEvaluationRunRepository.class);
        auditService = Mockito.mock(AgentOpsAuditService.class);
        AgentOpsActorResolver actorResolver = Mockito.mock(AgentOpsActorResolver.class);
        EvidenceTraceObjectResolver objectResolver = Mockito.mock(EvidenceTraceObjectResolver.class);
        permissionService = Mockito.mock(AgentOpsPermissionService.class);
        when(permissionService.require(any())).thenReturn(Mono.empty());
        when(objectResolver.resolve(any())).thenReturn(Mono.just(Map.of()));

        EvidenceTraceService service = new EvidenceTraceService(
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
        webTestClient = WebTestClient.bindToController(new EvidenceTraceController(service, permissionService)).build();
    }

    @Test
    void shouldServeEvidenceTraceFromPersistedDbLinks() {
        UUID runId = UUID.randomUUID();
        UUID scorecardId = UUID.randomUUID();
        UUID evidenceId = UUID.randomUUID();
        String selectedEvidenceId = "kb://policy/checkout";
        OffsetDateTime now = OffsetDateTime.parse("2026-05-12T08:47:00Z");

        evidenceLinkRepository.save(AgentOpsEvidenceLink.builder()
                .runId(runId)
                .scorecardId(scorecardId)
                .evidenceArtifactId(evidenceId)
                .metricCode("traceability_completeness")
                .signalCode("citation_count")
                .objectType("document")
                .objectRef("kb://policy/checkout")
                .relationType("supports")
                .relationStatus("supports")
                .coveragePercent(new BigDecimal("100.00"))
                .required(true)
                .verified(true)
                .reviewerId("qa.lead")
                .reviewerNote("Источник подтвержден")
                .metadata(jsonService.toJson(Map.of(
                        "sourceRef", "REQ-001",
                        "sourceType", "requirement",
                        "targetRef", "kb://policy/checkout",
                        "owner", "QA"
                )))
                .createdAt(now)
                .updatedAt(now.plusMinutes(5))
                .build()).block();

        when(reviewDetailsService.getRunReviewDetails(eq(runId), any(), any(), any(), any(), eq(false)))
                .thenReturn(Mono.just(review(runId, scorecardId, evidenceId, now)));
        when(runLineageService.getRunLineage(eq(runId), any(), any(), any(), any()))
                .thenReturn(Mono.just(lineage(runId, scorecardId, evidenceId, now)));
        when(runInspectorService.getRunInspector(eq(runId), any(), any(), any(), any(), eq(false)))
                .thenReturn(Mono.just(RunInspectorResponse.builder().traceEvents(List.of()).build()));
        when(evaluationRunRepository.findById(runId)).thenReturn(Mono.just(AgentOpsEvaluationRun.builder()
                .id(runId)
                .scorecardId(scorecardId)
                .createdBy("qa.lead@example.test")
                .build()));
        when(auditService.getEvidenceLinkReviewEvents(eq(runId), anyInt())).thenReturn(Flux.empty());

        webTestClient.get()
                .uri(uriBuilder -> uriBuilder
                        .path("/api/v1/agentops/runs/{runId}/evidence-trace")
                        .queryParam("selectedMetricCode", "traceability_completeness")
                        .queryParam("selectedEvidenceId", selectedEvidenceId)
                        .build(runId))
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.qualityMetrics.storedLinkCount").isEqualTo(1)
                .jsonPath("$.qualityMetrics.computedLinkCount").isEqualTo(0)
                .jsonPath("$.dataHealth.storedLinks").isEqualTo(1)
                .jsonPath("$.dataHealth.linksWithoutMetricCount").isEqualTo(0)
                .jsonPath("$.objectGraph.selectedPathEdgeIds[0]").exists()
                .jsonPath("$.relatedObjects[0].owner").isEqualTo("QA");
    }

    private RunReviewDetailsResponse review(UUID runId, UUID scorecardId, UUID evidenceId, OffsetDateTime now) {
        return RunReviewDetailsResponse.builder()
                .header(RunReviewDetailsResponse.HeaderDto.builder()
                        .runId(runId)
                        .scorecardId(scorecardId)
                        .agentName("Checkout Flow Test Generation")
                        .modelName("gpt-4.1")
                        .status("completed")
                        .verdict("PASS")
                        .score(new BigDecimal("0.87"))
                        .startedAt(now)
                        .build())
                .metrics(List.of(RunReviewDetailsResponse.MetricRowDto.builder()
                        .metricCode("traceability_completeness")
                        .metricName("Полнота трассируемости")
                        .groupCode("traceability")
                        .rawValue(new BigDecimal("1.00"))
                        .normalizedScore(new BigDecimal("1.00"))
                        .normalizedScorePercent(new BigDecimal("100.00"))
                        .weightPercent(new BigDecimal("20.00"))
                        .status("pass")
                        .thresholdPassed(true)
                        .evidenceCount(1)
                        .build()))
                .evidence(List.of(RunReviewDetailsResponse.EvidenceDto.builder()
                        .id(evidenceId)
                        .artifactType("document")
                        .name("Checkout policy")
                        .uri("kb://policy/checkout")
                        .createdAt(now)
                        .metricCodes(List.of("traceability_completeness"))
                        .signalCodes(List.of("citation_count"))
                        .metadata(Map.of("coveragePercent", 100))
                        .build()))
                .trace(List.of())
                .toolCalls(List.of())
                .tabs(List.of())
                .build();
    }

    private RunLineageResponse lineage(UUID runId, UUID scorecardId, UUID evidenceId, OffsetDateTime now) {
        return RunLineageResponse.builder()
                .runHeader(RunLineageResponse.RunHeaderDto.builder()
                        .runId(runId)
                        .scorecardId(scorecardId)
                        .status("completed")
                        .agentName("Checkout Flow Test Generation")
                        .startedAt(now)
                        .build())
                .summary(RunLineageResponse.LineageSummaryDto.builder()
                        .runEvents(1)
                        .rawSignals(1)
                        .derivedSignals(1)
                        .metrics(1)
                        .artifacts(1)
                        .build())
                .eventRows(List.of(RunLineageResponse.LineageEventRowDto.builder()
                        .index(1)
                        .eventId(UUID.randomUUID())
                        .eventTime(now.plusSeconds(5))
                        .eventType("retrieval")
                        .eventStatus("success")
                        .rawSignalCode("agent_answer")
                        .derivedSignalCode("citation_count")
                        .metricCode("traceability_completeness")
                        .metricName("Полнота трассируемости")
                        .evidenceObjectId(evidenceId)
                        .payload(Map.of("source", "knowledge_base"))
                        .build()))
                .build();
    }
}
