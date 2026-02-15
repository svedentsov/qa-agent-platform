package com.example.ragollama.testcases.api.dto;

import com.example.ragollama.testcases.domain.entity.TestCase;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Map;
import java.util.UUID;

/**
 * DTO для запроса генерации тест-кейсов с использованием шаблона.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class GenerateWithTemplateRequest {

    @NotNull(message = "ID проекта обязателен")
    private UUID projectId;

    @NotNull(message = "ID источника обязателен")
    private UUID sourceId;

    @NotNull(message = "ID черновика обязателен")
    private UUID draftId;

    /**
     * ID шаблона для генерации (опционально).
     * Если не указан, будет использован шаблон по умолчанию для типа теста.
     */
    private UUID templateId;

    /**
     * Тип теста для генерации (обязателен, если не указан templateId).
     */
    private TestCase.TestType testType;

    @NotBlank(message = "Контекст генерации обязателен")
    private String context;

    /**
     * Дополнительные параметры для подстановки в шаблон.
     */
    private Map<String, String> templateVariables;
}
