package com.svedentsov.qa.orchestration.runtime.source.tool;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeCorrelationIds;
import com.svedentsov.qa.orchestration.runtime.evidence.EvidenceRetrievalMethod;
import com.svedentsov.qa.orchestration.runtime.source.SourceHandle;
import com.svedentsov.qa.shared.security.RequestIdentity;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/** Exact-lineage reads. Every SQL path repeats current ACL and durable binding checks. */
@Repository
class SourceToolContentRepository {

    private static final int RAW_WINDOW_STRIDE_DIVISOR = 2;
    private static final int MAX_QUERY_TERMS = 12;
    private static final double MIN_VECTOR_SIMILARITY = 0.40d;
    private static final Pattern TOKEN_SEPARATOR = Pattern.compile("[^\\p{L}\\p{N}_-]+");
    private static final Set<String> STOP_WORDS = Set.of(
            "a", "an", "and", "are", "for", "from", "in", "is", "of", "on", "or", "the", "to",
            "а", "без", "в", "для", "и", "из", "или", "к", "на", "не", "о", "по", "с", "что"
    );

    private final DatabaseClient databaseClient;
    private final EmbeddingModel embeddingModel;

    SourceToolContentRepository(
            DatabaseClient databaseClient,
            Optional<EmbeddingModel> embeddingModel
    ) {
        this.databaseClient = Objects.requireNonNull(databaseClient, "databaseClient");
        this.embeddingModel = embeddingModel == null ? null : embeddingModel.orElse(null);
    }

    Mono<RawSlice> readRaw(
            AgentRuntimeCorrelationIds correlation,
            RequestIdentity identity,
            SourceHandle source,
            int offset,
            int maxCharacters,
            int maxBytes
    ) {
        AclSql acl = AclSql.from(identity);
        String sql = """
                SELECT substring(extraction.extracted_content FROM :startOffset FOR :fetchCharacters) AS excerpt,
                       char_length(extraction.extracted_content)::bigint AS total_chars,
                       octet_length(convert_to(extraction.extracted_content, 'UTF8'))::bigint AS total_bytes
                FROM agent_source_extraction_results extraction
                JOIN agent_source_versions version
                  ON version.source_id = extraction.source_id
                 AND version.version_id = extraction.version_id
                JOIN agent_sources source
                  ON source.source_id = version.source_id
                WHERE source.source_id = :sourceId
                  AND version.version_id = :versionId
                  AND version.content_hash = :contentHash
                  AND source.deleted_at IS NULL
                  AND version.deleted_at IS NULL
                  AND version.status = 'READY'
                  AND EXISTS (
                      SELECT 1
                      FROM agent_chat_branches requested_branch
                      WHERE requested_branch.session_id = :sessionId
                        AND requested_branch.branch_id = :branchId
                  )
                  AND EXISTS (
                      SELECT 1
                      FROM agent_session_artifact_bindings binding
                      WHERE binding.session_id = :sessionId
                        AND binding.branch_id = :branchId
                        AND binding.turn_id = :turnId
                        AND binding.source_id = source.source_id
                        AND binding.version_id = version.version_id
                  )
                  AND (%s)
                """.formatted(acl.predicate());
        DatabaseClient.GenericExecuteSpec spec = exactSpec(sql, correlation, source)
                .bind("startOffset", offset + 1)
                .bind("fetchCharacters", maxCharacters);
        spec = acl.bind(spec);
        return spec.map((row, metadata) -> {
                    String raw = row.get("excerpt", String.class);
                    long totalChars = number(row.get("total_chars"));
                    long totalBytes = number(row.get("total_bytes"));
                    String excerpt = truncateUtf8(raw, maxBytes, maxCharacters);
                    int returnedCharacters = excerpt.codePointCount(0, excerpt.length());
                    return new RawSlice(
                            rawChunkId(offset, returnedCharacters),
                            excerpt,
                            offset,
                            Math.min(totalChars, (long) offset + returnedCharacters),
                            totalChars,
                            totalBytes
                    );
                })
                .one();
    }

