package com.svedentsov.qa.rag.pipeline.steps;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.evaluation.model.ValidationReport;
import com.svedentsov.qa.assistant.contract.AssistantStreamEvent;
import com.svedentsov.qa.assistant.contract.AssistantTaskEventPort;
import com.svedentsov.qa.rag.domain.model.RagAnswer;
import com.svedentsov.qa.rag.pipeline.RagFlowContext;
import com.svedentsov.qa.rag.pipeline.RagPipelineStep;
import com.svedentsov.qa.shared.config.properties.AppProperties;
import com.svedentsov.qa.shared.llm.LlmClient;
import com.svedentsov.qa.shared.llm.ModelCapability;
import com.svedentsov.qa.shared.prompts.PromptService;
import com.svedentsov.qa.shared.task.TaskLifecycleService;
import com.svedentsov.qa.shared.util.JsonExtractorUtil;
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

@Component
@Order(70)
@Slf4j
@ConditionalOnProperty(name = "app.rag.validation.enabled", havingValue = "true")
public class ResponseValidationStep implements RagPipelineStep {

    private final LlmClient llmClient;
    private final PromptService promptService;
    private final ObjectMapper objectMapper;
    private final TaskLifecycleService taskLifecycleService;
    private final AssistantTaskEventPort taskEventPort;
    private final JsonExtractorUtil jsonExtractorUtil;

    private static final List<String> REFUSAL_PHRASES = List.of(
            "я не нашел", "информация отсутствует", "нет данных", "i don't know", "i cannot find"
    );

    public ResponseValidationStep(
            LlmClient llmClient,
            PromptService promptService,
            ObjectMapper objectMapper,
            AppProperties appProperties,
            TaskLifecycleService taskLifecycleService,
            AssistantTaskEventPort taskEventPort,
            JsonExtractorUtil jsonExtractorUtil
    ) {
        this.llmClient = llmClient;
        this.promptService = promptService;
        this.objectMapper = objectMapper;
        this.taskLifecycleService = taskLifecycleService;
        this.taskEventPort = taskEventPort;
        this.jsonExtractorUtil = jsonExtractorUtil;
    }

    @Override
    public Mono<RagFlowContext> process(RagFlowContext context) {
        String answerText = context.finalAnswer() != null ? context.finalAnswer().answer() : "";

        if (answerText.isBlank() || isRefusal(answerText) || context.rerankedDocuments().isEmpty()) {
            log.debug("Валидация пропущена (ответ пустой, отказ или нет контекста).");
            return Mono.just(context);
        }

        log.info("Шаг [70] Response Validation: запуск AI-критика...");

        String contextForPrompt = context.rerankedDocuments().stream()
                .map(doc -> String.format("<doc id=\"%s\">%s</doc>", doc.getMetadata().get("chunkId"), doc.getText()))
                .collect(Collectors.joining("\n\n"));

        Mono<RagFlowContext> validation = Mono.defer(() -> promptService.renderAsync("responseValidatorPrompt", Map.of(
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
                }));

        return taskLifecycleService.getActiveTaskForSession(context.sessionId())
                .doOnNext(task -> taskEventPort.emit(task.getId(), new AssistantStreamEvent.StatusUpdate("Проверяю факты...")))
                .then(validation);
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
            log.error("Не удалось распарсить JSON валидатора: {}", jsonResponse);
            return new ValidationReport(true, Collections.emptyList());
        }
    }
}
