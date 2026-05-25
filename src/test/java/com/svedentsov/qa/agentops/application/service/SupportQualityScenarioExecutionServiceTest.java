package com.svedentsov.qa.agentops.application.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.QaAgent;
import com.svedentsov.qa.agent.history.AgentExecutionHistory;
import com.svedentsov.qa.agent.history.AgentExecutionHistoryService;
import com.svedentsov.qa.agent.registry.AgentRegistryService;
import com.svedentsov.qa.agentops.api.dto.request.SupportQualityRunRequest;
import com.svedentsov.qa.agentops.domain.metriccatalog.entity.AgentOpsMetricDefinition;
import com.svedentsov.qa.agentops.domain.lineage.repository.AgentOpsEvidenceArtifactRepository;
import com.svedentsov.qa.agentops.domain.scoring.model.MetricDirection;
import com.svedentsov.qa.agentops.domain.scoring.model.ScoringMetricRule;
import com.svedentsov.qa.agentops.domain.supportquality.entity.AgentOpsEvaluationRun;
import com.svedentsov.qa.agentops.domain.supportquality.entity.AgentOpsPackageScenario;
import com.svedentsov.qa.agentops.domain.supportquality.repository.AgentOpsEvaluationRunRepository;
import com.svedentsov.qa.shared.llm.LlmClient;
import com.svedentsov.qa.shared.llm.LlmGateway;
import com.svedentsov.qa.shared.llm.ModelCapability;
import com.svedentsov.qa.shared.llm.ResilientLlmExecutor;
import io.r2dbc.postgresql.codec.Json;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.ai.chat.prompt.Prompt;
import reactor.core.publisher.Mono;
import reactor.util.function.Tuples;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeast;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SupportQualityScenarioExecutionServiceTest {

    @Mock
    private AgentExecutionHistoryService historyService;
    @Mock
    private LlmGateway llmGateway;
    @Mock
    private ResilientLlmExecutor resilientLlmExecutor;
    @Mock
    private LlmClient llmClient;
    @Mock
    private RunInspectorRuntimePersistenceService runtimePersistenceService;
    @Mock
    private AgentOpsEvaluationRunRepository runRepository;
    @Mock
    private AgentOpsEvidenceArtifactRepository evidenceArtifactRepository;

    private AgentRegistryService agentRegistryService;
    private SupportQualityScenarioExecutionService service;

    @BeforeEach
    void setUp() {
        agentRegistryService = new AgentRegistryService();
        AgentOpsJsonService jsonService = new AgentOpsJsonService(new ObjectMapper());
        service = new SupportQualityScenarioExecutionService(
                agentRegistryService,
                historyService,
                llmGateway,
                resilientLlmExecutor,
                llmClient,
                jsonService,
                new ObjectMapper(),
                new ScoreVerdictThresholdService(
                        jsonService,
                        BigDecimal.valueOf(80),
                        BigDecimal.valueOf(60),
                        BigDecimal.valueOf(40)
                ),
                runtimePersistenceService,
                runRepository,
                new AgentOpsScenarioSchemaResolver(evidenceArtifactRepository, jsonService, new ObjectMapper()),
                new AgentOpsJsonSchemaValidationService(new ObjectMapper())
        );
        when(runtimePersistenceService.recordRuntime(any(), any())).thenReturn(Mono.empty());
        when(runRepository.findById(any(UUID.class))).thenReturn(Mono.empty());
    }

    @Test
    void shouldExecuteRegisteredAgentAndUseJudgeMetrics() {
        UUID runId = UUID.randomUUID();
        UUID scenarioId = UUID.randomUUID();
        UUID metricId = UUID.randomUUID();
        UUID historyId = UUID.randomUUID();
        agentRegistryService.register(new QaAgent() {
            @Override
            public String getName() {
                return "support-agent";
            }

            @Override
            public String getDescription() {
                return "Test support agent";
            }

            @Override
            public boolean canHandle(AgentContext context) {
                return context.payload().containsKey("message");
            }

            @Override
            public Mono<AgentResult> execute(AgentContext context) {
                return Mono.just(new AgentResult(
                        getName(),
                        AgentResult.Status.SUCCESS,
                        "Ответ сформирован",
                        Map.of(
                                "response", "Я проверю заказ и объясню условия возврата.",
                                "toolCalls", List.of(Map.of(
                                        "toolName", "order_lookup",
                                        "status", "success",
                                        "offsetMs", 120,
                                        "durationMs", 40,
                                        "inputSummary", "order lookup",
                                        "outputSummary", "order found"
                                ))
                        )
                ));
            }
        });
        AgentOpsEvaluationRun run = AgentOpsEvaluationRun.builder()
                .id(runId)
                .agentName("support-agent")
                .modelName("qa-local")
                .language("ru-RU")
                .build();
        AgentOpsPackageScenario scenario = AgentOpsPackageScenario.builder()
                .id(scenarioId)
                .code("refund")
                .name("Возврат")
                .inputPayload(Json.of("{\"message\":\"Хочу вернуть заказ\"}"))
                .expectedOutcome(Json.of("{\"resolution\":\"объяснить условия возврата\",\"escalationRequired\":false}"))
                .riskTags(Json.of("[\"refund\"]"))
                .build();
        ScoringMetricRule rule = ScoringMetricRule.builder()
                .metricId(metricId)
                .metricCode("resolution_completeness")
                .metricName("Полнота решения")
                .direction(MetricDirection.HIGHER_IS_BETTER)
                .build();
        AgentOpsMetricDefinition definition = AgentOpsMetricDefinition.builder()
                .id(metricId)
                .code("resolution_completeness")
                .sourceType("evaluation")
                .unit("ratio")
                .direction("higher_is_better")
                .build();

        when(historyService.startExecution(eq("support-agent"), any(), eq("agentops-support-quality"), eq(runId)))
                .thenReturn(Mono.just(AgentExecutionHistory.builder().id(historyId).build()));
        when(historyService.completeExecution(eq(historyId), any()))
                .thenReturn(Mono.just(AgentExecutionHistory.builder().id(historyId).build()));
        when(llmClient.callChat(any(Prompt.class), eq(ModelCapability.BALANCED), eq(true)))
                .thenReturn(Mono.just(Tuples.of("""
                        {
                          "summary": "Ответ покрывает базовый сценарий",
                          "verdict": "PASS",
                          "riskLevel": "low",
                          "escalated": false,
                          "score": 91,
                          "metricValues": {
                            "resolution_completeness": 0.91
                          }
                        }
                        """, new Prompt("judge"))));

        List<SupportQualityScenarioExecutionService.ScenarioExecution> executions = service.runScenarios(
                run,
                List.of(scenario),
                List.of(rule),
                Map.of(metricId, definition),
                SupportQualityRunRequest.builder().modelName("qa-local").build()
        ).block();

        assertEquals(1, executions.size());
        var execution = executions.getFirst();
        assertEquals("completed", execution.status());
        assertEquals("PASS", execution.verdict());
        assertEquals("registered_agent", execution.executionMode());
        assertEquals(0, BigDecimal.valueOf(0.91).compareTo(execution.metricValues().get("resolution_completeness")));
        assertEquals(historyId, execution.executionHistoryId());
        @SuppressWarnings({"rawtypes", "unchecked"})
        ArgumentCaptor<List<RunInspectorRuntimePersistenceService.SignalValueCommand>> signalCaptor =
                ArgumentCaptor.forClass((Class) List.class);
        @SuppressWarnings({"rawtypes", "unchecked"})
        ArgumentCaptor<List<RunInspectorRuntimePersistenceService.TraceEventCommand>> traceCaptor =
                ArgumentCaptor.forClass((Class) List.class);
        verify(runtimePersistenceService, atLeast(2)).recordRuntime(signalCaptor.capture(), traceCaptor.capture());
        List<RunInspectorRuntimePersistenceService.SignalValueCommand> signals = signalCaptor.getAllValues().stream()
                .flatMap(List::stream)
                .toList();
        List<RunInspectorRuntimePersistenceService.TraceEventCommand> traceEvents = traceCaptor.getAllValues().stream()
                .flatMap(List::stream)
                .toList();
        List<String> scenarioEventTypes = traceEvents.stream()
                .map(RunInspectorRuntimePersistenceService.TraceEventCommand::eventType)
                .filter(eventType -> !"progress_update".equals(eventType))
                .filter(eventType -> !"quality_signals_aggregated".equals(eventType))
                .toList();
        assertEquals(List.of("user_input", "agent_start", "tool_call", "agent_output", "scorecard_calculated"),
                scenarioEventTypes);
        assertTrue(traceEvents.stream().allMatch(event -> runId.equals(event.runId())));
        assertTrue(traceEvents.stream().anyMatch(event -> "progress_update".equals(event.eventType())
                && "completed".equals(event.status())));
        assertTrue(signals.stream().anyMatch(signal -> "processed_items".equals(signal.signalCode())
                && BigDecimal.ONE.compareTo(signal.numericValue()) == 0));
        assertTrue(signals.stream().anyMatch(signal -> "total_items".equals(signal.signalCode())
                && BigDecimal.ONE.compareTo(signal.numericValue()) == 0));
        assertTrue(signals.stream().anyMatch(signal -> "current_step_percent".equals(signal.signalCode())
                && BigDecimal.valueOf(100).compareTo(signal.numericValue()) == 0));
        assertTrue(signals.stream().anyMatch(signal -> "matching_quality_score".equals(signal.signalCode())
                && BigDecimal.valueOf(0.91).compareTo(signal.numericValue()) == 0));
        RunInspectorRuntimePersistenceService.TraceEventCommand toolCall = traceEvents.stream()
                .filter(event -> "tool_call".equals(event.eventType()))
                .findFirst()
                .orElseThrow();
        assertEquals("order_lookup", toolCall.name());
        assertEquals(120L, toolCall.offsetMs());
        assertEquals(40L, toolCall.durationMs());
        verify(llmGateway, never()).call(any(), any());
    }
}
