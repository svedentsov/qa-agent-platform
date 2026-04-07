package com.svedentsov.rag.prompt.application.dto;

import java.util.Map;

/**
 * DTO для рендеринга промпта с переменными.
 */
public record RenderPromptRequest(
        Map<String, Object> variables
) {
}