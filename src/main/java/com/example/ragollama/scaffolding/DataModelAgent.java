package com.example.ragollama.scaffolding;

import com.example.ragollama.agent.*;
import com.example.ragollama.shared.llm.LlmClient;
import com.example.ragollama.shared.llm.ModelCapability;
import com.example.ragollama.shared.prompts.PromptService;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Map;

/**
 * L3 Агент-Специалист, отвечающий за генерацию кода для модели данных
 * и соответствующей SQL-миграции.
 */
@Component
@AgentMetadata(level = AgentLevel.L3)
@RequiredArgsConstructor
public class DataModelAgent implements ToolAgent {

    private final LlmClient llmClient;
    private final PromptService promptService;
    private final ObjectMapper objectMapper;

    @Override
    public String getName() {
        return "data-model-agent";
    }

    @Override
    public String getDescription() {
        return "Генерирует код для R2DBC Entity и SQL-миграцию Flyway на основе User Story.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey("user_story");
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        String userStory = (String) context.payload().get("user_story");
        // В реальном сценарии мы бы передали и существующий код сущности для модификации
        String promptString = promptService.render("dataModelPrompt", Map.of("user_story", userStory));

        return llmClient.callChat(new Prompt(promptString), ModelCapability.BALANCED, true)
                .map(tuple -> {
                    try {
                        Map<String, String> generatedCode = objectMapper.readValue(tuple.getT1(), Map.class);
                        return new AgentResult(
                                getName(),
                                AgentResult.Status.SUCCESS,
                                "Модель данных и миграция успешно сгенерированы.",
                                Map.of(
                                        "entity_code", generatedCode.get("entityCode"),
                                        "migration_sql", generatedCode.get("migrationSql")
                                )
                        );
                    } catch (JsonProcessingException e) {
                        throw new RuntimeException("Не удалось распарсить JSON от DataModelAgent", e);
                    }
                });
    }
}
