package com.svedentsov.qa.orchestration.runtime.loop;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeObservation;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import com.svedentsov.qa.orchestration.runtime.source.AcceptedTurnSourceContext;
import com.svedentsov.qa.orchestration.runtime.source.SourceHandle;

import java.util.*;

import static com.svedentsov.qa.orchestration.runtime.loop.DecisionRuleConstants.*;
import static com.svedentsov.qa.orchestration.runtime.loop.DecisionRuleText.*;

/** Classifies source reads, writes and ambiguity. */
final class SourceRequestPolicy {

    static boolean explicitlyRequestsMultipleSources(String query) {
        String normalized = query == null ? "" : query.toLowerCase(Locale.ROOT);
        return containsAny(
            normalized,
            "both sources",
            "both files",
            "all sources",
            "all files",
            "each source",
            "each file",
            "compare",
            "comparison",
            "between the files",
            "оба источника",
            "обоих источников",
            "оба файла",
            "обоих файлов",
            "все источники",
            "все файлы",
            "каждый источник",
            "каждый файл",
            "сравни",
            "сопостав"
        );
    }

    static boolean explicitlyRequestsAllBoundSources(String query) {
        String normalized = query == null ? "" : query.toLowerCase(Locale.ROOT);
        return containsAny(
            normalized,
            "both sources",
            "both files",
            "all sources",
            "all files",
            "all attached",
            "all selected",
            "each source",
            "each file",
            "оба источника",
            "обоих источников",
            "оба файла",
            "обоих файлов",
            "все источники",
            "все файлы",
            "все прикрепленные",
            "все прикреплённые",
            "все выбранные",
            "каждый источник",
            "каждый файл"
        );
    }

    static String ambiguousSourceClarification(List<SourceHandle> sources) {
        List<String> labels = sources.stream()
            .limit(8)
            .map(SourceRequestPolicy::safeSourceLabel)
            .map(label -> "«" + label + "»")
            .toList();
        String remainder = sources.size() > labels.size()
            ? " и ещё " + (sources.size() - labels.size())
            : "";
        return "Вы выбрали несколько источников: " + String.join(", ", labels) + remainder
            + ". Уточните точное имя источника или явно попросите сравнить все выбранные источники.";
    }

    static String safeSourceLabel(SourceHandle source) {
        String value = source == null ? "" : source.displayName();
        if (value == null || value.isBlank()) {
            value = source == null || source.sourceId() == null
                ? "источник без имени"
                : source.sourceId().toString();
        }
        String sanitized = value.replaceAll("[\\p{Cntrl}\\r\\n\\t]+", " ")
            .replaceAll("\\s+", " ")
            .trim();
        return sanitized.length() <= 120 ? sanitized : sanitized.substring(0, 117) + "...";
    }

    static List<SourceHandle> boundSources(AgentRuntimeState state) {
        if (state == null || state.context() == null || state.context().payload() == null) {
            return List.of();
        }
        Object raw = state.context().payload().get(AcceptedTurnSourceContext.CONTEXT_BOUND_SOURCES);
        if (!(raw instanceof Iterable<?> values)) {
            return List.of();
        }
        List<SourceHandle> result = new ArrayList<>();
        for (Object value : values) {
            try {
                SourceHandle handle = value instanceof SourceHandle source
                    ? source
                    : OBJECT_MAPPER.convertValue(value, SourceHandle.class);
                if (handle != null && result.stream().noneMatch(existing ->
                    existing.sourceId().equals(handle.sourceId())
                        && existing.versionId().equals(handle.versionId()))) {
                    result.add(handle);
                }
            } catch (IllegalArgumentException ignored) {
                // Invalid client-shaped values never become authoritative SourceHandles.
            }
        }
        return List.copyOf(result);
    }

    static boolean prefersBoundSourceRead(String query) {
        String normalized = query == null ? "" : query.toLowerCase(Locale.ROOT);
        return containsAny(
            normalized,
            "full content",
            "raw content",
            "show content",
            "read the file",
            "выведи содержимое",
            "покажи содержимое",
            "прочитай файл"
        );
    }

    static boolean shouldInspectExplicitSourceBeforeModelPlanning(String query) {
        if (query == null || query.isBlank()) {
            return false;
        }
        String normalized = query.toLowerCase(Locale.ROOT);
        if (isExplicitSourceWriteRequest(normalized)) {
            return false;
        }
        return isSourceGroundedRepeatRequest(query)
            || isReadOnlySourceQuestion(query)
            || isSourceGroundedDraftRequest(normalized)
            || isSourceGroundedHistoryVerification(query);
    }

