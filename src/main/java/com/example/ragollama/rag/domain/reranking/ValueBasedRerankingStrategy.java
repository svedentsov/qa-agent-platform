package com.example.ragollama.rag.domain.reranking;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.document.Document;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Стратегия переранжирования, которая повышает оценку документов
 * на основе предвычисленного "Индекса Ценности Знаний" (KVI).
 */
@Slf4j
@Component
@Order(20)
@ConditionalOnProperty(name = "app.reranking.strategies.value-boost.enabled", havingValue = "true")
@RequiredArgsConstructor
public class ValueBasedRerankingStrategy implements RerankingStrategy {

    private final RerankingProperties properties;

    /**
     * {@inheritDoc}
     */
    @Override
    public List<Document> apply(List<Document> documents, String originalQuery) {
        if (documents == null || documents.isEmpty()) {
            return documents;
        }

        final double boostFactor = properties.strategies().valueBoost().boostFactor();
        log.debug("Применение ValueBasedRerankingStrategy с фактором {}", boostFactor);

        documents.forEach(doc -> {
            Object kviScoreObj = doc.getMetadata().get("kvi_score");
            if (kviScoreObj instanceof Number kviScore) {
                float kviNormalized = kviScore.floatValue() / 100.0f; // Нормализуем до [0, 1]
                float boost = kviNormalized * (float) boostFactor;

                float currentSimilarity = (float) doc.getMetadata().get("rerankedSimilarity");
                float newSimilarity = currentSimilarity + boost;
                doc.getMetadata().put("rerankedSimilarity", newSimilarity);

                log.trace("Документ ID {} получил KVI-буст: {} (KVI: {}, было: {}, стало: {})",
                        doc.getId(), boost, kviScore.intValue(), currentSimilarity, newSimilarity);
            }
        });

        return documents;
    }
}
