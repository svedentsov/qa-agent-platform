package com.svedentsov.qa.rag.fast;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.indexing.IndexingRequest;
import io.r2dbc.postgresql.codec.Json;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Slf4j
@Service
@RequiredArgsConstructor
public class FastRagFactIndexService {

    private static final Pattern PLAN_SLA_PATTERN = Pattern.compile(
        "(?i)\\bplan\\s+([A-Za-z0-9_-]+)\\s+has\\s+SLA\\s+([^.;]+?)\\s+and\\s+owner\\s+([^.;]+?)(?=[.;]|$)");
    private static final Pattern API_RATE_LIMIT_PATTERN = Pattern.compile("(?i)\\bapi rate limit\\s*:\\s*([^.;]+)");
    private static final Pattern ROLLBACK_CODE_PATTERN = Pattern.compile("(?iu)(?:\\brollback code|код\\s+отката)\\s*[:=\\-]\\s*([A-Za-z0-9_-]+(?:-[A-Za-z0-9_-]+)*)");
    private static final Pattern CACHE_TEST_CODE_PATTERN = Pattern.compile("(?iu)(?:\\bcache test code|код(?:\\s+[^:.;]{1,40})?)\\s*[:=\\-]\\s*([A-Za-z0-9_-]+(?:-[A-Za-z0-9_-]+)*)");
    private static final Pattern EXACT_TOKEN_PATTERN = Pattern.compile("(?i)\\bexact\\s+(?:[a-z]+\\s+){0,4}token\\s*:\\s*([A-Za-z0-9][A-Za-z0-9_-]*(?:[-_][A-Za-z0-9]+)+)");
    private static final Pattern FEATURE_FLAG_PATTERN = Pattern.compile("(?i)\\bfeature flag\\s*:\\s*([A-Za-z0-9_-]+)");
    private static final Pattern RETRY_WINDOW_PATTERN = Pattern.compile("(?i)\\bproduction retry window is\\s*([^.;]+)");
    private static final Pattern OWNER_PATTERN = Pattern.compile(
        "(?iu)\\b(?:escalation owner|release gate owner|cache test owner|owner)\\s*[:=\\-]\\s*([^.;]+)"
            + "|\\b(?:owned by|owner is)\\s+([^.;]+)"
            + "|(?:ответственн(?:ый|ая|ое|ые)?)(?:\\s+за\\s+[^:.;]+)?\\s*[:=\\-]\\s*([^.;]+)"
            + "|(?:владелец)(?:\\s+[^:.;]{1,40})?\\s*[:=\\-]\\s*([^.;]+)"
            + "|(?:обрабатываются|сопровождаются)\\s+([^.;]+)"
    );
    private static final Pattern SUPPORT_TIER_PATTERN = Pattern.compile("(?i)\\b(?:support|service) tier\\s*[:=-]\\s*([^.;]+)");
    private static final Pattern DISTINCT_TOKEN_AND_CODE_PATTERN = Pattern.compile(
        "(?iu)(?:(?:\\btoken\\b|(?<![\\p{L}\\p{N}_])токен[\\p{L}]*)"
            + "(?:(?![.!?;\\n]).){0,80}(?:\\band\\b|(?<![\\p{L}\\p{N}_])и(?![\\p{L}\\p{N}_]))"
            + "(?:(?![.!?;\\n]).){0,40}(?:\\bcode\\b|(?<![\\p{L}\\p{N}_])код[\\p{L}]*)"
            + "|(?:\\bcode\\b|(?<![\\p{L}\\p{N}_])код[\\p{L}]*)"
            + "(?:(?![.!?;\\n]).){0,80}(?:\\band\\b|(?<![\\p{L}\\p{N}_])и(?![\\p{L}\\p{N}_]))"
            + "(?:(?![.!?;\\n]).){0,40}(?:\\btoken\\b|(?<![\\p{L}\\p{N}_])токен[\\p{L}]*))"
    );
    private static final Pattern OWNER_TOKEN_FIELD_PATTERN = Pattern.compile(
        "(?iu)(?:\\bowner[\\s_-]+token\\b|\\btoken[\\s_-]+owner\\b"
            + "|токен[\\p{L}]*\\s+владельц[\\p{L}]*|владельц[\\p{L}]*\\s+токен[\\p{L}]*)"
    );
    private static final Pattern DATA_RETENTION_PATTERN = Pattern.compile("(?iu)(?:\\bdata retention|срок\\s+хранения(?:\\s+[^:.;]+)?)\\s*[:=\\-]\\s*([^.;]+)");
    private static final Pattern MAINTENANCE_WINDOW_PATTERN = Pattern.compile("(?iu)(?:\\bmaintenance window|окно\\s+(?:поддержки|обслуживания))\\s*[:;=\\-]\\s*([^.;\\n]+)");
    private static final Pattern SUPPORT_CHANNEL_PATTERN = Pattern.compile("(?iu)(?:\\b(?:support channel|primary channel)|канал)\\s*[:;=\\-]\\s*([^.;\\n]+)");
    private static final Pattern NON_TOKEN = Pattern.compile("[^\\p{L}\\p{N}_-]+");

