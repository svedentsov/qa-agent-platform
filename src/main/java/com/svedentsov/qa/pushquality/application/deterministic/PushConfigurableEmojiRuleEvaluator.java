package com.svedentsov.qa.pushquality.application.deterministic;

import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.ConfigurableEvaluatorItem;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.SemanticContentItem;
import com.svedentsov.qa.pushquality.domain.PushProjectDictionaryContracts.DictionaryEntry;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import java.util.regex.Pattern;
import com.svedentsov.qa.pushquality.application.deterministic.PushDeterministicDecision;
import com.svedentsov.qa.pushquality.application.deterministic.PushDeterministicDecision.FieldValue;
import com.svedentsov.qa.pushquality.application.deterministic.PushDeterministicDecision.Match;
import com.svedentsov.qa.pushquality.application.deterministic.PushDeterministicDecision.Span;
import com.svedentsov.qa.pushquality.application.deterministic.PushDeterministicDecision.Unit;
import static com.svedentsov.qa.pushquality.application.deterministic.PushConfigurableReferenceRuleEvaluator.referenceEntries;
import static com.svedentsov.qa.pushquality.application.deterministic.PushDeterministicTextEvidence.compliant;
import static com.svedentsov.qa.pushquality.application.deterministic.PushDeterministicTextEvidence.emoji;
import static com.svedentsov.qa.pushquality.application.deterministic.PushDeterministicTextEvidence.emojiSpans;
import static com.svedentsov.qa.pushquality.application.deterministic.PushDeterministicTextEvidence.fields;
import static com.svedentsov.qa.pushquality.application.deterministic.PushDeterministicTextEvidence.fraction;
import static com.svedentsov.qa.pushquality.application.deterministic.PushDeterministicTextEvidence.regionalIndicator;
import static com.svedentsov.qa.pushquality.application.deterministic.PushDeterministicTextEvidence.violation;

/** Pure rule or evidence operations used by the deterministic evaluator. */
public final class PushConfigurableEmojiRuleEvaluator {
    private PushConfigurableEmojiRuleEvaluator() {}

    public static final Pattern KEYCAP_DIGIT = Pattern.compile(
        "[0-9#*]\\uFE0F?\\u20E3"
    );

    public static PushDeterministicDecision emojiCount(
        SemanticContentItem content,
        int maximum
    ) {
        List<Match> emoji = emoji(content);
        if (emoji.size() <= maximum) {
            return compliant(
                content,
                "Количество эмодзи не превышает допустимый максимум "
                    + maximum + "."
            );
        }
        Match excess = emoji.get(maximum);
        return violation(
            "Количество эмодзи превышает допустимый максимум "
                + maximum + ".",
            excess
        );
    }

    public static PushDeterministicDecision emojiSpacing(SemanticContentItem content) {
        for (FieldValue field : fields(content)) {
            for (Span span : emojiSpans(field.value())) {
                if (span.start() == 0) {
                    continue;
                }
                int previous = field.value().codePointBefore(span.start());
                if (Character.isWhitespace(previous)) {
                    continue;
                }
                int start = span.start() - Character.charCount(previous);
                return violation(
                    "Перед эмодзи отсутствует пробел.",
                    new Match(
                        field.field(),
                        field.value().substring(start, span.end())
                    )
                );
            }
        }
        return compliant(content, "Все эмодзи отделены пробелом либо стоят в начале поля.");
    }

