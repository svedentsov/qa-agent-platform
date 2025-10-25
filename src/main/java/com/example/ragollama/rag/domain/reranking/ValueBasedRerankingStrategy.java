package com.example.ragollama.rag.domain.reranking;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.strategy.domain.KnowledgeValueAssessorAgent;
import com.example.ragollama.agent.strategy.model.ValueAssessmentResult;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.document.Document;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Map;

/**
 * Стратегия переранжирования, которая повышает оценку документов
 * с высоким "Индексом Ценности Знаний" (KVI).
 * <p>
 * Активируется свойством {@code app.reranking.strategies.value-boost.enabled=true}.
 */
@Slf4j
@Component
@Order(20) // Выполняется после KeywordBoost, но до Diversity
@ConditionalOnProperty(name = "app.reranking.strategies.value-boost.enabled", havingValue = "true")
@RequiredArgsConstructor
public class ValueBasedRerankingStrategy implements RerankingStrategy {

    private final KnowledgeValueAssessorAgent valueAssessorAgent;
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

        // Асинхронно и параллельно вычисляем KVI для каждого документа
        List<Document> updatedDocs = Flux.fromIterable(documents)
                .flatMap(doc -> {
                    AgentContext context = new AgentContext(Map.of("document", doc));
                    return valueAssessorAgent.execute(context)
                            .map(result -> (ValueAssessmentResult) result.details().get("valueAssessment"))
                            .map(assessment -> {
                                // Вычисляем "буст" на основе KVI
                                float kviScore = assessment.finalScore() / 100.0f; // Нормализуем до [0, 1]
                                float boost = kviScore * (float) boostFactor;

                                // Применяем буст к текущей оценке релевантности
                                float currentSimilarity = (float) doc.getMetadata().get("rerankedSimilarity");
                                float newSimilarity = currentSimilarity + boost;
                                doc.getMetadata().put("rerankedSimilarity", newSimilarity);

                                log.trace("Документ ID {} получил KVI-буст: {} (KVI: {}, было: {}, стало: {})",
                                        doc.getId(), boost, assessment.finalScore(), currentSimilarity, newSimilarity);
                                return doc;
                            })
                            .onErrorResume(e -> {
                                log.warn("Не удалось оценить ценность для документа ID {}. Буст не применен.", doc.getId(), e);
                                return Mono.just(doc); // В случае ошибки возвращаем исходный документ
                            });
                })
                .collectList()
                .block(); // Блокируем, так как интерфейс RerankingStrategy синхронный

        return updatedDocs;
    }
}
