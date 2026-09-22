package com.svedentsov.qa.evaluation.domain;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.ToolAgent;
import com.svedentsov.qa.evaluation.model.FeedbackAnalysisResult;
import com.svedentsov.qa.evaluation.model.GoldenRecord;
import com.svedentsov.qa.optimization.VectorStoreRepository;
import com.svedentsov.qa.shared.exception.ProcessingException;
import com.svedentsov.qa.shared.llm.LlmClient;
import com.svedentsov.qa.shared.llm.ModelCapability;
import com.svedentsov.qa.shared.prompts.PromptService;
import com.svedentsov.qa.shared.util.JsonExtractorUtil;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Slf4j
@Component
@RequiredArgsConstructor
public class FeedbackToTestAgent implements ToolAgent {

    private final FeedbackAnalysisService feedbackAnalysisService;
    private final GoldenRecordRepository goldenRecordRepository;
    private final VectorStoreRepository vectorStoreRepository;
    private final LlmClient llmClient;
    private final PromptService promptService;
    private final ObjectMapper objectMapper;
    private final JsonExtractorUtil jsonExtractorUtil;

    @Override
    public String getName() {
        return "feedback-to-golden-record";
    }

    @Override
    public String getDescription() {
        return "Анализирует негативный фидбэк и создает новый тест для 'золотого датасета'.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return context != null
                && context.payload().containsKey("feedbackId")
                && context.payload().containsKey("projectId");
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        Map<String, Object> payload = context == null ? Map.of() : context.payload();
        UUID projectId = toUuid(payload.get("projectId"));
        UUID feedbackId = toUuid(payload.get("feedbackId"));
        if (projectId == null || feedbackId == null) {
            return Mono.just(new AgentResult(
                    getName(),
                    AgentResult.Status.FAILURE,
                    "Преобразование остановлено: нужны корректные projectId и feedbackId.",
                    Map.of("errorCode", "RAG_FEEDBACK_PROJECT_SCOPE_REQUIRED")
            ));
        }

        if (isDryRun(payload)) {
            return Mono.just(buildDryRunResult(projectId, feedbackId));
        }

        return feedbackAnalysisService.getContextForFeedback(projectId, feedbackId)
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
            return parseLlmResponse(llmResponse);
        }).flatMap(analysis -> {
            if (analysis.correctedDocumentIds() == null || analysis.correctedDocumentIds().isEmpty()) {
                String message = "AI-аналитик не смог определить корректный набор документов. Новый тест не создан.";
                log.warn(message);
                return Mono.just(new AgentResult(getName(), AgentResult.Status.SUCCESS, message, Map.of()));
            }

            Set<String> correctedDocumentIds = normalizeDocumentIds(analysis.correctedDocumentIds());
            if (correctedDocumentIds == null) {
                return Mono.just(documentValidationFailure("RAG_FEEDBACK_DOCUMENT_ID_REQUIRED"));
            }

            Set<String> retrievedDocumentIds = normalizeDocumentIds(context.retrievedDocumentIds());
            if (retrievedDocumentIds == null || !retrievedDocumentIds.containsAll(correctedDocumentIds)) {
                return Mono.just(documentValidationFailure("RAG_FEEDBACK_DOCUMENT_NOT_RETRIEVED"));
            }

            return Flux.fromIterable(correctedDocumentIds)
                    .concatMap(documentId -> vectorStoreRepository
                            .existsByChunkIdAndProjectId(documentId, context.projectId())
                            .defaultIfEmpty(false)
                            .onErrorReturn(false))
                    .all(Boolean.TRUE::equals)
                    .flatMap(allDocumentsAreOwned -> {
                        if (!allDocumentsAreOwned) {
                            return Mono.just(documentValidationFailure(
                                    "RAG_FEEDBACK_DOCUMENT_SCOPE_UNVERIFIED"));
                        }

                        GoldenRecord newRecord = new GoldenRecord(
                                context.projectId(),
                                "feedback-" + UUID.randomUUID().toString().substring(0, 8),
                                context.originalQuery(),
                                new HashSet<>(correctedDocumentIds)
                        );
                        return goldenRecordRepository.save(newRecord)
                                .thenReturn(new AgentResult(
                                        getName(),
                                        AgentResult.Status.SUCCESS,
                                        "Новый тест успешно создан и добавлен в эталонный набор.",
                                        Map.of(
                                                "projectId", context.projectId().toString(),
                                                "goldenRecordId", newRecord.queryId(),
                                                "createdRecordCount", 1
                                        )
                                ));
                    });
        });
    }

    private Set<String> normalizeDocumentIds(List<String> documentIds) {
        if (documentIds == null || documentIds.isEmpty()
                || documentIds.stream().anyMatch(id -> id == null || id.isBlank())) {
            return null;
        }
        return documentIds.stream()
                .map(String::trim)
                .collect(java.util.stream.Collectors.toCollection(LinkedHashSet::new));
    }

    private AgentResult documentValidationFailure(String errorCode) {
        return new AgentResult(
                getName(),
                AgentResult.Status.FAILURE,
                "Преобразование остановлено: документы не прошли проверку существования и границ проекта.",
                Map.of("errorCode", errorCode)
        );
    }

    private FeedbackAnalysisResult parseLlmResponse(String jsonResponse) {
        try {
            String cleanedJson = jsonExtractorUtil.extractJsonBlock(jsonResponse);
            return objectMapper.readValue(cleanedJson, FeedbackAnalysisResult.class);
        } catch (JsonProcessingException e) {
            throw new ProcessingException("Feedback-to-Test LLM вернул невалидный JSON.", e);
        }
    }

    private AgentResult buildDryRunResult(UUID projectId, UUID feedbackId) {
        return new AgentResult(
                getName(),
                AgentResult.Status.SUCCESS,
                "Пробный запуск проверен без чтения содержимого и без записи эталона.",
                Map.of(
                        "dryRun", true,
                        "projectId", projectId.toString(),
                        "feedbackId", feedbackId.toString(),
                        "wouldLoadFeedbackContext", true,
                        "wouldPersistGoldenRecord", true
                )
        );
    }

    private UUID toUuid(Object value) {
        if (value instanceof UUID uuid) {
            return uuid;
        }
        if (value instanceof String string && !string.isBlank()) {
            try {
                return UUID.fromString(string);
            } catch (IllegalArgumentException ignored) {
                return null;
            }
        }
        return null;
    }

    private boolean isDryRun(Map<String, Object> payload) {
        Object value = payload.get("dryRun");
        return value instanceof Boolean bool ? bool : Boolean.parseBoolean(String.valueOf(value));
    }
}
