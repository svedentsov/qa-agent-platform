package com.example.ragollama.testcases.api.dto;

import com.example.ragollama.testcases.domain.entity.TestCase;
import com.example.ragollama.testcases.domain.entity.TestCaseTemplate;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.util.List;
import java.util.Map;

/**
 * Запрос на создание/обновление шаблона тест-кейса.
 */
public record TestCaseTemplateRequest(
        @NotBlank(message = "Название шаблона обязательно")
        String name,

        String description,

        @NotNull(message = "Тип теста обязателен")
        TestCase.TestType type,

        @NotNull(message = "Категория обязательна")
        TestCaseTemplate.TemplateCategory category,

        TestCase.Priority defaultPriority,

        // Структура шаблона: секции и их описание
        Map<String, TemplateSection> structure,

        // Промпт для AI
        String promptTemplate,

        // Примеры тест-кейсов
        List<TemplateExample> examples,

        // Теги
        List<String> tags,

        boolean isDefault,
        boolean isActive
) {
    public TestCaseTemplateRequest {
        if (defaultPriority == null) defaultPriority = TestCase.Priority.MEDIUM;
        if (isActive == false) isActive = true;
    }

    /**
     * Секция шаблона.
     */
    public record TemplateSection(
            String title,
            String description,
            boolean required,
            String placeholder
    ) {}

    /**
     * Пример тест-кейса для шаблона.
     */
    public record TemplateExample(
            String title,
            String description,
            List<String> steps,
            String expectedResult
    ) {}
}
