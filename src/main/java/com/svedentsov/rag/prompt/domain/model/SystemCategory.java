package com.svedentsov.rag.prompt.domain.model;

import lombok.Getter;

/**
 * Системные категории промптов.
 * Предустановленные категории, доступные всем пользователям.
 */
@Getter
public enum SystemCategory {
    
    TEST_GENERATION("Генерация тестов", "test-generation", "🧪", "#4CAF50", 1,
            "Промпты для генерации тест-кейсов и тест-сценариев"),
    
    ANALYSIS("Анализ", "analysis", "📊", "#2196F3", 2,
            "Промпты для анализа тест-кейсов, покрытия и качества"),
    
    CHAT("Чат", "chat", "💬", "#FF9800", 3,
            "Промпты для общения с AI-помощником"),
    
    QUALITY("Качество", "quality", "✅", "#9C27B0", 4,
            "Промпты для оценки качества тестирования"),
    
    CUSTOM("Пользовательская", "custom", "⭐", "#607D8B", 5,
            "Пользовательские промпты");

    private final String displayName;
    private final String code;
    private final String icon;
    private final String color;
    private final int sortOrder;
    private final String description;

    SystemCategory(String displayName, String code, String icon, String color, int sortOrder, String description) {
        this.displayName = displayName;
        this.code = code;
        this.icon = icon;
        this.color = color;
        this.sortOrder = sortOrder;
        this.description = description;
    }
}