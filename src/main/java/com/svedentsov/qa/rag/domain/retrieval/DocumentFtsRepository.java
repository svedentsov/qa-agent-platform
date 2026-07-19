package com.svedentsov.qa.rag.domain.retrieval;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.assistant.contract.AssistantSourceFailureCode;
import com.svedentsov.qa.assistant.contract.AssistantSourceFailureFactory;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.document.Document;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Mono;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

@Repository
@Slf4j
public class DocumentFtsRepository {

    private final DatabaseClient databaseClient;
    private final ObjectMapper objectMapper;
    private final AssistantSourceFailureFactory sourceFailures;
    private static final Pattern NON_SEARCH_TOKEN_CHARS = Pattern.compile("[^\\p{L}\\p{N}_]+");
    private static final Pattern IDENTIFIER_TOKEN = Pattern.compile("\\b[A-Za-z][A-Za-z0-9]+(?:[-_][A-Za-z0-9]+)+\\b");
    private static final Pattern SAFE_DOC_TYPE = Pattern.compile("[A-Za-z0-9_.-]+");
    private static final Set<String> QUERY_STOP_WORDS = Set.of(
            "a", "an", "and", "answer", "configured", "does", "for", "from", "has", "have", "in", "is", "of", "on", "only", "source", "the", "this", "to", "what", "which", "who"
    );

    @Autowired
    public DocumentFtsRepository(
            DatabaseClient databaseClient,
            ObjectMapper objectMapper,
            AssistantSourceFailureFactory sourceFailures
    ) {
        this.databaseClient = databaseClient;
        this.objectMapper = objectMapper;
        this.sourceFailures = sourceFailures;
    }

    /** Compatibility constructor for focused repository tests. */
    public DocumentFtsRepository(DatabaseClient databaseClient, ObjectMapper objectMapper) {
        this(databaseClient, objectMapper, AssistantSourceFailureFactory.standalone());
    }

    public Mono<List<Document>> searchByKeywords(String keywords, int limit) {
        return searchByKeywords(keywords, limit, List.of());
    }

    public Mono<List<Document>> searchByKeywords(String keywords, int limit, List<String> docTypes) {
        return searchByKeywords(keywords, limit, docTypes, List.of());
    }

    public Mono<List<Document>> searchByKeywords(String keywords, int limit, List<String> docTypes, List<String> sourceNames) {
        return searchByKeywords(keywords, limit, docTypes, sourceNames, null);
    }

