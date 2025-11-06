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
 * L3 Агент-Специалист, который генерирует каркас React-компонента
 * для новой фичи.
 */
@Component
@AgentMetadata(level = AgentLevel.L3)
@RequiredArgsConstructor
public class ComponentScaffoldAgent implements ToolAgent {

    private final LlmClient llmClient;
    private final PromptService promptService;
    private final ObjectMapper objectMapper;

    /**
     * {@inheritDoc}
     */
    @Override
    public String getName() {
        return "component-scaffold-agent";
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public String getDescription() {
        return "Генерирует каркас React-компонента (TSX, hook, types, css) на основе User Story.";
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey("user_story") && context.payload().containsKey("dto_code");
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        String userStory = (String) context.payload().get("user_story");
        String dtoCode = (String) context.payload().get("dto_code");

        String promptString = promptService.render("componentScaffoldPrompt", Map.of(
                "user_story", userStory,
                "dto_code", dtoCode != null ? dtoCode : ""
        ));

        // Заменяем несуществующий ADVANCED на VISION как самую мощную доступную модель
        return llmClient.callChat(new Prompt(promptString), ModelCapability.VISION, true)
                .map(tuple -> {
                    try {
                        Map<String, String> generatedFiles = objectMapper.readValue(tuple.getT1(), new TypeReference<>() {
                        });
                        return new AgentResult(
                                getName(),
                                AgentResult.Status.SUCCESS,
                                "Каркас UI-компонента успешно сгенерирован.",
                                Map.of("generated_files", generatedFiles)
                        );
                    } catch (JsonProcessingException e) {
                        throw new RuntimeException("Не удалось распарсить JSON от ComponentScaffoldAgent", e);
                    }
                });
    }
}