    private final DatabaseClient databaseClient;
    private final ObjectMapper objectMapper;

    public Mono<Void> replaceFacts(IndexingRequest request, Object sourceVersion, String cleanText, Map<String, Object> baseMetadata) {
        if (request == null || request.documentId() == null || cleanText == null || cleanText.isBlank()) {
            return Mono.empty();
        }
        List<FactDraft> drafts = extractFacts(request, sourceVersion, cleanText, baseMetadata);
        return deleteByDocumentId(request.documentId())
            .thenMany(Flux.fromIterable(drafts).concatMap(this::insertFact))
            .then()
            .doOnSuccess(ignored -> log.debug("Fast RAG fact index replaced {} facts for documentId={}", drafts.size(), request.documentId()));
    }

    public Mono<Void> deleteByDocumentIds(List<String> documentIds) {
        if (documentIds == null || documentIds.isEmpty()) {
            return Mono.empty();
        }
        return Flux.fromIterable(documentIds)
            .concatMap(this::deleteByDocumentId)
            .then();
    }

    public Mono<List<FastRagFact>> lookup(String query, int limit, List<String> docTypes) {
        return lookup(query, limit, docTypes, List.of());
    }

    public Mono<List<FastRagFact>> lookup(String query, int limit, List<String> docTypes, List<String> sourceNames) {
        List<String> attributes = attributesForQuery(query);
        if (attributes.isEmpty()) {
            return Mono.just(List.of());
        }

        StringBuilder sql = new StringBuilder("""
            SELECT id, document_id, source_name, source_type, source_version, entity, attribute, value,
                   confidence, source_span, source_offset_start, source_offset_end, metadata::text AS metadata
            FROM rag_fast_facts
            WHERE attribute IN (
            """);
        List<String> attributeParams = new ArrayList<>();
        for (int i = 0; i < attributes.size(); i++) {
            attributeParams.add(":attribute" + i);
        }
        sql.append(String.join(", ", attributeParams)).append(")\n");

        List<String> safeDocTypes = safeDocTypes(docTypes);
        List<String> docTypeParams = new ArrayList<>();
        for (int i = 0; i < safeDocTypes.size(); i++) {
            docTypeParams.add(":docType" + i);
        }
        if (!docTypeParams.isEmpty()) {
            sql.append(" AND source_type IN (").append(String.join(", ", docTypeParams)).append(")\n");
        }
        List<String> safeSourceNames = safeSourceNames(sourceNames);
        List<String> sourceNameParams = new ArrayList<>();
        for (int i = 0; i < safeSourceNames.size(); i++) {
            sourceNameParams.add(":sourceName" + i);
        }
        if (!sourceNameParams.isEmpty()) {
            sql.append(" AND lower(source_name) IN (").append(String.join(", ", sourceNameParams)).append(")\n");
        }
        sql.append("""
            ORDER BY confidence DESC, created_at DESC
            LIMIT :limit
            """);

        DatabaseClient.GenericExecuteSpec spec = databaseClient.sql(sql.toString())
            .bind("limit", Math.max(1, limit));
        for (int i = 0; i < attributes.size(); i++) {
            spec = spec.bind("attribute" + i, attributes.get(i));
        }
        for (int i = 0; i < safeDocTypes.size(); i++) {
            spec = spec.bind("docType" + i, safeDocTypes.get(i));
        }
        for (int i = 0; i < safeSourceNames.size(); i++) {
            spec = spec.bind("sourceName" + i, safeSourceNames.get(i).toLowerCase(Locale.ROOT));
        }

        String normalizedQuery = normalize(query);
        return spec.map((row, metadata) -> new FastRagFact(
                row.get("id", UUID.class),
                row.get("document_id", String.class),
                row.get("source_name", String.class),
                row.get("source_type", String.class),
                row.get("source_version", String.class),
                row.get("entity", String.class),
                row.get("attribute", String.class),
                row.get("value", String.class),
                row.get("confidence", Double.class) == null ? 0.0 : row.get("confidence", Double.class),
                row.get("source_span", String.class),
                row.get("source_offset_start", Integer.class),
                row.get("source_offset_end", Integer.class),
                parseMetadata(row.get("metadata", String.class))
            ))
            .all()
            .filter(fact -> matchesEntity(normalizedQuery, fact.entity()))
            .take(Math.max(1, limit))
            .collectList();
    }

