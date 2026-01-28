package com.example.ragollama.optimization;

import com.example.ragollama.agent.*;
import com.example.ragollama.agent.strategy.domain.KnowledgeValueAssessorAgent;
import com.example.ragollama.agent.strategy.model.ValueAssessmentResult;
import com.example.ragollama.optimization.model.EnhancedMetadata;
import com.example.ragollama.shared.exception.ProcessingException;
import com.example.ragollama.shared.llm.LlmClient;
import com.example.ragollama.shared.llm.ModelCapability;
import com.example.ragollama.shared.prompts.PromptService;
import com.example.ragollama.shared.tokenization.TokenizationService;
import com.example.ragollama.shared.util.JsonExtractorUtil;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.filter.Filter;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Агент для обогащения документов метаданными (summary, keywords, KVI).
 */
@Slf4j
@Component
@AgentMetadata(level = AgentLevel.L2)
@RequiredArgsConstructor
public class DocumentEnhancerAgent implements ToolAgent {

    private final VectorStoreCurationRepository curationRepository;
    private final LlmClient llmClient;
    private final PromptService promptService;
    private final ObjectMapper objectMapper;
    private final JsonExtractorUtil jsonExtractorUtil;
    private final KnowledgeValueAssessorAgent valueAssessorAgent;
    private final VectorStore vectorStore;
    private final TokenizationService tokenizationService;

    // Снижаем лимит до 2048 токенов. Это безопасно даже для моделей с окном 4k.
    private static final int MAX_ANALYSIS_TOKENS = 2048;

    @Override
    public String getName() {
        return "document-enhancer";
    }

    @Override
    public String getDescription() {
        return "Для документа генерирует саммари, ключевые слова и KVI, обновляя его метаданные.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey("candidateChunkIds") || context.payload().containsKey("document_text");
    }

    @Override
    @SuppressWarnings("unchecked")
    public Mono<AgentResult> execute(AgentContext context) {
        if (context.payload().containsKey("document_text")) {
            return enhanceSingleDocument(context);
        }

        List<UUID> candidateIds = (List<UUID>) context.payload().get("candidateChunkIds");
        if (candidateIds == null || candidateIds.isEmpty()) {
            return Mono.just(new AgentResult(getName(), AgentResult.Status.SUCCESS, "Нет документов для улучшения.", Map.of()));
        }

        return Flux.fromIterable(candidateIds)
                .flatMap(this::enhanceDocumentInDb)
                .collectList()
                .map(results -> new AgentResult(getName(), AgentResult.Status.SUCCESS, "Обработка " + results.size() + " документов завершена.", Map.of("processedDocs", results)));
    }

    private Mono<AgentResult> enhanceSingleDocument(AgentContext context) {
        String fullText = (String) context.payload().get("document_text");
        return generateSummaryAndKeywords(fullText)
                .map(metadata -> new AgentResult(
                        getName(),
                        AgentResult.Status.SUCCESS,
                        "Метаданные успешно сгенерированы.",
                        Map.of("enhancedMetadata", metadata)
                ));
    }

    private Mono<String> enhanceDocumentInDb(UUID chunkId) {
        return Mono.fromCallable(() -> {
                    Filter.Expression filter = new Filter.Expression(Filter.ExpressionType.EQ, new Filter.Key("id"), new Filter.Value(chunkId.toString()));
                    SearchRequest request = SearchRequest.builder()
                            .query("")
                            .filterExpression(filter)
                            .topK(1)
                            .build();
                    return vectorStore.similaritySearch(request);
                })
                .flatMap(docs -> {
                    if (docs.isEmpty()) {
                        log.warn("Не удалось найти документ для чанка ID: {}", chunkId);
                        return Mono.just("SKIPPED (not found)");
                    }
                    Document doc = docs.get(0);
                    String fullText = doc.getText();

                    Mono<EnhancedMetadata> enhancedMetadataMono = generateSummaryAndKeywords(fullText);
                    Mono<ValueAssessmentResult> kviMono = valueAssessorAgent.execute(new AgentContext(Map.of("document", doc)))
                            .map(result -> (ValueAssessmentResult) result.details().get("valueAssessment"));

                    return Mono.zip(enhancedMetadataMono, kviMono)
                            .flatMap(tuple -> {
                                EnhancedMetadata metadata = tuple.getT1();
                                ValueAssessmentResult kvi = tuple.getT2();
                                Map<String, Object> updates = Map.of(
                                        "summary", metadata.summary(),
                                        "keywords", metadata.keywords(),
                                        "kvi_score", kvi.finalScore(),
                                        "last_curated_at", OffsetDateTime.now().toString()
                                );
                                return curationRepository.updateMetadataByChunkId(chunkId, updates)
                                        .doOnSuccess(count -> log.info("Метаданные для чанка {} успешно обновлены.", chunkId))
                                        .thenReturn("UPDATED");
                            });
                })
                .onErrorResume(e -> {
                    log.error("Ошибка при улучшении документа для чанка {}", chunkId, e);
                    return Mono.just("FAILED");
                });
    }

    private Mono<EnhancedMetadata> generateSummaryAndKeywords(String text) {
        // Логируем размер до и после обрезки
        int originalTokens = tokenizationService.countTokens(text);
        String safeText = tokenizationService.truncate(text, MAX_ANALYSIS_TOKENS);
        int safeTokens = tokenizationService.countTokens(safeText);

        if (originalTokens > MAX_ANALYSIS_TOKENS) {
            log.info("Текст для DocumentEnhancer обрезан: {} -> {} токенов.", originalTokens, safeTokens);
        }

        return promptService.renderAsync("documentEnhancerPrompt", Map.of("document_text", safeText))
                .flatMap(promptString -> llmClient.callChat(new Prompt(promptString), ModelCapability.BALANCED, true))
                .map(tuple -> parseLlmResponse(tuple.getT1()));
    }


    private EnhancedMetadata parseLlmResponse(String jsonResponse) {
        try {
            String cleanedJson = jsonExtractorUtil.extractJsonBlock(jsonResponse);
            return objectMapper.readValue(cleanedJson, EnhancedMetadata.class);
        } catch (JsonProcessingException e) {
            throw new ProcessingException("DocumentEnhancerAgent LLM вернул невалидный JSON.", e);
        }
    }
}
