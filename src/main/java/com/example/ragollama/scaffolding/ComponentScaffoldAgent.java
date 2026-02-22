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

@Component
@AgentMetadata(level = AgentLevel.L3, category = AgentCategory.CODE_GENERATION, tags = {"react", "scaffold", "tsx", "frontend"})
@RequiredArgsConstructor
public class ComponentScaffoldAgent implements ToolAgent {

    private final LlmClient llmClient;
    private final PromptService promptService;
    private final ObjectMapper objectMapper;

    @Override
    public String getName() {
        return "component-scaffold";
    }

    @Override
    public String getDescription() {
        return "Генерирует каркас React-компонента (TSX, hook, types, css) на основе User Story.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey("user_story") && context.payload().containsKey("dto_code");
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        String userStory = (String) context.payload().get("user_story");
        String dtoCode = (String) context.payload().get("dto_code");

        return promptService.renderAsync("componentScaffoldPrompt", Map.of(
                        "user_story", userStory,
                        "dto_code", dtoCode != null ? dtoCode : ""
                )).flatMap(promptString -> llmClient.callChat(new Prompt(promptString), ModelCapability.VISION, true))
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
