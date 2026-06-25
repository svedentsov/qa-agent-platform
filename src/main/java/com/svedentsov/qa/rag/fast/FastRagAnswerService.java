package com.svedentsov.qa.rag.fast;

import com.svedentsov.qa.rag.api.dto.RagQueryRequest;
import com.svedentsov.qa.rag.domain.RagResponseProcessor;
import com.svedentsov.qa.rag.domain.model.RagAnswer;
import com.svedentsov.qa.rag.domain.model.SourceCitation;
import lombok.RequiredArgsConstructor;
import org.springframework.ai.document.Document;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Service
@RequiredArgsConstructor
public class FastRagAnswerService {

    public static final String FAST_MODEL_NAME = "fast-extractive";
    public static final String FAST_INDEXED_MODEL_NAME = "fast-indexed-extractive";
    public static final String FAST_FACT_MODEL_NAME = "fast-fact-index";
    public static final String FAST_PROMPT_MARKER = "FAST_EXTRACTIVE";
    public static final String FAST_INDEXED_PROMPT_MARKER = "FAST_INDEXED_EXTRACTIVE";
    public static final String FAST_FACT_PROMPT_MARKER = "FAST_FACT_INDEX";
    public static final String FAST_LEVEL_EXPLICIT = "L4_FAST_EXPLICIT_EXTRACTIVE";
    public static final String FAST_LEVEL_INDEXED = "L3_L4_FAST_INDEXED_EXTRACTIVE";
    public static final String FAST_LEVEL_FACT_INDEX = "L2_FAST_FACT_INDEX";
    private static final int INDEXED_MIN_SCORE = 2;
    private static final double INDEXED_MIN_CONFIDENCE = 0.55;

    private static final Pattern PLAN_SLA_PATTERN = Pattern.compile(
            "(?i)\\bplan\\s+([A-Za-z0-9_-]+)\\s+has\\s+SLA\\s+([^.;]+?)\\s+and\\s+owner\\s+([^.;]+?)(?=[.;]|$)");
    private static final Pattern API_RATE_LIMIT_PATTERN = Pattern.compile("(?i)\\bapi rate limit\\s*:\\s*([^.;]+)");
    private static final Pattern ROLLBACK_CODE_PATTERN = Pattern.compile("(?i)\\brollback code\\s*:\\s*([A-Za-z0-9_-]+(?:-[A-Za-z0-9_-]+)*)");
    private static final Pattern CACHE_TEST_CODE_PATTERN = Pattern.compile("(?i)\\bcache test code\\s*:\\s*([A-Za-z0-9_-]+(?:-[A-Za-z0-9_-]+)*)");
    private static final Pattern EXACT_TOKEN_PATTERN = Pattern.compile("(?i)\\bexact\\s+(?:[a-z]+\\s+){0,4}token\\s*:\\s*([A-Za-z0-9][A-Za-z0-9_-]*(?:[-_][A-Za-z0-9]+)+)");
    private static final Pattern FEATURE_FLAG_PATTERN = Pattern.compile("(?i)\\bfeature flag\\s*:\\s*([A-Za-z0-9_-]+)");
    private static final Pattern RETRY_WINDOW_PATTERN = Pattern.compile("(?i)\\bproduction retry window is\\s*([^.;]+)");
    private static final Pattern OWNER_PATTERN = Pattern.compile("(?i)\\b(?:escalation owner|release gate owner|cache test owner|owner)\\s*:\\s*([A-Z][A-Za-z0-9_-]*(?:\\s+[A-Z][A-Za-z0-9_-]*){0,3})\\b");

