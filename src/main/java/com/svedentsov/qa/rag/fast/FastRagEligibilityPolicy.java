package com.svedentsov.qa.rag.fast;

import com.svedentsov.qa.rag.api.dto.RagQueryRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

@Component
public class FastRagEligibilityPolicy {

    public enum Route {
        NONE,
        EXPLICIT_SOURCE,
        INDEXED_LOOKUP,
        CONTROLLED_NO_ANSWER
    }

    public enum Reason {
        ELIGIBLE_EXPLICIT_SOURCE,
        ELIGIBLE_EXPLICIT_EMPTY_SOURCE_HINT,
        ELIGIBLE_EXPLICIT_FACT,
        ELIGIBLE_EXPLICIT_FACT_COMPARISON,
        ELIGIBLE_EXPLICIT_SOURCE_DRAFT,
        ELIGIBLE_FILE_INVENTORY,
        ELIGIBLE_INDEXED_FACT,
        ELIGIBLE_INDEXED_EXACT_IDENTIFIER,
        ELIGIBLE_INDEXED_ACL_FILTERED_LOOKUP,
        ELIGIBLE_CONTROLLED_PENDING_UNINDEXED_LOOKUP,
        ELIGIBLE_CONTROLLED_STALE_SOURCE_LOOKUP,
        REJECTED_DISABLED_OR_EMPTY,
        REJECTED_MODEL_OVERRIDE,
        REJECTED_NO_EXPLICIT_SOURCE,
        REJECTED_HAS_EXPLICIT_SOURCE,
        REJECTED_QUERY_TOO_LONG,
        REJECTED_TOP_K_TOO_HIGH,
        REJECTED_EXPENSIVE_INTENT,
        REJECTED_UNSCOPED_SECRET_LOOKUP,
        REJECTED_NO_FACT_INTENT
    }

    public record Decision(boolean eligible, Route route, Reason reason) {
        static Decision eligible(Route route, Reason reason) {
            return new Decision(true, route, reason);
        }

        static Decision rejected(Route route, Reason reason) {
            return new Decision(false, route, reason);
        }
    }

    private static final Pattern IDENTIFIER_TOKEN_PATTERN = Pattern.compile("\\b[A-Za-z][A-Za-z0-9]+(?:[-_][A-Za-z0-9]+)+\\b");

    private static final List<String> FACT_INTENTS = List.of(
        "what", "which", "who", "where", "when", "how many", "how much",
        "sla", "owner", "token", "code", "limit", "rate", "window", "policy", "flag", "fact", "facts",
        "return", "list", "extract", "include", "rule", "rules", "refund", "threshold", "stale", "pending", "version",
        "founded", "foundation", "established", "year", "date", "headquarters", "located", "location", "product", "award",
        "какой", "какая", "какое",
        "сколько", "кто", "где", "когда",
        "код", "токен", "лимит",
        "владел", "ответств",
        "окно", "срок", "хран", "канал",
        "поддерж", "политик", "факт",
        "основан", "год", "году", "дата", "штаб", "наход", "продукт", "награ"
    );
    private static final List<String> INDEXED_FACT_INTENTS = List.of(
        "sla", "owner", "token", "code", "limit", "rate", "window", "policy", "flag",
        "rule", "rules", "refund", "threshold", "stale", "pending", "version",
        "founded", "foundation", "established", "year", "date", "headquarters", "located", "location", "product", "award",
        "код", "токен", "лимит",
        "владел", "ответств",
        "окно", "срок", "хран", "канал",
        "поддерж", "политик",
        "основан", "год", "году", "дата", "когда", "штаб", "наход", "продукт", "награ"
    );
    private static final List<String> EXPLICIT_INDEXED_LOOKUP_INTENTS = List.of(
        "find", "search", "lookup", "check", "confirm",
        "найди", "найти", "поищи", "ищи", "проверь", "подтверди", "поиск", "информац", "сведения", "данные", "факт"
    );
    private static final List<String> INDEXED_SOURCE_HINTS = List.of(
        "knowledge base", "indexed file", "indexed", "database", "db", "index",
        "базе", "база", "базы", "базу", "базой", "базах", "проиндексирован", "индекс"
    );
    private static final List<String> SOURCE_LOOKUP_INTENTS = List.of(
        "which page", "which pages", "what page", "what pages", "where", "source", "sources", "page", "pages",
        "what file", "which file", "what document", "which document", "what is in file", "what is in document",
        "file content", "document content", "show file", "show document", "read file", "read document",
        "на какой страниц", "на каких страниц",
        "каких страниц", "какой страниц",
        "какой файл", "каком файле", "какой документ", "каком документ",
        "что в файле", "что в документ", "покажи файл", "покажи документ",
        "прочитай файл", "прочитай документ", "выведи файл", "выведи документ",
        "где", "страниц", "источник", "встреч", "содерж"
    );

