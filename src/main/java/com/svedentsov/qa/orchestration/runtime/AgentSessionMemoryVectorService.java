package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionArgumentsSnapshot;

import com.svedentsov.qa.chat.domain.model.ChatMessage;
import com.svedentsov.qa.optimization.VectorStoreRepository;
import com.svedentsov.qa.rag.retrieval.search.VectorSearchService;
import com.svedentsov.qa.shared.caching.VectorCacheService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.filter.Filter;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Индексирует и ищет память агентского режима в области сессии в векторном хранилище.
 *
 * <p>Сервис ограничивает документы типом {@link #DOC_TYPE}, sessionId и ролью сообщения, чтобы
 * поиск не смешивал память разных чатов. Он возвращает короткие совпадения для контекста агентской среды,
 * а не полный чатовый transcript.</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AgentSessionMemoryVectorService {

    public static final String DOC_TYPE = "agent_session_memory";

    private static final int MAX_INDEX_CONTENT_CHARS = 512;
    private static final int MAX_SEARCH_RESULTS = 10;
    private static final double SIMILARITY_THRESHOLD = 0.72;

    private final VectorSearchService vectorSearchService;
    private final VectorStore vectorStore;
    private final VectorStoreRepository vectorStoreRepository;
    private final VectorCacheService vectorCacheService;

    public Mono<List<AgentSessionMemoryVectorMatch>> search(UUID sessionId, String query, String role, int limit) {
        if (sessionId == null || !hasText(query)) {
            return Mono.just(List.of());
        }
        int safeLimit = Math.max(1, Math.min(MAX_SEARCH_RESULTS, limit));
        return vectorSearchService.search(
                        List.of(query.trim()),
                        safeLimit,
                        SIMILARITY_THRESHOLD,
                        sessionMemoryFilter(sessionId, role),
                        null
                )
                .map(documents -> documents.stream()
                        .map(this::toMatch)
                        .filter(match -> match != null)
                        .limit(safeLimit)
                        .toList());
    }

    public void indexMessagesAsync(List<ChatMessage> messages) {
        List<ChatMessage> indexableMessages = indexableMessages(messages);
        if (indexableMessages.isEmpty()) {
            return;
        }
        indexMessages(indexableMessages)
                .subscribe(
                        ignored -> {
                        },
                        error -> log.warn(
                                "Не удалось индексировать векторную память сессии агента: {}",
                                AgentRuntimeLogSanitizer.errorSummary(error)
                        )
                );
    }

    Mono<Void> indexMessages(List<ChatMessage> messages) {
        List<Document> documents = indexableMessages(messages).stream()
                .map(this::toDocument)
                .toList();
        if (documents.isEmpty()) {
            return Mono.empty();
        }
        List<String> documentIds = documents.stream()
                .map(document -> AgentRuntimeDecisionArgumentsSnapshot.stringValueOrNull(
                        document.getMetadata().get("documentId")
                ))
                .filter(this::hasText)
                .distinct()
                .toList();
        return vectorStoreRepository.deleteByDocumentIds(documentIds)
                .thenMany(Flux.fromIterable(documents)
                        .concatMap(document -> Mono.fromRunnable(() -> vectorStore.add(List.of(document)))
                                .subscribeOn(Schedulers.boundedElastic())))
                .then(Mono.fromRunnable(vectorCacheService::evictAll));
    }

    public Mono<Void> indexCuratedMemory(
            UUID sessionId,
            UUID candidateId,
            String content,
            Map<String, Object> additionalMetadata
    ) {
        if (sessionId == null || candidateId == null || !hasText(content)) {
            return Mono.empty();
        }
        String documentId = curatedMemoryDocumentId(candidateId);
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("doc_type", DOC_TYPE);
        metadata.put("source", "agent_learning_candidate");
        metadata.put("documentId", documentId);
        metadata.put("index_status", "INDEXED");
        metadata.put("sessionId", sessionId.toString());
        metadata.put("messageId", candidateId.toString());
        metadata.put("role", "CURATED_MEMORY");
        metadata.put("candidateId", candidateId.toString());
        if (additionalMetadata != null) {
            additionalMetadata.forEach((key, value) -> {
                if (key != null && value != null) {
                    metadata.put(key, value.toString());
                }
            });
        }
        Document document = new Document(candidateId.toString(), truncateForIndex(AgentRuntimeRedactor.redactText(content)), metadata);
        return vectorStoreRepository.deleteByDocumentIds(List.of(documentId))
                .then(Mono.fromRunnable(() -> vectorStore.add(List.of(document))).subscribeOn(Schedulers.boundedElastic()))
                .then(Mono.fromRunnable(vectorCacheService::evictAll));
    }

    public Mono<Void> removeCuratedMemory(UUID candidateId) {
        if (candidateId == null) {
            return Mono.empty();
        }
        return vectorStoreRepository.deleteByDocumentIds(List.of(curatedMemoryDocumentId(candidateId)))
                .then(Mono.fromRunnable(vectorCacheService::evictAll));
    }

    private List<ChatMessage> indexableMessages(List<ChatMessage> messages) {
        if (messages == null || messages.isEmpty()) {
            return List.of();
        }
        return messages.stream()
                .filter(message -> message != null)
                .filter(message -> message.getId() != null)
                .filter(message -> message.getSessionId() != null)
                .filter(message -> message.getRole() != null)
                .filter(message -> hasText(message.getContent()))
                .toList();
    }

    private Document toDocument(ChatMessage message) {
        String documentId = documentId(message.getId());
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("doc_type", DOC_TYPE);
        metadata.put("source", "chat_message");
        metadata.put("documentId", documentId);
        metadata.put("index_status", "INDEXED");
        metadata.put("sessionId", message.getSessionId().toString());
        metadata.put("messageId", message.getId().toString());
        metadata.put("role", message.getRole().name());
        putIfPresent(metadata, "parentId", message.getParentId());
        putIfPresent(metadata, "taskId", message.getTaskId());
        putIfPresent(metadata, "interactionMode", message.getInteractionMode());
        putIfPresent(metadata, "createdAt", message.getCreatedAt());
        return new Document(message.getId().toString(), truncateForIndex(message.getContent()), metadata);
    }

    private Filter.Expression sessionMemoryFilter(UUID sessionId, String role) {
        Filter.Expression filter = and(
                eq("doc_type", DOC_TYPE),
                and(
                        eq("sessionId", sessionId.toString()),
                        eq("index_status", "INDEXED")
                )
        );
        if (hasText(role)) {
            filter = and(filter, eq("role", role.trim().toUpperCase(Locale.ROOT)));
        }
        return filter;
    }

    private Filter.Expression and(Filter.Expression left, Filter.Expression right) {
        return new Filter.Expression(Filter.ExpressionType.AND, left, right);
    }

    private Filter.Expression eq(String key, Object value) {
        return new Filter.Expression(
                Filter.ExpressionType.EQ,
                new Filter.Key(key),
                new Filter.Value(value)
        );
    }

    private AgentSessionMemoryVectorMatch toMatch(Document document) {
        if (document == null || !hasText(document.getText())) {
            return null;
        }
        Map<String, Object> metadata = document.getMetadata() == null ? Map.of() : document.getMetadata();
        String documentId = AgentRuntimeDecisionArgumentsSnapshot.firstNonBlank(
                AgentRuntimeDecisionArgumentsSnapshot.stringValueOrNull(metadata.get("documentId")),
                document.getId()
        );
        return new AgentSessionMemoryVectorMatch(
                AgentRuntimeDecisionArgumentsSnapshot.stringValueOrNull(metadata.get("messageId")),
                documentId == null ? "" : documentId,
                AgentRuntimeDecisionArgumentsSnapshot.firstNonBlank(
                        AgentRuntimeDecisionArgumentsSnapshot.stringValueOrNull(metadata.get("role")),
                        "UNKNOWN"
                ),
                document.getText(),
                doubleValue(metadata.get("score"))
        );
    }

    private String documentId(UUID messageId) {
        return "chat-message:" + messageId;
    }

    private String curatedMemoryDocumentId(UUID candidateId) {
        return "learning-candidate:" + candidateId;
    }

    private void putIfPresent(Map<String, Object> metadata, String key, Object value) {
        if (value != null) {
            metadata.put(key, value.toString());
        }
    }

    private String truncateForIndex(String content) {
        String text = content == null ? "" : content.trim();
        if (text.length() <= MAX_INDEX_CONTENT_CHARS) {
            return text;
        }
        return text.substring(0, MAX_INDEX_CONTENT_CHARS).trim();
    }

    private double doubleValue(Object value) {
        if (value instanceof Number number) {
            return number.doubleValue();
        }
        if (value == null) {
            return 0.0d;
        }
        try {
            return Double.parseDouble(value.toString());
        } catch (NumberFormatException ignored) {
            return 0.0d;
        }
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
