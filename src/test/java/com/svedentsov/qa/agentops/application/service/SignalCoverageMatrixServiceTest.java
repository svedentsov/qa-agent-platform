package com.svedentsov.qa.agentops.application.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentLevel;
import com.svedentsov.qa.agent.AgentMetadata;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.QaAgent;
import com.svedentsov.qa.agent.registry.AgentRegistryService;
import com.svedentsov.qa.agentops.api.dto.request.ReviewerInputRequest;
import com.svedentsov.qa.agentops.api.dto.request.SignalCoverageMatrixQuery;
import com.svedentsov.qa.agentops.api.dto.response.SignalCoverageMatrixResponse;
import com.svedentsov.qa.agentops.domain.metrics.repository.SignalCoverageMatrixReadRepository;
import com.svedentsov.qa.agentops.domain.runinspector.entity.AgentOpsRunSignalValue;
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
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static com.svedentsov.qa.agentops.application.service.AgentOpsActorTestFixture.ACTOR_ID;
import static com.svedentsov.qa.agentops.application.service.AgentOpsActorTestFixture.authenticatedActorResolver;

@ExtendWith(MockitoExtension.class)
class SignalCoverageMatrixServiceTest {

    private static final OffsetDateTime START = OffsetDateTime.parse("2026-05-01T00:00:00Z");
    private static final OffsetDateTime END = OffsetDateTime.parse("2026-05-08T12:00:00Z");

    @Mock
    private SignalCoverageMatrixReadRepository readRepository;

    @Mock
    private RunInspectorRuntimePersistenceService runtimePersistenceService;

    @Mock
    private AgentOpsAuditService auditService;

    @Mock
    private SourceDataCollectionService sourceDataCollectionService;

    @Mock
    private SourceHealthService sourceHealthService;

    private AgentRegistryService agentRegistryService;
    private AgentOpsJsonService jsonService;
    private SignalCoverageMatrixService service;

    @BeforeEach
    void setUp() {
        agentRegistryService = new AgentRegistryService();
        jsonService = new AgentOpsJsonService(new ObjectMapper().findAndRegisterModules());
        service = new SignalCoverageMatrixService(
                readRepository,
                runtimePersistenceService,
                auditService,
                sourceDataCollectionService,
                sourceHealthService,
                jsonService,
                agentRegistryService,
                authenticatedActorResolver()
        );
    }

    @Test
    void shouldCalculateCoverageStatusesFreshnessAndHierarchyRows() {
        SignalCoverageMatrixReadRepository.RunRow first = run(
                UUID.randomUUID(),
                "root-cause-analyzer",
                "L2",
                "Анализ кода",
                "success",
                END.minusMinutes(5),
                1200L,
                0.25D,
                700,
                420,
                280,
                Map.of("toolCalls", List.of(Map.of("name", "search", "status", "success"))),
                Map.of("scenarioPassFlag", true)
        );
        SignalCoverageMatrixReadRepository.RunRow second = run(
                UUID.randomUUID(),
                "root-cause-analyzer",
                "L2",
                "Анализ кода",
                "queued",
                END.minusMinutes(30),
                1600L,
                null,
                null,
                null,
                null,
                Map.of(),
                Map.of()
        );

        when(readRepository.findRuns(any(), any(), any(), anyInt())).thenReturn(Flux.just(first, second));
        when(readRepository.findCatalogSignals()).thenReturn(Flux.just(
                catalog("reviewer_decision", "human_review", "review_acceptance_rate", List.of("Prod - Default")),
                catalog("retrieval_precision_at_5", "knowledge_retrieval", "retrieval_precision_at_k", List.of("Prod - RAG")),
                catalog("latency_ms", "performance", "p95_latency_sec", List.of("Prod - Default"))
        ));
        when(readRepository.findRuntimeSignals(any())).thenReturn(Flux.just(
                runtimeSignal(first.runId(), "reviewer_decision", END.minusMinutes(4)),
                runtimeSignal(first.runId(), "retrieval_precision_at_5", END.minusMinutes(3))
        ));

        StepVerifier.create(service.getMatrix(baseQuery().build()))
                .assertNext(response -> {
                    assertEquals(10, response.columns().size());
                    assertEquals(3, response.rows().size());
                    assertEquals(2, response.summary().totalRuns());
                    assertEquals(1, response.summary().totalAgents());

                    SignalCoverageMatrixResponse.RowDto level = row(response, "level");
                    SignalCoverageMatrixResponse.RowDto group = row(response, "group");
                    SignalCoverageMatrixResponse.RowDto agent = row(response, "agent");
                    assertEquals("L2 Инструменты", level.displayName());
                    assertEquals("Анализ кода", group.displayName());
                    assertEquals(level.rowId(), group.parentRowId());
                    assertEquals(group.rowId(), agent.parentRowId());
                    assertEquals(2, agent.totalRuns());

                    SignalCoverageMatrixResponse.CellDto llm = cell(agent, "llm_telemetry");
                    assertEquals(0, llm.coveragePercent().compareTo(new BigDecimal("50.00")));
                    assertEquals("danger", llm.status());

                    SignalCoverageMatrixResponse.CellDto latency = cell(agent, "latency_data");
                    assertEquals(0, latency.coveragePercent().compareTo(new BigDecimal("100.00")));
                    assertEquals("good", latency.status());
                    assertEquals(300L, latency.freshnessSeconds());

                    SignalCoverageMatrixResponse.CellDto reviewer = cell(agent, "reviewer_input");
                    assertEquals(0, reviewer.coveragePercent().compareTo(new BigDecimal("50.00")));
                    assertEquals("danger", reviewer.status());
                    assertTrue(reviewer.affectedMetricCodes().contains("review_acceptance_rate"));
                    assertTrue(reviewer.affectedProfiles().contains("Prod - Default"));
                })
                .verifyComplete();
    }