    private static final Set<String> STOP_WORDS = Set.of(
            "a", "an", "and", "answer", "does", "from", "has", "have", "is", "only", "source", "the", "this", "what", "which", "who",
            "\u0432", "\u0438", "\u0438\u0437", "\u043a", "\u043a\u0430\u043a\u043e\u0439", "\u043a\u0430\u043a\u0430\u044f", "\u043a\u0430\u043a\u043e\u0435",
            "\u043a\u0442\u043e", "\u043d\u0430", "\u043f\u043e", "\u0443", "\u0447\u0442\u043e", "\u044d\u0442\u043e\u043c\u0443"
    );
    private static final String NO_ANSWER = "\u042f \u043d\u0435 \u043d\u0430\u0448\u0435\u043b \u0438\u043d\u0444\u043e\u0440\u043c\u0430\u0446\u0438\u0438 \u043f\u043e \u044d\u0442\u043e\u043c\u0443 \u0432\u043e\u043f\u0440\u043e\u0441\u0443 \u0432 \u0432\u044b\u0431\u0440\u0430\u043d\u043d\u044b\u0445 \u0438\u0441\u0442\u043e\u0447\u043d\u0438\u043a\u0430\u0445.";

    private final FastRagEligibilityPolicy eligibilityPolicy;
    private final FastRagDocumentProvider documentProvider;
    private final FastRagFactIndexService factIndexService;
    private final RagResponseProcessor responseProcessor;

    public boolean isEligible(RagQueryRequest request) {
        return eligibilityPolicy.isEligible(request);
    }

    public Mono<RagAnswer> answer(RagQueryRequest request) {
        if (!isEligible(request)) {
            return Mono.empty();
        }
        long startedNanos = System.nanoTime();
        return factIndexAnswer(request, startedNanos)
                .switchIfEmpty(documentProvider.resolve(request)
                        .flatMap(documentSet -> toAnswer(request.query(), documentSet, elapsedMs(startedNanos))));
    }

    private Mono<RagAnswer> factIndexAnswer(RagQueryRequest request, long startedNanos) {
        if (!eligibilityPolicy.isIndexedLookupEligible(request)) {
            return Mono.empty();
        }
        int limit = Math.max(1, Math.min(request.topK(), documentProvider.maxIndexedDocuments()));
        return factIndexService.lookup(request.query(), limit * 3, documentProvider.indexedDocTypes())
                .flatMap(facts -> toFactAnswer(request.query(), facts, elapsedMs(startedNanos)));
    }

