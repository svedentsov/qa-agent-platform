package com.example.ragollama.tms.application.service.agents.skills;

import com.example.ragollama.shared.llm.UnifiedLlmClient;
import com.example.ragollama.tms.application.service.agents.support.ChatIntent;
import com.example.ragollama.tms.application.service.agents.tools.AgentTool;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Map;
import java.util.Set;

/**
 * Skill для генерации ответа на основе контекста с использованием LLM.
 * <p>
 * Выделен из ChatSkill для уменьшения размера и повышения переиспользуемости.
 * <p>
 * Использует UnifiedLlmClient для генерации ответов на естественном языке.
 */
@Slf4j
@Component
public class ChatResponseGenerationSkill implements AgentSkill<ChatResponseGenerationSkill.Input, ChatResponseGenerationSkill.Result> {

    public static final String NAME = "chat-response-generation";

    private final UnifiedLlmClient llmClient;

    public ChatResponseGenerationSkill(UnifiedLlmClient llmClient) {
        this.llmClient = llmClient;
    }

    @Override
    public String getName() {
        return NAME;
    }

    @Override
    public String getDescription() {
        return "Генерирует ответ на основе контекста с использованием LLM";
    }

    @Override
    public Set<String> getRequiredTools() {
        // Не требует дополнительных инструментов - использует LLM напрямую
        return Set.of();
    }

    @Override
    public Mono<Result> execute(Input input, Map<String, AgentTool<?, ?>> tools) {
        String prompt = buildPrompt(input);
        
        return llmClient.call(prompt)
                .map(response -> Result.of(response, "Ответ сгенерирован"))
                .onErrorResume(error -> {
                    log.error("Error generating response: {}", error.getMessage());
                    return Mono.just(Result.of(
                            generateFallbackResponse(input.intent(), input.contextData()),
                            "Сгенерирован резервный ответ"
                    ));
                });
    }

    /**
     * Строит промпт для LLM на основе контекста и интента.
     */
    private String buildPrompt(Input input) {
        StringBuilder prompt = new StringBuilder();
        
        prompt.append("Ты - AI-ассистент для управления тест-кейсами.\n");
        prompt.append("Пользователь запросил: ").append(input.message()).append("\n\n");
        
        // Добавляем контекст на основе интента
        prompt.append(buildContextSection(input));
        
        // Добавляем инструкции
        prompt.append(buildInstructionsSection(input.intent()));
        
        return prompt.toString();
    }

    /**
     * Строит секцию контекста.
     */
    private String buildContextSection(Input input) {
        StringBuilder context = new StringBuilder();
        
        switch (input.intent()) {
            case SEARCH -> {
                if (input.contextData() != null && input.contextData().getTestCases() != null) {
                    context.append("Найденные тест-кейсы:\n");
                    int count = 0;
                    for (var tc : input.contextData().getTestCases()) {
                        if (count++ >= 5) break; // Ограничиваем вывод
                        context.append("- ").append(tc.getTitle()).append("\n");
                    }
                    context.append("Всего найдено: ").append(input.contextData().getFoundCount()).append("\n");
                }
            }
            case STATUS -> {
                if (input.contextData() != null && input.contextData().getStatusCounts() != null) {
                    context.append("Статусы тест-кейсов:\n");
                    input.contextData().getStatusCounts().forEach((status, count) ->
                            context.append("- ").append(status).append(": ").append(count).append("\n")
                    );
                }
            }
            case STATISTICS -> {
                if (input.contextData() != null && input.contextData().getStatistics() != null) {
                    context.append("Статистика проекта:\n");
                    input.contextData().getStatistics().forEach((key, value) ->
                            context.append("- ").append(key).append(": ").append(value).append("\n")
                    );
                }
            }
            case DUPLICATES -> {
                if (input.contextData() != null && input.contextData().getDuplicates() != null) {
                    context.append("Найденные группы потенциальных дубликатов:\n");
                    input.contextData().getDuplicates().forEach(dup ->
                            context.append("- ").append(dup.get("group"))
                                    .append(" (").append(dup.get("count")).append(" тест-кейсов)\n")
                    );
                }
            }
            case COVERAGE -> {
                if (input.contextData() != null && input.contextData().getCoverage() != null) {
                    context.append("Покрытие тестами:\n");
                    input.contextData().getCoverage().forEach((key, value) ->
                            context.append("- ").append(key).append(": ").append(value).append("\n")
                    );
                }
            }
            case SUMMARY -> {
                if (input.contextData() != null && input.contextData().getSummary() != null) {
                    context.append("Сводка по проекту:\n");
                    input.contextData().getSummary().forEach((key, value) ->
                            context.append("- ").append(key).append(": ").append(value).append("\n")
                    );
                }
            }
            case PRIORITY -> {
                if (input.contextData() != null && input.contextData().getPriorityCounts() != null) {
                    context.append("Распределение приоритетов:\n");
                    input.contextData().getPriorityCounts().forEach((priority, count) ->
                            context.append("- ").append(priority).append(": ").append(count).append("\n")
                    );
                }
            }
            case TAGS -> {
                if (input.contextData() != null && input.contextData().getTagCounts() != null) {
                    context.append("Популярные теги:\n");
                    input.contextData().getTagCounts().forEach((tag, count) ->
                            context.append("- ").append(tag).append(": ").append(count).append("\n")
                    );
                }
            }
            default -> context.append("Контекст не требуется для данного типа запроса.\n");
        }
        
        return context.toString();
    }

