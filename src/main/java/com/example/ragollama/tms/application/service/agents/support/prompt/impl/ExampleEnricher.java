package com.example.ragollama.tms.application.service.agents.support.prompt.impl;

import com.example.ragollama.tms.application.service.agents.support.prompt.AbstractPromptEnricher;
import com.example.ragollama.tms.application.service.agents.support.prompt.EnrichmentContext;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

/**
 * Обогатитель промпта примерами (Few-shot learning).
 * <p>
 * Добавляет в промпт релевантные примеры для улучшения качества ответа:
 * - Примеры успешных ответов
 * - Примеры форматов вывода
 * - Примеры для подсказки стиля ответа
 */
@Slf4j
@Component
public class ExampleEnricher extends AbstractPromptEnricher {

    // Карта примеров по типам операций
    // В реальной реализации эти примеры могут загружаться из базы данных или конфигурации
    private static final String GENERATION_EXAMPLE = """
            ### Пример успешной генерации тест-кейса

            **Входные данные:**
            - Функция: "Расчет скидки"
            - Входные параметры: сумма покупки (decimal), размер скидки (percentage)
            - Ожидаемый результат: сумма со скидкой

            **Сгенерированный тест-кейс:**
            | Поле | Значение |
            |------|----------|
            | Название | TC_001_DiscountCalculation_Standard |
            | Предусловия | Пользователь авторизован, корзина пуста |
            | Шаг 1 | Добавить товар стоимостью 1000.00 |
            | Шаг 2 | Применить скидку 10% |
            | Ожидаемый результат | Итоговая сумма 900.00 |
            """;

    private static final String ANALYSIS_EXAMPLE = """
            ### Пример анализа

            **Входные данные:**
            - Тест-кейс А: "Проверка авторизации с корректным паролем"
            - Тест-кейс Б: "Проверка входа с неверным паролем"

            **Результат анализа:**
            - Схожесть: 75% (одинаковый контекст авторизации, разные условия)
            - Рекомендация: Можно объединить в один параметризованный тест
            """;

    private static final String REVIEW_EXAMPLE = """
            ### Пример ревью

            **Оцениваемый тест-кейс:**
            Название: "Тест 1"
            Описание: "Проверка работы"

            **Результат ревью:**
            | Критерий | Оценка | Комментарий |
            |----------|--------|------------|
            | Полнота | 3/5 | Отсутствуют граничные условия |
            | Ясность | 5/5 | Хорошо структурирован |
            | Повторяемость | 4/5 | Есть небольшие неоднозначности |
            
            **Итог:** Требует доработки
            **Рекомендации:**
            1. Добавить тест-кейсы для граничных значений
            2. Уточнить предусловия
            """;

    @Override
    public int getPriority() {
        return EXAMPLE_PRIORITY;
    }

    @Override
    public boolean canEnrich(EnrichmentContext context) {
        return requiresExamples(context);
    }

    @Override
    public Mono<String> enrich(String prompt, EnrichmentContext context) {
        if (!canEnrich(context)) {
            return Mono.just(prompt);
        }

        // Определяем тип примера на основе операции
        String example = getExampleForOperation(context);
        
        if (example == null || example.isBlank()) {
            return Mono.just(prompt);
        }

        StringBuilder enrichment = new StringBuilder();
        enrichment.append("\n\n## Примеры для справки\n");
        enrichment.append(example);
        
        // Добавляем инструкцию по использованию примеров
        enrichment.append("\n### Инструкция\n");
        enrichment.append("- Используй эти примеры как образец структуры и стиля ответа\n");
        enrichment.append("- Адаптируй формат под конкретную задачу\n");
        enrichment.append("- Не копируй примеры напрямую, используй их как руководство\n");

        log.debug("Enriching prompt with examples for operation: {}", context.getOperationType());

        return Mono.just(prompt + enrichment);
    }

    /**
     * Возвращает пример на основе типа операции.
     */
    private String getExampleForOperation(EnrichmentContext context) {
        if (context == null) {
            return null;
        }

        // Пробуем определить по типу операции
        if (context.getOperationType() != null) {
            return switch (context.getOperationType()) {
                case GENERATION -> GENERATION_EXAMPLE;
                case ANALYSIS -> ANALYSIS_EXAMPLE;
                case REVIEW -> REVIEW_EXAMPLE;
                default -> getExampleForSkill(context.getSkillName());
            };
        }

        // Пробуем определить по названию скилла
        return getExampleForSkill(context.getSkillName());
    }

    /**
     * Возвращает пример на основе названия скилла.
     */
    private String getExampleForSkill(String skillName) {
        if (skillName == null) {
            return null;
        }

        // Проверяем по ключевым словам в названии скилла
        String lowerSkill = skillName.toLowerCase();

        if (lowerSkill.contains("generation") || lowerSkill.contains("design")) {
            return GENERATION_EXAMPLE;
        }

        if (lowerSkill.contains("similarity") || lowerSkill.contains("analysis")) {
            return ANALYSIS_EXAMPLE;
        }

        if (lowerSkill.contains("review") || lowerSkill.contains("quality")) {
            return REVIEW_EXAMPLE;
        }

        // По умолчанию возвращаем пример генерации
        return GENERATION_EXAMPLE;
    }
}