    private Mono<Void> deleteByDocumentId(String documentId) {
        return databaseClient.sql("DELETE FROM rag_fast_facts WHERE document_id = :documentId")
            .bind("documentId", documentId)
            .then();
    }

    private Mono<Void> insertFact(FactDraft fact) {
        String metadataJson;
        try {
            metadataJson = objectMapper.writeValueAsString(fact.metadata());
        } catch (JsonProcessingException e) {
            return Mono.error(e);
        }
        return databaseClient.sql("""
                INSERT INTO rag_fast_facts (
                    document_id, source_name, source_type, source_version, entity, entity_normalized,
                    attribute, value, confidence, source_span, source_offset_start, source_offset_end, metadata
                )
                VALUES (
                    :documentId, :sourceName, :sourceType, :sourceVersion, :entity, :entityNormalized,
                    :attribute, :value, :confidence, :sourceSpan, :sourceOffsetStart, :sourceOffsetEnd, :metadata::jsonb
                )
                """)
            .bind("documentId", fact.documentId())
            .bind("sourceName", fact.sourceName())
            .bind("sourceType", fact.sourceType())
            .bind("sourceVersion", fact.sourceVersion())
            .bind("entity", fact.entity())
            .bind("entityNormalized", normalize(fact.entity()))
            .bind("attribute", fact.attribute())
            .bind("value", fact.value())
            .bind("confidence", fact.confidence())
            .bind("sourceSpan", fact.sourceSpan())
            .bind("sourceOffsetStart", fact.sourceOffsetStart())
            .bind("sourceOffsetEnd", fact.sourceOffsetEnd())
            .bind("metadata", Json.of(metadataJson))
            .then();
    }

