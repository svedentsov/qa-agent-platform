package com.svedentsov.qa.scaffolding;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.*;
import com.svedentsov.qa.shared.llm.LlmClient;
import com.svedentsov.qa.shared.llm.ModelCapability;
import com.svedentsov.qa.shared.prompts.PromptService;
import com.svedentsov.qa.shared.util.JsonExtractorUtil;
import lombok.RequiredArgsConstructor;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Map;

@Component
@AgentMetadata(level = AgentLevel.L3, category = AgentCategory.CODE_GENERATION, tags = {"api-contract", "dto", "rest-controller", "spring"})
@RequiredArgsConstructor
public class ApiContractAgent implements ToolAgent {

    private final LlmClient llmClient;
    private final PromptService promptService;
    private final ObjectMapper objectMapper;
    private final JsonExtractorUtil jsonExtractorUtil;

    @Override
    public String getName() {
        return "api-contract";
    }

    @Override
    public String getDescription() {
        return "Генерирует код для DTO и эндпоинта в RestController на основе User Story.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey("user_story");
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        String userStory = (String) context.payload().get("user_story");

        return promptService.renderAsync("apiContractPrompt", Map.of("user_story", userStory))
                .flatMap(promptString -> llmClient.callChat(new Prompt(promptString), ModelCapability.BALANCED, true))
                .map(tuple -> {
                    try {
                        String cleanedJson = jsonExtractorUtil.extractJsonBlock(tuple.getT1());
                        Map<String, Object> generatedCode = objectMapper.readValue(cleanedJson, new TypeReference<>() {
                        });
                        String dtoCode = stringValue(generatedCode, "dtoCode", "dto_code");
                        String controllerCode = stringValue(generatedCode, "controllerCode", "controller_code");
                        return new AgentResult(
                                getName(),
                                AgentResult.Status.SUCCESS,
                                "API-контракт успешно сгенерирован.",
                                Map.of(
                                        "dto_code", dtoCode,
                                        "controller_code", controllerCode
                                )
                        );
                    } catch (JsonProcessingException e) {
                        throw new RuntimeException("Не удалось распарсить JSON от ApiContractAgent", e);
                    }
                });
    }

    private String stringValue(Map<String, Object> values, String primaryKey, String fallbackKey) {
        Object value = values.getOrDefault(primaryKey, values.get(fallbackKey));
        return value == null ? "" : String.valueOf(value);
    }
}
