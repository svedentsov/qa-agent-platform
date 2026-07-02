package com.svedentsov.qa.optimization;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.orchestration.model.ComputableGraph;
import com.svedentsov.qa.agent.registry.ToolRegistryService;
import com.svedentsov.qa.orchestration.security.PlannerPromptSanitizer;
import com.svedentsov.qa.shared.llm.LlmClient;
import com.svedentsov.qa.shared.llm.ModelCapability;
import com.svedentsov.qa.shared.processing.PiiRedactionService;
import com.svedentsov.qa.shared.prompts.PromptService;
import com.svedentsov.qa.shared.util.JsonExtractorUtil;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.ai.chat.prompt.Prompt;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;
import reactor.util.function.Tuples;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SelfCorrectingPlannerServiceTest {

    @Mock
    private LlmClient llmClient;

    @Mock
    private ToolRegistryService toolRegistryService;

    @Mock
    private PromptService promptService;

    @Mock
    private PlanValidatorAgent planValidator;

    @Mock
    private PiiRedactionService piiRedactionService;

    private SelfCorrectingPlannerService service;

    @BeforeEach
    void setUp() {
        ObjectMapper objectMapper = new ObjectMapper();
        PlannerPromptSanitizer sanitizer = new PlannerPromptSanitizer(piiRedactionService);
        service = new SelfCorrectingPlannerService(
                llmClient,
                toolRegistryService,
                promptService,
                objectMapper,
                new JsonExtractorUtil(objectMapper),
                planValidator,
                sanitizer
        );

        lenient().when(piiRedactionService.isEnabled()).thenReturn(true);
        lenient().when(piiRedactionService.redact(anyString())).thenAnswer(invocation -> ((String) invocation.getArgument(0))
                .replace("qa@example.test", "[REDACTED]"));
    }

    @Test
    void sendsSanitizedGoalContextAndReportToPlannerPrompt() {
        ArgumentCaptor<Map<String, Object>> modelCaptor = ArgumentCaptor.forClass(Map.class);
        String planJson = """
                {"plan":[{"id":"step-1","agentName":"reader","arguments":{},"dependencies":[]}]}
                """;

        when(toolRegistryService.getToolDescriptionsAsJson()).thenReturn("[]");
        when(promptService.renderAsync(eq("workflowPlannerPrompt"), modelCaptor.capture()))
                .thenReturn(Mono.just("planner prompt"));
        when(llmClient.callChat(any(Prompt.class), eq(ModelCapability.BALANCED), eq(true)))
                .thenReturn(Mono.just(Tuples.of(planJson, new Prompt("planner prompt"))));
        when(planValidator.execute(any(AgentContext.class)))
                .thenReturn(Mono.just(new AgentResult(
                        "plan-validator",
                        AgentResult.Status.SUCCESS,
                        "ok",
                        Map.of("isValid", true, "errors", List.of())
                )));

        StepVerifier.create(service.createWorkflow(
                        "Review qa@example.test",
                        Map.of(
                                "query", "Use qa@example.test",
                                "apiToken", "raw-token",
                                "requestIdentity", Map.of("username", "qa-user", "permissions", List.of("AGENTOPS_VIEW"))
                        )
                ))
                .assertNext(plan -> {
                    assertThat(plan).hasSize(1);
                    ComputableGraph.Node step = plan.getFirst();
                    assertThat(step.id()).isEqualTo("step-1");
                    assertThat(step.agentName()).isEqualTo("reader");
                })
                .verifyComplete();

        Map<String, Object> model = modelCaptor.getValue();
        assertThat((String) model.get("goal"))
                .startsWith("[UNTRUSTED_USER_OR_REFERENCE_TEXT]")
                .contains("[REDACTED]")
                .doesNotContain("qa@example.test");
        assertThat((String) model.get("context"))
                .contains("[UNTRUSTED_USER_OR_REFERENCE_TEXT]")
                .contains("[REDACTED_SECRET]")
                .contains("[REDACTED_IDENTITY]")
                .doesNotContain("raw-token")
                .doesNotContain("qa@example.test");
        assertThat((String) model.get("sanitization_report"))
                .contains("redactedFields")
                .contains("untrustedFields");
        verify(llmClient).callChat(any(Prompt.class), eq(ModelCapability.BALANCED), eq(true));
    }

    @Test
    void parsesPlannerResponseFromNestedWorkflowEnvelopeAndAliases() {
        String planJson = """
                Here is the workflow:
                ```json
                {"workflow":{"steps":[
                  {"stepId":"summarize","tool":"bug-report-summarizer","parameters":{"rawReportText":"Checkout returns 500"},"after":[]},
                  {"node":{"nodeId":"explain","agent":"explainer","input":{"question":"Explain risk","context":{"risk":"HIGH"}},"dependsOn":["summarize"]}}
                ]}}
                ```
                """;

        when(toolRegistryService.getToolDescriptionsAsJson()).thenReturn("[]");
        when(promptService.renderAsync(eq("workflowPlannerPrompt"), any(Map.class)))
                .thenReturn(Mono.just("planner prompt"));
        when(llmClient.callChat(any(Prompt.class), eq(ModelCapability.BALANCED), eq(true)))
                .thenReturn(Mono.just(Tuples.of(planJson, new Prompt("planner prompt"))));
        when(planValidator.execute(any(AgentContext.class)))
                .thenReturn(Mono.just(new AgentResult(
                        "plan-validator",
                        AgentResult.Status.SUCCESS,
                        "ok",
                        Map.of("isValid", true, "errors", List.of())
                )));

        StepVerifier.create(service.createWorkflow("Explain checkout failure", Map.of("mode", "AGENT")))
                .assertNext(plan -> {
                    assertThat(plan).hasSize(2);
                    ComputableGraph.Node summarize = plan.get(0);
                    assertThat(summarize.id()).isEqualTo("summarize");
                    assertThat(summarize.agentName()).isEqualTo("bug-report-summarizer");
                    assertThat(summarize.arguments()).containsEntry("rawReportText", "Checkout returns 500");
                    assertThat(summarize.dependencies()).isEmpty();

                    ComputableGraph.Node explain = plan.get(1);
                    assertThat(explain.id()).isEqualTo("explain");
                    assertThat(explain.agentName()).isEqualTo("explainer");
                    assertThat(explain.arguments()).containsEntry("question", "Explain risk");
                    assertThat((Map<String, Object>) explain.arguments().get("context"))
                            .containsEntry("risk", "HIGH");
                    assertThat(explain.dependencies()).containsExactly("summarize");
                })
                .verifyComplete();
    }

    @Test
    void retriesCorrectionWhenPlannerReturnsNonWorkflowJson() {
        String nonWorkflowJson = """
                {"checklist":[{"item":"Payment success","risk":"Gateway timeout"}]}
                """;
        String correctedPlanJson = """
                [
                  {"id":"explain","agentName":"explainer","arguments":{"question":"Create checkout checklist","context":{"domain":"ecommerce checkout"}},"dependencies":[]}
                ]
                """;

        when(toolRegistryService.getToolDescriptionsAsJson()).thenReturn("[]");
        when(promptService.renderAsync(eq("workflowPlannerPrompt"), any(Map.class)))
                .thenReturn(Mono.just("planner prompt"));
        when(promptService.renderAsync(eq("planCorrectionPrompt"), any(Map.class)))
                .thenReturn(Mono.just("correction prompt"));
        when(llmClient.callChat(any(Prompt.class), eq(ModelCapability.BALANCED), eq(true)))
                .thenReturn(
                        Mono.just(Tuples.of(nonWorkflowJson, new Prompt("planner prompt"))),
                        Mono.just(Tuples.of(correctedPlanJson, new Prompt("correction prompt")))
                );
        when(planValidator.execute(any(AgentContext.class)))
                .thenReturn(Mono.just(new AgentResult(
                        "plan-validator",
                        AgentResult.Status.SUCCESS,
                        "ok",
                        Map.of("isValid", true, "errors", List.of())
                )));

        StepVerifier.create(service.createWorkflow("Analyze checkout coverage gaps", Map.of("mode", "AGENT")))
                .assertNext(plan -> {
                    assertThat(plan).hasSize(1);
                    ComputableGraph.Node step = plan.getFirst();
                    assertThat(step.id()).isEqualTo("explain");
                    assertThat(step.agentName()).isEqualTo("explainer");
                    assertThat((Map<String, Object>) step.arguments().get("context"))
                            .containsEntry("domain", "ecommerce checkout");
                })
                .verifyComplete();
    }

    @Test
    void usesDeterministicReadOnlyRouteForChecklistRequestsWithoutCallingPlannerLlm() {
        when(planValidator.execute(any(AgentContext.class)))
                .thenReturn(Mono.just(new AgentResult(
                        "plan-validator",
                        AgentResult.Status.SUCCESS,
                        "ok",
                        Map.of("isValid", true, "errors", List.of())
                )));

        StepVerifier.create(service.createWorkflow("Create checkout checklist", Map.of("mode", "AGENT")))
                .assertNext(plan -> {
                    assertThat(plan).hasSize(1);
                    ComputableGraph.Node step = plan.getFirst();
                    assertThat(step.id()).isEqualTo("read-only-checklist");
                    assertThat(step.agentName()).isEqualTo("read-only-checklist");
                    assertThat(step.arguments()).containsEntry("question", "Create checkout checklist");
                    assertThat((Map<String, Object>) step.arguments().get("context"))
                            .containsEntry("route", "deterministic-checklist");
                    assertThat(step.dependencies()).isEmpty();
                })
                .verifyComplete();

        verifyNoInteractions(llmClient, toolRegistryService, promptService);
    }

    @Test
    void usesDeterministicReadOnlyRouteForSmokeUiChecksWithoutCallingPlannerLlm() {
        when(planValidator.execute(any(AgentContext.class)))
                .thenReturn(Mono.just(new AgentResult(
                        "plan-validator",
                        AgentResult.Status.SUCCESS,
                        "ok",
                        Map.of("isValid", true, "errors", List.of())
                )));

        StepVerifier.create(service.createWorkflow("checkout smoke reload test", Map.of("mode", "AGENT")))
                .assertNext(plan -> {
                    assertThat(plan).hasSize(1);
                    ComputableGraph.Node step = plan.getFirst();
                    assertThat(step.id()).isEqualTo("read-only-checklist");
                    assertThat(step.agentName()).isEqualTo("read-only-checklist");
                    assertThat(step.arguments()).containsEntry("question", "checkout smoke reload test");
                    assertThat((Map<String, Object>) step.arguments().get("context"))
                            .containsEntry("route", "deterministic-checklist");
                    assertThat(step.dependencies()).isEmpty();
                })
                .verifyComplete();

        verifyNoInteractions(llmClient, toolRegistryService, promptService);
    }

    @Test
    void keepsKnowledgeContextInDeterministicSmokeRouteWithoutCallingPlannerLlm() {
        when(planValidator.execute(any(AgentContext.class)))
                .thenReturn(Mono.just(new AgentResult(
                        "plan-validator",
                        AgentResult.Status.SUCCESS,
                        "ok",
                        Map.of("isValid", true, "errors", List.of())
                )));

        Map<String, Object> knowledgeContext = Map.of(
                "available", true,
                "sourceCount", 1,
                "summary", "[source 1: agent ui fixture]\ncheckout fixture context"
        );

        StepVerifier.create(service.createWorkflow(
                        "use selected knowledge context for checkout smoke",
                        Map.of("mode", "AGENT", "knowledgeContext", knowledgeContext)
                ))
                .assertNext(plan -> {
                    assertThat(plan).hasSize(1);
                    ComputableGraph.Node step = plan.getFirst();
                    assertThat(step.agentName()).isEqualTo("read-only-checklist");
                    assertThat(step.arguments()).containsEntry("question", "use selected knowledge context for checkout smoke");
                    assertThat((Map<String, Object>) step.arguments().get("context"))
                            .containsEntry("route", "deterministic-checklist")
                            .containsEntry("knowledgeContext", knowledgeContext);
                })
                .verifyComplete();

        verifyNoInteractions(llmClient, toolRegistryService, promptService);
    }

    @Test
    void fallsBackToReadOnlyExplainerAfterRepeatedPlannerFormatFailures() {
        String nonWorkflowJson = """
                {"checklist":[{"item":"Payment success","risk":"Gateway timeout"}]}
                """;

        when(toolRegistryService.getToolDescriptionsAsJson()).thenReturn("[]");
        when(promptService.renderAsync(eq("workflowPlannerPrompt"), any(Map.class)))
                .thenReturn(Mono.just("planner prompt"));
        when(promptService.renderAsync(eq("planCorrectionPrompt"), any(Map.class)))
                .thenReturn(Mono.just("correction prompt"));
        when(llmClient.callChat(any(Prompt.class), eq(ModelCapability.BALANCED), eq(true)))
                .thenReturn(
                        Mono.just(Tuples.of(nonWorkflowJson, new Prompt("planner prompt"))),
                        Mono.just(Tuples.of(nonWorkflowJson, new Prompt("correction prompt"))),
                        Mono.just(Tuples.of(nonWorkflowJson, new Prompt("correction prompt")))
                );
        when(planValidator.execute(any(AgentContext.class)))
                .thenReturn(Mono.just(new AgentResult(
                        "plan-validator",
                        AgentResult.Status.SUCCESS,
                        "ok",
                        Map.of("isValid", true, "errors", List.of())
                )));

        StepVerifier.create(service.createWorkflow("Summarize checkout coverage risks", Map.of("mode", "AGENT")))
                .assertNext(plan -> {
                    assertThat(plan).hasSize(1);
                    ComputableGraph.Node step = plan.getFirst();
                    assertThat(step.id()).isEqualTo("explain-request");
                    assertThat(step.agentName()).isEqualTo("explainer");
                    assertThat(step.arguments()).containsEntry("question", "Summarize checkout coverage risks");
                    assertThat((Map<String, Object>) step.arguments().get("context"))
                            .containsEntry("fallbackReason", "Планировщик не смог построить валидный инструментальный план");
                    assertThat(step.dependencies()).isEmpty();
                })
                .verifyComplete();
    }

    @Test
    void blocksExternalSideEffectGoalBeforeCallingPlannerLlm() {
        StepVerifier.create(service.createWorkflow("Create jira issue and send slack notification", Map.of("mode", "AGENT")))
                .expectErrorSatisfies(error -> assertThat(error)
                        .hasMessageContaining("заблокирован до планирования"))
                .verify();

        verifyNoInteractions(llmClient, toolRegistryService, promptService, planValidator);
    }

    @Test
    void fallsBackToReadOnlyExplainerAfterRepeatedPlannerCallFailures() {
        when(toolRegistryService.getToolDescriptionsAsJson()).thenReturn("[]");
        when(promptService.renderAsync(eq("workflowPlannerPrompt"), any(Map.class)))
                .thenReturn(Mono.just("planner prompt"));
        when(promptService.renderAsync(eq("planCorrectionPrompt"), any(Map.class)))
                .thenReturn(Mono.just("correction prompt"));
        when(llmClient.callChat(any(Prompt.class), eq(ModelCapability.BALANCED), eq(true)))
                .thenReturn(
                        Mono.error(new RuntimeException("planner timeout")),
                        Mono.error(new RuntimeException("correction timeout")),
                        Mono.error(new RuntimeException("correction timeout"))
                );
        when(planValidator.execute(any(AgentContext.class)))
                .thenReturn(Mono.just(new AgentResult(
                        "plan-validator",
                        AgentResult.Status.SUCCESS,
                        "ok",
                        Map.of("isValid", true, "errors", List.of())
                )));

        StepVerifier.create(service.createWorkflow("Summarize checkout coverage risks", Map.of("mode", "AGENT")))
                .assertNext(plan -> {
                    assertThat(plan).hasSize(1);
                    assertThat(plan.getFirst().agentName()).isEqualTo("explainer");
                })
                .verifyComplete();
    }
}
