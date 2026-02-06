package com.example.ragollama.agent.analytics.domain;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentOrchestratorService;
import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.agent.ToolAgent;
import com.example.ragollama.agent.analytics.model.CanaryAnalysisReport;
import com.example.ragollama.agent.orchestration.model.ComputableGraph;
import com.example.ragollama.shared.exception.ProcessingException;
import com.example.ragollama.shared.llm.LlmClient;
import com.example.ragollama.shared.llm.ModelCapability;
import com.example.ragollama.shared.prompts.PromptService;
import com.example.ragollama.shared.util.JsonExtractorUtil;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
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
        return context.payload().get("canaryReport") instanceof CanaryAnalysisReport &&
                context.payload().containsKey("decisionPolicy");
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        CanaryAnalysisReport report = (CanaryAnalysisReport) context.payload().get("canaryReport");
        String policy = (String) context.payload().get("decisionPolicy");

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
                    return orchestratorService.invokeGraph(new ComputableGraph(plan), new AgentContext(Map.of()))
                            .map(results -> new AgentResult(
                                    getName(),
                                    AgentResult.Status.SUCCESS,
                                    "Canary decision orchestrated and plan initiated.",
                                    Map.of("executedPlan", results)
                            ));
                });
    }

    private List<ComputableGraph.Node> parsePlan(String json) {
        try {
            String cleaned = jsonExtractorUtil.extractJsonBlock(json);
            return objectMapper.readValue(cleaned, new TypeReference<>() {});
        } catch (JsonProcessingException e) {
            throw new ProcessingException("Invalid plan JSON from Canary LLM", e);
        }
    }
}
