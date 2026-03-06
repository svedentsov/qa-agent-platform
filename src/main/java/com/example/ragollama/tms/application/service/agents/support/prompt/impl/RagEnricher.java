package com.example.ragollama.tms.application.service.agents.support.prompt.impl;

import com.example.ragollama.tms.application.service.agents.support.prompt.AbstractPromptEnricher;
import com.example.ragollama.tms.application.service.agents.support.prompt.EnrichmentContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.*;
import java.util.stream.Collectors;

/**
 * Обогатитель промпта данными из RAG (Retrieval-Augmented Generation).
 * <p>
 * Выполняет семантический поиск в VectorStore и добавляет релевантный контекст
 * в промпт. Поддерживает фильтрацию по доменам знаний и метаданным.
 * <p>
 * Особенности:
 * - Семантический поиск через embeddings
 * - Фильтрация по источникам и доменам
 * - Ограничение количества результатов
 * - Обработка ошибок с fallback
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class RagEnricher extends AbstractPromptEnricher {

    private final VectorStore vectorStore;
    
    // Максимальное количество результатов поиска
    private static final int DEFAULT_TOP_K = 5;
    // Порог схожести для фильтрации результатов
    private static final double DEFAULT_SIMILARITY_THRESHOLD = 0.7;

    @Override
    public int getPriority() {
        return RAG_PRIORITY;
    }

    @Override
    public boolean canEnrich(EnrichmentContext context) {
        return requiresRag(context) && 
               context.getUserQuery() != null && 
               !context.getUserQuery().isBlank();
    }

    @Override
    public Mono<String> enrich(String prompt, EnrichmentContext context) {
        if (!canEnrich(context)) {
            return Mono.just(prompt);
        }

        String query = context.getUserQuery();
        int topK = context.getRagTopK() > 0 ? context.getRagTopK() : DEFAULT_TOP_K;
        
        log.debug("Performing RAG search for query: '{}' with topK={}", query, topK);

        return Mono.fromCallable(() -> performVectorSearch(query, context, topK))
                .map(documents -> buildEnrichment(prompt, documents, context))
                .onErrorResume(e -> {
                    log.warn("RAG search failed, falling back to basic prompt: {}", e.getMessage());
                    return Mono.just(prompt);
                });
    }

    /**
     * Выполняет семантический поиск в VectorStore.
     */
    private List<Document> performVectorSearch(String query, EnrichmentContext context, int topK) {
        try {
            SearchRequest.Builder searchBuilder = SearchRequest.builder()
                    .query(query)
                    .topK(topK)
                    .similarityThreshold(DEFAULT_SIMILARITY_THRESHOLD);

            // Добавляем фильтр по доменам знаний если указаны
            if (context.getKnowledgeDomains() != null && !context.getKnowledgeDomains().isEmpty()) {
                String domainFilter = buildDomainFilter(context.getKnowledgeDomains());
                if (domainFilter != null) {
                    searchBuilder.filterExpression(domainFilter);
                }
            }

            // Добавляем фильтр по источнику если указан
            if (context.getSourceFilter() != null) {
                searchBuilder.filterExpression("source == '" + context.getSourceFilter() + "'");
            }

            SearchRequest searchRequest = searchBuilder.build();
            List<Document> results = vectorStore.similaritySearch(searchRequest);
            
            log.debug("RAG search returned {} documents", results.size());
            return results;
            
        } catch (Exception e) {
            log.error("Vector search failed: {}", e.getMessage());
            return Collections.emptyList();
        }
    }

    /**
     * Строит фильтр по доменам знаний.
     */
    private String buildDomainFilter(Set<String> domains) {
        if (domains == null || domains.isEmpty()) {
            return null;
        }
        
        // Фильтр по метаданным domain или tags
        return domains.stream()
                .map(d -> "domain == '" + d + "' || tags contains '" + d + "'")
                .collect(Collectors.joining(" || "));
    }

    /**
     * Строит обогащённый промпт с результатами RAG.
     */
    private String buildEnrichment(String prompt, List<Document> documents, EnrichmentContext context) {
        if (documents.isEmpty()) {
            log.debug("No relevant documents found for RAG enrichment");
            return prompt;
        }

        StringBuilder enrichment = new StringBuilder();
        enrichment.append("\n\n## Релевантный контекст из базы знаний\n");
        enrichment.append("Найдено ").append(documents.size()).append(" релевантных источников:\n\n");

        for (int i = 0; i < documents.size(); i++) {
            Document doc = documents.get(i);
            enrichment.append("### Источник ").append(i + 1).append("\n");
            
            // Добавляем метаданные источника
            Map<String, Object> metadata = doc.getMetadata();
            if (metadata != null) {
                String source = (String) metadata.get("source");
                String documentId = (String) metadata.get("documentId");
                if (source != null) {
                    enrichment.append("**Источник**: ").append(source).append("\n");
                }
                if (documentId != null) {
                    enrichment.append("**ID документа**: ").append(documentId).append("\n");
                }
            }
            
            // Добавляем содержимое
            String content = doc.getText();
            if (content != null && !content.isBlank()) {
                // Ограничиваем длину контента
                String truncatedContent = truncateContent(content, 1000);
                enrichment.append("\n").append(truncatedContent).append("\n");
            }
            
            enrichment.append("\n");
        }

        enrichment.append("---\n");
        enrichment.append("*Используй этот контекст для формирования ответа. ");
        enrichment.append("Если контекст не релевантен запросу, опирайся на свои знания.*\n");

        log.debug("RAG enrichment added {} characters", enrichment.length());
        return prompt + enrichment;
    }

    /**
     * Обрезает контент до указанной длины.
     */
    private String truncateContent(String content, int maxLength) {
        if (content.length() <= maxLength) {
            return content;
        }
        return content.substring(0, maxLength) + "...";
    }
}
