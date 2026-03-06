package com.example.ragollama.tms.application.service.agents.skills;

import com.example.ragollama.tms.application.service.agents.support.ChatIntent;
import com.example.ragollama.tms.application.service.agents.tools.AgentTool;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Map;
import java.util.Set;

/**
 * Skill для классификации интента сообщения в чате.
 * <p>
 * Выделен из ChatSkill для уменьшения размера и повышения переиспользуемости.
 * <p>
 * Использует существующий {@link ChatIntent} enum из пакета support.
 */
@Slf4j
@Component
public class ChatIntentClassificationSkill implements AgentSkill<ChatIntentClassificationSkill.Input, ChatIntentClassificationSkill.Result> {

    public static final String NAME = "chat-intent-classification";

    @Override
    public String getName() {
        return NAME;
    }

    @Override
    public String getDescription() {
        return "Классифицирует интент сообщения пользователя в чате";
    }

    @Override
    public Set<String> getRequiredTools() {
        // Не требует внешних инструментов - использует только правила
        return Set.of();
    }

    @Override
    public Mono<Result> execute(Input input, Map<String, AgentTool<?, ?>> tools) {
        String message = input.message();
        
        if (message == null || message.isBlank()) {
            return Mono.just(Result.of(ChatIntent.GENERAL, "Пустое сообщение"));
        }

        String lowerMessage = message.toLowerCase();
        ChatIntent intent = classifyIntent(lowerMessage);
        String reasoning = buildReasoning(lowerMessage, intent);

        log.debug("Classified intent: {} for message: {}", intent, message.substring(0, Math.min(50, message.length())));
        
        return Mono.just(Result.of(intent, reasoning));
    }

    /**
     * Классифицирует интент на основе ключевых слов.
     */
    private ChatIntent classifyIntent(String lowerMessage) {
        // Поиск
        if (containsAny(lowerMessage, "найди", "найти", "поиск", "search", "find", "где", "покажи тест")) {
            return ChatIntent.SEARCH;
        }

        // Статус
        if (containsAny(lowerMessage, "статус", "состояние", "status", "сколько активных", "сколько черновиков")) {
            return ChatIntent.STATUS;
        }

        // Статистика
        if (containsAny(lowerMessage, "статистик", "статистика", "statistics", "stats", "общее количество", "всего тестов")) {
            return ChatIntent.STATISTICS;
        }

        // Создание
        if (containsAny(lowerMessage, "создай", "создать", "добавь", "добавить", "create", "new test", "новый тест")) {
            return ChatIntent.CREATE;
        }

        // Обновление
        if (containsAny(lowerMessage, "обнови", "обновить", "измени", "изменить", "update", "edit", "редактир")) {
            return ChatIntent.UPDATE;
        }

        // Удаление
        if (containsAny(lowerMessage, "удали", "удалить", "delete", "remove")) {
            return ChatIntent.DELETE;
        }

        // Дубликаты
        if (containsAny(lowerMessage, "дубликат", "дубли", "повтор", "duplicate", "похожие")) {
            return ChatIntent.DUPLICATES;
        }

        // Покрытие
        if (containsAny(lowerMessage, "покрытие", "coverage", "покрыто", "covered")) {
            return ChatIntent.COVERAGE;
        }

        // Сводка
        if (containsAny(lowerMessage, "сводк", "сводка", "summary", "обзор", "обзор проекта")) {
            return ChatIntent.SUMMARY;
        }

        // Приоритеты
        if (containsAny(lowerMessage, "приоритет", "priority", "критичн", "важн")) {
            return ChatIntent.PRIORITY;
        }

        // Теги
        if (containsAny(lowerMessage, "тег", "tag", "метк", "label")) {
            return ChatIntent.TAGS;
        }

        return ChatIntent.GENERAL;
    }

    /**
     * Проверяет наличие любого ключевого слова в тексте.
     */
    private boolean containsAny(String text, String... keywords) {
        for (String keyword : keywords) {
            if (text.contains(keyword)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Строит строку рассуждения для отладки.
     */
    private String buildReasoning(String lowerMessage, ChatIntent intent) {
        return " классифицировано как " + intent.name() + " на основе ключевых слов";
    }

    // ==================== Input/Output ====================

    /**
     * Входные данные для классификации.
     */
    public record Input(String message) {
    }

    /**
     * Результат классификации.
     */
    public record Result(ChatIntent intent, String reasoning) {
        
        public static Result of(ChatIntent intent, String reasoning) {
            return new Result(intent, reasoning);
        }
    }
}