    Mono<List<SearchHit>> searchFts(
            AgentRuntimeCorrelationIds correlation,
            RequestIdentity identity,
            SourceHandle source,
            String query,
            int limit,
            int maxCharactersPerHit,
            int maxBytesPerHit
    ) {
        AclSql acl = AclSql.from(identity);
        String sql = indexedSearchSql(acl, """
                AND (
                    document.content_tsv @@ plainto_tsquery('public.russian_nostop', :query)
                    OR document.content ILIKE :phrasePattern ESCAPE '\\'
                )
                ORDER BY CASE WHEN document.content ILIKE :phrasePattern ESCAPE '\\' THEN 1 ELSE 0 END DESC,
                         ts_rank(document.content_tsv, plainto_tsquery('public.russian_nostop', :query)) DESC,
                         document.id
                LIMIT :limit
                """, """
                document.id,
                document.content,
                COALESCE(document.metadata ->> 'chunkId', document.metadata ->> 'chunk_id', document.id::text) AS chunk_id,
                GREATEST(
                    ts_rank(document.content_tsv, plainto_tsquery('public.russian_nostop', :query))::double precision,
                    CASE WHEN document.content ILIKE :phrasePattern ESCAPE '\\' THEN 1.0 ELSE 0.0 END
                ) AS score
                """);
        DatabaseClient.GenericExecuteSpec spec = exactSpec(sql, correlation, source)
                .bind("query", query)
                .bind("phrasePattern", containsPattern(query))
                .bind("limit", limit);
        spec = acl.bind(spec);
        return spec.map((row, metadata) -> new SearchHit(
                        requiredChunkId(row.get("chunk_id", String.class), row.get("id", UUID.class)),
                        truncateUtf8(row.get("content", String.class), maxBytesPerHit, maxCharactersPerHit),
                        EvidenceRetrievalMethod.FTS,
                        doubleNumber(row.get("score")),
                        null
                ))
                .all()
                .collectList();
    }

    Mono<List<SearchHit>> searchVector(
            AgentRuntimeCorrelationIds correlation,
            RequestIdentity identity,
            SourceHandle source,
            String query,
            int limit,
            int maxCharactersPerHit,
            int maxBytesPerHit
    ) {
        if (embeddingModel == null) {
            return Mono.error(new SourceToolException(
                    SourceToolFailureCode.RETRIEVAL_UNAVAILABLE,
                    "Vector retrieval is unavailable; use AUTO, FTS, or RAW.",
                    "method"
            ));
        }
        return Mono.fromCallable(() -> embeddingModel.embed(query))
                .subscribeOn(Schedulers.boundedElastic())
                .flatMap(vector -> searchVector(
                        correlation,
                        identity,
                        source,
                        vector,
                        limit,
                        maxCharactersPerHit,
                        maxBytesPerHit
                ));
    }

    private Mono<List<SearchHit>> searchVector(
            AgentRuntimeCorrelationIds correlation,
            RequestIdentity identity,
            SourceHandle source,
            float[] vector,
            int limit,
            int maxCharactersPerHit,
            int maxBytesPerHit
    ) {
        if (vector == null || vector.length == 0) {
            return Mono.error(new SourceToolException(
                    SourceToolFailureCode.RETRIEVAL_UNAVAILABLE,
                    "Vector retrieval returned no query embedding.",
                    "method"
            ));
        }
        AclSql acl = AclSql.from(identity);
        String sql = indexedSearchSql(acl, """
                AND document.embedding IS NOT NULL
                AND 1.0 - (document.embedding <=> :queryVector::vector) >= :minimumSimilarity
                ORDER BY document.embedding <=> :queryVector::vector ASC,
                         document.id
                LIMIT :limit
                """, """
                document.id,
                document.content,
                COALESCE(document.metadata ->> 'chunkId', document.metadata ->> 'chunk_id', document.id::text) AS chunk_id,
                (1.0 - (document.embedding <=> :queryVector::vector))::double precision AS score
                """);
        DatabaseClient.GenericExecuteSpec spec = exactSpec(sql, correlation, source)
                .bind("queryVector", Arrays.toString(vector))
                .bind("minimumSimilarity", MIN_VECTOR_SIMILARITY)
                .bind("limit", limit);
        spec = acl.bind(spec);
        return spec.map((row, metadata) -> new SearchHit(
                        requiredChunkId(row.get("chunk_id", String.class), row.get("id", UUID.class)),
                        truncateUtf8(row.get("content", String.class), maxBytesPerHit, maxCharactersPerHit),
                        EvidenceRetrievalMethod.VECTOR,
                        doubleNumber(row.get("score")),
                        null
                ))
                .all()
                .collectList();
    }

