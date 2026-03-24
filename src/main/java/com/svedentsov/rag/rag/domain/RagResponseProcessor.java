package com.svedentsov.rag.rag.domain;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.rag.shared.util.JsonExtractorUtil;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
public class RagResponseProcessor {

    private final JsonExtractorUtil jsonExtractorUtil;
    private final ObjectMapper objectMapper;

    public String extractFinalAnswer(String rawText) {
        if (rawText == null || rawText.isBlank()) return "";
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
        return rawText;
    }
}
