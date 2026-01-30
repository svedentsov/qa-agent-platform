package com.example.ragollama.agent.accessibility.domain;

import com.example.ragollama.agent.accessibility.model.AccessibilityReport;
import com.example.ragollama.agent.accessibility.model.AccessibilityViolation;
import com.example.ragollama.shared.exception.LlmJsonResponseParseException;
import com.example.ragollama.shared.util.JsonExtractorUtil;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.List;

@Slf4j
@Component
@RequiredArgsConstructor
public class AccessibilityReportParser {

    private final ObjectMapper objectMapper;
    private final JsonExtractorUtil jsonExtractorUtil;

    public AccessibilityReport parse(String jsonResponse, List<AccessibilityViolation> rawViolations) {
        try {
            String cleanedJson = jsonExtractorUtil.extractJsonBlock(jsonResponse);
            AccessibilityReport summaryReport = objectMapper.readValue(cleanedJson, AccessibilityReport.class);
            log.debug("JSON-ответ от LLM для аудита доступности успешно распарсен.");
            return new AccessibilityReport(summaryReport.summary(), summaryReport.topRecommendations(), rawViolations);
        } catch (JsonProcessingException e) {
            log.error("Не удалось распарсить JSON-ответ от LLM-аудитора доступности: {}", jsonResponse, e);
            throw new LlmJsonResponseParseException("LLM-аудитор вернул невалидный JSON.", e, jsonResponse);
        }
    }
}