    @Test
    void shouldAttachAgentsDirectlyToLevelWhenGroupIsOnlyLevelFallback() {
        SignalCoverageMatrixReadRepository.RunRow run = run(
                UUID.randomUUID(),
                "root-cause-analyzer",
                "L2",
                null,
                "success",
                END.minusMinutes(5),
                1200L,
                null,
                null,
                null,
                null,
                Map.of(),
                Map.of()
        );

        when(readRepository.findRuns(any(), any(), any(), anyInt())).thenReturn(Flux.just(run));
        when(readRepository.findCatalogSignals()).thenReturn(Flux.empty());
        when(readRepository.findRuntimeSignals(any())).thenReturn(Flux.empty());

        StepVerifier.create(service.getMatrix(baseQuery().build()))
                .assertNext(response -> {
                    assertEquals(2, response.rows().size());
                    assertTrue(response.rows().stream().noneMatch(row -> "group".equals(row.rowType())));

                    SignalCoverageMatrixResponse.RowDto level = row(response, "level");
                    SignalCoverageMatrixResponse.RowDto agent = row(response, "agent");
                    assertEquals("L2 Инструменты", level.displayName());
                    assertEquals(level.rowId(), agent.parentRowId());
                    assertEquals(1, agent.depth());
                    assertEquals(1, level.childCount());
                })
                .verifyComplete();
    }

    @Test
    void shouldApplyProblemOnlyAndSelectedGap() {
        SignalCoverageMatrixReadRepository.RunRow healthy = run(
                UUID.randomUUID(),
                "healthy-agent",
                "L3",
                "Specialists",
                "queued",
                END.minusMinutes(8),
                null,
                null,
                null,
                null,
                null,
                Map.of(),
                Map.of()
        );
        SignalCoverageMatrixReadRepository.RunRow gap = run(
                UUID.randomUUID(),
                "gap-agent",
                "L3",
                "Specialists",
                "queued",
                END.minusMinutes(10),
                null,
                null,
                null,
                null,
                null,
                Map.of(),
                Map.of()
        );

        when(readRepository.findRuns(any(), any(), any(), anyInt())).thenReturn(Flux.just(healthy, gap));
        when(readRepository.findCatalogSignals()).thenReturn(Flux.just(
                catalog("reviewer_decision", "human_review", "review_acceptance_rate", List.of("Prod - Default"))
        ));
        when(readRepository.findRuntimeSignals(any())).thenReturn(Flux.fromIterable(allCategorySignals(healthy.runId(), END.minusMinutes(7))));

        String selectedGapId = "agent:l3_specialists_gap_agent::reviewer_input";
        StepVerifier.create(service.getMatrix(baseQuery()
                        .grouping("agent")
                        .problemOnly(true)
                        .selectedGapId(selectedGapId)
                        .build()))
                .assertNext(response -> {
                    assertEquals(1, response.rows().size());
                    SignalCoverageMatrixResponse.RowDto row = response.rows().getFirst();
                    assertEquals("gap-agent", row.displayName());
                    assertTrue(row.problem());
                    assertNotNull(response.selectedGap());
                    assertEquals(selectedGapId, response.selectedGap().gapId());
                    assertEquals("Ввод ревьюера", response.selectedGap().categoryLabel());
                    assertEquals(1, response.selectedGap().relatedRuns().size());
                    assertEquals(gap.runId(), response.selectedGap().relatedRuns().getFirst().runId());
                    assertTrue(response.selectedGap().recommendations().stream()
                            .anyMatch(recommendation -> "connect_reviewer_input".equals(recommendation.code())));
                })
                .verifyComplete();
    }