    private List<FactDraft> extractFacts(IndexingRequest request, Object sourceVersion, String text, Map<String, Object> baseMetadata) {
        List<FactDraft> facts = new ArrayList<>();
        collectPlanFacts(facts, request, sourceVersion, text, baseMetadata);
        collectSingleField(facts, request, sourceVersion, text, baseMetadata, API_RATE_LIMIT_PATTERN, "API", "rate_limit");
        collectSingleField(facts, request, sourceVersion, text, baseMetadata, ROLLBACK_CODE_PATTERN, "Rollback", "rollback_code");
        collectSingleField(facts, request, sourceVersion, text, baseMetadata, CACHE_TEST_CODE_PATTERN, "Cache test", "code");
        collectSingleField(facts, request, sourceVersion, text, baseMetadata, EXACT_TOKEN_PATTERN, "Exact token", "token");
        collectSingleField(facts, request, sourceVersion, text, baseMetadata, FEATURE_FLAG_PATTERN, "RAG", "feature_flag");
        collectSingleField(facts, request, sourceVersion, text, baseMetadata, RETRY_WINDOW_PATTERN, "Production retry", "window");
        collectSingleField(facts, request, sourceVersion, text, baseMetadata, OWNER_PATTERN, "Owner", "owner");
        collectSingleField(facts, request, sourceVersion, text, baseMetadata, SUPPORT_TIER_PATTERN, "Support", "support_tier");
        collectSingleField(facts, request, sourceVersion, text, baseMetadata, DATA_RETENTION_PATTERN, "Data", "data_retention");
        collectSingleField(facts, request, sourceVersion, text, baseMetadata, MAINTENANCE_WINDOW_PATTERN, "Maintenance", "maintenance_window");
        collectSingleField(facts, request, sourceVersion, text, baseMetadata, SUPPORT_CHANNEL_PATTERN, "Support", "support_channel");
        return facts;
    }

    private void collectPlanFacts(List<FactDraft> facts, IndexingRequest request, Object sourceVersion, String text, Map<String, Object> baseMetadata) {
        Matcher matcher = PLAN_SLA_PATTERN.matcher(text);
        while (matcher.find()) {
            String entity = matcher.group(1).trim() + " plan";
            String span = matcher.group().trim();
            facts.add(fact(request, sourceVersion, baseMetadata, entity, "sla", matcher.group(2).trim(), span, matcher.start(), matcher.end()));
            facts.add(fact(request, sourceVersion, baseMetadata, entity, "owner", matcher.group(3).trim(), span, matcher.start(), matcher.end()));
        }
    }

    private void collectSingleField(List<FactDraft> facts, IndexingRequest request, Object sourceVersion, String text,
                                    Map<String, Object> baseMetadata, Pattern pattern, String entity, String attribute) {
        Matcher matcher = pattern.matcher(text);
        while (matcher.find()) {
            String value = firstMatchedGroup(matcher);
            if (value == null || value.isBlank()) {
                continue;
            }
            facts.add(fact(request, sourceVersion, baseMetadata, entity, attribute, value,
                matcher.group().trim(), matcher.start(), matcher.end()));
        }
    }

    private String firstMatchedGroup(Matcher matcher) {
        for (int i = 1; i <= matcher.groupCount(); i++) {
            String value = matcher.group(i);
            if (value != null && !value.isBlank()) {
                return value.trim();
            }
        }
        return null;
    }

    private FactDraft fact(IndexingRequest request, Object sourceVersion, Map<String, Object> baseMetadata, String entity,
                           String attribute, String value, String sourceSpan, int start, int end) {
        Map<String, Object> metadata = new LinkedHashMap<>();
        if (baseMetadata != null) {
            metadata.putAll(baseMetadata);
        }
        metadata.put("rag_fast_level", "L2_FAST_FACT_INDEX");
        metadata.put("rag_index_freshness", "INDEXED");
        metadata.put("rag_acl_decision", "INHERITED");
        return new FactDraft(
            request.documentId(),
            request.sourceName(),
            String.valueOf(metadata.getOrDefault("doc_type", "unknown")),
            sourceVersion == null ? "" : String.valueOf(sourceVersion),
            entity,
            attribute,
            value,
            1.0,
            sourceSpan,
            start,
            end,
            metadata
        );
    }

