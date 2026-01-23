package com.example.ragollama.rag.domain;

import com.example.ragollama.shared.util.JsonExtractorUtil;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * Компонент, отвечающий за обработку, очистку и парсинг "сырых" текстовых ответов от LLM.
 * <p>
 * Изолирует оркестратор от деталей формата ответа (JSON, Markdown, plain text).
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class RagResponseProcessor {

    private final JsonExtractorUtil jsonExtractorUtil;
    private final ObjectMapper objectMapper;

    /**
     * Извлекает чистый текст ответа из сырой строки, которая может содержать JSON-структуру.
     * <p>
     * Если строка содержит JSON с полем "finalAnswer", возвращается значение этого поля.
     * В противном случае возвращается исходная строка.
     *
     * @param rawText Сырой текст ответа от LLM.
     * @return Очищенный текст ответа.
     */
    public String extractFinalAnswer(String rawText) {
        if (rawText == null || rawText.isBlank()) return "";

        // Если текст не похож на JSON, возвращаем как есть (оптимизация)
        if (!rawText.trim().startsWith("{") && !rawText.contains("```json")) {
            return rawText;
        }

        String jsonBlock = jsonExtractorUtil.extractJsonBlock(rawText);

        if (!jsonBlock.isEmpty()) {
            try {
                JsonNode rootNode = objectMapper.readTree(jsonBlock);
                if (rootNode.has("finalAnswer")) {
                    return rootNode.get("finalAnswer").asText();
                }
            } catch (Exception e) {
                log.warn("Не удалось распарсить извлеченный JSON блок. Возвращается сырой текст. Ошибка: {}", e.getMessage());
            }
        }

        // Fallback: если JSON не найден или парсинг не удался
        return rawText;
    }
}
