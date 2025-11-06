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
 * L3 Агент-Специалист, который генерирует интеграционные тесты для
 * нового API на основе артефактов, созданных другими агентами.
 */
@Component
@AgentMetadata(level = AgentLevel.L3)
@RequiredArgsConstructor
public class AutoTestGeneratorAgent implements ToolAgent {

    private final LlmClient llmClient;
    private final PromptService promptService;

    /**
     * {@inheritDoc}
     */
    @Override
    public String getName() {
        return "auto-test-generator-agent";
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public String getDescription() {
        return "Генерирует интеграционный тест (WebTestClient) для нового API эндпоинта.";
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey("user_story")
                && context.payload().containsKey("controller_code") // Проверяем наличие ключей от ApiContractAgent
                && context.payload().containsKey("service_code");
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        String userStory = (String) context.payload().get("user_story");
        String dtoCode = (String) context.payload().get("dto_code");
        String controllerCode = (String) context.payload().get("controller_code");
        String serviceCode = (String) context.payload().get("service_code");

        String promptString = promptService.render("autoTestGeneratorPrompt", Map.of(
                "user_story", userStory,
                "dto_code", dtoCode != null ? dtoCode : "",
                "controller_code", controllerCode != null ? controllerCode : "",
                "service_code", serviceCode
        ));

        // Заменяем несуществующий ADVANCED на VISION как самую мощную доступную модель
        return llmClient.callChat(new Prompt(promptString), ModelCapability.VISION)
                .map(tuple -> new AgentResult(
                        getName(),
                        AgentResult.Status.SUCCESS,
                        "Интеграционный тест успешно сгенерирован.",
                        Map.of("test_class_code", tuple.getT1())
                ));
    }
}