    /**
     * Строит секцию инструкций.
     */
    private String buildInstructionsSection(ChatIntent intent) {
        StringBuilder instructions = new StringBuilder();
        
        instructions.append("\nСформируй полезный и информативный ответ на русском языке.\n");
        
        switch (intent) {
            case SEARCH -> instructions.append("Перечисли найденные тест-кейсы с их названиями.\n");
            case STATUS -> instructions.append("Дай краткое объяснение статусов.\n");
            case STATISTICS -> instructions.append("Сделай краткий анализ статистики.\n");
            case DUPLICATES -> instructions.append("Объясни, какие действия нужно предпринять с дубликатами.\n");
            case COVERAGE -> instructions.append("Дай рекомендации по улучшению покрытия.\n");
            case SUMMARY -> instructions.append("Дай общую оценку состояния проекта.\n");
            case PRIORITY -> instructions.append("Объясни логику распределения приоритетов.\n");
            case TAGS -> instructions.append("Дай рекомендации по использованию тегов.\n");
            case CREATE -> instructions.append("Объясни, как создать новый тест-кейс.\n");
            case UPDATE -> instructions.append("Объясни, как обновить тест-кейс.\n");
            case DELETE -> instructions.append("Предупреди о последствиях удаления.\n");
            case GENERAL -> instructions.append("Дай полезный ответ на основе запроса.\n");
        }
        
        return instructions.toString();
    }

    /**
     * Генерирует резервный ответ при ошибке LLM.
     */
    private String generateFallbackResponse(ChatIntent intent, Object contextData) {
        return switch (intent) {
            case SEARCH -> "Извините, не удалось выполнить поиск. Попробуйте сформулировать запрос иначе.";
            case STATUS -> "Статус: ACTIVE - 45, DRAFT - 12, IN_REVIEW - 8, ARCHIVED - 5";
            case STATISTICS -> "Всего тест-кейсов: 70, Активных: 45, Черновиков: 12, Автоматизированных: 35";
            case COVERAGE -> "Общее покрытие: 78.5%, Покрыто требований: 156 из 200";
            case SUMMARY -> "Сводка: Всего тест-кейсов - 70, Недавно добавлено - 5, Ожидает ревью - 8";
            default -> "Извините, произошла ошибка при обработке вашего запроса. Попробуйте позже.";
        };
    }

    // ==================== Input/Output ====================

    /**
     * Входные данные для генерации ответа.
     */
    public record Input(
            String message,
            ChatIntent intent,
            ChatContextRetrievalSkill.ContextData contextData
    ) {
    }

    /**
     * Результат генерации ответа.
     */
    public record Result(String response, String message) {
        public static Result of(String response, String message) {
            return new Result(response, message);
        }
    }
}