    Mono<List<SearchHit>> searchRaw(
            AgentRuntimeCorrelationIds correlation,
            RequestIdentity identity,
            SourceHandle source,
            String query,
            int limit,
            int maxCharactersPerHit,
            int maxBytesPerHit
    ) {
        List<String> terms = queryTerms(query);
        if (terms.isEmpty()) {
            return Mono.just(List.of());
        }
        AclSql acl = AclSql.from(identity);
        StringBuilder score = new StringBuilder();
        StringBuilder predicate = new StringBuilder();
        for (int index = 0; index < terms.size(); index++) {
            if (index > 0) {
                score.append(" + ");
                predicate.append(" OR ");
            }
            score.append("CASE WHEN lower(window_text) LIKE :termPattern")
                    .append(index)
                    .append(" ESCAPE '\\' THEN 1 ELSE 0 END");
            predicate.append("lower(window_text) LIKE :termPattern")
                    .append(index)
                    .append(" ESCAPE '\\'");
        }
        int windowCharacters = Math.max(1, maxCharactersPerHit);
        int stride = Math.max(1, windowCharacters / RAW_WINDOW_STRIDE_DIVISOR);
        String sql = """
                WITH authorized_raw AS (
                    SELECT extraction.extracted_content
                    FROM agent_source_extraction_results extraction
                    JOIN agent_source_versions version
                      ON version.source_id = extraction.source_id
                     AND version.version_id = extraction.version_id
                    JOIN agent_sources source
                      ON source.source_id = version.source_id
                    WHERE source.source_id = :sourceId
                      AND version.version_id = :versionId
                      AND version.content_hash = :contentHash
                      AND source.deleted_at IS NULL
                      AND version.deleted_at IS NULL
                      AND version.status = 'READY'
                      AND EXISTS (
                          SELECT 1
                          FROM agent_chat_branches requested_branch
                          WHERE requested_branch.session_id = :sessionId
                            AND requested_branch.branch_id = :branchId
                      )
                      AND EXISTS (
                          SELECT 1
                          FROM agent_session_artifact_bindings binding
                          WHERE binding.session_id = :sessionId
                            AND binding.branch_id = :branchId
                            AND binding.turn_id = :turnId
                            AND binding.source_id = source.source_id
                            AND binding.version_id = version.version_id
                      )
                      AND (%s)
                ), raw_windows AS (
                    SELECT start_offset,
                           substring(extracted_content FROM start_offset + 1 FOR :windowCharacters) AS window_text
                    FROM authorized_raw
                    CROSS JOIN LATERAL generate_series(
                        0,
                        GREATEST(char_length(extracted_content) - 1, 0),
                        :stride
                    ) AS offsets(start_offset)
                ), ranked AS (
                    SELECT start_offset,
                           window_text,
                           (%s)::double precision / :termCount AS score
                    FROM raw_windows
                    WHERE %s
                )
                SELECT start_offset,
                       window_text,
                       score
                FROM ranked
                ORDER BY score DESC, start_offset ASC
                LIMIT :limit
                """.formatted(acl.predicate(), score, predicate);
        DatabaseClient.GenericExecuteSpec spec = exactSpec(sql, correlation, source)
                .bind("windowCharacters", windowCharacters)
                .bind("stride", stride)
                .bind("termCount", terms.size())
                .bind("limit", limit);
        for (int index = 0; index < terms.size(); index++) {
            spec = spec.bind("termPattern" + index, containsPattern(terms.get(index).toLowerCase(Locale.ROOT)));
        }
        spec = acl.bind(spec);
        return spec.map((row, metadata) -> {
                    int startOffset = Math.toIntExact(number(row.get("start_offset")));
                    String excerpt = truncateUtf8(
                            row.get("window_text", String.class),
                            maxBytesPerHit,
                            maxCharactersPerHit
                    );
                    int characters = excerpt.codePointCount(0, excerpt.length());
                    return new SearchHit(
                            rawChunkId(startOffset, characters),
                            excerpt,
                            EvidenceRetrievalMethod.RAW,
                            doubleNumber(row.get("score")),
                            startOffset
                    );
                })
                .all()
                .collectList();
    }

