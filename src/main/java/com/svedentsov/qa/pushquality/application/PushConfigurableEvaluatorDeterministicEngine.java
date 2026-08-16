package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.DeterministicConfiguration;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.DeterministicEvaluatorAlgorithm;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ExecutionMechanism;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.ConfigurableEvaluatorScoreOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.ConfigurableEvaluatorScoreResult;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.EvaluatorScoreEvidence;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.SemanticContentField;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.ConfigurableEvaluatorItem;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.ConfigurableEvaluatorTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.SemanticContentItem;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Executes immutable deterministic evaluator versions without a provider
 * call. Algorithm selection and parameters come from the exact version, not
 * from evaluator codes or families.
 */
@Component
public final class PushConfigurableEvaluatorDeterministicEngine {

    private static final Pattern AGE_MARKER = Pattern.compile(
        "(?iu)(?:\\b18\\s*\\+|\\bдля\\s+взрослых\\b)"
    );
    private static final Pattern RAW_EXTERNAL_LINK = Pattern.compile(
        "(?iu)(?:https?://|www\\.)[^\\s<>]+"
    );
    private static final Pattern KEYCAP_DIGIT = Pattern.compile(
        "[0-9#*]\\uFE0F?\\u20E3"
    );
    private static final Pattern QUESTION_MARK = Pattern.compile("[?？]");

    public ConfigurableEvaluatorScoreOutput evaluate(
        ConfigurableEvaluatorTaskInput input
    ) {
        ConfigurableEvaluatorTaskInput task = Objects.requireNonNull(
            input,
            "input"
        );
        if (task.runtimeConfiguration().mechanism()
            != ExecutionMechanism.DETERMINISTIC) {
            throw new IllegalArgumentException(
                "Deterministic evaluator engine received an LLM task"
            );
        }
        DeterministicConfiguration configuration = Objects.requireNonNull(
            task.runtimeConfiguration().deterministicConfiguration(),
            "deterministicConfiguration"
        );
        List<ConfigurableEvaluatorScoreResult> results = task.items().stream()
            .map(item -> result(item, configuration))
            .toList();
        if (results.stream().anyMatch(result ->
            !task.runtimeConfiguration().output().scoreScale()
                .permits(result.score()))) {
            throw new IllegalStateException(
                "Deterministic result is outside the immutable score scale"
            );
        }
        return new ConfigurableEvaluatorScoreOutput(
            task.runtimeConfiguration().output().schemaVersion(),
            task.evaluatorGroup(),
            task.evaluatorVersion(),
            results
        );
    }

    private static ConfigurableEvaluatorScoreResult result(
        ConfigurableEvaluatorItem item,
        DeterministicConfiguration configuration
    ) {
        Decision decision = switch (configuration.algorithm()) {
            case AGE_MARKER_ABSENT -> absence(
                item.content(),
                AGE_MARKER,
                "Возрастная маркировка найдена в тексте.",
                "Возрастная маркировка в тексте отсутствует."
            );
            case MAX_EMOJI_COUNT -> emojiCount(
                item.content(),
                configuration.requiredParameter("maximum")
            );
            case EMOJI_SPACING -> emojiSpacing(item.content());
            case FLAG_EMOJI_ABSENT -> flagEmoji(item.content());
            case KEYCAP_DIGIT_ABSENT -> absence(
                item.content(),
                KEYCAP_DIGIT,
                "Найдена цифра в формате keycap emoji.",
                "Цифры в формате keycap emoji отсутствуют."
            );
            case QUESTION_MARK_ABSENT -> absence(
                item.content(),
                QUESTION_MARK,
                "В тексте найден вопросительный знак.",
                "Вопросительный знак в тексте отсутствует."
            );
            case RAW_EXTERNAL_LINK_ABSENT -> absence(
                item.content(),
                RAW_EXTERNAL_LINK,
                "В тексте найдена внешняя ссылка.",
                "Внешняя ссылка в тексте отсутствует."
            );
            case DESCRIPTION_NOT_SHORTER_THAN_TITLE -> relativeLength(
                item.content()
            );
            case TITLE_CODE_POINT_LIMIT -> titleLength(
                item.content(),
                configuration.requiredParameter("plainLimit"),
                configuration.requiredParameter("emojiLimit")
            );
            case DESCRIPTION_CODE_POINT_LINEAR_LIMIT -> descriptionLength(
                item.content(),
                configuration.requiredParameter("fullScoreMax"),
                configuration.requiredParameter("zeroScoreMin")
            );
        };
        return new ConfigurableEvaluatorScoreResult(
            item.itemRef(),
            item.contentHash(),
            item.ruleCode(),
            decision.score(),
            decision.reason(),
            decision.evidence()
        );
    }

