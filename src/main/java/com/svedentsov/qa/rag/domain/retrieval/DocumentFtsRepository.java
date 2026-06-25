package com.svedentsov.qa.rag.domain.retrieval;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.document.Document;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Mono;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

@Repository
@Slf4j
@RequiredArgsConstructor
public class DocumentFtsRepository {

    private final DatabaseClient databaseClient;
    private final ObjectMapper objectMapper;
    private static final Pattern NON_SEARCH_TOKEN_CHARS = Pattern.compile("[^\\p{L}\\p{N}_]+");
    private static final Pattern SAFE_DOC_TYPE = Pattern.compile("[A-Za-z0-9_.-]+");
    private static final Set<String> QUERY_STOP_WORDS = Set.of(
            "a", "an", "and", "answer", "does", "from", "has", "have", "is", "only", "source", "the", "this", "what", "which", "who"
    );

    public Mono<List<Document>> searchByKeywords(String keywords, int limit) {
        return searchByKeywords(keywords, limit, List.of());
    }

    public Mono<List<Document>> searchByKeywords(String keywords, int limit, List<String> docTypes) {
        String tsQueryString = toTsQuery(keywords);
        if (tsQueryString.isBlank()) {
            return Mono.just(List.of());
        }
        List<String> safeDocTypes = normalizeDocTypes(docTypes);
        log.debug("Running FTS search with query: {}", tsQueryString);

        StringBuilder sql = new StringBuilder("""
                SELECT id, content, metadata, ts_rank(content_tsv, to_tsquery('public.russian_nostop', :query)) as rank
                FROM vector_store
                WHERE content_tsv @@ to_tsquery('public.russian_nostop', :query)
                  AND COALESCE(metadata ->> 'index_status', 'INDEXED') = 'INDEXED'
                """);
        List<String> docTypeParams = new ArrayList<>();
        for (int i = 0; i < safeDocTypes.size(); i++) {
            docTypeParams.add(":docType" + i);
        }
        if (!docTypeParams.isEmpty()) {
            sql.append(" AND metadata ->> 'doc_type' IN (")
                    .append(String.join(", ", docTypeParams))
                    .append(")\n");
        }
        sql.append("""
                ORDER BY rank DESC
                LIMIT :limit
                """);

        DatabaseClient.GenericExecuteSpec spec = databaseClient.sql(sql.toString())
                .bind("query", tsQueryString)
                .bind("limit", limit);
        for (int i = 0; i < safeDocTypes.size(); i++) {
            spec = spec.bind("docType" + i, safeDocTypes.get(i));
        }

        return spec.map((row, metadata) -> {
                    UUID id = row.get("id", UUID.class);
                    String content = row.get("content", String.class);
                    String metaJson = row.get("metadata", String.class);
                    Map<String, Object> meta = parseMetadata(metaJson);
                    return new Document(id.toString(), content, meta);
                })
                .all()
                .collectList();
    }

    private List<String> normalizeDocTypes(List<String> docTypes) {
        if (docTypes == null || docTypes.isEmpty()) {
            return List.of();
        }
        return docTypes.stream()
                .map(type -> type == null ? "" : type.trim())
                .filter(type -> !type.isBlank())
                .filter(type -> SAFE_DOC_TYPE.matcher(type).matches())
                .distinct()
                .toList();
    }

    String toTsQuery(String keywords) {
        if (keywords == null) {
            return "";
        }
        String normalized = NON_SEARCH_TOKEN_CHARS.matcher(keywords).replaceAll(" ").trim();
        if (normalized.isBlank()) {
            return "";
        }
        return List.of(normalized.split("\\s+")).stream()
                .filter(token -> !token.isBlank())
                .filter(token -> !QUERY_STOP_WORDS.contains(token.toLowerCase(Locale.ROOT)))
                .distinct()
                .collect(Collectors.joining(" | "));
    }

    private Map<String, Object> parseMetadata(String metadataJson) {
        if (metadataJson == null || metadataJson.isBlank()) {
            return Collections.emptyMap();
        }
        try {
            return objectMapper.readValue(metadataJson, new TypeReference<>() {
            });
        } catch (JsonProcessingException e) {
            log.warn("Could not parse FTS result metadata: {}", metadataJson, e);
            return Collections.emptyMap();
        }
    }
}