    @Test
    void shouldResolveMissingAgentLevelFromRegistryBeforeFilteringAndGrouping() {
        agentRegistryService.register(new RegistryBackedAgent());
        SignalCoverageMatrixReadRepository.RunRow run = run(
                UUID.randomUUID(),
                "registry-backed-agent",
                null,
                null,
                "success",
                END.minusMinutes(5),
                900L,
                null,
                null,
                null,
                null,
                Map.of(),
                Map.of()
        );

        when(readRepository.findRuns(any(), any(), any(), anyInt())).thenReturn(Flux.just(run));
        when(readRepository.findCatalogSignals()).thenReturn(Flux.empty());
        when(readRepository.findRuntimeSignals(any())).thenReturn(Flux.empty());

        StepVerifier.create(service.getMatrix(baseQuery()
                        .agentLevel("L4")
                        .build()))
                .assertNext(response -> {
                    assertEquals(1, response.summary().totalRuns());
                    SignalCoverageMatrixResponse.RowDto level = row(response, "level");
                    assertEquals("L4", level.agentLevel());
                    assertTrue(level.displayName().startsWith("L4"));
                    SignalCoverageMatrixResponse.RowDto agent = row(response, "agent");
                    assertEquals("registry-backed-agent", agent.displayName());
                    assertEquals("L4", agent.agentLevel());
                })
                .verifyComplete();
    }

    @Test
    void shouldRecordReviewerInputAsRuntimeSignalsAndAuditEvent() {
        UUID runId = UUID.randomUUID();
        UUID projectId = UUID.randomUUID();
        UUID scorecardId = UUID.randomUUID();
        SignalCoverageMatrixReadRepository.RunRow run = run(
                runId,
                projectId,
                scorecardId,
                "root-cause-analyzer",
                "L4",
                "Orchestrators",
                "success",
                END.minusMinutes(1),
                900L,
                0.12D,
                300,
                180,
                120,
                Map.of(),
                Map.of()
        );

        when(readRepository.findRun(runId)).thenReturn(Mono.just(run));
        when(runtimePersistenceService.recordSignalValue(any()))
                .thenAnswer(invocation -> {
                    RunInspectorRuntimePersistenceService.SignalValueCommand command = invocation.getArgument(0);
                    return Mono.just(AgentOpsRunSignalValue.builder()
                            .runId(command.runId())
                            .scorecardId(command.scorecardId())
                            .signalCode(command.signalCode())
                            .qualityStatus(command.qualityStatus())
                            .build());
                });
        when(auditService.record(eq(projectId), eq("run"), eq(runId), eq("reviewer_input_recorded"), eq(ACTOR_ID), any()))
                .thenReturn(Mono.empty());
        when(sourceDataCollectionService.refreshFromRunReadModel()).thenReturn(Mono.just(1));
        when(sourceHealthService.recalculateSnapshots()).thenReturn(Mono.just(1));

        ReviewerInputRequest request = ReviewerInputRequest.builder()
                .projectId(projectId)
                .decision("accepted")
                .comment("Выглядит корректно")
                .score(new BigDecimal("0.97"))
                .reviewerId("qa-reviewer")
                .reviewedAt(END)
                .build();

        StepVerifier.create(service.recordReviewerInput(runId, request))
                .assertNext(response -> {
                    assertEquals(runId, response.runId());
                    assertEquals("accepted", response.decision());
                    assertEquals(new BigDecimal("0.97"), response.score());
                    assertEquals(ACTOR_ID, response.reviewerId());
                    assertEquals(List.of("reviewer_decision", "reviewer_comment", "reviewer_score"), response.recordedSignals());
                })
                .verifyComplete();

        ArgumentCaptor<RunInspectorRuntimePersistenceService.SignalValueCommand> captor =
                ArgumentCaptor.forClass(RunInspectorRuntimePersistenceService.SignalValueCommand.class);
        verify(runtimePersistenceService, org.mockito.Mockito.times(3)).recordSignalValue(captor.capture());
        assertEquals(List.of("reviewer_decision", "reviewer_comment", "reviewer_score"),
                captor.getAllValues().stream().map(RunInspectorRuntimePersistenceService.SignalValueCommand::signalCode).toList());
        assertTrue(captor.getAllValues().stream().allMatch(command -> "high".equals(command.qualityStatus())));
        assertTrue(captor.getAllValues().stream().allMatch(command -> "reviewer_input_api".equals(command.source())));
        verify(sourceDataCollectionService).refreshFromRunReadModel();
        verify(sourceHealthService).recalculateSnapshots();
    }

    @Test
    void shouldRejectInvalidReviewerDecisionBeforePersistence() {
        UUID runId = UUID.randomUUID();

        StepVerifier.create(service.recordReviewerInput(runId, ReviewerInputRequest.builder()
                        .decision("maybe")
                        .build()))
                .expectError(IllegalArgumentException.class)
                .verify();

        verifyNoInteractions(runtimePersistenceService, auditService, sourceDataCollectionService, sourceHealthService);
    }