    private static Decision absence(
        SemanticContentItem content,
        Pattern pattern,
        String violationReason,
        String compliantReason
    ) {
        Match match = firstMatch(content, pattern);
        return match == null
            ? compliant(content, compliantReason)
            : violation(violationReason, match);
    }

    private static Decision emojiCount(
        SemanticContentItem content,
        int maximum
    ) {
        List<Match> emoji = emoji(content);
        if (emoji.size() <= maximum) {
            return compliant(
                content,
                "Количество emoji не превышает допустимый максимум "
                    + maximum + "."
            );
        }
        Match excess = emoji.get(maximum);
        return violation(
            "Количество emoji превышает допустимый максимум "
                + maximum + ".",
            excess
        );
    }

    private static Decision emojiSpacing(SemanticContentItem content) {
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
                    "Перед emoji отсутствует пробел.",
                    new Match(
                        field.field(),
                        field.value().substring(start, span.end())
                    )
                );
            }
        }
        return compliant(content, "Все emoji отделены пробелом либо стоят в начале поля.");
    }

    private static Decision flagEmoji(SemanticContentItem content) {
        for (FieldValue field : fields(content)) {
            for (Span span : emojiSpans(field.value())) {
                String value = field.value().substring(span.start(), span.end());
                if (isFlagSequence(value)) {
                    return violation(
                        "В тексте найден emoji-флаг.",
                        new Match(field.field(), value)
                    );
                }
            }
        }
        return compliant(content, "Emoji-флаги в тексте отсутствуют.");
    }

    private static Decision relativeLength(SemanticContentItem content) {
        int title = content.title().codePointCount(0, content.title().length());
        int description = content.description().codePointCount(
            0,
            content.description().length()
        );
        if (description >= title) {
            return compliant(
                content,
                "Описание не короче заголовка: " + description
                    + " против " + title + " символов."
            );
        }
        return new Decision(
            BigDecimal.ZERO,
            "Описание короче заголовка: " + description
                + " против " + title + " символов.",
            anchors(content)
        );
    }

    private static Decision titleLength(
        SemanticContentItem content,
        int plainLimit,
        int emojiLimit
    ) {
        int length = content.title().codePointCount(0, content.title().length());
        boolean containsEmoji = !emojiSpans(content.title()).isEmpty();
        int limit = containsEmoji ? emojiLimit : plainLimit;
        if (length <= limit) {
            return compliant(
                content,
                "Длина заголовка " + length
                    + " не превышает лимит " + limit + "."
            );
        }
        return new Decision(
            BigDecimal.ZERO,
            "Длина заголовка " + length
                + " превышает лимит " + limit + ".",
            List.of(evidence(
                SemanticContentField.TITLE,
                boundedQuote(content.title())
            ))
        );
    }

    private static Decision descriptionLength(
        SemanticContentItem content,
        int fullScoreMax,
        int zeroScoreMin
    ) {
        if (zeroScoreMin <= fullScoreMax) {
            throw new IllegalArgumentException(
                "Description zero-score limit must exceed full-score limit"
            );
        }
        int length = content.description().codePointCount(
            0,
            content.description().length()
        );
        BigDecimal score;
        if (length <= fullScoreMax) {
            score = BigDecimal.ONE;
        } else if (length >= zeroScoreMin) {
            score = BigDecimal.ZERO;
        } else {
            score = BigDecimal.valueOf(zeroScoreMin - length)
                .divide(
                    BigDecimal.valueOf(zeroScoreMin - fullScoreMax),
                    4,
                    RoundingMode.HALF_UP
                )
                .stripTrailingZeros();
        }
        return new Decision(
            score,
            "Длина описания " + length + " Unicode code points; оценка "
                + score.toPlainString() + " по линейной шкале от "
                + fullScoreMax + " до " + zeroScoreMin + ".",
            List.of(evidence(
                SemanticContentField.DESCRIPTION,
                boundedQuote(content.description())
            ))
        );
    }

    private static Decision compliant(
        SemanticContentItem content,
        String reason
    ) {
        return new Decision(BigDecimal.ONE, reason, anchors(content));
    }

    private static Decision violation(String reason, Match match) {
        return new Decision(
            BigDecimal.ZERO,
            reason,
            List.of(evidence(match.field(), match.quote()))
        );
    }

    private static List<EvaluatorScoreEvidence> anchors(
        SemanticContentItem content
    ) {
        List<EvaluatorScoreEvidence> evidence = new ArrayList<>(2);
        if (!content.title().isBlank()) {
            evidence.add(evidence(
                SemanticContentField.TITLE,
                boundedQuote(content.title())
            ));
        }
        if (!content.description().isBlank()) {
            evidence.add(evidence(
                SemanticContentField.DESCRIPTION,
                boundedQuote(content.description())
            ));
        }
        if (evidence.isEmpty()) {
            throw new IllegalArgumentException(
                "Deterministic evaluator content cannot be empty"
            );
        }
        return List.copyOf(evidence);
    }

    private static EvaluatorScoreEvidence evidence(
        SemanticContentField field,
        String quote
    ) {
        return new EvaluatorScoreEvidence(field, quote, 1);
    }

    private static String boundedQuote(String value) {
        if (value.length() <= 1_024) {
            return value;
        }
        int end = 1_024;
        if (Character.isHighSurrogate(value.charAt(end - 1))
            && Character.isLowSurrogate(value.charAt(end))) {
            end--;
        }
        return value.substring(0, end);
    }

    private static Match firstMatch(
        SemanticContentItem content,
        Pattern pattern
    ) {
        for (FieldValue field : fields(content)) {
            Matcher matcher = pattern.matcher(field.value());
            if (matcher.find()) {
                return new Match(field.field(), matcher.group());
            }
        }
        return null;
    }

    private static List<Match> emoji(SemanticContentItem content) {
        List<Match> result = new ArrayList<>();
        for (FieldValue field : fields(content)) {
            emojiSpans(field.value()).forEach(span -> result.add(new Match(
                field.field(),
                field.value().substring(span.start(), span.end())
            )));
        }
        return List.copyOf(result);
    }

    private static List<FieldValue> fields(SemanticContentItem content) {
        return List.of(
            new FieldValue(SemanticContentField.TITLE, content.title()),
            new FieldValue(
                SemanticContentField.DESCRIPTION,
                content.description()
            )
        );
    }

    static List<Span> emojiSpans(String value) {
        List<Span> result = new ArrayList<>();
        int offset = 0;
        while (offset < value.length()) {
            int codePoint = value.codePointAt(offset);
            if (!isEmojiBase(codePoint)
                && !isKeycapStart(value, offset)) {
                offset += Character.charCount(codePoint);
                continue;
            }
            int start = offset;
            offset += Character.charCount(codePoint);
            if (regionalIndicator(codePoint)
                && offset < value.length()
                && regionalIndicator(value.codePointAt(offset))) {
                offset += Character.charCount(value.codePointAt(offset));
            }
            offset = consumeEmojiSuffix(value, offset);
            while (offset < value.length()
                && value.codePointAt(offset) == 0x200D) {
                int joiner = offset;
                offset += Character.charCount(0x200D);
                if (offset >= value.length()
                    || !isEmojiBase(value.codePointAt(offset))) {
                    offset = joiner;
                    break;
                }
                int next = value.codePointAt(offset);
                offset += Character.charCount(next);
                offset = consumeEmojiSuffix(value, offset);
            }
            result.add(new Span(start, offset));
        }
        return List.copyOf(result);
    }

    private static int consumeEmojiSuffix(String value, int offset) {
        int result = offset;
        while (result < value.length()) {
            int next = value.codePointAt(result);
            if (next == 0xFE0F
                || next == 0x20E3
                || next >= 0x1F3FB && next <= 0x1F3FF
                || next >= 0xE0020 && next <= 0xE007F) {
                result += Character.charCount(next);
                continue;
            }
            break;
        }
        return result;
    }

    private static boolean isEmojiBase(int value) {
        return regionalIndicator(value)
            || value >= 0x1F000 && value <= 0x1FAFF
            || value >= 0x2600 && value <= 0x27BF
            || value >= 0x2300 && value <= 0x23FF
            || value >= 0x2B00 && value <= 0x2BFF;
    }

    private static boolean isKeycapStart(String value, int offset) {
        int first = value.codePointAt(offset);
        if (!(first >= '0' && first <= '9'
            || first == '#' || first == '*')) {
            return false;
        }
        int nextOffset = offset + Character.charCount(first);
        if (nextOffset < value.length()
            && value.codePointAt(nextOffset) == 0xFE0F) {
            nextOffset += Character.charCount(0xFE0F);
        }
        return nextOffset < value.length()
            && value.codePointAt(nextOffset) == 0x20E3;
    }

    private static boolean regionalIndicator(int value) {
        return value >= 0x1F1E6 && value <= 0x1F1FF;
    }

    private static boolean isFlagSequence(String value) {
        int[] codePoints = value.codePoints().toArray();
        return codePoints.length >= 2
            && regionalIndicator(codePoints[0])
            && regionalIndicator(codePoints[1])
            || codePoints.length > 2
            && codePoints[0] == 0x1F3F4
            && codePoints[codePoints.length - 1] == 0xE007F;
    }

    private record Decision(
        BigDecimal score,
        String reason,
        List<EvaluatorScoreEvidence> evidence
    ) {
        private Decision {
            score = Objects.requireNonNull(score, "score");
            reason = Objects.requireNonNull(reason, "reason");
            evidence = List.copyOf(evidence);
        }
    }

    private record Match(SemanticContentField field, String quote) {
    }

    private record FieldValue(
        SemanticContentField field,
        String value
    ) {
    }

    record Span(int start, int end) {
    }
}