    private List<String> attributesForQuery(String query) {
        String lower = query == null ? "" : query.toLowerCase(Locale.ROOT);
        Set<String> attributes = new LinkedHashSet<>();
        if (lower.contains("sla")) attributes.add("sla");
        boolean asksOwner = lower.contains("owner") || lower.contains("who")
            || lower.contains("владел") || lower.contains("кто");
        if (asksOwner && !OWNER_TOKEN_FIELD_PATTERN.matcher(lower).find())
            attributes.add("owner");
        if ((lower.contains("rate") && lower.contains("limit")) || lower.contains("лимит"))
            attributes.add("rate_limit");
        boolean asksToken = lower.contains("token") || lower.contains("токен");
        boolean asksCodeBlock = lower.contains("code block");
        boolean mentionsCode = (lower.contains("code") && !asksCodeBlock) || lower.contains("код");
        boolean asksRollbackCode = (lower.contains("rollback") || lower.contains("откат")) && mentionsCode;
        boolean asksCacheTestCode = lower.contains("cache") && mentionsCode;
        boolean asksDistinctCode = mentionsCode
            && (!asksToken || DISTINCT_TOKEN_AND_CODE_PATTERN.matcher(lower).find());
        if (asksRollbackCode) attributes.add("rollback_code");
        if (asksCacheTestCode || (asksDistinctCode && !asksRollbackCode)) attributes.add("code");
        if (asksToken) attributes.add("token");
        if (lower.contains("flag") || lower.contains("флаг")) attributes.add("feature_flag");
        boolean asksMaintenanceWindow = (lower.contains("maintenance") && (lower.contains("window") || lower.contains("окно")))
            || (lower.contains("окно") && lower.contains("поддерж"));
        if (asksMaintenanceWindow) {
            attributes.add("maintenance_window");
        } else if (lower.contains("window") || lower.contains("окно")) {
            attributes.add("window");
        }
        if (lower.contains("support tier") || lower.contains("tier")) attributes.add("support_tier");
        if (lower.contains("retention") || lower.contains("хран")) attributes.add("data_retention");
        if (lower.contains("support channel") || lower.contains("primary channel") || lower.contains("channel") || lower.contains("канал"))
            attributes.add("support_channel");
        return List.copyOf(attributes);
    }

    private boolean matchesEntity(String normalizedQuery, String entity) {
        String normalizedEntity = normalize(entity);
        if (normalizedEntity.isBlank()) {
            return true;
        }
        if (normalizedQuery.contains(normalizedEntity)) {
            return true;
        }
        List<String> entityTokens = List.of(normalizedEntity.split(" "));
        if (entityTokens.size() == 1) {
            return normalizedQuery.contains(entityTokens.get(0));
        }
        long matched = entityTokens.stream().filter(normalizedQuery::contains).count();
        int requiredMatches = entityTokens.size() <= 2 ? entityTokens.size() : entityTokens.size() - 1;
        return matched >= requiredMatches;
    }

    private List<String> safeDocTypes(List<String> docTypes) {
        if (docTypes == null || docTypes.isEmpty()) {
            return List.of();
        }
        return docTypes.stream()
            .filter(type -> type != null && type.matches("[A-Za-z0-9_.-]+"))
            .distinct()
            .toList();
    }

    private List<String> safeSourceNames(List<String> sourceNames) {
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

    private String normalize(String value) {
        if (value == null) {
            return "";
        }
        return NON_TOKEN.matcher(value.toLowerCase(Locale.ROOT)).replaceAll(" ").trim().replaceAll("\\s+", " ");
    }

    private Map<String, Object> parseMetadata(String metadataJson) {
        if (metadataJson == null || metadataJson.isBlank()) {
            return Map.of();
        }
        try {
            return objectMapper.readValue(metadataJson, new TypeReference<>() {
            });
        } catch (JsonProcessingException e) {
            return Map.of();
        }
    }

    private record FactDraft(
        String documentId,
        String sourceName,
        String sourceType,
        String sourceVersion,
        String entity,
        String attribute,
        String value,
        double confidence,
        String sourceSpan,
        int sourceOffsetStart,
        int sourceOffsetEnd,
        Map<String, Object> metadata
    ) {
    }
}
