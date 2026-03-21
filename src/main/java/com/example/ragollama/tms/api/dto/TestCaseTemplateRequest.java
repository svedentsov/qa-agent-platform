package com.example.ragollama.tms.api.dto;

import com.example.ragollama.tms.domain.testcase.entity.TestCaseTemplate;
import com.example.ragollama.tms.domain.testcase.model.Priority;
import com.example.ragollama.tms.domain.testcase.model.TestType;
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
        TestType type,

        @NotNull(message = "Категория обязательна")
        TestCaseTemplate.TemplateCategory category,

        Priority defaultPriority,

        // Структура шаблона: секции и их описание
        Map<String, TemplateSection> structure,

        // Промпт для AI
        String promptTemplate,

        // Примеры тест-кейсов
        List<TemplateExample> examples,

        boolean isDefault,
        boolean isActive
) {
    public TestCaseTemplateRequest {
        if (defaultPriority == null) defaultPriority = Priority.MEDIUM;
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
    ) {
    }

    /**
     * Пример тест-кейса для шаблона.
     */
    public record TemplateExample(
            String title,
            String description,
            List<String> steps,
            String expectedResult
    ) {
    }
}