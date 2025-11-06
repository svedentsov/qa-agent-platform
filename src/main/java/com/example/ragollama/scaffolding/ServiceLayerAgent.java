package com.example.ragollama.scaffolding;

import com.example.ragollama.agent.*;
import com.example.ragollama.shared.llm.LlmClient;
import com.example.ragollama.shared.llm.ModelCapability;
import com.example.ragollama.shared.prompts.PromptService;
import lombok.RequiredArgsConstructor;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Map;

/**
 * L3 Агент-Специалист, отвечающий за генерацию кода для сервисного слоя
 * на основе пользовательской истории.
 */
@Component
@AgentMetadata(level = AgentLevel.L3)
@RequiredArgsConstructor
public class ServiceLayerAgent implements ToolAgent {

    private final LlmClient llmClient;
    private final PromptService promptService;

    @Override
    public String getName() {
        return "service-layer-agent";
    }

    @Override
    public String getDescription() {
        return "Генерирует код для метода в @Service на основе User Story.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        // Этот агент также может использовать код, сгенерированный предыдущим агентом, для большей точности
        return context.payload().containsKey("user_story") && context.payload().containsKey("api_contract");
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        String userStory = (String) context.payload().get("user_story");
        Map<String, String> apiContract = (Map<String, String>) context.payload().get("api_contract");

        String promptString = promptService.render("serviceLayerPrompt", Map.of(
                "user_story", userStory,
                "dto_code", apiContract.getOrDefault("dto_code", ""),
                "controller_code", apiContract.getOrDefault("controller_code", "")
        ));

        return llmClient.callChat(new Prompt(promptString), ModelCapability.BALANCED)
                .map(tuple -> new AgentResult(
                        getName(),
                        AgentResult.Status.SUCCESS,
                        "Код сервисного слоя успешно сгенерирован.",
                        Map.of("service_code", tuple.getT1())
                ));
    }
}
