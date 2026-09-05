package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
    .ConfigurableEvaluatorScoreResult;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Enforces the immutable M/N/R arithmetic published for part coherence.
 *
 * <p>The current evaluator contract requires all three coefficients so that
 * every persisted explanation is self-contained. The complete set must also
 * be unambiguous, bounded and consistent with the returned score.</p>
 */
final class PushPartCoherenceOutputInvariant {

    static final String COEFFICIENTS_MISSING =
        "PART_COHERENCE_COEFFICIENTS_MISSING";
    static final String COEFFICIENTS_AMBIGUOUS =
        "PART_COHERENCE_COEFFICIENTS_AMBIGUOUS";
    static final String COEFFICIENT_OUT_OF_RANGE =
        "PART_COHERENCE_COEFFICIENT_OUT_OF_RANGE";
    static final String COEFFICIENT_PRECISION_INVALID =
        "PART_COHERENCE_COEFFICIENT_PRECISION_INVALID";
    static final String SCORE_MISMATCH =
        "CONFIGURABLE_EVALUATOR_REASON_SCORE_MISMATCH";

    private static final String RULE = "TOV_PART_COHERENCE";
    private static final List<String> REQUIRED = List.of("M", "N", "R");
    private static final int SCORE_SCALE = 4;
    private static final int MAX_COEFFICIENT_SCALE = 4;
    private static final Pattern COEFFICIENT = Pattern.compile(
        "(?<![\\p{L}\\p{N}_])([MNRМНР])\\s*"
            + "(?:\\([^\\r\\n)]{0,80}\\)\\s*)?"
            + "(?:=|≈|~|равн(?:о|а)|оценивается\\s+как)\\s*"
            + "([+-]?\\d+(?:[.,]\\d+)?)"
            + "(?![\\p{L}\\p{N}_]|[.,]\\d)",
        Pattern.CASE_INSENSITIVE
            | Pattern.UNICODE_CASE
            | Pattern.UNICODE_CHARACTER_CLASS
    );

    private PushPartCoherenceOutputInvariant() {
    }

    static String violation(ConfigurableEvaluatorScoreResult result) {
        if (!RULE.equals(result.ruleCode().name())) {
            return null;
        }
        ParsedCoefficients parsed = parse(result.reason());
        if (!parsed.values().keySet().containsAll(REQUIRED)) {
            return COEFFICIENTS_MISSING;
        }
        if (parsed.duplicate()) {
            return COEFFICIENTS_AMBIGUOUS;
        }
        if (parsed.values().values().stream().anyMatch(
            value -> value.compareTo(BigDecimal.ZERO) < 0
                || value.compareTo(BigDecimal.ONE) > 0
        )) {
            return COEFFICIENT_OUT_OF_RANGE;
        }
        if (parsed.fractionalDigits().values().stream().anyMatch(
            digits -> digits > MAX_COEFFICIENT_SCALE
        )) {
            return COEFFICIENT_PRECISION_INVALID;
        }
        BigDecimal total = REQUIRED.stream()
            .map(parsed.values()::get)
            .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal expected = total.divide(
            BigDecimal.valueOf(REQUIRED.size()),
            SCORE_SCALE,
            RoundingMode.HALF_UP
        );
        return expected.compareTo(result.score()) == 0
            ? null
            : SCORE_MISMATCH;
    }

    private static ParsedCoefficients parse(String reason) {
        Map<String, BigDecimal> values = new LinkedHashMap<>();
        Map<String, Integer> fractionalDigits = new LinkedHashMap<>();
        boolean duplicate = false;
        Matcher matcher = COEFFICIENT.matcher(reason);
        while (matcher.find()) {
            String label = canonicalLabel(
                matcher.group(1).toUpperCase(Locale.ROOT)
            );
            String token = matcher.group(2).replace(',', '.');
            duplicate |= values.containsKey(label);
            values.put(label, new BigDecimal(token));
            int separator = token.indexOf('.');
            fractionalDigits.put(
                label,
                separator < 0 ? 0 : token.length() - separator - 1
            );
        }
        return new ParsedCoefficients(
            Map.copyOf(values),
            Map.copyOf(fractionalDigits),
            duplicate
        );
    }

    private static String canonicalLabel(String label) {
        return switch (label) {
            case "М" -> "M";
            case "Н" -> "N";
            case "Р" -> "R";
            default -> label;
        };
    }

    private record ParsedCoefficients(
        Map<String, BigDecimal> values,
        Map<String, Integer> fractionalDigits,
        boolean duplicate
    ) {
    }
}