    public Mono<List<Document>> searchByKeywords(String keywords, int limit, List<String> docTypes, List<String> sourceNames, String userFileOwner) {
        String tsQueryString = toTsQuery(keywords);
        if (tsQueryString.isBlank()) {
            return Mono.just(List.of());
        }
        List<String> safeDocTypes = normalizeDocTypes(docTypes);
        List<String> safeSourceNames = normalizeSourceNames(sourceNames);
        String safeUserFileOwner = userFileOwner == null || userFileOwner.isBlank() ? null : userFileOwner.trim();
        List<String> exactTokens = identifierTokens(keywords);
        String exactRankExpression = exactTokens.isEmpty()
                ? "0"
                : java.util.stream.IntStream.range(0, exactTokens.size())
                .mapToObj(i -> "CASE WHEN content ILIKE :exactToken" + i
                        + " OR COALESCE(metadata ->> 'source', '') ILIKE :exactToken" + i
                        + " THEN 1 ELSE 0 END")
                .collect(Collectors.joining(" + "));
        String exactMatchPredicate = exactTokens.isEmpty()
                ? ""
                : java.util.stream.IntStream.range(0, exactTokens.size())
                .mapToObj(i -> "content ILIKE :exactToken" + i
                        + " OR COALESCE(metadata ->> 'source', '') ILIKE :exactToken" + i)
                .collect(Collectors.joining(" OR "));
        log.debug("Running FTS search with query: {}", tsQueryString);

        StringBuilder sql = new StringBuilder("""
                SELECT id, content, metadata::text AS metadata,
                       ts_rank(content_tsv, to_tsquery('public.russian_nostop', :query)) as rank,
                       %s as exact_rank
                FROM vector_store
                WHERE (%s)
                  AND COALESCE(metadata ->> 'index_status', 'INDEXED') = 'INDEXED'
                """.formatted(exactRankExpression, exactTokens.isEmpty()
                ? "content_tsv @@ to_tsquery('public.russian_nostop', :query)"
                : "content_tsv @@ to_tsquery('public.russian_nostop', :query) OR " + exactMatchPredicate));
        List<String> docTypeParams = new ArrayList<>();
        for (int i = 0; i < safeDocTypes.size(); i++) {
            docTypeParams.add(":docType" + i);
        }
        if (!docTypeParams.isEmpty()) {
            sql.append(" AND metadata ->> 'doc_type' IN (")
                    .append(String.join(", ", docTypeParams))
                    .append(")\n");
        }
        sql.append(DocumentFtsAccessFilter.sqlFor(safeDocTypes, safeUserFileOwner));
        List<String> sourceNameParams = new ArrayList<>();
        for (int i = 0; i < safeSourceNames.size(); i++) {
            sourceNameParams.add(":sourceName" + i);
        }
        if (!sourceNameParams.isEmpty()) {
            sql.append(" AND lower(metadata ->> 'source') IN (")
                    .append(String.join(", ", sourceNameParams))
                    .append(")\n");
        }
        sql.append("""
                ORDER BY exact_rank DESC, rank DESC
                LIMIT :limit
                """);

        DatabaseClient.GenericExecuteSpec spec = databaseClient.sql(sql.toString())
                .bind("query", tsQueryString)
                .bind("limit", limit);
        for (int i = 0; i < safeDocTypes.size(); i++) {
            spec = spec.bind("docType" + i, safeDocTypes.get(i));
        }
        for (int i = 0; i < exactTokens.size(); i++) {
            spec = spec.bind("exactToken" + i, "%" + exactTokens.get(i) + "%");
        }
        if (DocumentFtsAccessFilter.shouldBindUserFileOwner(safeDocTypes, safeUserFileOwner)) {
            spec = spec.bind("userFileOwner", safeUserFileOwner);
        }
        for (int i = 0; i < safeSourceNames.size(); i++) {
            spec = spec.bind("sourceName" + i, safeSourceNames.get(i).toLowerCase(Locale.ROOT));
        }

        return spec.map((row, metadata) -> toDocument(row.get("id", UUID.class), row.get("content", String.class), row.get("metadata", String.class), row.get("rank")))
                .all()
                .collectList();
    }

    public Mono<List<Document>> findIndexedByExplicitSources(List<UUID> knowledgePageIds, List<UUID> fileIds, int limit) {
        return findIndexedByExplicitSources(knowledgePageIds, fileIds, limit, null);
    }

    public Mono<List<Document>> findIndexedByExplicitSources(List<UUID> knowledgePageIds, List<UUID> fileIds, int limit, String keywords) {
        return findIndexedByExplicitSources(knowledgePageIds, fileIds, limit, keywords, null);
    }

