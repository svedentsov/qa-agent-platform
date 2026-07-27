package com.svedentsov.qa.rag.fast;

import com.svedentsov.qa.rag.domain.RagResponseProcessor;
import com.svedentsov.qa.rag.domain.model.RagAnswer;
import com.svedentsov.qa.rag.domain.model.SourceCitation;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

@Component
@RequiredArgsConstructor
public class FastRagFactAnswerBuilder {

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

    private final RagResponseProcessor responseProcessor;

    public Mono<RagAnswer> toAnswer(String query, List<FastRagFact> facts, long durationMs) {
        if (facts == null || facts.isEmpty()) {
            return Mono.empty();
        }
        Set<String> requestedAttributes = requestedFactAttributes(query);
        Set<String> foundAttributes = facts.stream().map(FastRagFact::attribute).collect(Collectors.toCollection(LinkedHashSet::new));
        if (!requestedAttributes.isEmpty() && !foundAttributes.containsAll(requestedAttributes)) {
            return Mono.empty();
        }
        Set<String> entities = facts.stream().map(FastRagFact::entity).collect(Collectors.toCollection(LinkedHashSet::new));
        if (entities.size() > 1 || hasConflictingFacts(facts)) {
            return Mono.empty();
        }
        String answer = formatFactAnswer(facts);
        if (answer == null || answer.isBlank()) {
            return Mono.empty();
        }
        List<SourceCitation> citations = factCitations(facts);
        answer = responseProcessor.stabilizeFinalAnswerFromSources(answer, citations, query);
        return Mono.just(new RagAnswer(
            answer,
            citations,
            List.of(),
            FastRagAnswerService.FAST_FACT_PROMPT_MARKER,
            null,
            null,
            0,
            durationMs,
            FastRagAnswerService.FAST_FACT_MODEL_NAME
        ));
    }

    public Set<String> requestedFactAttributes(String query) {
        String lower = query == null ? "" : query.toLowerCase(java.util.Locale.ROOT);
        Set<String> attributes = new LinkedHashSet<>();
        if (lower.contains("sla")) attributes.add("sla");
        boolean asksOwner = lower.contains("owner") || lower.contains("who")
            || lower.contains("владел") || lower.contains("кто");
        if (asksOwner && !OWNER_TOKEN_FIELD_PATTERN.matcher(lower).find())
            attributes.add("owner");
        boolean asksApiRateLimit = lower.contains("rate") && lower.contains("limit")
            || lower.contains("лимит")
                && (lower.contains("api") || lower.contains("апи"));
        if (asksApiRateLimit)
            attributes.add("rate_limit");
        boolean asksToken = lower.contains("token") || lower.contains("токен");
        boolean asksCodeBlock = lower.contains("code block");
        boolean mentionsCode = (lower.contains("code") && !asksCodeBlock) || lower.contains("код");
        boolean asksRollbackCode = (lower.contains("rollback") || lower.contains("откат")) && mentionsCode;
        boolean asksCacheTestCode = lower.contains("cache") && mentionsCode;
        boolean asksDistinctCode = mentionsCode
            && (!asksToken || DISTINCT_TOKEN_AND_CODE_PATTERN.matcher(lower).find());
        if (asksRollbackCode) {
            attributes.add("rollback_code");
        }
        if (asksCacheTestCode || (asksDistinctCode && !asksRollbackCode)) {
            attributes.add("code");
        }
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
        if (lower.contains("checklist")) attributes.add("checklist");
        return attributes;
    }

    private boolean hasConflictingFacts(List<FastRagFact> facts) {
        Map<String, Set<String>> valuesByAttribute = new java.util.LinkedHashMap<>();
        for (FastRagFact fact : facts) {
            valuesByAttribute.computeIfAbsent(fact.attribute(), ignored -> new LinkedHashSet<>()).add(fact.value());
        }
        return valuesByAttribute.values().stream().anyMatch(values -> values.size() > 1);
    }

    private String formatFactAnswer(List<FastRagFact> facts) {
        String entity = facts.get(0).entity();
        Map<String, String> values = new java.util.LinkedHashMap<>();
        for (FastRagFact fact : facts) {
            values.putIfAbsent(fact.attribute(), fact.value());
        }
        if (values.containsKey("sla") && values.containsKey("owner")) {
            return entity + ": SLA " + values.get("sla") + ", владелец " + values.get("owner") + ".";
        }
        return values.entrySet().stream()
            .map(entry -> factLabel(entry.getKey()) + ": " + entry.getValue() + ".")
            .distinct()
            .collect(Collectors.joining("\n"));
    }

    private List<SourceCitation> factCitations(List<FastRagFact> facts) {
        return facts.stream()
            .map(fact -> new SourceCitation(
                fact.sourceName(),
                trimSnippet(fact.sourceSpan()),
                factMetadata(fact),
                fact.id() == null ? fact.documentId() : fact.id().toString(),
                (float) fact.confidence()
            ))
            .toList();
    }

    private Map<String, Object> factMetadata(FastRagFact fact) {
        Map<String, Object> metadata = new java.util.LinkedHashMap<>();
        if (fact.metadata() != null) {
            metadata.putAll(fact.metadata());
        }
        metadata.put("fact_id", fact.id() == null ? "" : fact.id().toString());
        metadata.put("documentId", fact.documentId());
        metadata.put("source_version", fact.sourceVersion());
        metadata.put("source_type", fact.sourceType());
        metadata.put("attribute", fact.attribute());
        metadata.put("entity", fact.entity());
        metadata.put("source_offset_start", fact.sourceOffsetStart());
        metadata.put("source_offset_end", fact.sourceOffsetEnd());
        metadata.put("rag_fast_level", FastRagAnswerService.FAST_LEVEL_FACT_INDEX);
        metadata.put("rag_index_freshness", "INDEXED");
        metadata.putIfAbsent("rag_acl_decision", "INHERITED");
        return metadata;
    }

    private String factLabel(String attribute) {
        return switch (attribute) {
            case "sla" -> "SLA";
            case "owner" -> "Владелец";
            case "rate_limit" -> "Лимит API";
            case "rollback_code" -> "Код отката";
            case "code" -> "Код";
            case "token" -> "Точный токен";
            case "feature_flag" -> "Флаг функции";
            case "window" -> "Окно повторов в продакшене";
            case "support_tier" -> "Уровень поддержки";
            case "data_retention" -> "Срок хранения данных";
            case "maintenance_window" -> "Окно обслуживания";
            case "support_channel" -> "Канал поддержки";
            case "checklist" -> "Пункты QA-чек-листа";
            default -> attribute;
        };
    }

    private String trimSnippet(String value) {
        if (value == null || value.isBlank()) {
            return "";
        }
        String normalized = value.trim().replaceAll("\\s+", " ");
        return normalized.length() <= 320 ? normalized : normalized.substring(0, 317) + "...";
    }
}
