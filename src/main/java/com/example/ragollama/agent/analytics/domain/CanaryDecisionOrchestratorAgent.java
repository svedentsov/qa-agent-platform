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
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Map;

/**
 * AI-агент, который принимает отчет о канареечном анализе и политику,
 * а затем генерирует и выполняет план действий.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class CanaryDecisionOrchestratorAgent implements ToolAgent {

    private final AgentOrchestratorService orchestratorService;
    private final LlmClient llmClient;
    private final PromptService promptService;
    private final ObjectMapper objectMapper;
    private final JsonExtractorUtil jsonExtractorUtil;

    /**
     * {@inheritDoc}
     */
    @Override
    public String getName() {
        return "canary-decision-orchestrator";
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public String getDescription() {
        return "Принимает отчет о канареечном анализе и политику, а затем генерирует и выполняет план действий.";
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().get("canaryReport") instanceof CanaryAnalysisReport &&
                context.payload().containsKey("decisionPolicy");
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        CanaryAnalysisReport report = (CanaryAnalysisReport) context.payload().get("canaryReport");
        String policy = (String) context.payload().get("decisionPolicy");
        try {
            String reportJson = objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(report);
            return promptService.renderAsync("canaryDecisionMakerPrompt", Map.of(
                            "canary_report_json", reportJson,
                            "decision_policy", policy
                    )).flatMap(promptString -> llmClient.callChat(new Prompt(promptString), ModelCapability.BALANCED, true))
                    .flatMap(tuple -> {
                        List<ComputableGraph.Node> plan = parsePlan(tuple.getT1());
                        if (plan.isEmpty()) {
                            return Mono.just(new AgentResult(getName(), AgentResult.Status.SUCCESS, "Действий не требуется, продолжаем наблюдение.", Map.of()));
                        }
                        log.info("Запуск сгенерированного Canary-плана с {} шагами.", plan.size());
                        ComputableGraph graph = new ComputableGraph(plan);
                        return orchestratorService.invokeGraph(graph, new AgentContext(Map.of()))
                                .map(results -> {
                                    String summary = "Оркестрация решения по canary-развертыванию завершена. План запущен.";
                                    return new AgentResult(getName(), AgentResult.Status.SUCCESS, summary, Map.of("executedPlan", results));
                                });
                    });
        } catch (JsonProcessingException e) {
            return Mono.error(new ProcessingException("Ошибка сериализации отчета для оркестратора", e));
        }
    }

    private List<ComputableGraph.Node> parsePlan(String jsonResponse) {
        try {
            String cleanedJson = jsonExtractorUtil.extractJsonBlock(jsonResponse);
            return objectMapper.readValue(cleanedJson, new TypeReference<List<ComputableGraph.Node>>() {
            });
        } catch (JsonProcessingException e) {
            log.error("Не удалось распарсить JSON-план от Canary Orchestrator LLM: {}", jsonResponse, e);
            throw new ProcessingException("Canary Orchestrator LLM вернул невалидный JSON-план.", e);
        }
    }
}
