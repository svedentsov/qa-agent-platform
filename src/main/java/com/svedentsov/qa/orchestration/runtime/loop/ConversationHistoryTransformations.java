package com.svedentsov.qa.orchestration.runtime.loop;

import com.svedentsov.qa.orchestration.dto.MessageDto;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static com.svedentsov.qa.orchestration.runtime.loop.DecisionRuleText.containsAny;
import static com.svedentsov.qa.orchestration.runtime.loop.DecisionRuleText.hasText;

/** Deterministic comparison and compression of prior assistant messages. */
final class ConversationHistoryTransformations {

    private static final Pattern REQUIREMENT_CODE_PATTERN = Pattern.compile(
        "(?iu)\\b(REQ-[A-Z0-9-]{3,80})\\b"
    );
    private static final Pattern ACCEPTED_BOUNDARY_PATTERN = Pattern.compile(
        "(?iu)(?:до\\s+(\\d+)\\s+включительно|[≤<]\\s*(\\d+)|(\\d+)\\s+(?:принима\\S*|разреш\\S*))"
    );
    private static final Pattern REJECTED_BOUNDARY_PATTERN = Pattern.compile(
        "(?iu)(\\d+)\\s+(?:должн\\S*\\s+)?(?:отклон\\S*|запрещ\\S*)"
    );

    private ConversationHistoryTransformations() {
    }

    static Optional<String> answer(List<MessageDto> history, String query) {
        if (history == null || history.isEmpty() || !hasText(query)) {
            return Optional.empty();
        }
        String normalized = query.toLowerCase(java.util.Locale.ROOT);
        if (containsAny(normalized, "сравни", "compare")
            && containsAny(normalized, "два предыдущ", "two previous", "two prior")) {
            return comparePreviousAssistantMessages(history);
        }
        if (containsAny(normalized, "сожми", "сократи", "compress", "summarize", "summarise")
            && containsAny(normalized, "предыдущ", "previous", "prior")
            && containsAny(normalized, "трёх", "трех", "three", "3")) {
            return compressPreviousQaReview(history);
        }
        return Optional.empty();
    }

    private static Optional<String> comparePreviousAssistantMessages(List<MessageDto> history) {
        List<String> previous = lastAssistantMessages(history, 2);
        if (previous.size() < 2) {
            return Optional.empty();
        }
        List<String> earlier = comparableUnits(previous.get(0));
        List<String> later = comparableUnits(previous.get(1));
        if (earlier.isEmpty() || later.isEmpty()) {
            return Optional.empty();
        }
        List<String> differences = new ArrayList<>();
        int max = Math.max(earlier.size(), later.size());
        for (int index = 0; index < max && differences.size() < 12; index++) {
            String first = index < earlier.size() ? earlier.get(index) : "";
            String second = index < later.size() ? later.get(index) : "";
            if (first.equals(second)) {
                continue;
            }
            if (first.isEmpty()) {
                differences.add("- Только во втором ответе: «" + second + "».");
            } else if (second.isEmpty()) {
                differences.add("- Только в первом ответе: «" + first + "».");
            } else {
                differences.add("- «" + first + "» → «" + second + "».");
            }
        }
        return Optional.of(differences.isEmpty() ? "Различий нет." : String.join("\n", differences));
    }

    private static Optional<String> compressPreviousQaReview(List<MessageDto> history) {
        Optional<String> previous = ConversationHistoryAnswers.lastAssistantMessage(history);
        if (previous.isEmpty()) {
            return Optional.empty();
        }
        String answer = previous.orElseThrow();
        String normalized = answer.toLowerCase(java.util.Locale.ROOT);
        if (!containsAny(normalized, "positive", "позитив")
            || !containsAny(normalized, "negative", "негатив")
            || !containsAny(normalized, "boundary", "гранич")
            || !containsAny(normalized, "integration", "интеграц")
            || !containsAny(normalized, "accessibility", "доступност")) {
            return Optional.empty();
        }
        String searchableAnswer = normalizeEvidence(answer);
        String allowed = firstMatchedGroup(ACCEPTED_BOUNDARY_PATTERN, searchableAnswer);
        String rejected = firstMatchedGroup(REJECTED_BOUNDARY_PATTERN, searchableAnswer);
        String requirement = firstMatchedGroup(REQUIREMENT_CODE_PATTERN, searchableAnswer);
        if (!hasText(allowed) || !hasText(rejected)) {
            return Optional.empty();
        }
        String requirementSuffix = hasText(requirement) ? " Код требования: " + requirement + "." : "";
        return Optional.of(
            "- Позитивная и граничная проверка: разрешённая верхняя граница " + allowed + " принимается.\n"
                + "- Негативная проверка: значение " + rejected + " отклоняется.\n"
                + "- Интеграция и accessibility: то же правило проверяется в использующем его компоненте, "
                + "а сообщение об отказе доступно пользователю и вспомогательным технологиям."
                + requirementSuffix
        );
    }

    private static List<String> lastAssistantMessages(List<MessageDto> history, int limit) {
        List<String> result = new ArrayList<>();
        for (int index = history.size() - 1; index >= 0 && result.size() < limit; index--) {
            MessageDto message = history.get(index);
            if (message != null && ConversationHistoryAnswers.isAssistantMessage(message)
                && hasText(message.content())) {
                result.add(message.content().trim());
            }
        }
        Collections.reverse(result);
        return List.copyOf(result);
    }

    private static List<String> comparableUnits(String text) {
        if (!hasText(text)) {
            return List.of();
        }
        return text.lines()
            .map(String::trim)
            .filter(DecisionRuleText::hasText)
            .filter(line -> !line.matches("^\\|?\\s*:?-{3,}.*$"))
            .map(line -> line.replaceFirst("^\\s*(?:[-*]|\\d+[.)])\\s*", "").trim())
            .map(line -> line.replaceFirst("^\\|\\s*", "").replaceFirst("\\s*\\|$", "").trim())
            .filter(DecisionRuleText::hasText)
            .toList();
    }

    private static String normalizeEvidence(String value) {
        return value
            .replace('\u2010', '-')
            .replace('\u2011', '-')
            .replace('\u2012', '-')
            .replace('\u2013', ' ')
            .replace('\u2014', ' ')
            .replaceAll("[*_`|()\\[\\]{}]", " ")
            .replaceAll("\\s+", " ")
            .trim();
    }

    private static String firstMatchedGroup(Pattern pattern, String text) {
        Matcher matcher = pattern.matcher(text);
        if (!matcher.find()) {
            return "";
        }
        for (int group = 1; group <= matcher.groupCount(); group++) {
            if (matcher.group(group) != null && !matcher.group(group).isBlank()) {
                return matcher.group(group).trim();
            }
        }
        return "";
    }
}