    public static PushDeterministicDecision emojiPlacement(SemanticContentItem content) {
        for (FieldValue field : fields(content)) {
            List<Span> spans = emojiSpans(field.value());
            for (int index = 0; index < spans.size(); index++) {
                Span span = spans.get(index);
                if (hasVisibleNonEmojiAfter(
                    field.value(),
                    span.end(),
                    spans,
                    index + 1
                )) {
                    return violation(
                        "Эмодзи расположен не в конце поля.",
                        new Match(
                            field.field(),
                            emojiContextQuote(field.value(), span)
                        )
                    );
                }
            }
            if (spans.isEmpty()) {
                continue;
            }
            Span firstTrailingEmoji = spans.getFirst();
            int previousOffset = firstTrailingEmoji.start();
            while (previousOffset > 0) {
                int previous = field.value().codePointBefore(previousOffset);
                if (!Character.isWhitespace(previous)) {
                    if (prohibitedBeforeEmoji(previous)) {
                        int punctuationStart = previousOffset
                            - Character.charCount(previous);
                        return violation(
                            "Перед эмодзи в конце поля стоит знак препинания.",
                            new Match(
                                field.field(),
                                field.value().substring(
                                    punctuationStart,
                                    firstTrailingEmoji.end()
                                )
                            )
                        );
                    }
                    break;
                }
                previousOffset -= Character.charCount(previous);
            }
        }
        return compliant(
            content,
            "Эмодзи отсутствуют либо расположены в конце поля без знака препинания перед ними."
        );
    }

    static boolean hasVisibleNonEmojiAfter(
        String value,
        int offset,
        List<Span> spans,
        int spanIndex
    ) {
        int cursor = offset;
        int nextSpanIndex = spanIndex;
        while (cursor < value.length()) {
            if (nextSpanIndex < spans.size()
                && cursor == spans.get(nextSpanIndex).start()) {
                cursor = spans.get(nextSpanIndex).end();
                nextSpanIndex++;
                continue;
            }
            int codePoint = value.codePointAt(cursor);
            if (!Character.isWhitespace(codePoint)) {
                return true;
            }
            cursor += Character.charCount(codePoint);
        }
        return false;
    }

    static boolean prohibitedBeforeEmoji(int codePoint) {
        return switch (codePoint) {
            case '?', '!', '.', ',', ':', ';' -> true;
            default -> false;
        };
    }

    static String emojiContextQuote(String value, Span span) {
        int start = span.start();
        if (start > 0) {
            start -= Character.charCount(value.codePointBefore(start));
        }
        int end = span.end();
        if (end < value.length()) {
            end += Character.charCount(value.codePointAt(end));
        }
        return value.substring(start, end);
    }

    public static PushDeterministicDecision flagEmoji(SemanticContentItem content) {
        for (FieldValue field : fields(content)) {
            for (Span span : emojiSpans(field.value())) {
                String value = field.value().substring(span.start(), span.end());
                if (isFlagSequence(value)) {
                    return violation(
                        "В тексте найден эмодзи-флаг.",
                        new Match(field.field(), value)
                    );
                }
            }
        }
        return compliant(content, "Эмодзи-флаги в тексте отсутствуют.");
    }

    public static PushDeterministicDecision emojiReference(
        ConfigurableEvaluatorItem item,
        Predicate<DictionaryEntry> policy,
        String metric
    ) {
        Map<String, DictionaryEntry> references = referenceEntries(item).stream()
            .collect(java.util.stream.Collectors.toMap(
                DictionaryEntry::term,
                value -> value,
                (left, right) -> left
            ));
        List<Unit> units = new ArrayList<>();
        for (Match match : emoji(item.content())) {
            DictionaryEntry reference = references.get(match.quote());
            boolean compliant = reference == null || policy.test(reference);
            units.add(new Unit(compliant, match, compliant
                ? reference == null
                    ? "опубликованного запрета нет"
                    : "есть точное разрешение"
                : "есть точное запрещающее решение"));
        }
        return fraction(item.content(), units, metric);
    }

    static boolean isFlagSequence(String value) {
        int[] codePoints = value.codePoints().toArray();
        return codePoints.length >= 2
            && regionalIndicator(codePoints[0])
            && regionalIndicator(codePoints[1])
            || codePoints.length > 2
            && codePoints[0] == 0x1F3F4
            && codePoints[codePoints.length - 1] == 0xE007F;
    }

}
