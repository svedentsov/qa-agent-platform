package com.example.ragollama.scaffolding;

import com.example.ragollama.agent.*;
import com.example.ragollama.shared.llm.LlmClient;
import com.example.ragollama.shared.llm.ModelCapability;
import com.example.ragollama.shared.prompts.PromptService;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Map;

/**
 * L3 Агент-Специалист, отвечающий за генерацию API-контракта
 * (контроллер и DTO) на основе пользовательской истории.
 */
@Component
@AgentMetadata(level = AgentLevel.L3)
@RequiredArgsConstructor
public class ApiContractAgent implements ToolAgent {

    private final LlmClient llmClient;
    private final PromptService promptService;
    private final ObjectMapper objectMapper;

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
                        Map<String, String> generatedCode = objectMapper.readValue(tuple.getT1(), new TypeReference<>() {
                        });
                        return new AgentResult(
                                getName(),
                                AgentResult.Status.SUCCESS,
                                "API-контракт успешно сгенерирован.",
                                Map.of(
                                        "dto_code", generatedCode.get("dtoCode"),
                                        "controller_code", generatedCode.get("controllerCode")
                                )
                        );
                    } catch (JsonProcessingException e) {
                        throw new RuntimeException("Не удалось распарсить JSON от ApiContractAgent", e);
                    }
                });
    }
}
