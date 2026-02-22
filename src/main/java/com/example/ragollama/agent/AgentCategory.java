package com.example.ragollama.agent;

/**
 * Категории AI-агентов по доменам ответственности.
 */
public enum AgentCategory {
    
    SECURITY("Безопасность", "Защита, уязвимости, RBAC, SAST/DAST", "#ef4444", "shield"),
    TESTING("Тестирование", "Генерация и анализ тестов, test cases", "#8b5cf6", "flask"),
    CODE_GENERATION("Генерация кода", "Скаффолдинг, DTO, API контракты", "#3b82f6", "code"),
    ANALYTICS("Аналитика", "Метрики, тренды, impact analysis", "#f59e0b", "chart"),
    ARCHITECTURE("Архитектура", "Consistency, health, рефакторинг", "#10b981", "git-branch"),
    COMPLIANCE("Комплаенс", "GDPR, лицензии, нормативы", "#ec4899", "scale"),
    DATA("Данные", "Генерация, маскирование, контракты", "#06b6d4", "database"),
    KNOWLEDGE("Знания", "RAG, база знаний, графы", "#84cc16", "book-open"),
    PERFORMANCE("Производительность", "Боттлнеки, прогнозы, оптимизация", "#f97316", "zap"),
    UX_UI("UX/UI", "Доступность, эвристики, симуляция", "#a855f7", "layout"),
    INFRASTRUCTURE("Инфраструктура", "CI/CD, деплой, мониторинг", "#64748b", "server"),
    INTEGRATIONS("Интеграции", "Jira, Confluence, Git", "#0ea5e9", "link"),
    INCIDENT_RESPONSE("Реагирование", "Инциденты, root cause", "#dc2626", "alert-triangle"),
    STRATEGY("Стратегия", "ROI, планирование, инициативы", "#7c3aed", "target"),
    EXECUTIVE("Управление", "Губернаторы, оркестраторы, координация", "#1e40af", "crown"),
    XAI("Объяснимость", "Explainable AI, трассировка, copilot", "#14b8a6", "help-circle");

    private final String displayName;
    private final String description;
    private final String color;
    private final String icon;

    AgentCategory(String displayName, String description, String color, String icon) {
        this.displayName = displayName;
        this.description = description;
        this.color = color;
        this.icon = icon;
    }

    public String getDisplayName() {
        return displayName;
    }

    public String getDescription() {
        return description;
    }

    public String getColor() {
        return color;
    }

    public String getIcon() {
        return icon;
    }
}