    public Mono<List<Document>> findIndexedByExplicitSources(
            List<UUID> knowledgePageIds,
            List<UUID> fileIds,
            int limit,
            String keywords,
            String explicitSourceOwner
    ) {
        List<String> pageIds = normalizeUuidStrings(knowledgePageIds);
        List<String> sourceFileIds = normalizeUuidStrings(fileIds);
        if (pageIds.isEmpty() && sourceFileIds.isEmpty()) {
            return Mono.just(List.of());
        }
        String safeSourceOwner = explicitSourceOwner == null || explicitSourceOwner.isBlank()
                ? null
                : explicitSourceOwner.trim();
        if (!sourceFileIds.isEmpty() && safeSourceOwner == null) {
            return Mono.error(sourceFailures.failure(AssistantSourceFailureCode.SOURCE_FORBIDDEN, null));
        }
        boolean ranked = keywords != null && !keywords.isBlank();

        StringBuilder sql = new StringBuilder(ranked ? """
                SELECT id, content, metadata::text AS metadata,
                       ts_rank(content_tsv, plainto_tsquery('public.russian_nostop', :query)) as rank
                FROM vector_store
                WHERE COALESCE(metadata ->> 'index_status', 'INDEXED') = 'INDEXED'
                  AND (
                """ : """
                SELECT id, content, metadata::text AS metadata, 1.0 as rank
                FROM vector_store
                WHERE COALESCE(metadata ->> 'index_status', 'INDEXED') = 'INDEXED'
                  AND (
                """);

        List<String> filters = new ArrayList<>();
        List<String> pageParams = new ArrayList<>();
        for (int i = 0; i < pageIds.size(); i++) {
            pageParams.add(":knowledgePageId" + i);
        }
        if (!pageParams.isEmpty()) {
            filters.add(DocumentFtsAccessFilter.sqlForExplicitKnowledgePages(
                    pageParams,
                    safeSourceOwner
            ));
        }

        List<String> fileParams = new ArrayList<>();
        for (int i = 0; i < sourceFileIds.size(); i++) {
            fileParams.add(":sourceFileId" + i);
        }
        if (!fileParams.isEmpty()) {
            filters.add("""
                    (metadata ->> 'source_file_id' IN (%s)
                     AND EXISTS (
                         SELECT 1
                          FROM file_metadata explicit_file
                         WHERE explicit_file.id::text = metadata ->> 'source_file_id'
                            AND explicit_file.user_name = :explicitSourceOwner
                     ))
                    """.formatted(String.join(", ", fileParams)).trim());
        }

        sql.append(String.join("\n                   OR ", filters));
        sql.append(ranked ? """
                  )
                ORDER BY rank DESC,
                         lower(COALESCE(metadata ->> 'source', '')),
                         COALESCE(metadata ->> 'chunkId', metadata ->> 'chunk_id', ''),
                         id
                LIMIT :limit
                """ : """
                  )
                ORDER BY lower(COALESCE(metadata ->> 'source', '')),
                         COALESCE(metadata ->> 'chunkId', metadata ->> 'chunk_id', ''),
                         id
                LIMIT :limit
                """);

        DatabaseClient.GenericExecuteSpec spec = databaseClient.sql(sql.toString())
                .bind("limit", Math.max(1, limit));
        if (ranked) {
            spec = spec.bind("query", keywords);
        }
        for (int i = 0; i < pageIds.size(); i++) {
            spec = spec.bind("knowledgePageId" + i, pageIds.get(i));
        }
        for (int i = 0; i < sourceFileIds.size(); i++) {
            spec = spec.bind("sourceFileId" + i, sourceFileIds.get(i));
        }
        if (!sourceFileIds.isEmpty() || !pageIds.isEmpty() && safeSourceOwner != null) {
            spec = spec.bind("explicitSourceOwner", safeSourceOwner);
        }

        return spec.map((row, metadata) -> toDocument(row.get("id", UUID.class), row.get("content", String.class), row.get("metadata", String.class), row.get("rank")))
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

    private List<String> normalizeSourceNames(List<String> sourceNames) {
        if (sourceNames == null || sourceNames.isEmpty()) {
            return List.of();
        }
        return sourceNames.stream()
                .map(sourceName -> sourceName == null ? "" : sourceName.trim())
                .filter(sourceName -> !sourceName.isBlank())
                .filter(sourceName -> sourceName.length() <= 160)
                .distinct()
                .toList();
    }

    private List<String> normalizeUuidStrings(List<UUID> ids) {
        if (ids == null || ids.isEmpty()) {
            return List.of();
        }
        return ids.stream()
                .map(UUID::toString)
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

    private List<String> identifierTokens(String keywords) {
        if (keywords == null || keywords.isBlank()) {
            return List.of();
        }
        List<String> tokens = new ArrayList<>();
        java.util.regex.Matcher matcher = IDENTIFIER_TOKEN.matcher(keywords);
        while (matcher.find()) {
            String token = matcher.group();
            if (!tokens.contains(token)) {
                tokens.add(token);
            }
        }
        return tokens;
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

    private Document toDocument(UUID id, String content, String metaJson, Object rank) {
        Map<String, Object> meta = new LinkedHashMap<>(parseMetadata(metaJson));
        if (rank instanceof Number number) {
            meta.put("fts_rank", number.doubleValue());
        }
        return new Document(id == null ? null : id.toString(), content, meta);
    }
}