    private static final List<String> EXPENSIVE_INTENTS = List.of(
        "compare", "analyze", "analysis", "create plan", "test plan", "test strategy", "strategy", "roadmap",
        "generate", "create tests", "test cases", "reason", "why", "multi-hop", "use both", "both selected", "summarize all",
        "сравн", "анализ",
        "составь план", "план тест", "дорожн",
        "сгенер",
        "тест-кейс", "тесткейс",
        "почему", "рассужд",
        "суммариз"
    );
    private static final List<String> EMPTY_SOURCE_HINTS = List.of(
        "empty", "blank", "whitespace", "no content", "without content",
        "пуст", "без содержимого",
        "без контента", "пробел"
    );
    private static final List<String> ACCESS_SCOPE_HINTS = List.of(
        "private", "personal", "acl", "access", "permission", "user ",
        "приват", "личн", "доступ", "права", "пользоват"
    );

    private final boolean enabled;
    private final int maxQueryLength;
    private final int maxExplicitSourceQueryLength;
    private final int maxTopK;

    public FastRagEligibilityPolicy(
        @Value("${app.rag.fast-path.enabled:true}") boolean enabled,
        @Value("${app.rag.fast-path.max-query-length:240}") int maxQueryLength,
        @Value("${app.rag.fast-path.max-explicit-source-query-length:2048}") int maxExplicitSourceQueryLength,
        @Value("${app.rag.fast-path.max-top-k:4}") int maxTopK
    ) {
        this.enabled = enabled;
        this.maxQueryLength = maxQueryLength;
        this.maxExplicitSourceQueryLength = maxExplicitSourceQueryLength;
        this.maxTopK = maxTopK;
    }

    public boolean isEligible(RagQueryRequest request) {
        return decide(request).eligible();
    }

    public Decision decide(RagQueryRequest request) {
        Decision explicitDecision = decideExplicitSource(request);
        if (explicitDecision.eligible()) {
            return explicitDecision;
        }
        Decision indexedDecision = decideIndexedLookup(request);
        if (indexedDecision.eligible()) {
            return indexedDecision;
        }
        Decision controlledNoAnswerDecision = decideControlledNoAnswer(request);
        if (controlledNoAnswerDecision.eligible()) {
            return controlledNoAnswerDecision;
        }
        return hasExplicitSource(request) ? explicitDecision : indexedDecision;
    }

    public boolean isExplicitSourceEligible(RagQueryRequest request) {
        return decideExplicitSource(request).eligible();
    }

    public Decision decideExplicitSource(RagQueryRequest request) {
        Decision commonRejection = commonRejection(request, Route.EXPLICIT_SOURCE);
        if (commonRejection != null) {
            return commonRejection;
        }
        if (!hasExplicitSource(request)) {
            return Decision.rejected(Route.EXPLICIT_SOURCE, Reason.REJECTED_NO_EXPLICIT_SOURCE);
        }
        String lower = request.query().toLowerCase(Locale.ROOT);
        if (FastRagFileInventoryIntent.matches(lower)) {
            return Decision.eligible(Route.EXPLICIT_SOURCE, Reason.ELIGIBLE_FILE_INVENTORY);
        }
        if (EMPTY_SOURCE_HINTS.stream().anyMatch(lower::contains)) {
            return Decision.eligible(Route.EXPLICIT_SOURCE, Reason.ELIGIBLE_EXPLICIT_EMPTY_SOURCE_HINT);
        }
        if (isSourceGroundedDraftRequest(lower)) {
            return Decision.eligible(Route.EXPLICIT_SOURCE, Reason.ELIGIBLE_EXPLICIT_SOURCE_DRAFT);
        }
        if (EXPENSIVE_INTENTS.stream().anyMatch(lower::contains)) {
            return isExplicitFactComparison(lower)
                ? Decision.eligible(Route.EXPLICIT_SOURCE, Reason.ELIGIBLE_EXPLICIT_FACT_COMPARISON)
                : Decision.rejected(Route.EXPLICIT_SOURCE, Reason.REJECTED_EXPENSIVE_INTENT);
        }
        boolean factIntent = FACT_INTENTS.stream().anyMatch(lower::contains) || request.query().contains("?");
        return Decision.eligible(
            Route.EXPLICIT_SOURCE,
            factIntent ? Reason.ELIGIBLE_EXPLICIT_FACT : Reason.ELIGIBLE_EXPLICIT_SOURCE
        );
    }

