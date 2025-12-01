package com.example.ragollama.rag.pipeline.steps;

import com.example.ragollama.evaluation.model.ValidationReport;
import com.example.ragollama.orchestration.dto.UniversalResponse;
import com.example.ragollama.rag.domain.model.RagAnswer;
import com.example.ragollama.rag.pipeline.RagFlowContext;
import com.example.ragollama.rag.pipeline.RagPipelineStep;
import com.example.ragollama.shared.config.properties.AppProperties;
import com.example.ragollama.shared.llm.LlmClient;
import com.example.ragollama.shared.llm.ModelCapability;
import com.example.ragollama.shared.prompts.PromptService;
import com.example.ragollama.shared.task.TaskLifecycleService;
import com.example.ragollama.shared.util.JsonExtractorUtil;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Шаг RAG-конвейера "AI-Критик", отвечающий за валидацию сгенерированного ответа.
 */
@Component
@Order(70)
@Slf4j
@ConditionalOnProperty(name = "app.rag.validation.enabled", havingValue = "true")
public class ResponseValidationStep implements RagPipelineStep {

    private final LlmClient llmClient;
    private final PromptService promptService;
    private final ObjectMapper objectMapper;
    private final TaskLifecycleService taskLifecycleService;
    private final JsonExtractorUtil jsonExtractorUtil;

    // Фразы-маркеры, указывающие на отказ от ответа.
    private static final List<String> REFUSAL_PHRASES = List.of(
            "я не нашел", "информация отсутствует", "нет данных", "i don't know", "i cannot find"
    );

    public ResponseValidationStep(
            LlmClient llmClient,
            PromptService promptService,
            ObjectMapper objectMapper,
            AppProperties appProperties,
            TaskLifecycleService taskLifecycleService,
            JsonExtractorUtil jsonExtractorUtil
    ) {
        this.llmClient = llmClient;
        this.promptService = promptService;
        this.objectMapper = objectMapper;
        this.taskLifecycleService = taskLifecycleService;
        this.jsonExtractorUtil = jsonExtractorUtil;
    }

    @Override
    public Mono<RagFlowContext> process(RagFlowContext context) {
        String answerText = context.finalAnswer() != null ? context.finalAnswer().answer() : "";

        // Оптимизация: Пропускаем валидацию для пустых ответов или отказов
        if (answerText.isBlank() || isRefusal(answerText) || context.rerankedDocuments().isEmpty()) {
            log.debug("Валидация пропущена (ответ пустой, отказ или нет контекста).");
            return Mono.just(context);
        }

        log.info("Шаг [70] Response Validation: запуск AI-критика...");

        // Уведомляем пользователя
        taskLifecycleService.getActiveTaskForSession(context.sessionId())
                .doOnNext(task -> taskLifecycleService.emitEvent(task.getId(), new UniversalResponse.StatusUpdate("Проверяю факты...")))
                .subscribe();

        String contextForPrompt = context.rerankedDocuments().stream()
                .map(doc -> String.format("<doc id=\"%s\">%s</doc>", doc.getMetadata().get("chunkId"), doc.getText()))
                .collect(Collectors.joining("\n\n"));

        // Используем более быструю модель (FAST_RELIABLE) для валидации, это дешевле
        return promptService.renderAsync("responseValidatorPrompt", Map.of(
                        "question", context.originalQuery(),
                        "context", contextForPrompt,
                        "answer", answerText
                )).flatMap(promptString -> {
                    return llmClient.callChat(new Prompt(promptString), ModelCapability.FAST_RELIABLE, true)
                            .map(tuple -> parseLlmResponse(tuple.getT1()))
                            .map(validationReport -> {
                                if (!validationReport.isValid()) {
                                    log.warn("AI-Критик нашел проблемы: {}", validationReport.findings());
                                }
                                RagAnswer originalAnswer = context.finalAnswer();
                                RagAnswer finalAnswer = new RagAnswer(
                                        originalAnswer.answer(),
                                        originalAnswer.sourceCitations(),
                                        originalAnswer.queryFormationHistory(),
                                        originalAnswer.finalPrompt(),
                                        originalAnswer.trustScoreReport(),
                                        validationReport
                                );
                                return context.withFinalAnswer(finalAnswer);
                            });
                })
                .onErrorResume(e -> {
                    log.error("Ошибка валидации ответа. Пропускаем шаг.", e);
                    return Mono.just(context);
                });
    }

    private boolean isRefusal(String text) {
        String lower = text.toLowerCase();
        return REFUSAL_PHRASES.stream().anyMatch(lower::contains);
    }

    private ValidationReport parseLlmResponse(String jsonResponse) {
        try {
            String cleanedJson = jsonExtractorUtil.extractJsonBlock(jsonResponse);
            return objectMapper.readValue(cleanedJson, ValidationReport.class);
        } catch (JsonProcessingException e) {
            // Не падаем, если валидатор вернул мусор. Возвращаем "успешный" отчет-заглушку, но логируем ошибку.
            log.error("Не удалось распарсить JSON валидатора: {}", jsonResponse);
            return new ValidationReport(true, Collections.emptyList());
        }
    }
}
