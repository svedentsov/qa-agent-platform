package com.example.ragollama.testcases.api.dto;

import com.example.ragollama.testcases.domain.entity.TestCase;
import com.example.ragollama.testcases.domain.entity.TestCaseTemplate;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Ответ с данными шаблона тест-кейса.
 */
public record TestCaseTemplateResponse(
        UUID id,
        String name,
        String description,
        TestCase.TestType type,
        TestCaseTemplate.TemplateCategory category,
        TestCase.Priority defaultPriority,
        Map<String, TemplateSection> structure,
        String promptTemplate,
        List<TemplateExample> examples,
        List<String> tags,
        boolean isDefault,
        boolean isActive,
        String createdBy,
        Instant createdAt,
        Instant updatedAt
) {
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
     * Пример тест-кейса.
     */
    public record TemplateExample(
            String title,
            String description,
            List<String> steps,
            String expectedResult
    ) {}
}
