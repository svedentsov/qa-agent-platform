package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts
        .ProviderLimitProfile;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts
        .RuleFinding;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts
        .Severity;
import com.svedentsov.qa.pushquality.domain.PushIngestionContracts
        .NormalizedContent;
import com.svedentsov.qa.pushquality.domain.PushUnicodeTextMetrics;

import java.math.BigDecimal;
import java.text.Normalizer;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static com.svedentsov.qa.pushquality.application
        .PushSoftScoringAdapter.BREVITY;
import static com.svedentsov.qa.pushquality.application
        .PushSoftScoringAdapter.CLARITY;
import static com.svedentsov.qa.pushquality.application
        .PushSoftScoringAdapter.LANGUAGE_STYLE;
import static com.svedentsov.qa.pushquality.application
        .PushSoftScoringAdapter.TITLE_BODY_COMPLEMENTARITY;
import static com.svedentsov.qa.pushquality.application
        .PushSoftScoringAdapter.TITLE_BODY_CONSISTENCY;

/**
 * Backend-owned calculation of every Push Quality soft dimension.
 *
 * <p>The calculation is deliberately deterministic. Verified semantic
 * findings may only lower the corresponding score through {@link
 * #scoreCaps(List)}; an unavailable model therefore never turns missing
 * evidence into a perfect score.</p>
 */
public final class PushSoftDimensionCalculator {

    public static final String VERSION = "push-soft-dimensions-v2";

    private static final int DEFAULT_TITLE_SOFT_MAX = 50;
    private static final int DEFAULT_DESCRIPTION_SOFT_MAX = 120;
    private static final Pattern UNRESOLVED_DEMONSTRATIVE = Pattern.compile(
            "(?iu)(?<!\\p{L})(?:сдела(?:й|йте)|выполн(?:и|ите)|"
                    + "проверь(?:те)?|выбер(?:и|ите)|открой(?:те)?|"
                    + "получ(?:и|ите))\\s+это(?!\\p{L})"
    );
    private static final Pattern GENERIC_TITLE = Pattern.compile(
            "(?iu)^(?:это|важно|готово|смотрите|новость|предложение)"
                    + "[!?.…]*$"
    );
    private static final Pattern PRESSURE = Pattern.compile(
            "(?iu)(?:вы\\s+обязаны|\\bобязаны\\b|срочно|немедленно|"
                    + "прямо\\s+сейчас|последн\\p{L}*\\s+шанс|"
                    + "не\\s+упуст\\p{L}*|успей\\p{L}*|иначе)"
    );
    private static final Pattern REPEATED_PUNCTUATION = Pattern.compile(
            "[!?]{3,}"
    );
    private static final Pattern FUTURE_TIME = Pattern.compile(
            "(?iu)(?:начн[её]т(?:ся)?|стартует|будет\\s+доступн\\p{L}*|"
                    + "завтра|скоро)"
    );
    private static final Pattern PAST_TIME = Pattern.compile(
            "(?iu)(?:законч(?:илась|ился|илось|ились)|"
                    + "заверш(?:илась|ился|илось|ились)|"
                    + "истек(?:ла|ло|ли)|вчера|уже\\s+недоступн\\p{L}*)"
    );
    private static final Pattern PERCENT = Pattern.compile(
            "(?<!\\d)(\\d{1,3})\\s*%"
    );

    private PushSoftDimensionCalculator() {
    }

    public static Map<String, BigDecimal> calculate(
            NormalizedContent content,
            ProviderLimitProfile providerLimits,
            List<RuleFinding> findings
    ) {
        NormalizedContent requiredContent = Objects.requireNonNull(
                content,
                "content"
        );
        ProviderLimitProfile limits = providerLimits == null
                ? ProviderLimitProfile.unbounded()
                : providerLimits;
        Map<String, BigDecimal> scores = perfectScores();
        cap(scores, CLARITY, clarity(requiredContent));
        cap(scores, BREVITY, brevity(requiredContent, limits));
        cap(
                scores,
                TITLE_BODY_CONSISTENCY,
                consistency(requiredContent)
        );
        cap(
                scores,
                TITLE_BODY_COMPLEMENTARITY,
                complementarity(requiredContent)
        );
        cap(scores, LANGUAGE_STYLE, languageStyle(requiredContent));
        return merge(scores, scoreCaps(findings));
    }

