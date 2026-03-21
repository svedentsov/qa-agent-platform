package com.example.ragollama.tms.api.dto;

import com.example.ragollama.tms.domain.testcase.entity.TestCaseTemplate;
import com.example.ragollama.tms.domain.testcase.model.Priority;
import com.example.ragollama.tms.domain.testcase.model.TestType;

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
        TestType type,
        TestCaseTemplate.TemplateCategory category,
        Priority defaultPriority,
        Map<String, TemplateSection> structure,
        String promptTemplate,
        List<TemplateExample> examples,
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
    ) {
    }

    /**
     * Пример тест-кейса.
     */
    public record TemplateExample(
            String title,
            String description,
            List<String> steps,
            String expectedResult
    ) {
    }
}