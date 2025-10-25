package com.example.ragollama.agent.strategy.domain;

import com.example.ragollama.agent.knowledgegraph.domain.GraphQueryService;
import com.example.ragollama.agent.strategy.model.ValueAssessmentResult;
import com.example.ragollama.monitoring.domain.RagAuditLogRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.document.Document;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Map;

/**
 * Сервис для детерминированного вычисления "Индекса Ценности Знаний" (KVI)
 * на основе многофакторного анализа.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class KnowledgeValueScoringService {

    private final GraphQueryService graphQueryService;
    private final RagAuditLogRepository auditLogRepository;

    private static final Map<String, Integer> AUTHORITY_MAP = Map.of(
            "Confluence-Policy", 100,
            "Confluence", 80,
            "JIRA", 60
    );
    private static final int DEFAULT_AUTHORITY = 50;

    /**
     * Асинхронно вычисляет полный KVI для документа.
     *
     * @param document Документ для оценки.
     * @return Mono с результатом оценки.
     */
    public Mono<ValueAssessmentResult> calculateValueScore(Document document) {
        Mono<Integer> connectivityMono = getConnectivityScore(document);
        Mono<Integer> recencyMono = Mono.just(getRecencyScore(document));
        Mono<Integer> authorityMono = Mono.just(getAuthorityScore(document));

        return Mono.zip(connectivityMono, recencyMono, authorityMono)
                .map(tuple -> {
                    int connectivity = tuple.getT1();
                    int recency = tuple.getT2();
                    int authority = tuple.getT3();

                    // Взвешенная формула: 40% связность, 30% авторитетность, 30% актуальность
                    int finalScore = (int) (connectivity * 0.4 + authority * 0.3 + recency * 0.3);

                    return new ValueAssessmentResult(
                            finalScore,
                            Map.of(
                                    "connectivity", connectivity,
                                    "recency", recency,
                                    "authority", authority
                            )
                    );
                });
    }

    private Mono<Integer> getConnectivityScore(Document document) {
        String entityId = (String) document.getMetadata().get("documentId");
        if (entityId == null) {
            return Mono.just(0);
        }
        // Считаем количество входящих и исходящих связей в графе
        String cypher = "MATCH (n {entityId: $entityId})-[r]-() RETURN count(r) as degree";
        return graphQueryService.executeQuery(cypher, Map.of("entityId", entityId))
                .next()
                .map(row -> ((Number) row.get("degree")).intValue())
                .map(degree -> Math.min(100, degree * 10)) // Простая эвристика: 10 очков за каждую связь
                .defaultIfEmpty(0);
    }

    private int getRecencyScore(Document document) {
        try {
            Object timestampObj = document.getMetadata().get("last_modified");
            if (timestampObj instanceof String timestampStr) {
                long daysOld = ChronoUnit.DAYS.between(OffsetDateTime.parse(timestampStr), OffsetDateTime.now());
                if (daysOld <= 7) return 100;
                if (daysOld <= 30) return 90;
                if (daysOld <= 180) return 70;
                if (daysOld <= 365) return 50;
                return 20;
            }
        } catch (Exception e) { /* ignore */ }
        return 50; // Средняя оценка по умолчанию
    }

    private int getAuthorityScore(Document document) {
        String source = (String) document.getMetadata().getOrDefault("source", "");
        return AUTHORITY_MAP.entrySet().stream()
                .filter(entry -> source.startsWith(entry.getKey()))
                .map(Map.Entry::getValue)
                .findFirst()
                .orElse(DEFAULT_AUTHORITY);
    }
}
