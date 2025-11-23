package com.example.ragollama.optimization;

import com.example.ragollama.agent.AgentLevel;
import com.example.ragollama.agent.AgentMetadata;
import com.example.ragollama.rag.agent.ProcessedQueries;
import com.example.ragollama.rag.retrieval.HybridRetrievalStrategy;
import com.example.ragollama.shared.llm.LlmClient;
import com.example.ragollama.shared.llm.ModelCapability;
import com.example.ragollama.shared.prompts.PromptService;
import com.example.ragollama.shared.util.JsonExtractorUtil;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.Nullable;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.filter.Filter;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Map;

/**
 * Агент, реализующий цикл самокорректирующегося поиска (Self-Correcting Retrieval).
 * <p>
 * Оценивает найденные документы и, при необходимости, переформулирует запрос для повторного поиска,
 * повышая надежность и качество извлечения информации.
 */
@Slf4j
@Service
@AgentMetadata(level = AgentLevel.L2)
@RequiredArgsConstructor
public class ReflectiveRetrieverAgent {

    private final HybridRetrievalStrategy retrievalStrategy;
    private final LlmClient llmClient;
    private final PromptService promptService;
    private final ObjectMapper objectMapper;
    private final JsonExtractorUtil jsonExtractorUtil;
    private static final int MAX_ATTEMPTS = 2;

    private record JudgeResult(boolean isSufficient, String reasoning) {
    }

    /**
     * Запускает итеративный процесс поиска с самокоррекцией.
     *
     * @param queries       Обработанные запросы для поиска.
     * @param originalQuery Оригинальный запрос пользователя для контекста.
     * @param topK          Количество извлекаемых документов.
     * @param threshold     Порог схожести.
     * @param filter        Фильтр метаданных.
     * @return {@link Mono} со списком финальных документов.
     */
    public Mono<List<Document>> retrieve(@Nullable ProcessedQueries queries, String originalQuery, int topK, double threshold, Filter.Expression filter) {
        return performRetrievalAttempt(queries, originalQuery, topK, threshold, filter, 1);
    }

    private Mono<List<Document>> performRetrievalAttempt(ProcessedQueries queries, String originalQuery, int topK, double threshold, Filter.Expression filter, int attempt) {
        if (attempt > MAX_ATTEMPTS) {
            log.warn("Достигнут лимит попыток самокоррекции для запроса: '{}'", originalQuery);
            return retrievalStrategy.retrieve(queries, originalQuery, topK, threshold, filter);
        }

        return retrievalStrategy.retrieve(queries, originalQuery, topK, threshold, filter)
                .flatMap(documents -> {
                    if (documents.isEmpty()) {
                        return Mono.just(documents);
                    }
                    return judgeRetrieval(originalQuery, documents)
                            .flatMap(judgeResult -> {
                                if (judgeResult.isSufficient()) {
                                    log.info("Оценка поиска (попытка {}): Документы признаны достаточными.", attempt);
                                    return Mono.just(documents);
                                } else {
                                    log.warn("Оценка поиска (попытка {}): Недостаточно информации. Причина: '{}'. Запуск переформулирования.", attempt, judgeResult.reasoning());
                                    return rewriteQuery(originalQuery, judgeResult.reasoning())
                                            .flatMap(newQuery -> {
                                                ProcessedQueries newQueries = new ProcessedQueries(newQuery, List.of());
                                                return performRetrievalAttempt(newQueries, originalQuery, topK, threshold, filter, attempt + 1);
                                            });
                                }
                            });
                });
    }

    private Mono<JudgeResult> judgeRetrieval(String query, List<Document> documents) {
        return promptService.renderAsync("retrievalJudgePrompt", Map.of(
                "query", query,
                "documents", documents
        )).flatMap(promptString -> {
            return llmClient.callChat(new Prompt(promptString), ModelCapability.FAST_RELIABLE, true);
        }).map(tuple -> parseJudgeResponse(tuple.getT1()));
    }

    private Mono<String> rewriteQuery(String originalQuery, String missingInfo) {
        return promptService.renderAsync("queryRewritePrompt", Map.of(
                "originalQuery", originalQuery,
                "missingInfo", missingInfo
        )).flatMap(promptString -> {
            return llmClient.callChat(new Prompt(promptString), ModelCapability.FASTEST);
        }).map(tuple -> tuple.getT1());
    }

    private JudgeResult parseJudgeResponse(String jsonResponse) {
        try {
            String cleanedJson = jsonExtractorUtil.extractJsonBlock(jsonResponse);
            return objectMapper.readValue(cleanedJson, JudgeResult.class);
        } catch (JsonProcessingException e) {
            log.error("LLM-судья вернул невалидный JSON: {}", jsonResponse, e);
            return new JudgeResult(true, "Ошибка парсинга ответа от AI-судьи.");
        }
    }
}