    public static Map<String, BigDecimal> merge(
            Map<String, BigDecimal> baseline,
            Map<String, BigDecimal> caps
    ) {
        Map<String, BigDecimal> values = new LinkedHashMap<>(
                Objects.requireNonNull(baseline, "baseline")
        );
        Objects.requireNonNull(caps, "caps")
                .forEach((dimension, value) -> cap(
                        values,
                        dimension,
                        Objects.requireNonNull(value, "score cap")
                ));
        return Map.copyOf(values);
    }

    public static Map<String, BigDecimal> scoreCaps(
            List<RuleFinding> findings
    ) {
        Map<String, BigDecimal> caps = new LinkedHashMap<>();
        List.copyOf(findings == null ? List.of() : findings)
                .forEach(finding -> dimension(finding.ruleCode())
                        .ifPresent(dimension -> cap(
                                caps,
                                dimension,
                                severityCap(finding.severity())
                        )));
        return Map.copyOf(caps);
    }

    private static Map<String, BigDecimal> perfectScores() {
        Map<String, BigDecimal> scores = new LinkedHashMap<>();
        scores.put(CLARITY, score(100));
        scores.put(BREVITY, score(100));
        scores.put(TITLE_BODY_CONSISTENCY, score(100));
        scores.put(TITLE_BODY_COMPLEMENTARITY, score(100));
        scores.put(LANGUAGE_STYLE, score(100));
        return scores;
    }

    private static BigDecimal clarity(NormalizedContent content) {
        int score = 100;
        if (UNRESOLVED_DEMONSTRATIVE.matcher(content.title()).find()
                || UNRESOLVED_DEMONSTRATIVE
                .matcher(content.description()).find()) {
            score = Math.min(score, 55);
        }
        if (GENERIC_TITLE.matcher(content.title().strip()).matches()) {
            score = Math.min(score, 60);
        }
        return score(score);
    }

    private static BigDecimal brevity(
            NormalizedContent content,
            ProviderLimitProfile limits
    ) {
        int titleLength = PushUnicodeTextMetrics.measure(
                content.title()
        ).graphemes();
        int descriptionLength = PushUnicodeTextMetrics.measure(
                content.description()
        ).graphemes();
        int titleTarget = target(
                limits.titleGraphemeSafeMax(),
                DEFAULT_TITLE_SOFT_MAX
        );
        int descriptionTarget = target(
                limits.descriptionGraphemeSafeMax(),
                DEFAULT_DESCRIPTION_SOFT_MAX
        );
        long titlePenalty = Math.max(0L, (long) titleLength - titleTarget) * 2;
        long descriptionExcess = Math.max(
                0,
                (long) descriptionLength - descriptionTarget
        );
        long descriptionPenalty = (descriptionExcess + 1) / 2;
        long penalty = Math.min(
                85,
                titlePenalty + descriptionPenalty
        );
        return score((int) (100 - penalty));
    }

    private static BigDecimal consistency(NormalizedContent content) {
        boolean temporalConflict = FUTURE_TIME.matcher(content.title()).find()
                && PAST_TIME.matcher(content.description()).find()
                || PAST_TIME.matcher(content.title()).find()
                && FUTURE_TIME.matcher(content.description()).find();
        boolean percentageConflict = differentPercentages(
                content.title(),
                content.description()
        );
        return score(temporalConflict || percentageConflict ? 40 : 100);
    }

    private static BigDecimal complementarity(NormalizedContent content) {
        String title = canonical(content.title());
        String description = canonical(content.description());
        if (title.isBlank() || description.isBlank()) {
            return score(100);
        }
        if (description.equals(title)) {
            return score(25);
        }
        int occurrences = occurrences(description, title);
        if (occurrences >= 2) {
            return score(35);
        }
        if (description.startsWith(title)) {
            String remainder = description.substring(title.length()).strip();
            if (remainder.isBlank() || wordCount(remainder) < 4) {
                return score(65);
            }
        }
        return score(100);
    }

