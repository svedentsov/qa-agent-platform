package com.example.ragollama.tms.application.service.agents.support;

/**
 * Перечисление намерений пользователя в чате.
 */
public enum ChatIntent {
    GENERAL("Общий вопрос"),
    SEARCH("Поиск тест-кейсов"),
    STATUS("Статус тест-кейсов"),
    STATISTICS("Статистика проекта"),
    CREATE("Создание тест-кейса"),
    UPDATE("Обновление тест-кейса"),
    DELETE("Удаление тест-кейса"),
    DUPLICATES("Поиск дубликатов"),
    COVERAGE("Покрытие тестами"),
    SUMMARY("Сводка по проекту"),
    PRIORITY("Приоритеты"),
    TAGS("Теги");

    private final String description;

    ChatIntent(String description) {
        this.description = description;
    }

    public String getDescription() {
        return description;
    }
}