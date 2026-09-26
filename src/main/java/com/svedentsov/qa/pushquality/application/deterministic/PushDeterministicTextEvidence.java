package com.svedentsov.qa.pushquality.application.deterministic;

import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.EvaluatorScoreEvidence;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.SemanticContentField;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.SemanticContentItem;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import com.svedentsov.qa.pushquality.application.deterministic.PushDeterministicDecision;
import com.svedentsov.qa.pushquality.application.deterministic.PushDeterministicDecision.FieldValue;
import com.svedentsov.qa.pushquality.application.deterministic.PushDeterministicDecision.Match;
import com.svedentsov.qa.pushquality.application.deterministic.PushDeterministicDecision.Span;
import com.svedentsov.qa.pushquality.application.deterministic.PushDeterministicDecision.Unit;
import static com.svedentsov.qa.pushquality.application.deterministic.PushConfigurableReferenceRuleEvaluator.literal;

/** Pure rule or evidence operations used by the deterministic evaluator. */
public final class PushDeterministicTextEvidence {
    private PushDeterministicTextEvidence() {}

    static PushDeterministicDecision fraction(
        SemanticContentItem content,
        List<Unit> units,
        String metric
    ) {
        if (units.isEmpty()) {
            return compliant(content, metric + ": релевантные единицы не найдены.");
        }
        long compliant = units.stream().filter(Unit::compliant).count();
        Unit evidence = units.stream().filter(unit -> !unit.compliant())
            .findFirst().orElse(units.getFirst());
        return scoreFraction(content, (int) compliant, units.size(), metric, evidence.match());
    }

    static PushDeterministicDecision scoreFraction(
        SemanticContentItem content,
        int compliant,
        int total,
        String metric,
        Match anchor
    ) {
        BigDecimal score = BigDecimal.valueOf(compliant)
            .divide(BigDecimal.valueOf(total), 4, RoundingMode.HALF_UP)
            .stripTrailingZeros();
        return new PushDeterministicDecision(score, metric + ": соответствует " + compliant
            + " из " + total + "; оценка " + score.toPlainString() + ".",
            List.of(evidence(anchor.field(), anchor.quote())));
    }

    static List<Match> matches(SemanticContentItem content, Pattern pattern) {
        List<Match> result = new ArrayList<>();
        for (FieldValue field : fields(content)) {
            Matcher matcher = pattern.matcher(field.value());
            while (matcher.find()) {
                result.add(new Match(field.field(), matcher.group()));
            }
        }
        return List.copyOf(result);
    }

    static String text(SemanticContentItem content) {
        return content.title() + "\n" + content.description();
    }

    static Match locate(SemanticContentItem content, String quote) {
        if (content.title().contains(quote)) {
            return new Match(SemanticContentField.TITLE, quote);
        }
        return new Match(SemanticContentField.DESCRIPTION, quote);
    }

    static Match firstLiteral(SemanticContentItem content, String word) {
        Match match = firstMatch(content, literal(word));
        return match == null
            ? new Match(SemanticContentField.TITLE, boundedQuote(content.title()))
            : match;
    }

    static List<String> contentWords(String value) {
        return Pattern.compile("(?iu)[\\p{L}]{3,}").matcher(value).results()
            .map(result -> result.group().toLowerCase(Locale.ROOT))
            .filter(word -> !Set.of("для", "или", "уже", "это", "как", "что", "ваш", "наш").contains(word))
            .distinct()
            .toList();
    }

    static PushDeterministicDecision compliant(
        SemanticContentItem content,
        String reason
    ) {
        return new PushDeterministicDecision(BigDecimal.ONE, reason, anchors(content));
    }

    static PushDeterministicDecision violation(String reason, Match match) {
        return new PushDeterministicDecision(
            BigDecimal.ZERO,
            reason,
            List.of(evidence(match.field(), match.quote()))
        );
    }

    static List<EvaluatorScoreEvidence> anchors(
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

    static EvaluatorScoreEvidence evidence(
        SemanticContentField field,
        String quote
    ) {
        return new EvaluatorScoreEvidence(field, quote, 1);
    }

    static String boundedQuote(String value) {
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

    static Match firstMatch(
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

    static List<Match> emoji(SemanticContentItem content) {
        List<Match> result = new ArrayList<>();
        for (FieldValue field : fields(content)) {
            emojiSpans(field.value()).forEach(span -> result.add(new Match(
                field.field(),
                field.value().substring(span.start(), span.end())
            )));
        }
        return List.copyOf(result);
    }

    static List<FieldValue> fields(SemanticContentItem content) {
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

    static int consumeEmojiSuffix(String value, int offset) {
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

    static boolean isEmojiBase(int value) {
        return regionalIndicator(value)
            || value >= 0x1F000 && value <= 0x1FAFF
            || value >= 0x2600 && value <= 0x27BF
            || value >= 0x2300 && value <= 0x23FF
            || value >= 0x2B00 && value <= 0x2BFF;
    }

    static boolean isKeycapStart(String value, int offset) {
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

    static boolean regionalIndicator(int value) {
        return value >= 0x1F1E6 && value <= 0x1F1FF;
    }

}