    private static BigDecimal languageStyle(NormalizedContent content) {
        String combined = content.title() + "\n" + content.description();
        int score = 100;
        if (PRESSURE.matcher(combined).find()) {
            score = Math.min(score, 60);
        }
        if (uppercaseRatio(combined) >= 0.75d) {
            score = Math.min(score, 55);
        }
        if (REPEATED_PUNCTUATION.matcher(combined).find()) {
            score = Math.min(score, 70);
        }
        if (symbolCount(combined) > 2) {
            score = Math.min(score, 70);
        }
        return score(score);
    }

    private static java.util.Optional<String> dimension(String ruleCode) {
        return switch (Objects.requireNonNull(ruleCode, "ruleCode")) {
            case "UNRESOLVED_PLACEHOLDER", "UNCLEAR_MESSAGE",
                 "AMBIGUOUS_MESSAGE" -> java.util.Optional.of(CLARITY);
            case "PROVIDER_SAFE_ZONE_EXCEEDED",
                 "PROVIDER_HARD_LIMIT_EXCEEDED" ->
                    java.util.Optional.of(BREVITY);
            case "TITLE_BODY_CONTRADICTION" ->
                    java.util.Optional.of(TITLE_BODY_CONSISTENCY);
            case "TITLE_BODY_REDUNDANCY" ->
                    java.util.Optional.of(TITLE_BODY_COMPLEMENTARITY);
            case "UNICODE_INTEGRITY_VIOLATION", "UNNATURAL_LANGUAGE",
                 "ARTIFICIAL_URGENCY", "MANIPULATIVE_PRESSURE",
                 "INTRUSIVE_PERSONALIZATION",
                 "AMBIGUOUS_SEMANTIC_SAFETY_RISK" ->
                    java.util.Optional.of(LANGUAGE_STYLE);
            default -> java.util.Optional.empty();
        };
    }

    private static BigDecimal severityCap(Severity severity) {
        return score(switch (Objects.requireNonNull(severity, "severity")) {
            case INFO -> 95;
            case LOW -> 85;
            case MEDIUM -> 70;
            case HIGH -> 45;
            case CRITICAL -> 0;
        });
    }

    private static boolean differentPercentages(
            String title,
            String description
    ) {
        Matcher titleMatch = PERCENT.matcher(title);
        Matcher descriptionMatch = PERCENT.matcher(description);
        return titleMatch.find()
                && descriptionMatch.find()
                && !titleMatch.group(1).equals(descriptionMatch.group(1));
    }

    private static String canonical(String value) {
        return Normalizer.normalize(value, Normalizer.Form.NFC)
                .toLowerCase(Locale.ROOT)
                .replaceAll("[^\\p{L}\\p{N}]+", " ")
                .strip()
                .replaceAll("\\s+", " ");
    }

    private static int occurrences(String value, String fragment) {
        int count = 0;
        int offset = 0;
        while ((offset = value.indexOf(fragment, offset)) >= 0) {
            count++;
            offset += fragment.length();
        }
        return count;
    }

    private static int wordCount(String value) {
        return value.isBlank() ? 0 : value.split("\\s+").length;
    }

    private static double uppercaseRatio(String value) {
        long letters = value.codePoints().filter(Character::isLetter).count();
        if (letters < 8) {
            return 0.0d;
        }
        long uppercase = value.codePoints()
                .filter(Character::isUpperCase)
                .count();
        return (double) uppercase / letters;
    }

    private static long symbolCount(String value) {
        return value.codePoints()
                .filter(codePoint -> Character.getType(codePoint)
                        == Character.OTHER_SYMBOL)
                .count();
    }

    private static int target(Integer configured, int fallback) {
        return configured == null ? fallback : configured;
    }

    private static void cap(
            Map<String, BigDecimal> values,
            String dimension,
            BigDecimal cap
    ) {
        values.merge(dimension, cap, BigDecimal::min);
    }

    private static BigDecimal score(int value) {
        return BigDecimal.valueOf(value);
    }
}
