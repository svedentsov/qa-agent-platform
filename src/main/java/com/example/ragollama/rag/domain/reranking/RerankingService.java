package com.example.ragollama.rag.domain.reranking;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.document.Document;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

import java.util.Comparator;
import java.util.List;

@Slf4j
@Service
@RequiredArgsConstructor
@ConditionalOnProperty(name = "app.reranking.enabled", havingValue = "true")
public class RerankingService {

    private final List<RerankingStrategy> strategies;

    public List<Document> rerank(List<Document> documents, String originalQuery) {
        if (documents == null || documents.isEmpty() || strategies.isEmpty()) {
            return documents;
        }

        documents.forEach(doc -> {
            float originalSimilarity = doc.getMetadata().get("distance") != null
                    ? 1 - (float) doc.getMetadata().get("distance")
                    : 0f;
            doc.getMetadata().put("rerankedSimilarity", originalSimilarity);
            doc.getMetadata().put("originalSimilarity", originalSimilarity);
        });

        log.info("Применение {} стратегий переранжирования.", strategies.size());
        List<Document> currentDocs = documents;
        for (RerankingStrategy strategy : strategies) {
            currentDocs = strategy.apply(currentDocs, originalQuery);
        }

        return currentDocs.stream()
                .sorted(Comparator.comparing(
                        doc -> (Float) doc.getMetadata().get("rerankedSimilarity"),
                        Comparator.reverseOrder()
                ))
                .toList();
    }
}