    public boolean isIndexedLookupEligible(RagQueryRequest request) {
        return decideIndexedLookup(request).eligible();
    }

    public Decision decideIndexedLookup(RagQueryRequest request) {
        Decision commonRejection = commonRejection(request, Route.INDEXED_LOOKUP);
        if (commonRejection != null) {
            return commonRejection;
        }
        if (hasExplicitSource(request)) {
            return Decision.rejected(Route.INDEXED_LOOKUP, Reason.REJECTED_HAS_EXPLICIT_SOURCE);
        }
        String lower = request.query().toLowerCase(Locale.ROOT);
        if (FastRagFileInventoryIntent.matches(lower)) {
            return Decision.eligible(Route.INDEXED_LOOKUP, Reason.ELIGIBLE_FILE_INVENTORY);
        }
        if (EXPENSIVE_INTENTS.stream().anyMatch(lower::contains)) {
            return Decision.rejected(Route.INDEXED_LOOKUP, Reason.REJECTED_EXPENSIVE_INTENT);
        }
        if (isUnsafeUnscopedIdentifierLookup(request.query(), lower)) {
            return Decision.rejected(Route.INDEXED_LOOKUP, Reason.REJECTED_UNSCOPED_SECRET_LOOKUP);
        }
        if (!INDEXED_FACT_INTENTS.stream().anyMatch(lower::contains)
            && !isExplicitIndexedEvidenceLookup(lower)
            && !isExactIdentifierSourceLookup(request.query(), lower)) {
            return Decision.rejected(Route.INDEXED_LOOKUP, Reason.REJECTED_NO_FACT_INTENT);
        }
        return Decision.eligible(Route.INDEXED_LOOKUP, indexedEligibilityReason(request.query(), lower));
    }

    public boolean isControlledNoAnswerEligible(RagQueryRequest request) {
        return decideControlledNoAnswer(request).eligible();
    }

    public Decision decideControlledNoAnswer(RagQueryRequest request) {
        Decision commonRejection = commonRejection(request, Route.CONTROLLED_NO_ANSWER);
        if (commonRejection != null) {
            return commonRejection;
        }
        if (hasExplicitSource(request)) {
            return Decision.rejected(Route.CONTROLLED_NO_ANSWER, Reason.REJECTED_HAS_EXPLICIT_SOURCE);
        }
        String lower = request.query().toLowerCase(Locale.ROOT);
        if (isPendingUnindexedLookup(lower)) {
            return Decision.eligible(Route.CONTROLLED_NO_ANSWER, Reason.ELIGIBLE_CONTROLLED_PENDING_UNINDEXED_LOOKUP);
        }
        if (isStaleSourceLookup(lower)) {
            return Decision.eligible(Route.CONTROLLED_NO_ANSWER, Reason.ELIGIBLE_CONTROLLED_STALE_SOURCE_LOOKUP);
        }
        return Decision.rejected(Route.CONTROLLED_NO_ANSWER, Reason.REJECTED_NO_FACT_INTENT);
    }

    public boolean hasExplicitSource(RagQueryRequest request) {
        return (request.knowledgePageIds() != null && !request.knowledgePageIds().isEmpty())
            || (request.fileIds() != null && !request.fileIds().isEmpty());
    }

    private boolean isPendingUnindexedLookup(String lower) {
        return lower.contains("pending token")
            || lower.contains("pending source");
    }

    private boolean isStaleSourceLookup(String lower) {
        boolean mentionsSource = lower.contains("source") || lower.contains("источник");
        if (!mentionsSource) {
            return false;
        }
        return lower.contains("stale")
            || lower.contains("deleted")
            || lower.contains("removed")
            || lower.contains("removal")
            || lower.contains("удал")
            || lower.contains("стар");
    }

    private boolean isExplicitFactComparison(String lower) {
        boolean comparison = lower.contains("compare")
            || lower.contains("differ")
            || lower.contains("сравн")
            || lower.contains("отлич");
        if (!comparison) {
            return false;
        }
        if (lower.contains("selected") && lower.contains("unselected")) {
            return true;
        }
        return lower.contains("code")
            || lower.contains("token")
            || lower.contains("sla")
            || lower.contains("owner")
            || lower.contains("limit")
            || lower.contains("rate")
            || lower.contains("код")
            || lower.contains("токен")
            || lower.contains("владел")
            || lower.contains("ответств")
            || lower.contains("лимит");
    }