    private SignalCoverageMatrixQuery.SignalCoverageMatrixQueryBuilder baseQuery() {
        return SignalCoverageMatrixQuery.builder()
                .periodStart(START)
                .periodEnd(END)
                .grouping("level_group_agent");
    }

    private SignalCoverageMatrixResponse.RowDto row(SignalCoverageMatrixResponse response, String rowType) {
        return response.rows().stream()
                .filter(row -> rowType.equals(row.rowType()))
                .findFirst()
                .orElseThrow();
    }

    private SignalCoverageMatrixResponse.CellDto cell(SignalCoverageMatrixResponse.RowDto row, String categoryKey) {
        return row.cells().stream()
                .filter(cell -> categoryKey.equals(cell.categoryKey()))
                .findFirst()
                .orElseThrow();
    }

    private SignalCoverageMatrixReadRepository.RuntimeSignalRow runtimeSignal(UUID runId, String signalCode, OffsetDateTime observedAt) {
        return new SignalCoverageMatrixReadRepository.RuntimeSignalRow(
                runId,
                signalCode,
                "raw",
                observedAt,
                "high",
                jsonService.toJson(List.of())
        );
    }

    private List<SignalCoverageMatrixReadRepository.RuntimeSignalRow> allCategorySignals(UUID runId, OffsetDateTime observedAt) {
        return List.of(
                runtimeSignal(runId, "prompt_tokens", observedAt),
                runtimeSignal(runId, "tool_call_count", observedAt),
                runtimeSignal(runId, "scenario_pass_flag", observedAt),
                runtimeSignal(runId, "requirement_link_count", observedAt),
                runtimeSignal(runId, "retrieval_precision_at_5", observedAt),
                runtimeSignal(runId, "reviewer_decision", observedAt),
                runtimeSignal(runId, "total_cost_usd", observedAt),
                runtimeSignal(runId, "latency_ms", observedAt),
                runtimeSignal(runId, "policy_violation_flag", observedAt),
                runtimeSignal(runId, "baseline_diff_score", observedAt)
        );
    }

    private SignalCoverageMatrixReadRepository.CatalogSignalRow catalog(
            String signalCode,
            String category,
            String metricCode,
            List<String> profiles
    ) {
        return new SignalCoverageMatrixReadRepository.CatalogSignalRow(
                signalCode,
                signalCode,
                category,
                "source",
                "Source",
                "good",
                60L,
                END.minusMinutes(1),
                UUID.randomUUID(),
                metricCode,
                metricCode,
                jsonService.toJson(profiles)
        );
    }

    private SignalCoverageMatrixReadRepository.RunRow run(
            UUID runId,
            String agentName,
            String agentLevel,
            String agentGroup,
            String status,
            OffsetDateTime startedAt,
            Long durationMs,
            Double costUsd,
            Integer totalTokens,
            Integer inputTokens,
            Integer outputTokens,
            Map<String, Object> inputPayload,
            Map<String, Object> outputResult
    ) {
        return run(
                runId,
                UUID.randomUUID(),
                UUID.randomUUID(),
                agentName,
                agentLevel,
                agentGroup,
                status,
                startedAt,
                durationMs,
                costUsd,
                totalTokens,
                inputTokens,
                outputTokens,
                inputPayload,
                outputResult
        );
    }

    private SignalCoverageMatrixReadRepository.RunRow run(
            UUID runId,
            UUID projectId,
            UUID scorecardId,
            String agentName,
            String agentLevel,
            String agentGroup,
            String status,
            OffsetDateTime startedAt,
            Long durationMs,
            Double costUsd,
            Integer totalTokens,
            Integer inputTokens,
            Integer outputTokens,
            Map<String, Object> inputPayload,
            Map<String, Object> outputResult
    ) {
        return new SignalCoverageMatrixReadRepository.RunRow(
                runId,
                projectId,
                scorecardId,
                UUID.randomUUID(),
                agentName,
                agentLevel,
                agentGroup,
                "prod",
                "default",
                status,
                durationMs,
                startedAt,
                costUsd,
                totalTokens,
                inputTokens,
                outputTokens,
                null,
                null,
                null,
                jsonService.toJson(inputPayload),
                jsonService.toJson(outputResult)
        );
    }

    @AgentMetadata(name = "registry-backed-agent", level = AgentLevel.L4)
    private static final class RegistryBackedAgent implements QaAgent {
        @Override
        public String getDescription() {
            return "Registry backed test agent";
        }

        @Override
        public boolean canHandle(AgentContext context) {
            return true;
        }

        @Override
        public Mono<AgentResult> execute(AgentContext context) {
            return Mono.empty();
        }
    }
}
