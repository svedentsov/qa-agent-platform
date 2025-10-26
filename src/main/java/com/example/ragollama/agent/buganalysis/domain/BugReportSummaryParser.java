package com.example.ragollama.agent.buganalysis.domain;

import com.example.ragollama.agent.buganalysis.model.BugReportSummary;
import com.example.ragollama.shared.exception.LlmJsonResponseParseException;
import com.example.ragollama.shared.util.JsonExtractorUtil;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * Компонент-парсер, отвечающий за безопасное преобразование JSON-ответа от LLM
 * в строго типизированный DTO {@link BugReportSummary}.
 * <p>
 * Изоляция этой логики в отдельном классе повышает тестируемость, отказоустойчивость
 * и соответствует Принципу единственной ответственности (SRP).
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class BugReportSummaryParser {

    private final ObjectMapper objectMapper;
    private final JsonExtractorUtil jsonExtractorUtil;

    /**
     * Безопасно парсит JSON-ответ от LLM, предварительно очищая его от Markdown-артефактов.
     * <p>
     * Этот метод является "антикоррупционным слоем" между непредсказуемым выводом LLM
     * и строго типизированной доменной моделью приложения.
     *
     * @param jsonResponse Сырой строковый JSON-ответ от языковой модели.
     * @return Полностью валидный DTO {@link BugReportSummary}.
     * @throws LlmJsonResponseParseException если LLM вернула невалидный JSON, который
     *                                       не удалось распарсить даже после очистки.
     */
    public BugReportSummary parse(String jsonResponse) {
        try {
            String cleanedJson = jsonExtractorUtil.extractJsonBlock(jsonResponse);
            return objectMapper.readValue(cleanedJson, BugReportSummary.class);
        } catch (JsonProcessingException e) {
            log.error("Не удалось распарсить JSON-ответ от LLM для BugReportSummary: {}", jsonResponse, e);
            throw new LlmJsonResponseParseException("LLM для BugReportSummary вернула невалидный JSON.", e, jsonResponse);
        }
    }
}