    private String indexedSearchSql(AclSql acl, String retrievalPredicate, String projection) {
        return """
                SELECT %s
                FROM vector_store document
                JOIN agent_source_versions version
                  ON version.source_id::text = document.metadata ->> 'source_id'
                 AND version.version_id::text = document.metadata ->> 'version_id'
                 AND version.content_hash = document.metadata ->> 'content_hash'
                JOIN agent_sources source
                  ON source.source_id = version.source_id
                WHERE source.source_id = :sourceId
                  AND version.version_id = :versionId
                  AND version.content_hash = :contentHash
                  AND source.deleted_at IS NULL
                  AND version.deleted_at IS NULL
                  AND version.status = 'READY'
                  AND document.metadata ->> 'index_status' = 'INDEXED'
                  AND EXISTS (
                      SELECT 1
                      FROM agent_chat_branches requested_branch
                      WHERE requested_branch.session_id = :sessionId
                        AND requested_branch.branch_id = :branchId
                  )
                  AND EXISTS (
                      SELECT 1
                      FROM agent_session_artifact_bindings binding
                      WHERE binding.session_id = :sessionId
                        AND binding.branch_id = :branchId
                        AND binding.turn_id = :turnId
                        AND binding.source_id = source.source_id
                        AND binding.version_id = version.version_id
                  )
                  AND (%s)
                %s
                """.formatted(projection, acl.predicate(), retrievalPredicate);
    }

    private DatabaseClient.GenericExecuteSpec exactSpec(
            String sql,
            AgentRuntimeCorrelationIds correlation,
            SourceHandle source
    ) {
        return databaseClient.sql(sql)
                .bind("sourceId", source.sourceId())
                .bind("versionId", source.versionId())
                .bind("contentHash", source.contentHash())
                .bind("sessionId", correlation.sessionId())
                .bind("branchId", correlation.branchId())
                .bind("turnId", correlation.turnId());
    }

    private static List<String> queryTerms(String query) {
        String normalized = Normalizer.normalize(query, Normalizer.Form.NFKC)
                .toLowerCase(Locale.ROOT);
        LinkedHashSet<String> result = new LinkedHashSet<>();
        for (String token : TOKEN_SEPARATOR.split(normalized)) {
            String value = token.trim();
            if (!value.isEmpty() && !STOP_WORDS.contains(value)) {
                result.add(value);
                if (result.size() >= MAX_QUERY_TERMS) {
                    break;
                }
            }
        }
        if (result.isEmpty() && !normalized.isBlank()) {
            result.add(normalized.trim());
        }
        return List.copyOf(result);
    }

    static String truncateUtf8(String value, int maxBytes, int maxCharacters) {
        if (value == null || value.isEmpty() || maxBytes <= 0 || maxCharacters <= 0) {
            return "";
        }
        int index = 0;
        int characters = 0;
        int bytes = 0;
        while (index < value.length() && characters < maxCharacters) {
            int codePoint = value.codePointAt(index);
            String character = new String(Character.toChars(codePoint));
            int nextBytes = character.getBytes(StandardCharsets.UTF_8).length;
            if (bytes + nextBytes > maxBytes) {
                break;
            }
            bytes += nextBytes;
            characters++;
            index += Character.charCount(codePoint);
        }
        return value.substring(0, index);
    }

    private static String rawChunkId(long offset, long characterCount) {
        return "raw:" + offset + ":" + (offset + characterCount);
    }

    private static String requiredChunkId(String value, UUID fallback) {
        if (value != null && !value.isBlank()) {
            return value.trim();
        }
        return Objects.requireNonNull(fallback, "chunk id fallback").toString();
    }

    private static String containsPattern(String value) {
        String escaped = value
                .replace("\\", "\\\\")
                .replace("%", "\\%")
                .replace("_", "\\_");
        return "%" + escaped + "%";
    }

