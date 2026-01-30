package com.example.ragollama.rag.retrieval.search;

import com.example.ragollama.shared.exception.RetrievalException;
import com.example.ragollama.shared.metrics.MetricService;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.Nullable;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.document.Document;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.vectorstore.filter.Filter;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class DefaultVectorSearchService implements VectorSearchService {

    private final DatabaseClient databaseClient;
    private final EmbeddingModel embeddingModel;
    private final MetricService metricService;
    private final ObjectMapper objectMapper;

    private record RawSearchResult(String id, String content, String metadataJson, Double distance) { }

    @Override
    @Transactional(readOnly = true)
    public Mono<List<Document>> search(List<String> queries, int topK, double similarityThreshold, @Nullable Filter.Expression filter, @Nullable Integer efSearch) {
        return Flux.fromIterable(queries)
                .parallel()
                .runOn(Schedulers.boundedElastic())
                .flatMap(query -> Mono.fromCallable(() -> embeddingModel.embed(query))
                        .flatMap(embedding -> performReactiveSearch(embedding, topK, similarityThreshold, filter, efSearch)))
                .sequential()
                .flatMap(Flux::fromIterable)
                .distinct(Document::getId)
                .collectList();
    }

    private Mono<List<Document>> performReactiveSearch(float[] embedding, int topK, double threshold, Filter.Expression filter, Integer efSearch) {
        String vectorStr = Arrays.toString(embedding);
        String metadataWhereClause = buildMetadataWhereClause(filter);
        String sql = buildSql(metadataWhereClause);

        return metricService.recordTimer("rag.retrieval.vectors.r2dbc", () -> {
            Mono<Void> configMono = (efSearch != null)
                    ? databaseClient.sql("SET LOCAL hnsw.ef_search = " + efSearch).then()
                    : Mono.empty();

            return configMono.thenMany(
                            databaseClient.sql(sql)
                                    .bind("vector", vectorStr)
                                    .bind("threshold", 1.0 - threshold)
                                    .bind("limit", topK)
                                    .map((row, meta) -> new RawSearchResult(
                                            row.get("id", String.class),
                                            row.get("content", String.class),
                                            row.get("metadata", String.class),
                                            row.get("distance", Double.class)
                                    ))
                                    .all()
                    )
                    .publishOn(Schedulers.parallel())
                    .map(this::mapRawToDocument)
                    .collectList();
        }).onErrorMap(e -> {
            log.error("Ошибка R2DBC поиска: {}", e.getMessage());
            return new RetrievalException("Ошибка векторного поиска в БД", e);
        });
    }

    private Document mapRawToDocument(RawSearchResult raw) {
        Map<String, Object> metadata = parseMetadata(raw.metadataJson());
        metadata.put("distance", raw.distance());
        metadata.put("score", 1.0 - (raw.distance() != null ? raw.distance() : 0.0));
        return new Document(raw.id(), raw.content(), metadata);
    }

    private String buildSql(String metadataWhereClause) {
        return String.format("""
                SELECT id, content, metadata, (embedding <=> :vector::vector) as distance
                FROM vector_store
                WHERE (embedding <=> :vector::vector) < :threshold
                %s
                ORDER BY distance ASC
                LIMIT :limit
                """, metadataWhereClause.isEmpty() ? "" : "AND " + metadataWhereClause);
    }

    private String buildMetadataWhereClause(@Nullable Filter.Expression expression) {
        if (expression == null) {
            return "";
        }
        return convertExpression(expression);
    }

    private String convertExpression(Filter.Expression expr) {
        return switch (expr.type()) {
            case AND -> "(" + convertExpression((Filter.Expression) expr.left()) + " AND " + convertExpression((Filter.Expression) expr.right()) + ")";
            case OR -> "(" + convertExpression((Filter.Expression) expr.left()) + " OR " + convertExpression((Filter.Expression) expr.right()) + ")";
            case EQ -> buildComparison(expr, "=");
            case NE -> buildComparison(expr, "!=");
            case IN -> buildInComparison(expr);
            default -> {
                log.warn("Неподдерживаемый тип фильтра: {}. Фильтр игнорируется.", expr.type());
                yield "1=1";
            }
        };
    }

    private String buildComparison(Filter.Expression expr, String op) {
        String key = ((Filter.Key) expr.left()).key();
        Object value = ((Filter.Value) expr.right()).value();
        return String.format("metadata ->> '%s' %s '%s'", key, op, value);
    }

    private String buildInComparison(Filter.Expression expr) {
        String key = ((Filter.Key) expr.left()).key();
        Object value = ((Filter.Value) expr.right()).value();
        if (value instanceof List<?> list) {
            String values = list.stream()
                    .map(v -> "'" + v.toString() + "'")
                    .collect(Collectors.joining(","));
            return String.format("metadata ->> '%s' IN (%s)", key, values);
        }
        return "1=0";
    }

    private Map<String, Object> parseMetadata(String json) {
        if (json == null || json.isEmpty()) return Collections.emptyMap();
        try {
            return objectMapper.readValue(json, new TypeReference<>() {});
        } catch (JsonProcessingException e) {
            log.warn("Не удалось распарсить метаданные документа: {}", json);
            return Collections.emptyMap();
        }
    }
}