    private Mono<RagAnswer> toFactAnswer(String query, List<FastRagFact> facts, long durationMs) {
        if (facts == null || facts.isEmpty()) {
            return Mono.empty();
        }
        Set<String> requestedAttributes = requestedFactAttributes(query);
        Set<String> foundAttributes = facts.stream().map(FastRagFact::attribute).collect(java.util.stream.Collectors.toCollection(LinkedHashSet::new));
        if (!requestedAttributes.isEmpty() && !foundAttributes.containsAll(requestedAttributes)) {
            return Mono.empty();
        }
        Set<String> entities = facts.stream().map(FastRagFact::entity).collect(java.util.stream.Collectors.toCollection(LinkedHashSet::new));
        if (entities.size() > 1) {
            return Mono.empty();
        }
        if (hasConflictingFacts(facts)) {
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
                FAST_FACT_PROMPT_MARKER,
                null,
                null,
                0,
                durationMs,
                FAST_FACT_MODEL_NAME
        ));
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
            return entity + ": SLA " + values.get("sla") + ", owner " + values.get("owner") + ".";
        }
        return values.entrySet().stream()
                .map(entry -> factLabel(entry.getKey()) + ": " + entry.getValue() + ".")
                .distinct()
                .collect(java.util.stream.Collectors.joining("\n"));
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
        metadata.put("rag_fast_level", FAST_LEVEL_FACT_INDEX);
        metadata.put("rag_index_freshness", "INDEXED");
        metadata.putIfAbsent("rag_acl_decision", "INHERITED");
        return metadata;
    }

    private Set<String> requestedFactAttributes(String query) {
        String lower = query == null ? "" : query.toLowerCase(Locale.ROOT);
        Set<String> attributes = new LinkedHashSet<>();
        if (lower.contains("sla")) attributes.add("sla");
        if (lower.contains("owner") || lower.contains("who") || lower.contains("\u0432\u043b\u0430\u0434\u0435\u043b") || lower.contains("\u043a\u0442\u043e")) attributes.add("owner");
        if ((lower.contains("rate") && lower.contains("limit")) || lower.contains("\u043b\u0438\u043c\u0438\u0442")) attributes.add("rate_limit");
        if (lower.contains("rollback") && lower.contains("code")) attributes.add("rollback_code");
        if (lower.contains("code") || lower.contains("\u043a\u043e\u0434")) attributes.add("code");
        if (lower.contains("token") || lower.contains("\u0442\u043e\u043a\u0435\u043d")) attributes.add("token");
        if (lower.contains("flag") || lower.contains("\u0444\u043b\u0430\u0433")) attributes.add("feature_flag");
        if (lower.contains("window") || lower.contains("\u043e\u043a\u043d\u043e")) attributes.add("window");
        return attributes;
    }

    private String factLabel(String attribute) {
        return switch (attribute) {
            case "sla" -> "SLA";
            case "owner" -> "Owner";
            case "rate_limit" -> "API rate limit";
            case "rollback_code" -> "Rollback code";
            case "code" -> "Code";
            case "token" -> "Exact token";
            case "feature_flag" -> "Feature flag";
            case "window" -> "Production retry window";
            default -> attribute;
        };
    }

    private Mono<RagAnswer> toAnswer(String query, FastRagDocumentSet documentSet, long durationMs) {
        List<Document> documents = documentSet.documents();
        List<SourceCitation> citations = citations(documents, query);
        AnswerDraft draft = answerDraft(query, documents);
        if (documentSet.isIndexed() && !isIndexedDraftConfident(draft)) {
            return Mono.empty();
        }
        String answer = draft.text();
        answer = responseProcessor.stabilizeFinalAnswerFromSources(answer, citations, query);
        return Mono.just(new RagAnswer(
                answer,
                citations,
                List.of(),
                documentSet.isIndexed() ? FAST_INDEXED_PROMPT_MARKER : FAST_PROMPT_MARKER,
                null,
                null,
                0,
                durationMs,
                documentSet.isIndexed() ? FAST_INDEXED_MODEL_NAME : FAST_MODEL_NAME
        ));
    }

    private AnswerDraft answerDraft(String query, List<Document> documents) {
        String structuredAnswer = structuredAnswer(query, documents);
        if (structuredAnswer != null && !structuredAnswer.isBlank()) {
            return new AnswerDraft(structuredAnswer, Integer.MAX_VALUE, 1.0, true);
        }
        List<String> queryTerms = queryTerms(query);
        Candidate candidate = bestCandidate(queryTerms, documents);
        if (candidate != null) {
            double confidence = confidence(candidate.score(), queryTerms);
            return new AnswerDraft(ensureSentence(candidate.text()), candidate.score(), confidence, false);
        }
        return new AnswerDraft(NO_ANSWER, 0, 0.0, false);
    }

    private boolean isIndexedDraftConfident(AnswerDraft draft) {
        return draft.structured()
                || (draft.score() >= INDEXED_MIN_SCORE && draft.confidence() >= INDEXED_MIN_CONFIDENCE);
    }

    private String structuredAnswer(String query, List<Document> documents) {
        String lower = query.toLowerCase(Locale.ROOT);
        String planAnswer = planSlaAnswer(lower, documents);
        if (planAnswer != null) {
            return planAnswer;
        }
        List<String> lines = new ArrayList<>();
        if (containsAny(lower, "rate", "limit", "\u043b\u0438\u043c\u0438\u0442")) {
            collectField(documents, API_RATE_LIMIT_PATTERN, "API rate limit", lines);
        }
        if (containsAny(lower, "rollback", "code", "\u043a\u043e\u0434")) {
            collectField(documents, ROLLBACK_CODE_PATTERN, "Rollback code", lines);
            collectField(documents, CACHE_TEST_CODE_PATTERN, "Cache test code", lines);
        }
        if (containsAny(lower, "token", "exact", "\u0442\u043e\u043a\u0435\u043d", "\u0442\u043e\u0447\u043d")) {
            collectField(documents, EXACT_TOKEN_PATTERN, "Exact token", lines);
        }
        if (containsAny(lower, "flag", "\u0444\u043b\u0430\u0433")) {
            collectField(documents, FEATURE_FLAG_PATTERN, "Feature flag", lines);
        }
        if (containsAny(lower, "retry", "window", "\u043e\u043a\u043d\u043e")) {
            collectField(documents, RETRY_WINDOW_PATTERN, "Production retry window", lines);
        }
        if (containsAny(lower, "owner", "who", "\u0432\u043b\u0430\u0434\u0435\u043b", "\u043a\u0442\u043e")) {
            collectField(documents, OWNER_PATTERN, "Owner", lines);
        }
        return lines.isEmpty() ? null : String.join("\n", lines);
    }

    private String planSlaAnswer(String lowerQuery, List<Document> documents) {
        List<PlanFact> facts = new ArrayList<>();
        for (Document document : documents) {
            Matcher matcher = PLAN_SLA_PATTERN.matcher(text(document));
            while (matcher.find()) {
                String plan = matcher.group(1).trim();
                String sla = matcher.group(2).trim();
                String owner = matcher.group(3).trim();
                facts.add(new PlanFact(plan, sla, owner));
            }
        }
        boolean hasSpecificPlan = facts.stream()
                .anyMatch(fact -> lowerQuery.contains(fact.plan().toLowerCase(Locale.ROOT)));
        List<String> matches = facts.stream()
                .filter(fact -> !hasSpecificPlan || lowerQuery.contains(fact.plan().toLowerCase(Locale.ROOT)))
                .map(fact -> fact.plan() + " plan: SLA " + fact.sla() + ", owner " + fact.owner() + ".")
                .toList();
        return matches.isEmpty() ? null : String.join("\n", distinct(matches));
    }

    private void collectField(List<Document> documents, Pattern pattern, String label, List<String> lines) {
        for (Document document : documents) {
            Matcher matcher = pattern.matcher(text(document));
            while (matcher.find()) {
                String value = matcher.group(1).trim();
                String line = label + ": " + value + ".";
                if (lines.stream().noneMatch(existing -> existing.equals(line))) {
                    lines.add(line);
                }
            }
        }
    }

    private Candidate bestCandidate(List<String> queryTerms, List<Document> documents) {
        return documents.stream()
                .flatMap(document -> snippets(text(document)).stream())
                .map(snippet -> new Candidate(snippet, score(snippet, queryTerms)))
                .filter(candidate -> candidate.score() > 0)
                .max(Comparator.comparingInt(Candidate::score))
                .orElse(null);
    }

    private List<SourceCitation> citations(List<Document> documents, String query) {
        List<String> terms = queryTerms(query);
        return documents.stream()
                .map(document -> {
                    String bestSnippet = snippets(text(document)).stream()
                            .max(Comparator.comparingInt(snippet -> score(snippet, terms)))
                            .orElse(trimSnippet(text(document)));
                    Float similarity = terms.isEmpty() ? null : Math.min(1.0f, score(bestSnippet, terms) / (float) terms.size());
                    return new SourceCitation(
                            sourceName(document),
                            trimSnippet(bestSnippet),
                            enrichedMetadata(document, score(bestSnippet, terms), terms.size()),
                            chunkId(document),
                            similarity
                    );
                })
                .toList();
    }

    private Map<String, Object> enrichedMetadata(Document document, int score, int termCount) {
        Map<String, Object> metadata = new java.util.LinkedHashMap<>();
        if (document != null && document.getMetadata() != null) {
            metadata.putAll(document.getMetadata());
        }
        String fastLevel = "INDEXED".equalsIgnoreCase(String.valueOf(metadata.get("fast_mode")))
                ? FAST_LEVEL_INDEXED
                : FAST_LEVEL_EXPLICIT;
        metadata.putIfAbsent("rag_fast_level", fastLevel);
        metadata.put("rag_fast_score", score);
        metadata.put("rag_fast_term_count", termCount);
        metadata.putIfAbsent("rag_index_freshness", "UNKNOWN");
        metadata.putIfAbsent("rag_acl_decision", "INHERITED");
        return metadata;
    }

    private List<String> snippets(String text) {
        if (text == null || text.isBlank()) {
            return List.of();
        }
        String[] parts = text.split("(?<=[.!?])\\s+|\\n+|;\\s+");
        List<String> snippets = new ArrayList<>();
        for (String part : parts) {
            String trimmed = part.trim();
            if (!trimmed.isBlank()) {
                snippets.add(trimmed);
            }
        }
        return snippets.isEmpty() ? List.of(trimSnippet(text)) : snippets;
    }

    private int score(String snippet, List<String> queryTerms) {
        String lower = snippet.toLowerCase(Locale.ROOT);
        int score = 0;
        for (String term : queryTerms) {
            if (lower.contains(term)) {
                score++;
            }
        }
        if (lower.matches(".*\\d.*")) {
            score++;
        }
        if (containsAny(lower, "sla", "owner", "token", "code", "limit", "rate", "window", "policy", "flag")) {
            score++;
        }
        return score;
    }

    private double confidence(int score, List<String> queryTerms) {
        if (queryTerms.isEmpty()) {
            return score > 0 ? 1.0 : 0.0;
        }
        return Math.min(1.0, score / (double) queryTerms.size());
    }

    private List<String> queryTerms(String query) {
        if (query == null || query.isBlank()) {
            return List.of();
        }
        Set<String> terms = new LinkedHashSet<>();
        for (String part : query.toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{N}_-]+")) {
            if (part.length() > 1 && !STOP_WORDS.contains(part)) {
                terms.add(part);
            }
        }
        return List.copyOf(terms);
    }

    private boolean containsAny(String value, String... needles) {
        for (String needle : needles) {
            if (value.contains(needle)) {
                return true;
            }
        }
        return false;
    }

    private List<String> distinct(List<String> values) {
        return new ArrayList<>(new LinkedHashSet<>(values));
    }

    private String text(Document document) {
        return document == null || document.getText() == null ? "" : document.getText();
    }

    private String sourceName(Document document) {
        return metadataValue(document, "source", "source");
    }

    private String chunkId(Document document) {
        return metadataValue(document, "chunkId", "fast-rag");
    }

    private String metadataValue(Document document, String key, String fallback) {
        if (document == null || document.getMetadata() == null) {
            return fallback;
        }
        Object value = document.getMetadata().get(key);
        return value == null ? fallback : String.valueOf(value);
    }

    private String trimSnippet(String value) {
        if (value == null) {
            return "";
        }
        String trimmed = value.trim();
        return trimmed.length() <= 500 ? trimmed : trimmed.substring(0, 500).trim();
    }

    private String ensureSentence(String value) {
        String trimmed = value == null ? "" : value.trim();
        if (trimmed.endsWith(".") || trimmed.endsWith("!") || trimmed.endsWith("?")) {
            return trimmed;
        }
        return trimmed + ".";
    }

    private long elapsedMs(long startedNanos) {
        return Math.max(0, (System.nanoTime() - startedNanos) / 1_000_000L);
    }

    private record Candidate(String text, int score) {
    }

    private record AnswerDraft(String text, int score, double confidence, boolean structured) {
    }

    private record PlanFact(String plan, String sla, String owner) {
    }
}
