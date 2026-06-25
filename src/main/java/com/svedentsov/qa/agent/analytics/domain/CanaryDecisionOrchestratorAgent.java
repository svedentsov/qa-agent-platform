package com.svedentsov.qa.agent.analytics.domain;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentOrchestratorService;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.ToolAgent;
import com.svedentsov.qa.agent.analytics.model.CanaryAnalysisReport;
import com.svedentsov.qa.agent.orchestration.model.ComputableGraph;
import com.svedentsov.qa.shared.exception.ProcessingException;
import com.svedentsov.qa.shared.llm.LlmClient;
import com.svedentsov.qa.shared.llm.ModelCapability;
import com.svedentsov.qa.shared.prompts.PromptService;
import com.svedentsov.qa.shared.util.JsonExtractorUtil;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Map;

@Slf4j
@Component
public class CanaryDecisionOrchestratorAgent implements ToolAgent {

    private final AgentOrchestratorService orchestratorService;
    private final LlmClient llmClient;
    private final PromptService promptService;
    private final ObjectMapper objectMapper;
    private final JsonExtractorUtil jsonExtractorUtil;

    public CanaryDecisionOrchestratorAgent(
            @Lazy AgentOrchestratorService orchestratorService,
            LlmClient llmClient,
            PromptService promptService,
            ObjectMapper objectMapper,
            JsonExtractorUtil jsonExtractorUtil) {
        this.orchestratorService = orchestratorService;
        this.llmClient = llmClient;
        this.promptService = promptService;
        this.objectMapper = objectMapper;
        this.jsonExtractorUtil = jsonExtractorUtil;
    }

    @Override
    public String getName() {
        return "canary-decision-orchestrator";
    }

    @Override
    public String getDescription() {
        return "Принимает отчет о канареечном анализе и политику, а затем генерирует и выполняет план действий.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey("canaryReport") &&
                context.payload().containsKey("decisionPolicy");
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        CanaryAnalysisReport report = toCanaryReport(context.payload().get("canaryReport"));
        String policy = (String) context.payload().get("decisionPolicy");
        boolean dryRun = Boolean.TRUE.equals(context.payload().get("dryRun"));

        return Mono.fromCallable(() -> objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(report))
                .flatMap(reportJson -> promptService.renderAsync("canaryDecisionMakerPrompt", Map.of(
                        "canary_report_json", reportJson,
                        "decision_policy", policy
                )))
                .flatMap(promptString -> llmClient.callChat(new Prompt(promptString), ModelCapability.BALANCED, true))
                .flatMap(tuple -> {
                    List<ComputableGraph.Node> plan = parsePlan(tuple.getT1());
                    if (plan.isEmpty()) {
                        return Mono.just(new AgentResult(getName(), AgentResult.Status.SUCCESS, "Monitoring continues, no actions required.", Map.of()));
                    }
                    if (dryRun) {
                        return Mono.just(new AgentResult(
                                getName(),
                                AgentResult.Status.SUCCESS,
                                "Canary decision dry run completed. Action plan was generated but not executed.",
                                Map.of("dryRun", true, "plannedActions", plan)
                        ));
                    }
                    return orchestratorService.invokeGraph(new ComputableGraph(plan), new AgentContext(Map.of()))
                            .map(results -> new AgentResult(
                                    getName(),
                                    AgentResult.Status.SUCCESS,
                                    "Canary decision orchestrated and plan initiated.",
                                    Map.of("executedPlan", results)
                            ));
                });
    }

    private CanaryAnalysisReport toCanaryReport(Object rawReport) {
        if (rawReport instanceof CanaryAnalysisReport report) {
            return report;
        }
        return objectMapper.convertValue(rawReport, CanaryAnalysisReport.class);
    }

    private List<ComputableGraph.Node> parsePlan(String json) {
        try {
            String cleaned = jsonExtractorUtil.extractJsonBlock(json);
            JsonNode root = objectMapper.readTree(cleaned);
            JsonNode planNode = extractPlanNode(root);
            return objectMapper.convertValue(planNode, new TypeReference<>() {
            });
        } catch (JsonProcessingException e) {
            throw new ProcessingException("Invalid plan JSON from Canary LLM", e);
        } catch (IllegalArgumentException e) {
            throw new ProcessingException("Invalid plan structure from Canary LLM", e);
        }
    }

    private JsonNode extractPlanNode(JsonNode root) {
        if (root == null || root.isNull() || root.isArray()) {
            return root;
        }
        for (String field : List.of("plan", "actions", "nodes", "steps", "workflow", "calls")) {
            JsonNode candidate = root.get(field);
            if (candidate != null && candidate.isArray()) {
                return candidate;
            }
        }
        if (root.has("agentName") || root.has("id")) {
            return objectMapper.valueToTree(List.of(root));
        }
        return root;
    }
}
