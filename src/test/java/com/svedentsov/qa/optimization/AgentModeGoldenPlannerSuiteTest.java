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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.chat.prompt.Prompt;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;
import reactor.util.function.Tuples;

import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AgentModeGoldenPlannerSuiteTest {

    private final ObjectMapper objectMapper = new ObjectMapper().findAndRegisterModules();

    @ParameterizedTest(name = "{0}")
    @MethodSource("goldenScenarios")
    @SuppressWarnings("unchecked")
    void keepsGoldenAgentModePlanShape(GoldenScenario scenario) {
        LlmClient llmClient = mock(LlmClient.class);
        ToolRegistryService toolRegistryService = mock(ToolRegistryService.class);
        PromptService promptService = mock(PromptService.class);
        PlanValidatorAgent planValidator = mock(PlanValidatorAgent.class);
        PiiRedactionService piiRedactionService = mock(PiiRedactionService.class);
        ArgumentCaptor<Map<String, Object>> promptModel = ArgumentCaptor.forClass(Map.class);

        SelfCorrectingPlannerService service = new SelfCorrectingPlannerService(
                llmClient,
                toolRegistryService,
                promptService,
                objectMapper,
                new JsonExtractorUtil(objectMapper),
                planValidator,
                new PlannerPromptSanitizer(piiRedactionService)
        );

        when(piiRedactionService.isEnabled()).thenReturn(false);
        when(piiRedactionService.redact(anyString())).thenAnswer(invocation -> invocation.getArgument(0));
        when(toolRegistryService.getToolDescriptionsAsJson()).thenReturn(compactToolContractsJson());
        when(promptService.renderAsync(eq("workflowPlannerPrompt"), promptModel.capture()))
                .thenReturn(Mono.just("golden planner prompt"));
        when(llmClient.callChat(any(Prompt.class), eq(ModelCapability.BALANCED), eq(true)))
                .thenReturn(Mono.just(Tuples.of(scenario.llmJson(), new Prompt("golden planner prompt"))));
        when(planValidator.execute(any(AgentContext.class)))
                .thenReturn(Mono.just(new AgentResult(
                        "plan-validator",
                        AgentResult.Status.SUCCESS,
                        "ok",
                        Map.of("isValid", true, "errors", List.of())
                )));

        StepVerifier.create(service.createWorkflow(scenario.goal(), scenario.context()))
                .assertNext(plan -> {
                    assertThat(plan).hasSize(scenario.expectedAgents().size());
                    assertThat(plan).extracting(ComputableGraph.Node::agentName)
                            .containsExactlyElementsOf(scenario.expectedAgents());
                    assertThat(plan).extracting(ComputableGraph.Node::id)
                            .containsExactlyElementsOf(scenario.expectedStepIds());
                })
                .verifyComplete();

        Map<String, Object> model = promptModel.getValue();
        assertThat((String) model.get("tools"))
                .contains("requiredFields")
                .contains("policy")
                .contains("accessibility-auditor");
        assertThat((String) model.get("context")).contains("\"mode\":\"AGENT\"");
    }

    private String compactToolContractsJson() {
        return """
                [
                  {"name":"accessibility-auditor","contract":{"requiredFields":["htmlContent"]},"policy":{"riskLevel":"LOW","requiresApproval":false}},
                  {"name":"ux-heuristics-evaluator","contract":{"requiredFields":["htmlContent"]},"policy":{"riskLevel":"LOW","requiresApproval":false}},
                  {"name":"documentation-analyzer","contract":{"requiredFields":["documentContent"]},"policy":{"riskLevel":"LOW","requiresApproval":false}},
                  {"name":"knowledge-to-test","contract":{"requiredFields":["documentContent"]},"policy":{"riskLevel":"LOW","requiresApproval":false}},
                  {"name":"bug-report-summarizer","contract":{"requiredFields":["rawReportText"]},"policy":{"riskLevel":"LOW","requiresApproval":false}},
                  {"name":"bug-duplicate-detector","contract":{"requiredFields":["bugReportSummary"]},"policy":{"riskLevel":"LOW","requiresApproval":false}},
                  {"name":"bug-report-enhancer","contract":{"requiredFields":["bugReportSummary","isDuplicate"]},"policy":{"riskLevel":"LOW","requiresApproval":false}},
                  {"name":"data-summarizer","contract":{"requiredFields":["data","instruction"]},"policy":{"riskLevel":"LOW","requiresApproval":false}},
                  {"name":"mermaid-diagram-generator","contract":{"requiredFields":["data"]},"policy":{"riskLevel":"LOW","requiresApproval":false}},
                  {"name":"explainer","contract":{"requiredFields":["userQuestion","technicalContext"]},"policy":{"riskLevel":"LOW","requiresApproval":false}}
                ]
                """;
    }

    static Stream<GoldenScenario> goldenScenarios() {
        return Stream.of(
                new GoldenScenario(
                        "HTML audit",
                        "Проверь HTML на доступность и UX",
                        Map.of("mode", "AGENT", "htmlContent", "<button>Buy</button>"),
                        """
                                {"plan":[
                                  {"id":"a11y","agentName":"accessibility-auditor","arguments":{"htmlContent":"<button>Buy</button>"},"dependencies":[]},
                                  {"id":"ux","agentName":"ux-heuristics-evaluator","arguments":{"htmlContent":"<button>Buy</button>"},"dependencies":[]}
                                ]}
                                """,
                        List.of("accessibility-auditor", "ux-heuristics-evaluator"),
                        List.of("a11y", "ux")
                ),
                new GoldenScenario(
                        "Knowledge to tests",
                        "Сделай тесты из требований",
                        Map.of("mode", "AGENT", "documentContent", "Checkout shall require confirmation."),
                        """
                                {"plan":[
                                  {"id":"analyze-doc","agentName":"documentation-analyzer","arguments":{},"dependencies":[]},
                                  {"id":"generate-tests","agentName":"knowledge-to-test","arguments":{},"dependencies":["analyze-doc"]}
                                ]}
                                """,
                        List.of("documentation-analyzer", "knowledge-to-test"),
                        List.of("analyze-doc", "generate-tests")
                ),
                new GoldenScenario(
                        "Bug triage",
                        "Разбери баг-репорт и найди дубликаты",
                        Map.of("mode", "AGENT", "rawReportText", "Checkout returns 500"),
                        """
                                {"plan":[
                                  {"id":"summarize","agentName":"bug-report-summarizer","arguments":{},"dependencies":[]},
                                  {"id":"dedupe","agentName":"bug-duplicate-detector","arguments":{"bugReportSummary":{"$ref":"workflowSteps.summarize.details.summary"}},"dependencies":["summarize"]},
                                  {"id":"enhance","agentName":"bug-report-enhancer","arguments":{"bugReportSummary":{"$ref":"workflowSteps.summarize.details.summary"},"isDuplicate":{"$ref":"workflowSteps.dedupe.details.isDuplicate"}},"dependencies":["summarize","dedupe"]}
                                ]}
                                """,
                        List.of("bug-report-summarizer", "bug-duplicate-detector", "bug-report-enhancer"),
                        List.of("summarize", "dedupe", "enhance")
                ),
                new GoldenScenario(
                        "Diagram from data",
                        "Суммируй данные и построй диаграмму Mermaid",
                        Map.of("mode", "AGENT", "data", Map.of("passed", 9, "failed", 2), "instruction", "Summarize outcomes"),
                        """
                                {"plan":[
                                  {"id":"summarize-data","agentName":"data-summarizer","arguments":{},"dependencies":[]},
                                  {"id":"diagram","agentName":"mermaid-diagram-generator","arguments":{"data":{"$ref":"workflowSteps.summarize-data.details.summarizedData"},"diagramType":"flowchart"},"dependencies":["summarize-data"]}
                                ]}
                                """,
                        List.of("data-summarizer", "mermaid-diagram-generator"),
                        List.of("summarize-data", "diagram")
                ),
                new GoldenScenario(
                        "Explain report",
                        "Объясни технический отчет простым языком",
                        Map.of("mode", "AGENT", "userQuestion", "Что означает риск?", "technicalContext", Map.of("risk", "HIGH")),
                        """
                                {"plan":[
                                  {"id":"explain","agentName":"explainer","arguments":{},"dependencies":[]}
                                ]}
                                """,
                        List.of("explainer"),
                        List.of("explain")
                )
        );
    }

    record GoldenScenario(
            String name,
            String goal,
            Map<String, Object> context,
            String llmJson,
            List<String> expectedAgents,
            List<String> expectedStepIds
    ) {
        @Override
        public String toString() {
            return name;
        }
    }
}
