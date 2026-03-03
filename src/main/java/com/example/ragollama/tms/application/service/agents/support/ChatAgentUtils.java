package com.example.ragollama.tms.application.service.agents.support;

import java.util.Arrays;
import java.util.List;
import java.util.Set;

/**
 * Утилитный класс для чат-агентов.
 * Содержит общие методы для классификации намерений и работы с текстом.
 */
public final class ChatAgentUtils {

    private ChatAgentUtils() {
        // Utility class
    }

    // ==================== Text Matching ====================

    /**
     * Проверяет, содержит ли текст любое из ключевых слов.
     *
     * @param text     текст для проверки
     * @param keywords ключевые слова
     * @return true, если найдено совпадение
     */
    public static boolean containsAny(String text, String... keywords) {
        if (text == null || keywords == null) {
            return false;
        }
        String lowerText = text.toLowerCase();
        for (String keyword : keywords) {
            if (keyword != null && lowerText.contains(keyword.toLowerCase())) {
                return true;
            }
        }
        return false;
    }

    /**
     * Проверяет, содержит ли текст любое из ключевых слов (список).
     */
    public static boolean containsAny(String text, List<String> keywords) {
        if (keywords == null) {
            return false;
        }
        return containsAny(text, keywords.toArray(new String[0]));
    }

    /**
     * Проверяет, содержит ли текст все ключевые слова.
     */
    public static boolean containsAll(String text, String... keywords) {
        if (text == null || keywords == null) {
            return false;
        }
        String lowerText = text.toLowerCase();
        for (String keyword : keywords) {
            if (keyword != null && !lowerText.contains(keyword.toLowerCase())) {
                return false;
            }
        }
        return true;
    }

    // ==================== Intent Classification ====================

    /**
     * Классифицирует намерение пользователя на основе сообщения.
     *
     * @param message сообщение пользователя
     * @return классифицированное намерение
     */
    public static ChatIntent classifyIntent(String message) {
        if (message == null || message.isEmpty()) {
            return ChatIntent.GENERAL;
        }

        String lowerMessage = message.toLowerCase();

        if (containsAny(lowerMessage, "найди", "find", "покажи", "show", "search", "поиск")) {
            return ChatIntent.SEARCH;
        }
        if (containsAny(lowerMessage, "статус", "status", "состояние", "state")) {
            return ChatIntent.STATUS;
        }
        if (containsAny(lowerMessage, "сколько", "how many", "статистика", "statistics", "количество", "count")) {
            return ChatIntent.STATISTICS;
        }
        if (containsAny(lowerMessage, "создай", "create", "добавь", "add", "new", "новый")) {
            return ChatIntent.CREATE;
        }
        if (containsAny(lowerMessage, "обнови", "update", "измени", "change", "modify", "edit")) {
            return ChatIntent.UPDATE;
        }
        if (containsAny(lowerMessage, "удали", "delete", "remove")) {
            return ChatIntent.DELETE;
        }
        if (containsAny(lowerMessage, "дубликат", "duplicate", "повтор")) {
            return ChatIntent.DUPLICATES;
        }
        if (containsAny(lowerMessage, "покрытие", "coverage")) {
            return ChatIntent.COVERAGE;
        }
        if (containsAny(lowerMessage, "сводка", "summary", "обзор", "overview", "отчет", "report")) {
            return ChatIntent.SUMMARY;
        }
        if (containsAny(lowerMessage, "приоритет", "priority", "важность", "importance")) {
            return ChatIntent.PRIORITY;
        }
        if (containsAny(lowerMessage, "тег", "tag", "метка", "label")) {
            return ChatIntent.TAGS;
        }

        return ChatIntent.GENERAL;
    }

    /**
     * Определяет тему вопроса для AI-ассистента.
     *
     * @param question вопрос пользователя
     * @return идентификатор темы
     */
    public static String identifyTopic(String question) {
        if (question == null) {
            return "general";
        }

        String lowerQuestion = question.toLowerCase();

        if (containsAny(lowerQuestion, "run", "execute", "execution", "запуск", "выполнение")) {
            return "test-execution";
        }
        if (containsAny(lowerQuestion, "jira", "интеграция", "integration", "sync", "синхронизация")) {
            return "jira-integration";
        }
        if (containsAny(lowerQuestion, "create", "создать", "new test", "новый тест", "generation", "генерация")) {
            return "test-case-creation";
        }
        if (containsAny(lowerQuestion, "plan", "план", "test plan", "тест-план")) {
            return "test-plan";
        }
        if (containsAny(lowerQuestion, "ai", "artificial", "generate", "smart", "умный", "ии")) {
            return "ai-features";
        }
        if (containsAny(lowerQuestion, "filter", "search", "find", "фильтр", "поиск", "найти")) {
            return "filtering";
        }
        if (containsAny(lowerQuestion, "report", "отчет", "analytics", "аналитика", "statistics", "статистика")) {
            return "reports";
        }
        if (containsAny(lowerQuestion, "best practice", "recommend", "совет", "рекомендация", "how to", "как")) {
            return "best-practices";
        }

        return "general";
    }

    // ==================== Keyword Extraction ====================

    private static final Set<String> STOP_WORDS = Set.of(
            "найди", "покажи", "find", "show", "все", "all",
            "тест", "test", "кейсы", "cases", "где", "where",
            "которые", "which", "with", "с", "the", "a", "an",
            "и", "в", "на", "по", "для", "от", "из"
    );

    /**
     * Извлекает ключевые слова из сообщения, исключая стоп-слова.
     *
     * @param message сообщение
     * @return список ключевых слов
     */
    public static List<String> extractKeywords(String message) {
        if (message == null || message.isEmpty()) {
            return List.of();
        }

        return Arrays.stream(message.toLowerCase().split("[\\s,.;!?]+"))
                .filter(word -> word.length() > 2)
                .filter(word -> !STOP_WORDS.contains(word))
                .distinct()
                .toList();
    }

    // ==================== Language Detection ====================

    /**
     * Определяет, является ли язык русским.
     */
    public static boolean isRussian(String language) {
        return "ru".equals(language);
    }

    /**
     * Получает локализованное сообщение.
     */
    public static String localized(boolean isRu, String ruText, String enText) {
        return isRu ? ruText : enText;
    }
}