    private static long number(Object value) {
        if (value instanceof Number number) {
            return number.longValue();
        }
        throw new IllegalStateException("Database returned a non-numeric source coordinate");
    }

    private static double doubleNumber(Object value) {
        if (value instanceof Number number) {
            return number.doubleValue();
        }
        throw new IllegalStateException("Database returned a non-numeric retrieval score");
    }

    record RawSlice(
            String chunkId,
            String excerpt,
            long offset,
            long nextOffset,
            long totalCharacters,
            long totalBytes
    ) {
        RawSlice {
            chunkId = Objects.requireNonNull(chunkId, "chunkId");
            excerpt = excerpt == null ? "" : excerpt;
        }
    }

    record SearchHit(
            String chunkId,
            String excerpt,
            EvidenceRetrievalMethod retrievalMethod,
            Double score,
            Integer offset
    ) {
        SearchHit {
            chunkId = Objects.requireNonNull(chunkId, "chunkId");
            excerpt = excerpt == null ? "" : excerpt;
            retrievalMethod = Objects.requireNonNull(retrievalMethod, "retrievalMethod");
        }
    }

    private record AclSql(
            String ownerUserId,
            String ownerUsername,
            List<String> tenantIds,
            List<String> projectIds,
            String predicate
    ) {
        static AclSql from(RequestIdentity identity) {
            RequestIdentity required = Objects.requireNonNull(identity, "identity");
            String userId = normalize(required.userId());
            String username = normalize(required.username());
            List<String> tenants = normalized(required.tenantIds());
            List<String> projects = normalized(required.projectIds());
            List<String> clauses = new ArrayList<>();
            if (userId != null) {
                clauses.add("source.owner_id = :aclUserId");
                clauses.add("""
                        EXISTS (
                            SELECT 1
                              FROM agent_source_grants grant_row
                             WHERE grant_row.source_id = source.source_id
                               AND grant_row.grantee_user_id::text = :aclUserId
                               AND grant_row.permission = 'READ'
                               AND grant_row.revoked_at IS NULL
                        )
                        """.strip());
                clauses.add("""
                        EXISTS (
                            SELECT 1
                              FROM knowledge_space_memberships membership
                             WHERE membership.space_id = source.space_id
                               AND membership.user_id::text = :aclUserId
                               AND membership.permission = 'READ'
                               AND membership.revoked_at IS NULL
                        )
                        """.strip());
            }
            if (username != null && !username.equals(userId)) {
                clauses.add("source.owner_id = :aclUsername");
            }
            for (int index = 0; index < tenants.size(); index++) {
                clauses.add("(source.access_scope = 'TENANT' AND source.tenant_id = :aclTenant" + index + ")");
            }
            for (int index = 0; index < projects.size(); index++) {
                clauses.add("(source.access_scope = 'PROJECT' AND source.project_id::text = :aclProject" + index + ")");
            }
            String predicate = clauses.isEmpty() ? "FALSE" : String.join(" OR ", clauses);
            return new AclSql(userId, username, tenants, projects, predicate);
        }

        DatabaseClient.GenericExecuteSpec bind(DatabaseClient.GenericExecuteSpec sourceSpec) {
            DatabaseClient.GenericExecuteSpec spec = sourceSpec;
            if (ownerUserId != null) {
                spec = spec.bind("aclUserId", ownerUserId);
            }
            if (ownerUsername != null && !ownerUsername.equals(ownerUserId)) {
                spec = spec.bind("aclUsername", ownerUsername);
            }
            for (int index = 0; index < tenantIds.size(); index++) {
                spec = spec.bind("aclTenant" + index, tenantIds.get(index));
            }
            for (int index = 0; index < projectIds.size(); index++) {
                spec = spec.bind("aclProject" + index, projectIds.get(index));
            }
            return spec;
        }

        private static List<String> normalized(List<String> values) {
            if (values == null || values.isEmpty()) {
                return List.of();
            }
            return values.stream()
                    .map(AclSql::normalize)
                    .filter(Objects::nonNull)
                    .distinct()
                    .toList();
        }

        private static String normalize(String value) {
            return value == null || value.isBlank() ? null : value.trim();
        }
    }
}
