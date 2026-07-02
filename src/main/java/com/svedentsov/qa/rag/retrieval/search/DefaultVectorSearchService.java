package com.svedentsov.qa.rag.retrieval.search;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.shared.exception.RetrievalException;
import com.svedentsov.qa.shared.metrics.MetricService;
import io.r2dbc.postgresql.codec.Json;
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
import java.util.regex.Pattern;

@Slf4j
@Service
@RequiredArgsConstructor
public class DefaultVectorSearchService implements VectorSearchService {

    private final DatabaseClient databaseClient;
    private final EmbeddingModel embeddingModel;
    private final MetricService metricService;
    private final ObjectMapper objectMapper;

    private static final int MAX_PARALLEL_EMBEDDINGS = 4;
    private static final Pattern SAFE_METADATA_KEY = Pattern.compile("[A-Za-z0-9_.-]+");

    private record RawSearchResult(String id, String content, String metadataJson, Double distance) {
    }

    @Override
    @Transactional(readOnly = true)
    public Mono<List<Document>> search(List<String> queries, int topK, double similarityThreshold, @Nullable Filter.Expression filter, @Nullable Integer efSearch) {
        return Flux.fromIterable(queries)
                .parallel(MAX_PARALLEL_EMBEDDINGS)
                .runOn(Schedulers.boundedElastic())
                .flatMap(query -> Mono.fromCallable(() -> embeddingModel.embed(query))
                        .flatMap(vector -> performSearch(vector, topK, similarityThreshold, filter, efSearch)))
                .sequential()
                .flatMap(Flux::fromIterable)
                .distinct(Document::getId)
                .collectList();
    }

    private Mono<List<Document>> performSearch(float[] vector, int limit, double threshold, Filter.Expression filter, Integer efSearch) {
        String vectorString = Arrays.toString(vector);
        StringBuilder sqlBuilder = new StringBuilder("""
                SELECT id, content, metadata, (embedding <=> :vector::vector) as distance
                FROM vector_store
                WHERE (embedding <=> :vector::vector) < :threshold
                """);

        Map<String, Object> params = new java.util.HashMap<>();
        params.put("vector", vectorString);
        params.put("threshold", 1.0 - threshold);
        params.put("limit", limit);

        if (filter != null) {
            sqlBuilder.append(" AND ").append(buildSecureCriteria(filter, params));
        }

        sqlBuilder.append(" ORDER BY distance ASC LIMIT :limit");

        DatabaseClient.GenericExecuteSpec spec = databaseClient.sql(sqlBuilder.toString());
        for (Map.Entry<String, Object> entry : params.entrySet()) {
            spec = spec.bind(entry.getKey(), entry.getValue());
        }

        DatabaseClient.GenericExecuteSpec finalSpec = spec;

        return metricService.recordTimer("rag.retrieval.vectors.db", () -> {
            Mono<Void> setup = efSearch != null
                    ? databaseClient.sql("SET LOCAL hnsw.ef_search = " + efSearch).then()
                    : Mono.empty();

            return setup.thenMany(finalSpec.fetch().all())
                    .map(this::mapRow)
                    .map(this::toDocument)
                    .collectList();
        }).onErrorMap(e -> {
            log.error("Vector Search Query Failed: {}", e.getMessage());
            return new RetrievalException("Vector database execution failed", e);
        });
    }

    String buildSecureCriteria(Filter.Expression expression, Map<String, Object> params) {
        return switch (expression.type()) {
            case AND -> "(" + buildSecureCriteria((Filter.Expression) expression.left(), params) + " AND " +
                    buildSecureCriteria((Filter.Expression) expression.right(), params) + ")";
            case OR -> "(" + buildSecureCriteria((Filter.Expression) expression.left(), params) + " OR " +
                    buildSecureCriteria((Filter.Expression) expression.right(), params) + ")";
            case EQ -> {
                String paramName = nextParamName(params);
                params.put(paramName, normalizeForJsonTextComparison(((Filter.Value) expression.right()).value()));
                yield metadataTextExpression(((Filter.Key) expression.left()).key()) + " = :" + paramName;
            }
            case IN -> {
                List<?> values = (List<?>) ((Filter.Value) expression.right()).value();
                yield buildMetadataInCriteria(((Filter.Key) expression.left()).key(), values, params);
            }
            default -> "1=1";
        };
    }

    private String buildMetadataInCriteria(String key, List<?> values, Map<String, Object> params) {
        validateMetadataKey(key);
        if (values == null || values.isEmpty()) {
            return "1=0";
        }

        List<String> predicates = values.stream()
                .map(value -> {
                    String paramName = nextParamName(params);
                    params.put(paramName, normalizeForJsonTextComparison(value));
                    if ("allowed_roles".equals(key)) {
                        return "jsonb_exists(metadata -> 'allowed_roles', :" + paramName + ")";
                    }
                    return metadataTextExpression(key) + " = :" + paramName;
                })
                .toList();
        return "(" + String.join(" OR ", predicates) + ")";
    }

    private String metadataTextExpression(String key) {
        validateMetadataKey(key);
        return "metadata ->> '" + key + "'";
    }

    private void validateMetadataKey(String key) {
        if (key == null || !SAFE_METADATA_KEY.matcher(key).matches()) {
            throw new IllegalArgumentException("Unsafe metadata filter key: " + key);
        }
    }

    private String nextParamName(Map<String, Object> params) {
        return "p" + params.size();
    }

    private String normalizeForJsonTextComparison(Object value) {
        return String.valueOf(value);
    }

    private RawSearchResult mapRow(Map<String, Object> row) {
        Object id = row.get("id");
        Object distance = row.get("distance");
        return new RawSearchResult(
                id != null ? id.toString() : "",
                (String) row.getOrDefault("content", ""),
                metadataJson(row.get("metadata")),
                distance instanceof Number n ? n.doubleValue() : 0.0
        );
    }

    String metadataJson(Object value) {
        if (value == null) {
            return "{}";
        }
        if (value instanceof String text) {
            return text;
        }
        if (value instanceof Json json) {
            return json.asString();
        }
        return value.toString();
    }

    private Document toDocument(RawSearchResult raw) {
        Map<String, Object> metadata = parseMetadata(raw.metadataJson());
        metadata.put("distance", raw.distance());
        metadata.put("score", 1.0 - raw.distance());
        return new Document(raw.id(), raw.content(), metadata);
    }

    private Map<String, Object> parseMetadata(String json) {
        try {
            return json == null ? Collections.emptyMap() : objectMapper.readValue(json, new TypeReference<>() {
            });
        } catch (JsonProcessingException e) {
            return Collections.emptyMap();
        }
    }
}
