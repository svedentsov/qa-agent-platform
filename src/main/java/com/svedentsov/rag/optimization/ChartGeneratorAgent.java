package com.svedentsov.rag.optimization;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.rag.agent.AgentContext;
import com.svedentsov.rag.agent.AgentResult;
import com.svedentsov.rag.agent.ToolAgent;
import com.svedentsov.rag.shared.exception.ProcessingException;
import com.svedentsov.rag.shared.llm.LlmClient;
import com.svedentsov.rag.shared.llm.ModelCapability;
import com.svedentsov.rag.shared.prompts.PromptService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Map;

@Slf4j
@Component
@RequiredArgsConstructor
public class ChartGeneratorAgent implements ToolAgent {

    private final LlmClient llmClient;
    private final PromptService promptService;
    private final ObjectMapper objectMapper;

    @Override
    public String getName() {
        return "chart-generator";
    }

    @Override
    public String getDescription() {
        return "Генерирует код диаграммы (Mermaid.js) на основе агрегированных данных.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey("summarizedData") && context.payload().containsKey("chartType");
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        JsonNode summarizedData = (JsonNode) context.payload().get("summarizedData");
        String chartType = (String) context.payload().get("chartType");
        try {
            String dataJson = objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(summarizedData);
            return promptService.renderAsync("chartGeneratorPrompt", Map.of(
                            "chart_type", chartType,
                            "data_json", dataJson
                    )).flatMap(promptString -> llmClient.callChat(new Prompt(promptString), ModelCapability.BALANCED))
                    .map(mermaidCode -> new AgentResult(
                            getName(),
                            AgentResult.Status.SUCCESS,
                            "Код для диаграммы Mermaid.js успешно сгенерирован.",
                            Map.of("visualizationCode", mermaidCode.getT1(), "language", "mermaid")
                    ));
        } catch (JsonProcessingException e) {
            return Mono.error(new ProcessingException("Ошибка сериализации агрегированных данных.", e));
        }
    }
}
