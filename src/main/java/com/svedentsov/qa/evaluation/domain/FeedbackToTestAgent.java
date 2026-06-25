package com.svedentsov.qa.evaluation.domain;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.ToolAgent;
import com.svedentsov.qa.evaluation.model.FeedbackAnalysisResult;
import com.svedentsov.qa.evaluation.model.GoldenRecord;
import com.svedentsov.qa.shared.exception.ProcessingException;
import com.svedentsov.qa.shared.llm.LlmClient;
import com.svedentsov.qa.shared.llm.ModelCapability;
import com.svedentsov.qa.shared.prompts.PromptService;
import com.svedentsov.qa.shared.util.JsonExtractorUtil;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.io.IOException;
import java.util.HashSet;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

@Slf4j
@Component
@RequiredArgsConstructor
public class FeedbackToTestAgent implements ToolAgent {

    private final FeedbackAnalysisService feedbackAnalysisService;
    private final GoldenRecordRepository goldenRecordRepository;
    private final LlmClient llmClient;
    private final PromptService promptService;
    private final ObjectMapper objectMapper;
    private final JsonExtractorUtil jsonExtractorUtil;

    @Override
    public String getName() {
        return "feedback-to-test-converter";
    }

    @Override
    public String getDescription() {
        return "Анализирует негативный фидбэк и создает новый тест для 'золотого датасета'.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey("feedbackId")
                || context.payload().containsKey("feedbackItem")
                || context.payload().containsKey("feedbackItems");
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        if (isDryRun(context.payload())) {
            return Mono.just(buildDryRunResult(context.payload()));
        }
        UUID feedbackId = toUuid(context.payload().get("feedbackId"));
        if (feedbackId == null) {
            return Mono.just(new AgentResult(
                    getName(),
                    AgentResult.Status.FAILURE,
                    "feedbackId is required for a real feedback-to-test conversion.",
                    Map.of("requiredField", "feedbackId")
            ));
        }

        return feedbackAnalysisService.getContextForFeedback(feedbackId)
                .switchIfEmpty(Mono.error(new ProcessingException("Контекст для feedbackId " + feedbackId + " не найден.")))
                .flatMap(feedbackContext -> {
                    return promptService.renderAsync("feedbackToTestPrompt", Map.of(
                                    "user_query", feedbackContext.originalQuery(),
                                    "bad_ai_answer", feedbackContext.badAnswer(),
                                    "user_comment", feedbackContext.userComment(),
                                    "retrieved_docs", feedbackContext.retrievedDocumentIds()
                            )).flatMap(promptString -> llmClient.callChat(new Prompt(promptString), ModelCapability.BALANCED, true))
                            .flatMap(tuple -> createGoldenRecord(tuple.getT1(), feedbackContext));
                });
    }

    private Mono<AgentResult> createGoldenRecord(String llmResponse, FeedbackAnalysisService.FeedbackContext context) {
        return Mono.fromCallable(() -> {
            try {
                FeedbackAnalysisResult analysis = parseLlmResponse(llmResponse);
                if (analysis.correctedDocumentIds() == null || analysis.correctedDocumentIds().isEmpty()) {
                    String message = "AI-аналитик не смог определить корректный набор документов. Новый тест не создан.";
                    log.warn(message);
                    return new AgentResult(getName(), AgentResult.Status.SUCCESS, message, Map.of());
                }
                GoldenRecord newRecord = new GoldenRecord(
                        "feedback-" + UUID.randomUUID().toString().substring(0, 8),
                        context.originalQuery(),
                        new HashSet<>(analysis.correctedDocumentIds())
                );
                goldenRecordRepository.save(newRecord);
                return new AgentResult(
                        getName(),
                        AgentResult.Status.SUCCESS,
                        "Новый тест успешно создан и добавлен в 'золотой датасет'.",
                        Map.of("newGoldenRecord", newRecord)
                );
            } catch (IOException e) {
                throw new ProcessingException("Не удалось сохранить новый GoldenRecord.", e);
            }
        }).subscribeOn(Schedulers.boundedElastic());
    }

    private FeedbackAnalysisResult parseLlmResponse(String jsonResponse) {
        try {
            String cleanedJson = jsonExtractorUtil.extractJsonBlock(jsonResponse);
            return objectMapper.readValue(cleanedJson, FeedbackAnalysisResult.class);
        } catch (JsonProcessingException e) {
            throw new ProcessingException("Feedback-to-Test LLM вернул невалидный JSON.", e);
        }
    }

    private AgentResult buildDryRunResult(Map<String, Object> payload) {
        Map<String, Object> details = new HashMap<>();
        details.put("dryRun", true);
        details.put("wouldLoadFeedbackContext", payload.containsKey("feedbackId"));
        details.put("wouldPersistGoldenRecord", payload.containsKey("feedbackId"));
        if (payload.containsKey("feedbackId")) {
            details.put("feedbackId", String.valueOf(payload.get("feedbackId")));
        }
        if (payload.containsKey("feedbackItem")) {
            details.put("feedbackItem", payload.get("feedbackItem"));
        }
        if (payload.containsKey("feedbackItems")) {
            details.put("feedbackItems", payload.get("feedbackItems"));
        }
        return new AgentResult(
                getName(),
                AgentResult.Status.SUCCESS,
                "Dry run: feedback-to-test conversion validated without loading context or writing a golden record.",
                details
        );
    }

    private UUID toUuid(Object value) {
        if (value instanceof UUID uuid) {
            return uuid;
        }
        if (value instanceof String string && !string.isBlank()) {
            return UUID.fromString(string);
        }
        return null;
    }

    private boolean isDryRun(Map<String, Object> payload) {
        Object value = payload.get("dryRun");
        return value instanceof Boolean bool ? bool : Boolean.parseBoolean(String.valueOf(value));
    }
}
