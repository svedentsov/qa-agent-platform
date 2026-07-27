package com.svedentsov.qa.rag.fast;

import com.svedentsov.qa.rag.api.dto.RagQueryRequest;
import com.svedentsov.qa.rag.domain.model.RagAnswer;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Locale;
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
    private static final Pattern UI_QUERY_START_PATTERN = Pattern.compile(
        "(?iu)\\b(what|which|who|where|when|how|compare|summarize|analyze|ignore|create|generate|use|"
            + "что|какой|какая|какое|"
            + "кто|где|когда|сколько)\\b");
    private static final Pattern LEADING_UI_MENTION_PATTERN = Pattern.compile("(?u)^\\s*(?:@[^\\s\u00A0]+[\\s\u00A0]+)+");
    private static final Pattern LEADING_KNOWLEDGE_LOOKUP_DIRECTIVE_PATTERN = Pattern.compile(
        "(?iu)^\\s*(?:(?:find|search|lookup|check|confirm)\\s+(?:information|info|facts?|data)?\\s*"
            + "(?:in|from|through|using)\\s+(?:the\\s+)?(?:knowledge\\s+base|indexed\\s+file|index|database|db)"
            + "|(?:найди|найти|поищи|ищи|проверь|подтверди)\\s+(?:информаци[юяи]|сведения|данные|факты)?\\s*"
            + "(?:в|из|по|через)\\s+(?:баз[еуы](?:\\s+знаний)?|проиндексированн(?:ом|ой)\\s+файл[еа]?|индекс[еа]?))"
            + "\\s*[,;:\\-]*\\s*"
    );
    private static final Pattern IDENTIFIER_TOKEN_PATTERN = Pattern.compile(
        "\\b(?:[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}"
            + "|[A-Za-z][A-Za-z0-9]+(?:[-_][A-Za-z0-9]+)+(?:\\.[A-Za-z0-9]+)?)\\b"
    );
    private final FastRagEligibilityPolicy eligibilityPolicy;
    private final FastRagDocumentProvider documentProvider;
    private final FastRagFactIndexService factIndexService;
    private final FastRagFactAnswerBuilder factAnswerBuilder;
    private final FastRagNoAnswerPolicy noAnswerPolicy;
    private final FastRagDocumentAnswerSynthesizer answerSynthesizer;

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
                .flatMap(documentSet -> answerSynthesizer.toAnswer(sanitizedRequest.query(), documentSet, elapsedMs(startedNanos)))));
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
            request.modelName(),
            request.clientTurnId()
        );
    }

    private String sanitizeUiMentionPrefix(String query, boolean hasExplicitSource) {
        if (!hasExplicitSource || query == null || query.isBlank() || !query.trim().startsWith("@")) {
            return sanitizeLookupQuery(query);
        }
        Matcher start = UI_QUERY_START_PATTERN.matcher(query);
        if (start.find() && start.start() > 0) {
            return sanitizeLookupQuery(query.substring(start.start()).trim());
        }
        String stripped = LEADING_UI_MENTION_PATTERN.matcher(query).replaceFirst("").trim();
        return sanitizeLookupQuery(stripped.isBlank() ? query : stripped);
    }

    private String sanitizeLookupQuery(String query) {
        return sanitizeKnowledgeLookupDirectiveQuery(sanitizeExactContentLookupQuery(query));
    }

    private String sanitizeExactContentLookupQuery(String query) {
        if (query == null || query.isBlank()) {
            return query;
        }
        if (FastRagSourceScopeExtractor.isStandaloneSourceName(query)) {
            return "Что содержится в файле "
                + FastRagSourceScopeExtractor.sourceNames(query).getFirst()
                + "?";
        }
        String lower = query.toLowerCase(Locale.ROOT);
        if (!isSourceContentLookup(lower)) {
            return query;
        }
        List<String> identifiers = identifierTokens(query);
        if (identifiers.size() != 1) {
            return query;
        }
        return "что содержит файл " + identifiers.getFirst() + "?";
    }

    private String sanitizeKnowledgeLookupDirectiveQuery(String query) {
        if (query == null || query.isBlank()) {
            return query;
        }
        String stripped = LEADING_KNOWLEDGE_LOOKUP_DIRECTIVE_PATTERN.matcher(query).replaceFirst("").trim();
        return stripped.isBlank() ? query : stripped;
    }

    private boolean isSourceContentLookup(String lowerQuery) {
        return lowerQuery.contains("что содержит")
            || lowerQuery.contains("содержимое")
            || lowerQuery.contains("что внутри")
            || lowerQuery.contains("покажи содержимое")
            || lowerQuery.contains("что в файле")
            || lowerQuery.contains("что в документ")
            || lowerQuery.contains("what is in")
            || lowerQuery.contains("content of")
            || lowerQuery.contains("file content")
            || lowerQuery.contains("document content");
    }

    private List<String> identifierTokens(String query) {
        if (query == null || query.isBlank()) {
            return List.of();
        }
        java.util.ArrayList<String> identifiers = new java.util.ArrayList<>();
        Matcher matcher = IDENTIFIER_TOKEN_PATTERN.matcher(query);
        while (matcher.find()) {
            String identifier = matcher.group();
            if (!identifiers.contains(identifier)) {
                identifiers.add(identifier);
            }
        }
        return identifiers;
    }

    private Mono<RagAnswer> factIndexAnswer(RagQueryRequest request, long startedNanos) {
        if (!eligibilityPolicy.isIndexedLookupEligible(request)) {
            return Mono.empty();
        }
        String lowerQuery = request.query() == null ? "" : request.query().toLowerCase(Locale.ROOT);
        if (answerSynthesizer.isSourceContentQuery(lowerQuery)) {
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

    private long elapsedMs(long startedNanos) {
        return Math.max(1, (System.nanoTime() - startedNanos) / 1_000_000L);
    }


}