    static boolean isSourceGroundedRepeatRequest(String query) {
        if (query == null || query.isBlank()) {
            return false;
        }
        String normalized = query.toLowerCase(Locale.ROOT);
        if (containsAny(normalized,
            "do not repeat", "don't repeat", "never repeat", "не повтор")) {
            return false;
        }
        boolean repeat = containsAny(normalized,
            "repeat", "say again", "return again", "повтор");
        boolean source = containsAny(normalized,
            "attached source", "attached file", "selected source", "selected file",
            "uploaded source", "uploaded file", "source", "file", "document",
            "прикрепл", "выбранн", "загруж", "источник", "файл", "документ");
        return repeat && source;
    }

    static boolean isSourceGroundedHistoryVerification(String query) {
        if (query == null || query.isBlank()) {
            return false;
        }
        String normalized = query.toLowerCase(Locale.ROOT);
        boolean history = containsAny(normalized,
            "previous answer", "last answer", "earlier answer", "prior answer", "previous response",
            "предыдущ", "прошлый ответ", "ранее отвеч", "из того ответа");
        boolean source = containsAny(normalized,
            "attached source", "attached file", "selected source", "selected file", "source", "file", "document",
            "прикрепл", "выбранн", "источник", "файл", "документ");
        boolean verificationOrExplanation = containsAny(normalized,
            "self-check", "self check", "verify", "validate", "cross-check", "fact-check", "explain", "why", "based on",
            "самопровер", "свер", "провер", "сопостав", "объясн", "поясн", "почему", "основан");
        return history && source && verificationOrExplanation;
    }

    static boolean isExplicitSourceWriteRequest(String normalized) {
        boolean negatedReindexMention = containsAny(normalized,
            "not reindexed", "not re-indexed", "not indexed", "has not been reindexed");
        boolean reindexWriteRequest = containsAny(normalized, "reindex", "переиндекс")
            && !negatedReindexMention;
        return reindexWriteRequest || containsAny(normalized,
            "update", "delete", "remove", "write file", "save file", "apply patch", "commit",
            "измени", "удали",
            "запиши", "сохрани", "примени");
    }

    static boolean isSourceGroundedDraftRequest(String normalized) {
        boolean asksToDraft = containsAny(normalized,
            "generate", "create", "draft", "produce", "write", "analyze", "diagnose", "investigate", "explain",
            "сгенер", "создай", "создать",
            "составь", "подготовь", "напиши",
            "проанализ", "диагност", "разбер");
        boolean groundedArtifact = containsAny(normalized,
            "test", "test-case", "test case", "title", "scenario", "contract", "api", "analysis", "report", "rca", "root cause",
            "stack trace", "stacktrace", "exception",
            "тест", "сценар", "назв", "анализ", "отчет",
            "проверк");
        return asksToDraft && groundedArtifact;
    }

    static boolean isReadOnlySourceQuestion(String query) {
        if (query == null || query.isBlank()) {
            return false;
        }
        String normalized = query.toLowerCase(Locale.ROOT);
        if (containsAny(normalized,
            "создай", "создать", "сгенер", "generate", "create",
            "измени", "изменить", "удали", "удалить", "update", "delete")) {
            return false;
        }
        return query.contains("?")
            || containsAny(normalized,
            "что", "какой", "какая", "какое", "где", "кто", "когда", "сколько",
            "прочитай", "покажи", "содерж", "указано", "найди", "ответь", "кратко", "резюм", "суммар",
            "what", "which", "where", "who", "when", "how", "read", "show", "content", "find", "answer", "summarize", "summary",
            "return", "list", "extract", "compare", "use the attached", "use the selected", "include");
    }

    static boolean isTmsEvidenceObservation(AgentRuntimeObservation observation) {
        if (observation == null) {
            return false;
        }
        Object evidenceType = observation.details() == null ? null : observation.details().get("evidenceType");
        String evidence = evidenceType == null ? "" : evidenceType.toString().toUpperCase(Locale.ROOT);
        if (evidence.startsWith("TMS_")) {
            return true;
        }
        String capability = observation.capabilityName() == null ? "" : observation.capabilityName().toLowerCase(Locale.ROOT);
        return capability.contains("tms-chat") || capability.contains("test-case");
    }
}