    private boolean isSourceGroundedDraftRequest(String lower) {
        boolean asksToDraft = containsAny(lower,
            "generate", "create", "draft", "produce", "write", "analyze", "diagnose", "investigate", "explain",
            "сгенер", "создай",
            "создать", "составь",
            "подготовь", "напиши",
            "проанализ", "диагност", "разбер");
        boolean groundedArtifact = containsAny(lower,
            "test", "test-case", "test case", "title", "scenario", "contract", "api", "openapi",
            "analysis", "report", "rca", "root cause", "stack trace", "stacktrace", "exception",
            "тест", "сценар", "назв",
            "анализ", "отчет",
            "проверк");
        return asksToDraft && groundedArtifact;
    }

    private boolean containsAny(String value, String... candidates) {
        if (value == null || candidates == null) {
            return false;
        }
        for (String candidate : candidates) {
            if (candidate != null && !candidate.isBlank() && value.contains(candidate)) {
                return true;
            }
        }
        return false;
    }

    private Decision commonRejection(RagQueryRequest request, Route route) {
        if (!enabled || request == null || request.query() == null || request.query().isBlank()) {
            return Decision.rejected(route, Reason.REJECTED_DISABLED_OR_EMPTY);
        }
        if (request.modelName() != null && !request.modelName().isBlank()
            && !allowsModelOverrideForDeterministicLookup(request)) {
            return Decision.rejected(route, Reason.REJECTED_MODEL_OVERRIDE);
        }
        if (request.query().length() > queryLengthLimit(route, request)) {
            return Decision.rejected(route, Reason.REJECTED_QUERY_TOO_LONG);
        }
        if (request.topK() != null && request.topK() > maxTopK) {
            return Decision.rejected(route, Reason.REJECTED_TOP_K_TOO_HIGH);
        }
        return null;
    }

    private int queryLengthLimit(Route route, RagQueryRequest request) {
        if (route == Route.EXPLICIT_SOURCE && hasExplicitSource(request)) {
            return Math.max(maxQueryLength, maxExplicitSourceQueryLength);
        }
        return maxQueryLength;
    }

    private boolean allowsModelOverrideForDeterministicLookup(RagQueryRequest request) {
        if (request == null || request.query() == null) {
            return false;
        }
        String lower = request.query().toLowerCase(Locale.ROOT);
        return FastRagFileInventoryIntent.matches(lower)
            || isExactIdentifierSourceLookup(request.query(), lower);
    }

    private Reason indexedEligibilityReason(String query, String lower) {
        if (isExactIdentifierSourceLookup(query, lower)) {
            return Reason.ELIGIBLE_INDEXED_EXACT_IDENTIFIER;
        }
        boolean identifierAttribute = hasIdentifierAttribute(lower);
        if (identifierAttribute && ACCESS_SCOPE_HINTS.stream().anyMatch(lower::contains)) {
            return Reason.ELIGIBLE_INDEXED_ACL_FILTERED_LOOKUP;
        }
        if (identifierAttribute && IDENTIFIER_TOKEN_PATTERN.matcher(query).find()) {
            return Reason.ELIGIBLE_INDEXED_EXACT_IDENTIFIER;
        }
        return Reason.ELIGIBLE_INDEXED_FACT;
    }

    private boolean isUnsafeUnscopedIdentifierLookup(String query, String lower) {
        boolean typedCodeLookup = lower.contains("code")
            && (lower.contains("rollback") || lower.contains("cache test"));
        if (typedCodeLookup) {
            return false;
        }
        boolean identifierAttribute = hasIdentifierAttribute(lower);
        if (!identifierAttribute) {
            return false;
        }
        if (ACCESS_SCOPE_HINTS.stream().anyMatch(lower::contains)) {
            return false;
        }
        return FastRagSourceScopeExtractor.sourceNames(query).isEmpty()
            && !IDENTIFIER_TOKEN_PATTERN.matcher(query).find();
    }

    private boolean isExactIdentifierSourceLookup(String query, String lower) {
        return query != null
            && IDENTIFIER_TOKEN_PATTERN.matcher(query).find()
            && (FastRagSourceScopeExtractor.isStandaloneSourceName(query)
                || SOURCE_LOOKUP_INTENTS.stream().anyMatch(lower::contains));
    }

    private boolean isExplicitIndexedEvidenceLookup(String lower) {
        return EXPLICIT_INDEXED_LOOKUP_INTENTS.stream().anyMatch(lower::contains)
            && INDEXED_SOURCE_HINTS.stream().anyMatch(lower::contains);
    }

    private boolean hasIdentifierAttribute(String lower) {
        return lower.contains("token")
            || lower.contains("code")
            || lower.contains("flag")
            || lower.contains("токен")
            || lower.contains("код")
            || lower.contains("флаг");
    }
}
