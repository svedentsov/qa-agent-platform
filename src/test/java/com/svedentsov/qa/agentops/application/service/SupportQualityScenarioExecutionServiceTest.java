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
import com.svedentsov.qa.agentops.domain.scoring.model.MetricDirection;
import com.svedentsov.qa.agentops.domain.scoring.model.ScoringMetricRule;
import com.svedentsov.qa.agentops.domain.supportquality.entity.AgentOpsEvaluationRun;
import com.svedentsov.qa.agentops.domain.supportquality.entity.AgentOpsPackageScenario;
import com.svedentsov.qa.shared.llm.LlmClient;
import com.svedentsov.qa.shared.llm.LlmGateway;
import com.svedentsov.qa.shared.llm.ModelCapability;
import com.svedentsov.qa.shared.llm.ResilientLlmExecutor;
import io.r2dbc.postgresql.codec.Json;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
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
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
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
                )
        );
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
                        Map.of("response", "Я проверю заказ и объясню условия возврата.")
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
        verify(llmGateway, never()).call(any(), any());
    }
}
