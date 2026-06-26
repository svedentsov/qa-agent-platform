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
    private static final Pattern PLAN_SLA_PATTERN = Pattern.compile(
            "(?i)\\bplan\\s+([A-Za-z0-9_-]+)\\s+has\\s+SLA\\s+([^.;]+?)\\s+and\\s+owner\\s+([^.;]+?)(?=[.;]|$)");
    private static final Pattern GENERIC_SLA_PATTERN = Pattern.compile("(?iu)(?<![A-Za-z0-9_-])sla\\s*(?:для\\s+[^:.;]+)?\\s*[:=\\-]\\s*([^.;]+)");
    private static final Pattern API_RATE_LIMIT_PATTERN = Pattern.compile("(?i)\\bapi rate limit\\s*:\\s*([^.;]+)");
    private static final Pattern ROLLBACK_CODE_PATTERN = Pattern.compile("(?iu)(?:\\brollback code|код\\s+отката)\\s*[:=\\-]\\s*([A-Za-z0-9_-]+(?:-[A-Za-z0-9_-]+)*)");
    private static final Pattern CACHE_TEST_CODE_PATTERN = Pattern.compile("(?iu)(?:\\bcache test code|код(?:\\s+[^:.;]{1,40})?)\\s*[:=\\-]\\s*([A-Za-z0-9_-]+(?:-[A-Za-z0-9_-]+)*)");
    private static final Pattern EXACT_TOKEN_PATTERN = Pattern.compile("(?i)\\b(?:exact\\s+(?:[a-z]+\\s+){0,4})?token\\s*:\\s*([A-Za-z0-9][A-Za-z0-9_-]*(?:[-_][A-Za-z0-9]+)+)");
    private static final Pattern CODE_BLOCK_TOKEN_PATTERN = Pattern.compile("(?is)```[^`]*?\\btoken\\s*=\\s*[\"']?([A-Za-z0-9][A-Za-z0-9_-]*(?:[-_][A-Za-z0-9]+)+)[\"']?[^`]*?```");
    private static final Pattern COLUMN_TOKEN_PATTERN = Pattern.compile("(?i)\\b(left|right)\\s+column\\s+token\\s*:\\s*([A-Za-z0-9][A-Za-z0-9_-]*(?:[-_][A-Za-z0-9]+)+)");
    private static final Pattern FEATURE_FLAG_PATTERN = Pattern.compile("(?i)\\bfeature flag\\s*:\\s*([A-Za-z0-9_-]+)");
    private static final Pattern RETRY_WINDOW_PATTERN = Pattern.compile("(?i)\\bproduction retry window is\\s*([^.;]+)");
    private static final Pattern OWNER_PATTERN = Pattern.compile(
            "(?iu)\\b(?:escalation owner|release gate owner|cache test owner|owner)\\s*[:=\\-]\\s*([^.;]+)"
                    + "|\\b(?:owned by|owner is)\\s+([^.;]+)"
                    + "|(?:ответственн(?:ый|ая|ое|ые)?)(?:\\s+за\\s+[^:.;]+)?\\s*[:=\\-]\\s*([^.;]+)"
                    + "|(?:владелец)(?:\\s+[^:.;]{1,40})?\\s*[:=\\-]\\s*([^.;]+)"
                    + "|(?:обрабатываются|сопровождаются)\\s+([^.;]+)"
    );
    private static final Pattern SUPPORT_TIER_PATTERN = Pattern.compile("(?i)\\bsupport tier\\s*[:=-]\\s*([^.;]+)");
    private static final Pattern DATA_RETENTION_PATTERN = Pattern.compile("(?iu)(?:\\bdata retention|срок\\s+хранения(?:\\s+[^:.;]+)?)\\s*[:=\\-]\\s*([^.;]+)");
    private static final Pattern MAINTENANCE_WINDOW_PATTERN = Pattern.compile("(?iu)(?:\\bmaintenance window|окно\\s+(?:поддержки|обслуживания))\\s*[:;=\\-]\\s*([^.;\\n]+)");
    private static final Pattern SUPPORT_CHANNEL_PATTERN = Pattern.compile("(?iu)(?:\\b(?:support channel|primary channel)|канал)\\s*[:;=\\-]\\s*([^.;\\n]+)");
    private static final Pattern NEXT_STEP_PATTERN = Pattern.compile("(?i)\\bnext step\\s*[:=-]\\s*([^.;]+)");
    private static final Pattern QA_CHECKLIST_ITEMS_PATTERN = Pattern.compile("(?i)\\b(?:qa\\s+)?checklist\\s+items\\s*:\\s*([^.;]+(?:;\\s*[^.;]+){0,20})");
    private static final Pattern JSON_NESTED_TARGET_VALUE_PATTERN = Pattern.compile("(?i)\"nestedTargetValue\"\\s*:\\s*\"([^\"]+)\"");
    private static final Pattern JSON_NESTED_TARGET_VALUE_SNIPPET_PATTERN = Pattern.compile("(?i)\"nestedTargetValue\"\\s*:\\s*\"[^\"]+\"");
    private static final Pattern UI_QUERY_START_PATTERN = Pattern.compile(
            "(?iu)\\b(what|which|who|where|when|how|compare|summarize|analyze|ignore|create|generate|use|"
                    + "что|какой|какая|какое|"
                    + "кто|где|когда|сколько)\\b");
    private static final Pattern IDENTIFIER_TOKEN_PATTERN = Pattern.compile("\\b[A-Za-z][A-Za-z0-9]+(?:[-_][A-Za-z0-9]+)+\\b");
    private static final Pattern LEADING_UI_MENTION_PATTERN = Pattern.compile("(?u)^\\s*(?:@[^\\s\\u00A0]+[\\s\\u00A0]+)+");
    private static final Pattern SHEET_KEY_VALUE_PATTERN = Pattern.compile("(?i)\\b(Sheet[A-Za-z0-9_-]+)\\s+key\\s+value\\s+([A-Za-z0-9_-]+)\\s+([A-Za-z0-9][A-Za-z0-9_-]*(?:[-_][A-Za-z0-9]+)+)");
    private static final Pattern SHEET_KEY_VALUE_SNIPPET_PATTERN = Pattern.compile("(?i)\\bSheet[A-Za-z0-9_-]+\\s+key\\s+value\\s+[A-Za-z0-9_-]+\\s+[A-Za-z0-9][A-Za-z0-9_-]*(?:[-_][A-Za-z0-9]+)+");

    private static final Set<String> STOP_WORDS = Set.of(
            "a", "an", "and", "answer", "does", "from", "has", "have", "is", "only", "source", "the", "this", "what", "which", "who",
            "configured", "for", "in", "of", "on", "to",
            "в", "и", "из", "к", "какой", "какая", "какое",
            "кто", "на", "по", "у", "что", "этому"
    );
    private static final String NO_ANSWER = "Я не нашел информации по этому вопросу в выбранных источниках.";

    private final FastRagEligibilityPolicy eligibilityPolicy;
    private final FastRagDocumentProvider documentProvider;
    private final FastRagFactIndexService factIndexService;
    private final FastRagFactAnswerBuilder factAnswerBuilder;
    private final FastRagNoAnswerPolicy noAnswerPolicy;
    private final FastRagCitationSelector citationSelector;
    private final FastRagConfidenceGate confidenceGate;
    private final RagResponseProcessor responseProcessor;

    public boolean isEligible(RagQueryRequest request) {
        return eligibilityPolicy.isEligible(sanitizeRequestQuery(request));
    }

    public Mono<RagAnswer> answer(RagQueryRequest request) {
        RagQueryRequest sanitizedRequest = sanitizeRequestQuery(request);
        long startedNanos = System.nanoTime();
        if (eligibilityPolicy.isControlledNoAnswerEligible(sanitizedRequest)) {
            return Mono.just(noAnswerPolicy.noAnswer(sanitizedRequest.query(), List.of(), elapsedMs(startedNanos), true));
        }
        if (!isEligible(sanitizedRequest)) {
            return Mono.empty();
        }
        return factIndexAnswer(sanitizedRequest, startedNanos)
                .switchIfEmpty(Mono.defer(() -> documentProvider.resolve(sanitizedRequest)
                        .flatMap(documentSet -> toAnswer(sanitizedRequest.query(), documentSet, elapsedMs(startedNanos)))));
    }

    private RagQueryRequest sanitizeRequestQuery(RagQueryRequest request) {
        if (request == null) {
            return null;
        }
        String query = sanitizeUiMentionPrefix(request.query(), eligibilityPolicy.hasExplicitSource(request));
        if (query.equals(request.query())) {
            return request;
        }
        return new RagQueryRequest(
                query,
                request.sessionId(),
                request.parentMessageId(),
                request.topK(),
                request.similarityThreshold(),
                request.fileIds(),
                request.knowledgePageIds(),
                request.promptUsages(),
                request.modelName()
        );
    }

    private String sanitizeUiMentionPrefix(String query, boolean hasExplicitSource) {
        if (!hasExplicitSource || query == null || query.isBlank() || !query.trim().startsWith("@")) {
            return query;
        }
        Matcher start = UI_QUERY_START_PATTERN.matcher(query);
        if (start.find() && start.start() > 0) {
            return query.substring(start.start()).trim();
        }
        String stripped = LEADING_UI_MENTION_PATTERN.matcher(query).replaceFirst("").trim();
        return stripped.isBlank() ? query : stripped;
    }

    private Mono<RagAnswer> factIndexAnswer(RagQueryRequest request, long startedNanos) {
        if (!eligibilityPolicy.isIndexedLookupEligible(request)) {
            return Mono.empty();
        }
        int limit = Math.max(1, Math.min(request.topK(), documentProvider.maxIndexedDocuments()));
        List<String> sourceNames = FastRagSourceScopeExtractor.sourceNames(request.query());
        Mono<List<FastRagFact>> factLookup = sourceNames.isEmpty()
                ? factIndexService.lookup(request.query(), limit * 3, documentProvider.indexedDocTypes())
                : factIndexService.lookup(request.query(), limit * 3, documentProvider.indexedDocTypes(), sourceNames);
        return factLookup
                .flatMap(facts -> factAnswerBuilder.toAnswer(request.query(), facts, elapsedMs(startedNanos)));
    }

    private Mono<RagAnswer> toAnswer(String query, FastRagDocumentSet documentSet, long durationMs) {
        List<Document> documents = documentSet.documents();
        if (documents == null || documents.isEmpty()) {
            if (documentSet.isExplicit() || documentSet.isIndexed()) {
                return Mono.just(noAnswerPolicy.noAnswer(query, List.of(), durationMs, documentSet.isIndexed()));
            }
            return Mono.empty();
        }
        FastRagAnswerDraft draft = answerDraft(query, documents);
        List<SourceCitation> citations = citations(documents, query);
        if (citations.isEmpty() && draft.structured()) {
            citations = structuredCitations(documents, draft.text());
        }
        if (draft.conflicting()) {
            if (documentSet.isExplicit()) {
                return Mono.just(noAnswerPolicy.conflictAnswer(citations, durationMs, documentSet.isIndexed()));
            }
            return Mono.empty();
        }
        if (documentSet.isIndexed() && !confidenceGate.isIndexedDraftConfident(query, draft)) {
            if (documentSet.isExplicit() || isSourceScopedQuery(query)) {
                return Mono.just(noAnswerPolicy.noAnswer(query, citations, durationMs, true));
            }
            return Mono.empty();
        }
        String answer = draft.text();
        List<SourceCitation> answerCitations = citationSelector.forDraft(citations, draft.text());
        answer = responseProcessor.stabilizeFinalAnswerFromSources(answer, answerCitations, query);
        return Mono.just(new RagAnswer(
                answer,
                answerCitations,
                List.of(),
                documentSet.isIndexed() ? FAST_INDEXED_PROMPT_MARKER : FAST_PROMPT_MARKER,
                null,
                null,
                0,
                durationMs,
                documentSet.isIndexed() ? FAST_INDEXED_MODEL_NAME : FAST_MODEL_NAME
        ));
    }

    private boolean isSourceScopedQuery(String query) {
        return !FastRagSourceScopeExtractor.sourceNames(query).isEmpty();
    }

    private FastRagAnswerDraft answerDraft(String query, List<Document> documents) {
        StructuredAnswer structuredAnswer = structuredAnswer(query, documents);
        if (structuredAnswer.conflicting()) {
            return new FastRagAnswerDraft(NO_ANSWER, 0, 0, 0.0, true, structuredAnswer.attributes(), true);
        }
        if (structuredAnswer.hasText()) {
            return new FastRagAnswerDraft(structuredAnswer.text(), Integer.MAX_VALUE, Integer.MAX_VALUE, 1.0, true, structuredAnswer.attributes(), false);
        }
        List<String> queryTerms = queryTerms(query);
        Candidate candidate = bestCandidate(queryTerms, documents);
        if (candidate != null) {
            double confidence = confidence(candidate.score(), queryTerms);
            return new FastRagAnswerDraft(ensureSentence(candidate.text()), candidate.score(), candidate.termScore(), confidence, false, Set.of(), false);
        }
        return new FastRagAnswerDraft(NO_ANSWER, 0, 0, 0.0, false, Set.of(), false);
    }

    private StructuredAnswer structuredAnswer(String query, List<Document> documents) {
        String lower = query.toLowerCase(Locale.ROOT);
        StructuredAnswer planAnswer = planSlaAnswer(lower, documents);
        if (planAnswer.hasText()) {
            return planAnswer;
        }
        StructuredAnswer sourceListingAnswer = sourceListingAnswer(query, lower, documents);
        if (sourceListingAnswer.hasText()) {
            return sourceListingAnswer;
        }
        List<String> lines = new ArrayList<>();
        Set<String> attributes = new LinkedHashSet<>();
        Map<String, Set<String>> valuesByAttribute = new java.util.LinkedHashMap<>();
        if (containsAny(lower, "rate", "limit", "лимит")) {
            collectField(documents, API_RATE_LIMIT_PATTERN, "API rate limit", "rate_limit", lines, attributes, valuesByAttribute);
        }
        if (containsAny(lower, "sla")) {
            collectField(documents, GENERIC_SLA_PATTERN, "SLA", "sla", lines, attributes, valuesByAttribute);
        }
        if (containsAny(lower, "rollback", "code", "код")) {
            boolean asksRollback = lower.contains("rollback") || lower.contains("откат");
            collectField(documents, ROLLBACK_CODE_PATTERN, "Rollback code", "rollback_code", lines, attributes, valuesByAttribute);
            if (!asksRollback || lower.contains("cache")) {
                collectField(documents, CACHE_TEST_CODE_PATTERN, "Code", "code", lines, attributes, valuesByAttribute);
            }
        }
        boolean specificTokenHandled = false;
        if (containsAny(lower, "token") && containsAny(lower, "code block")) {
            specificTokenHandled = collectField(documents, CODE_BLOCK_TOKEN_PATTERN, "Exact token", "token", lines, attributes, valuesByAttribute);
        }
        if (containsAny(lower, "token") && containsAny(lower, "column")) {
            specificTokenHandled = collectQualifiedColumnToken(lower, documents, lines, attributes, valuesByAttribute) || specificTokenHandled;
        }
        if (!specificTokenHandled && containsAny(lower, "token", "exact", "токен", "точн")) {
            boolean matchedLabelledToken = collectField(documents, EXACT_TOKEN_PATTERN, "Exact token", "token", lines, attributes, valuesByAttribute);
            if (!matchedLabelledToken) {
                collectIdentifierToken(documents, lines, attributes, valuesByAttribute);
            }
        }
        if (containsAny(lower, "flag", "флаг")) {
            collectField(documents, FEATURE_FLAG_PATTERN, "Feature flag", "feature_flag", lines, attributes, valuesByAttribute);
        }
        boolean asksMaintenanceWindow = (lower.contains("maintenance") && containsAny(lower, "window", "окно"))
                || (lower.contains("окно") && lower.contains("поддерж"));
        if (asksMaintenanceWindow) {
            collectField(documents, MAINTENANCE_WINDOW_PATTERN, "Maintenance window", "maintenance_window", lines, attributes, valuesByAttribute);
        } else if (containsAny(lower, "retry", "window", "окно")) {
            collectField(documents, RETRY_WINDOW_PATTERN, "Production retry window", "window", lines, attributes, valuesByAttribute);
        }
        if (containsAny(lower, "support tier", "tier")) {
            collectField(documents, SUPPORT_TIER_PATTERN, "Support tier", "support_tier", lines, attributes, valuesByAttribute);
        }
        if (containsAny(lower, "retention", "хран")) {
            collectField(documents, DATA_RETENTION_PATTERN, "Data retention", "data_retention", lines, attributes, valuesByAttribute);
        }
        if (containsAny(lower, "support channel", "primary channel", "channel", "канал")) {
            collectField(documents, SUPPORT_CHANNEL_PATTERN, "Support channel", "support_channel", lines, attributes, valuesByAttribute);
        }
        if (containsAny(lower, "next step")) {
            collectField(documents, NEXT_STEP_PATTERN, "Next step", "next_step", lines, attributes, valuesByAttribute);
        }
        if (containsAny(lower, "checklist")) {
            collectField(documents, QA_CHECKLIST_ITEMS_PATTERN, "QA checklist items", "checklist", lines, attributes, valuesByAttribute);
        }
        if (containsAny(lower, "nested") && containsAny(lower, "target") && containsAny(lower, "value")) {
            collectField(documents, JSON_NESTED_TARGET_VALUE_PATTERN, "Nested target value", "nested_target_value", lines, attributes, valuesByAttribute);
        }
        if (containsAny(lower, "owner", "who", "владел", "кто")) {
            collectField(documents, OWNER_PATTERN, "Owner", "owner", lines, attributes, valuesByAttribute);
        }
        StructuredAnswer sheetValueAnswer = sheetKeyValueAnswer(lower, documents);
        if (sheetValueAnswer.hasText()) {
            return sheetValueAnswer;
        }
        if (!isComparisonQuery(lower) && hasConflictingValues(valuesByAttribute)) {
            return StructuredAnswer.conflicting(Set.copyOf(attributes));
        }
        return lines.isEmpty() ? StructuredAnswer.empty() : new StructuredAnswer(String.join("\n", lines), Set.copyOf(attributes), false);
    }

    private StructuredAnswer sourceListingAnswer(String query, String lowerQuery, List<Document> documents) {
        List<String> identifiers = identifierTokens(query);
        if (identifiers.isEmpty() || !isSourceListingQuery(lowerQuery)) {
            return StructuredAnswer.empty();
        }
        List<String> sourceNames = documents.stream()
                .filter(document -> containsAllIdentifiers(text(document), identifiers))
                .map(this::sourceName)
                .filter(source -> source != null && !source.isBlank())
                .distinct()
                .toList();
        if (sourceNames.isEmpty()) {
            return StructuredAnswer.empty();
        }
        String identifier = identifiers.get(0);
        String lines = sourceNames.stream()
                .map(source -> "- " + source)
                .collect(java.util.stream.Collectors.joining("\n"));
        return new StructuredAnswer(identifier + " встречается в источниках:\n" + lines, Set.of("source"), false);
    }

    private boolean isSourceListingQuery(String lowerQuery) {
        return containsAny(lowerQuery,
                "which page", "which pages", "what page", "what pages", "where", "source", "sources", "page", "pages",
                "на какой страниц", "на каких страниц",
                "каких страниц", "какой страниц",
                "где", "страниц", "источник", "встреч", "содерж");
    }

    private boolean containsAllIdentifiers(String value, List<String> identifiers) {
        String lower = value == null ? "" : value.toLowerCase(Locale.ROOT);
        return identifiers.stream().allMatch(lower::contains);
    }

    private boolean isComparisonQuery(String lowerQuery) {
        return lowerQuery.contains("compare")
                || lowerQuery.contains("differ")
                || lowerQuery.contains("сравн")
                || lowerQuery.contains("отлич");
    }

    private StructuredAnswer sheetKeyValueAnswer(String lowerQuery, List<Document> documents) {
        List<String> matches = new ArrayList<>();
        for (Document document : documents) {
            Matcher matcher = SHEET_KEY_VALUE_PATTERN.matcher(text(document));
            while (matcher.find()) {
                String sheet = matcher.group(1).trim();
                String key = matcher.group(2).trim();
                String value = matcher.group(3).trim();
                if (lowerQuery.contains(sheet.toLowerCase(Locale.ROOT)) && lowerQuery.contains(key.toLowerCase(Locale.ROOT))) {
                    matches.add(sheet + " value for " + key + ": " + value + ".");
                }
            }
        }
        return matches.isEmpty()
                ? StructuredAnswer.empty()
                : new StructuredAnswer(String.join("\n", distinct(matches)), Set.of(), false);
    }

    private boolean collectQualifiedColumnToken(String lowerQuery, List<Document> documents,
                                                List<String> lines, Set<String> attributes, Map<String, Set<String>> valuesByAttribute) {
        boolean matched = false;
        for (Document document : documents) {
            Matcher matcher = COLUMN_TOKEN_PATTERN.matcher(text(document));
            while (matcher.find()) {
                String qualifier = matcher.group(1).toLowerCase(Locale.ROOT);
                if (!lowerQuery.contains(qualifier)) {
                    continue;
                }
                String value = matcher.group(2).trim();
                String line = "Exact token: " + value + ".";
                if (lines.stream().noneMatch(existing -> existing.equals(line))) {
                    lines.add(line);
                    attributes.add("token");
                    valuesByAttribute.computeIfAbsent("token", ignored -> new LinkedHashSet<>()).add(normalizeFactValue(value));
                }
                matched = true;
            }
        }
        return matched;
    }

    private boolean collectIdentifierToken(List<Document> documents,
                                           List<String> lines,
                                           Set<String> attributes,
                                           Map<String, Set<String>> valuesByAttribute) {
        boolean matched = false;
        for (Document document : documents) {
            Matcher matcher = IDENTIFIER_TOKEN_PATTERN.matcher(text(document));
            while (matcher.find()) {
                String value = matcher.group().trim();
                if (!looksLikeAnswerIdentifier(value)) {
                    continue;
                }
                String line = "Exact token: " + value + ".";
                if (lines.stream().noneMatch(existing -> existing.equals(line))) {
                    lines.add(line);
                    attributes.add("token");
                    valuesByAttribute.computeIfAbsent("token", ignored -> new LinkedHashSet<>()).add(normalizeFactValue(value));
                    matched = true;
                }
            }
        }
        return matched;
    }

    private boolean looksLikeAnswerIdentifier(String value) {
        if (value == null || value.isBlank()) {
            return false;
        }
        String trimmed = value.trim();
        return trimmed.length() >= 5 && trimmed.matches(".*\\d.*") && (trimmed.contains("-") || trimmed.contains("_"));
    }

    private StructuredAnswer planSlaAnswer(String lowerQuery, List<Document> documents) {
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
        if (!hasSpecificPlan && facts.size() > 1) {
            return StructuredAnswer.empty();
        }
        List<String> matches = facts.stream()
                .filter(fact -> !hasSpecificPlan || lowerQuery.contains(fact.plan().toLowerCase(Locale.ROOT)))
                .map(fact -> fact.plan() + " plan: SLA " + fact.sla() + ", owner " + fact.owner() + ".")
                .toList();
        return matches.isEmpty()
                ? StructuredAnswer.empty()
                : new StructuredAnswer(String.join("\n", distinct(matches)), Set.of("sla", "owner"), false);
    }

    private boolean collectField(List<Document> documents, Pattern pattern, String label, String attribute,
                              List<String> lines, Set<String> attributes, Map<String, Set<String>> valuesByAttribute) {
        boolean matched = false;
        for (Document document : documents) {
            Matcher matcher = pattern.matcher(text(document));
            while (matcher.find()) {
                String value = firstMatchedGroup(matcher);
                if (value == null || value.isBlank()) {
                    continue;
                }
                String line = label + ": " + value + ".";
                if (lines.stream().noneMatch(existing -> existing.equals(line))) {
                    lines.add(line);
                    attributes.add(attribute);
                    valuesByAttribute.computeIfAbsent(attribute, ignored -> new LinkedHashSet<>()).add(normalizeFactValue(value));
                    matched = true;
                }
            }
        }
        return matched;
    }

    private boolean hasConflictingValues(Map<String, Set<String>> valuesByAttribute) {
        return valuesByAttribute.values().stream().anyMatch(values -> values.size() > 1);
    }

    private String normalizeFactValue(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT).replaceAll("\\s+", " ");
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

    private Candidate bestCandidate(List<String> queryTerms, List<Document> documents) {
        return documents.stream()
                .flatMap(document -> snippets(text(document)).stream())
                .map(snippet -> new Candidate(snippet, score(snippet, queryTerms), termScore(snippet, queryTerms)))
                .filter(candidate -> candidate.score() > 0)
                .max(Comparator.comparingInt(Candidate::score).thenComparingInt(Candidate::termScore))
                .orElse(null);
    }

    private List<SourceCitation> citations(List<Document> documents, String query) {
        List<String> terms = queryTerms(query);
        String lowerQuery = query == null ? "" : query.toLowerCase(Locale.ROOT);
        boolean tokenQuery = containsAny(lowerQuery, "token", "exact", "токен", "точн");
        return documents.stream()
                .map(document -> {
                    String bestSnippet = snippets(text(document)).stream()
                            .max(Comparator.<String>comparingInt(snippet -> termScore(snippet, terms))
                                    .thenComparingInt(snippet -> score(snippet, terms)))
                            .orElse(trimSnippet(text(document)));
                    int termScore = termScore(bestSnippet, terms);
                    boolean identifierSnippet = tokenQuery && !identifierTokens(bestSnippet).isEmpty();
                    if (!terms.isEmpty() && termScore <= 0 && !identifierSnippet) {
                        return null;
                    }
                    int score = identifierSnippet ? Math.max(1, score(bestSnippet, terms)) : score(bestSnippet, terms);
                    Float similarity = terms.isEmpty() ? null : Math.min(1.0f, score / (float) terms.size());
                    return new SourceCitation(
                            sourceName(document),
                            trimSnippet(bestSnippet),
                            enrichedMetadata(document, score, terms.size()),
                            chunkId(document),
                            similarity
                    );
                })
                .filter(java.util.Objects::nonNull)
                .toList();
    }

    private List<SourceCitation> structuredCitations(List<Document> documents, String draftText) {
        List<String> values = structuredDraftValues(draftText);
        if (values.isEmpty()) {
            return List.of();
        }
        return documents.stream()
                .map(document -> {
                    String bestSnippet = snippets(text(document)).stream()
                            .filter(snippet -> values.stream().anyMatch(value -> normalizeForMatch(snippet).contains(value)))
                            .findFirst()
                            .orElse(null);
                    if (bestSnippet == null) {
                        return null;
                    }
                    return new SourceCitation(
                            sourceName(document),
                            trimSnippet(bestSnippet),
                            enrichedMetadata(document, 1, values.size()),
                            chunkId(document),
                            1.0f
                    );
                })
                .filter(java.util.Objects::nonNull)
                .toList();
    }

    private List<String> structuredDraftValues(String draftText) {
        if (draftText == null || draftText.isBlank()) {
            return List.of();
        }
        List<String> values = new ArrayList<>();
        for (String line : draftText.split("\\R+")) {
            int colonIndex = line.indexOf(':');
            if (colonIndex < 0 || colonIndex >= line.length() - 1) {
                continue;
            }
            String value = line.substring(colonIndex + 1).replaceAll("[.;]+$", "").trim();
            String normalized = normalizeForMatch(value);
            if (normalized.length() >= 3 && !values.contains(normalized)) {
                values.add(normalized);
            }
        }
        return values;
    }

    private String normalizeForMatch(String value) {
        return value == null ? "" : value.toLowerCase(Locale.ROOT).replaceAll("\\s+", " ").trim();
    }

    private Map<String, Object> enrichedMetadata(Document document, int score, int termCount) {
        Map<String, Object> metadata = new java.util.LinkedHashMap<>();
        if (document != null && document.getMetadata() != null) {
            metadata.putAll(document.getMetadata());
        }
        metadata.remove("parentChunkText");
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
        List<String> structuredSnippets = structuredRowSnippets(text);
        if (!structuredSnippets.isEmpty()) {
            return structuredSnippets;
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

    private List<String> structuredRowSnippets(String text) {
        List<String> snippets = new ArrayList<>();
        Matcher matcher = SHEET_KEY_VALUE_SNIPPET_PATTERN.matcher(text);
        while (matcher.find()) {
            snippets.add(matcher.group().trim());
        }
        matcher = JSON_NESTED_TARGET_VALUE_SNIPPET_PATTERN.matcher(text);
        while (matcher.find()) {
            snippets.add(matcher.group().trim());
        }
        return snippets;
    }

    private int score(String snippet, List<String> queryTerms) {
        int score = termScore(snippet, queryTerms);
        String lower = snippet.toLowerCase(Locale.ROOT);
        if (lower.matches(".*\\d.*")) {
            score++;
        }
        if (containsAny(lower, "sla", "owner", "token", "code", "limit", "rate", "window", "policy", "flag",
                "владел", "ответств", "токен",
                "код", "окно", "срок", "канал")) {
            score++;
        }
        return score;
    }

    private int termScore(String snippet, List<String> queryTerms) {
        String lower = snippet.toLowerCase(Locale.ROOT);
        int score = 0;
        for (String term : queryTerms) {
            if (lower.contains(term)) {
                score++;
            }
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

    private List<String> identifierTokens(String value) {
        if (value == null || value.isBlank()) {
            return List.of();
        }
        List<String> identifiers = new ArrayList<>();
        Matcher matcher = IDENTIFIER_TOKEN_PATTERN.matcher(value);
        while (matcher.find()) {
            String identifier = matcher.group().toLowerCase(Locale.ROOT);
            if (!identifiers.contains(identifier)) {
                identifiers.add(identifier);
            }
        }
        return identifiers;
    }

    private String ensureSentence(String value) {
        String trimmed = value == null ? "" : value.trim();
        if (trimmed.endsWith(".") || trimmed.endsWith("!") || trimmed.endsWith("?")) {
            return trimmed;
        }
        return trimmed + ".";
    }

    private long elapsedMs(long startedNanos) {
        return Math.max(1, (System.nanoTime() - startedNanos) / 1_000_000L);
    }

    private record Candidate(String text, int score, int termScore) {
    }

    private record StructuredAnswer(String text, Set<String> attributes, boolean conflicting) {
        static StructuredAnswer empty() {
            return new StructuredAnswer("", Set.of(), false);
        }

        static StructuredAnswer conflicting(Set<String> attributes) {
            return new StructuredAnswer("", attributes == null ? Set.of() : attributes, true);
        }

        boolean hasText() {
            return !conflicting && text != null && !text.isBlank();
        }
    }

    private record PlanFact(String plan, String sla, String owner) {
    }
}
