package com.svedentsov.qa.optimization;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.ToolAgent;
import com.svedentsov.qa.shared.exception.ProcessingException;
import com.svedentsov.qa.shared.llm.LlmClient;
import com.svedentsov.qa.shared.llm.ModelCapability;
import com.svedentsov.qa.shared.prompts.PromptService;
import com.svedentsov.qa.shared.util.JsonExtractorUtil;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Map;

@Slf4j
@Component
@RequiredArgsConstructor
public class DataSummarizerAgent implements ToolAgent {

    private final LlmClient llmClient;
    private final PromptService promptService;
    private final ObjectMapper objectMapper;
    private final JsonExtractorUtil jsonExtractorUtil;

    @Override
    public String getName() {
        return "data-summarizer";
    }

    @Override
    public String getDescription() {
        return "Агрегирует сырые JSON-данные в простую структуру для построения графика.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey("data") && context.payload().containsKey("instruction");
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        JsonNode data = toJsonNode(context.payload().get("data"));
        String instruction = (String) context.payload().get("instruction");

        try {
            String dataJson = objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(data);
            return promptService.renderAsync("dataSummarizerPrompt", Map.of(
                            "data_json", dataJson,
                            "instruction", instruction
                    )).flatMap(promptString -> llmClient.callChat(new Prompt(promptString), ModelCapability.BALANCED, true))
                    .map(tuple -> parseLlmResponse(tuple.getT1()))
                    .map(summary -> new AgentResult(
                            getName(),
                            AgentResult.Status.SUCCESS,
                            "Данные успешно агрегированы для визуализации.",
                            Map.of("summarizedData", summary)
                    ));

        } catch (JsonProcessingException e) {
            return Mono.error(new ProcessingException("Ошибка сериализации данных для саммаризации.", e));
        }
    }

    private JsonNode parseLlmResponse(String jsonResponse) {
        try {
            String cleanedJson = jsonExtractorUtil.extractJsonBlock(jsonResponse);
            return objectMapper.readTree(cleanedJson);
        } catch (JsonProcessingException e) {
            throw new ProcessingException("DataSummarizerAgent LLM вернул невалидный JSON.", e);
        }
    }

    private JsonNode toJsonNode(Object value) {
        if (value instanceof JsonNode jsonNode) {
            return jsonNode;
        }
        return objectMapper.valueToTree(value);
    }
}
