package com.svedentsov.qa.prompt.domain.model;

import lombok.Getter;

@Getter
public enum SystemCategory {

    TEST_GENERATION("Генерация тестов", "test-generation", 1,
            "Промпты для генерации тест-кейсов и тест-сценариев"),

    ANALYSIS("Анализ", "analysis", 2,
            "Промпты для анализа тест-кейсов, покрытия и качества"),

    CHAT("Чат", "chat", 3,
            "Промпты для общения с AI-помощником"),

    QUALITY("Качество", "quality", 4,
            "Промпты для оценки качества тестирования"),

    CUSTOM("Пользовательская", "custom", 5,
            "Пользовательские промпты");

    private final String displayName;
    private final String code;
    private final int sortOrder;
    private final String description;

    SystemCategory(String displayName, String code, int sortOrder, String description) {
        this.displayName = displayName;
        this.code = code;
        this.sortOrder = sortOrder;
        this.description = description;
    }
}
