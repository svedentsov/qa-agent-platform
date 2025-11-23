package com.example.ragollama.rag.pipeline.steps;

import com.example.ragollama.optimization.SourceAnalyzerService;
import com.example.ragollama.optimization.model.TrustScoreReport;
import com.example.ragollama.rag.domain.model.RagAnswer;
import com.example.ragollama.rag.pipeline.RagFlowContext;
import com.example.ragollama.rag.pipeline.RagPipelineStep;
import com.example.ragollama.shared.exception.ProcessingException;
import com.example.ragollama.shared.llm.LlmClient;
import com.example.ragollama.shared.llm.ModelCapability;
import com.example.ragollama.shared.metrics.MetricService;
import com.example.ragollama.shared.prompts.PromptService;
import com.example.ragollama.shared.util.JsonExtractorUtil;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Collections;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Шаг RAG-конвейера, вычисляющий многофакторную Оценку Доверия (Trust Score).
 */
@Slf4j
@Component
@Order(60)
@RequiredArgsConstructor
public class TrustScoringStep implements RagPipelineStep {

    private final SourceAnalyzerService sourceAnalyzer;
    private final LlmClient llmClient;
    private final PromptService promptService;
    private final MetricService metricService;
    private final ObjectMapper objectMapper;
    private final JsonExtractorUtil jsonExtractorUtil;

    /**
     * Выполняет полный цикл вычисления Trust Score.
     *
     * @param context Текущий контекст RAG-конвейера.
     * @return {@link Mono} с обновленным контекстом, содержащим отчет об оценке.
     */
    @Override
    public Mono<RagFlowContext> process(RagFlowContext context) {
        log.info("Шаг [60] Trust Scoring: вычисление оценки доверия...");

        if (context.finalAnswer() == null || context.rerankedDocuments().isEmpty()) {
            metricService.recordTrustScore(0);
            TrustScoreReport emptyReport = new TrustScoreReport(0, 0, 0, 0, "Нет данных для оценки.");
            RagAnswer answer = context.finalAnswer() != null ? context.finalAnswer() : new RagAnswer("", Collections.emptyList(), Collections.emptyList(), "");
            return Mono.just(context.withFinalAnswer(new RagAnswer(answer.answer(), answer.sourceCitations(), answer.queryFormationHistory(), answer.finalPrompt(), emptyReport, answer.validationReport())));
        }

        // 1. Детерминированная оценка источников
        int recencyScore = sourceAnalyzer.analyzeRecency(context.rerankedDocuments());
        int authorityScore = sourceAnalyzer.analyzeAuthority(context.rerankedDocuments());

        String contextAsString = context.rerankedDocuments().stream()
                .map(doc -> String.format("<doc source=\"%s\">\n%s\n</doc>",
                        doc.getMetadata().get("source"), doc.getText()))
                .collect(Collectors.joining("\n\n"));

        return promptService.renderAsync("trustScorerPrompt", Map.of(
                "context", contextAsString,
                "question", context.originalQuery(),
                "answer", context.finalAnswer().answer()
        )).flatMap(promptString -> {
            // 2. Оценка от AI-критика
            return llmClient.callChat(new Prompt(promptString), ModelCapability.FAST_RELIABLE, true)
                    .map(tuple -> {
                        String llmResponse = tuple.getT1();
                        TrustScoreReport partialReport = parseLlmResponse(llmResponse);
                        // 3. Вычисление финальной оценки
                        int finalScore = calculateFinalScore(partialReport.confidenceScore(), recencyScore, authorityScore);
                        TrustScoreReport fullReport = new TrustScoreReport(
                                finalScore, partialReport.confidenceScore(), recencyScore,
                                authorityScore, partialReport.justification()
                        );

                        log.info("Оценка доверия для запроса '{}': {}", context.originalQuery(), fullReport);
                        metricService.recordTrustScore(finalScore);

                        // 4. Обогащение финального ответа
                        RagAnswer originalAnswer = context.finalAnswer();
                        RagAnswer answerWithScore = new RagAnswer(originalAnswer.answer(), originalAnswer.sourceCitations(), originalAnswer.queryFormationHistory(), originalAnswer.finalPrompt(), fullReport, originalAnswer.validationReport());

                        return context.withFinalAnswer(answerWithScore);
                    });
        }).onErrorResume(ex -> {
            log.error("Ошибка при вычислении Trust Score. Устанавливается оценка по умолчанию.", ex);
            metricService.recordTrustScore(0);
            TrustScoreReport errorReport = new TrustScoreReport(0, 0, 0, 0, "Ошибка при вычислении оценки.");
            RagAnswer originalAnswer = context.finalAnswer();
            RagAnswer answerWithScore = new RagAnswer(originalAnswer.answer(), originalAnswer.sourceCitations(), originalAnswer.queryFormationHistory(), originalAnswer.finalPrompt(), errorReport, originalAnswer.validationReport());
            return Mono.just(context.withFinalAnswer(answerWithScore));
        });
    }

    /**
     * Вычисляет финальную оценку как взвешенное среднее.
     *
     * @param confidence Оценка от AI-критика (0-100).
     * @param recency    Оценка актуальности (0-100).
     * @param authority  Оценка авторитетности (0-100).
     * @return Финальная оценка (0-100).
     */
    private int calculateFinalScore(int confidence, int recency, int authority) {
        // Веса: 60% - уверенность LLM, 20% - актуальность, 20% - авторитетность
        return (int) (confidence * 0.6 + recency * 0.2 + authority * 0.2);
    }

    private TrustScoreReport parseLlmResponse(String jsonResponse) {
        try {
            String cleanedJson = jsonExtractorUtil.extractJsonBlock(jsonResponse);
            return objectMapper.readValue(cleanedJson, TrustScoreReport.class);
        } catch (JsonProcessingException e) {
            throw new ProcessingException("TrustScorer LLM вернул невалидный JSON.", e);
        }
    }
}
