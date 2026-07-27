package com.svedentsov.qa.orchestration.runtime.loop;

import com.svedentsov.qa.orchestration.dto.MessageDto;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;

import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static com.svedentsov.qa.orchestration.runtime.loop.DecisionRuleText.*;

/** Verified conversation-history answers. */
final class ConversationHistoryAnswers {

    private static final Pattern NAMED_FACT_PATTERN = Pattern.compile(
        "(?m)(?:^|[.!?]\\s+)([\\p{L}][\\p{L}\\p{N} _-]{1,80})\\s*:\\s*([^\\r\\n.!?]{1,200})"
    );
    private static final Pattern SENSITIVE_FACT_LABEL_PATTERN = Pattern.compile(
        "(?iu)(?:password|passwd|secret|token|api[ _-]?key|credential|cookie|authorization|парол|секрет|токен|ключ(?:\\s+api)?|учетн|учётн)"
    );

    static Optional<AgentRuntimeDecision> explicitHistoryAnswer(AgentRuntimeState state, String query) {
        if (state.request() == null || state.request().history() == null) {
            return Optional.empty();
        }
        Optional<String> namedFact = namedHistoryFactAnswer(state.request().history(), query);
        if (namedFact.isPresent()) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(namedFact.get()));
        }
        Optional<String> transformed = ConversationHistoryTransformations.answer(state.request().history(), query);
        if (transformed.isPresent()) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(transformed.orElseThrow()));
        }
        Optional<String> boundaryFollowUp = BoundaryRequirementHistoryAnswers.answer(state.request().history(), query);
        if (boundaryFollowUp.isPresent()) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(boundaryFollowUp.orElseThrow()));
        }
        if (looksLikeHistoryTransformationRequest(query)) {
            return Optional.empty();
        }
        if (!looksLikeHistoryQuestion(query)) {
            return Optional.empty();
        }
        Optional<String> lastAssistantMessage = lastAssistantMessage(state.request().history());
        if (lastAssistantMessage.isEmpty()) {
            return Optional.empty();
        }
        String answer = historyAnswer(query, lastAssistantMessage.get());
        if (!hasText(answer)) {
            return Optional.empty();
        }
        return Optional.of(AgentRuntimeDecision.finalAnswer(answer));
    }

    static Optional<String> namedHistoryFactAnswer(List<MessageDto> history, String query) {
        if (history == null || history.isEmpty() || !looksLikeNamedHistoryFactQuestion(query)) {
            return Optional.empty();
        }
        String normalizedQuery = normalizeForMatch(query);
        for (int index = history.size() - 1; index >= 0; index--) {
            MessageDto message = history.get(index);
            if (message == null || !isUserMessage(message) || !hasText(message.content())
                || message.content().trim().equalsIgnoreCase(query == null ? "" : query.trim())) {
                continue;
            }
            Matcher matcher = NAMED_FACT_PATTERN.matcher(message.content());
            while (matcher.find()) {
                String label = matcher.group(1).replaceAll("\\s+", " ").trim();
                String value = matcher.group(2).trim();
                if (!hasText(label) || !hasText(value) || SENSITIVE_FACT_LABEL_PATTERN.matcher(label).find()) {
                    continue;
                }
                String normalizedLabel = normalizeForMatch(label);
                if (normalizedLabel.length() >= 3 && normalizedQuery.contains(normalizedLabel)) {
                    return Optional.of(value);
                }
            }
        }
        return Optional.empty();
    }

    static boolean looksLikeNamedHistoryFactQuestion(String query) {
        if (!hasText(query)) {
            return false;
        }
        String normalized = query.toLowerCase(Locale.ROOT);
        return containsAny(normalized,
            "what was", "which was", "what did i say", "remembered", "earlier",
            "какой был", "какая была", "какое было", "что было", "который был",
            "ранее", "до этого", "запомнил", "помнишь"
        );
    }

    static boolean looksLikeHistoryQuestion(String query) {
        if (!hasText(query)) {
            return false;
        }
        String normalized = query.toLowerCase(Locale.ROOT);
        return containsAny(normalized,
            "previous answer",
            "previous message",
            "last answer",
            "last message",
            "earlier answer",
            "предыдущ",
            "прошлое сообщен",
            "прошлый ответ",
            "из того ответа"
        );
    }

    static boolean looksLikeHistoryTransformationRequest(String query) {
        if (!looksLikeHistoryQuestion(query)) {
            return false;
        }
        String normalized = query.toLowerCase(Locale.ROOT);
        return containsAny(
            normalized,
            "переведи", "translate", "локализ",
            "сравни", "compare", "difference", "различ",
            "сожми", "сократи", "summarize", "summarise", "compress",
            "переформулир", "rephrase", "измени формат", "change the format"
        );
    }

    static Optional<String> lastAssistantMessage(List<MessageDto> history) {
        for (int i = history.size() - 1; i >= 0; i--) {
            MessageDto message = history.get(i);
            if (message != null && isAssistantMessage(message) && hasText(message.content())) {
                return Optional.of(message.content().trim());
            }
        }
        return Optional.empty();
    }

    static boolean isAssistantMessage(MessageDto message) {
        return message.type() != null
            && ("ASSISTANT".equalsIgnoreCase(message.type()) || "AI".equalsIgnoreCase(message.type()));
    }

    static boolean isUserMessage(MessageDto message) {
        return message.type() != null && "USER".equalsIgnoreCase(message.type());
    }

    static String normalizeForMatch(String value) {
        return value == null
            ? ""
            : value.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}_-]+", " ").replaceAll("\\s+", " ").trim();
    }

    static String historyAnswer(String query, String lastAssistantMessage) {
        String normalized = query == null ? "" : query.toLowerCase(Locale.ROOT);
        if (containsAny(normalized, "спорн", "questionable", "debatable")
            && containsAny(normalized, "исправ", "correct", "fix")) {
            String disputed = firstSubstantiveLine(lastAssistantMessage);
            return "Спорный пункт: " + disputed + "\n"
                + "Исправление: сформулируйте этот риск как проверяемый сценарий с конкретными условиями, ожидаемым отказом и границей доступа; для API авторизации отдельно проверьте подпись и claims токена, а также object-level authorization.";
        }
        if (normalized.contains("gpu") || normalized.contains("видеокарт")) {
            return extractGpuName(lastAssistantMessage);
        }
        return lastAssistantMessage.length() <= 2000
            ? lastAssistantMessage
            : lastAssistantMessage.substring(0, 2000).trim();
    }

    static String firstSubstantiveLine(String text) {
        if (!hasText(text)) {
            return "предыдущая формулировка не содержит проверяемого ожидаемого результата";
        }
        return text.lines()
            .map(line -> line.replaceFirst("^\\s*(?:[-*]|\\d+[.)])\\s*", "").trim())
            .filter(DecisionRuleText::hasText)
            .findFirst()
            .map(line -> line.length() <= 500 ? line : line.substring(0, 500).trim())
            .orElse("предыдущая формулировка не содержит проверяемого ожидаемого результата");
    }

    static String extractGpuName(String text) {
        if (!hasText(text)) {
            return "";
        }
        String marker = "GPU:";
        int markerIndex = text.toLowerCase(Locale.ROOT).indexOf(marker.toLowerCase(Locale.ROOT));
        if (markerIndex < 0) {
            return text;
        }
        String tail = text.substring(markerIndex + marker.length()).trim();
        int comma = tail.indexOf(',');
        int period = tail.indexOf('.');
        int newline = tail.indexOf('\n');
        int end = firstPositive(comma, period, newline);
        String value = end >= 0 ? tail.substring(0, end) : tail;
        return value.trim();
    }

    static int firstPositive(int... values) {
        int result = -1;
        for (int value : values) {
            if (value >= 0 && (result < 0 || value < result)) {
                result = value;
            }
        }
        return result;
    }
}
