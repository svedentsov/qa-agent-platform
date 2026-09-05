package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ScoreScale;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.ConfigurableEvaluatorScoreOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.ConfigurableEvaluatorScoreResult;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.EvaluatorScoreEvidence;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.PushSemanticTaskOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.SemanticContentField;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.ConfigurableEvaluatorItem;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.ConfigurableEvaluatorTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.SemanticTaskInput;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Canonicalizes the deterministic {@code TOV_FORMAT_FIT} formula and its
 * bounded whole-message evidence without inventing semantic observations.
 *
 * <p>The current evaluator contract names four Russian decimal coefficients
 * in the inclusive {@code [0, 1]} interval with at most four fractional
 * digits. When that exact tuple is present once, the projector recomputes the score
 * as their exact arithmetic mean and rewrites only the numeric value attached
 * to {@code «итоговая оценка»}. Missing, duplicated, out-of-range or
 * over-precise components are rejected through an explicit content-free
 * receipt. A complete lowered formula with omitted evidence is grounded to
 * the exact immutable title and description because this evaluator explicitly
 * scores the whole message. The projector also expands a formula-only reason
 * with the names and values of the lowered dimensions. It does not infer why a
 * dimension was lowered. Legacy
 * letter-based historical reasons remain outside this projector and continue
 * through the existing strict validator unchanged.</p>
 */
@Component
public final class PushSemanticFormatFitFormulaProjector {

    public static final String VERSION =
        "push-format-fit-formula-v3";

    static final String COEFFICIENTS_MISSING =
        "EVALUATOR_REASON_COEFFICIENTS_MISSING";
    static final String COEFFICIENTS_AMBIGUOUS =
        "EVALUATOR_REASON_COEFFICIENTS_AMBIGUOUS";
    static final String COEFFICIENT_VALUE_OUT_OF_RANGE =
        "EVALUATOR_REASON_COEFF_OUT_OF_RANGE";
    static final String COEFFICIENT_PRECISION_INVALID =
        "EVALUATOR_REASON_COEFF_PRECISION_INVALID";
    static final String TOTAL_MISSING =
        "EVALUATOR_REASON_TOTAL_MISSING";
    static final String TOTAL_AMBIGUOUS =
        "EVALUATOR_REASON_TOTAL_AMBIGUOUS";
    static final String FORMULA_SCORE_NOT_ALLOWED =
        "EVALUATOR_REASON_FORMULA_SCORE_NOT_ALLOWED";
    static final String EVIDENCE_SOURCE_UNAVAILABLE =
        "FORMAT_EVIDENCE_SOURCE_UNAVAILABLE";

    private static final String RULE_CODE = "TOV_FORMAT_FIT";
    private static final int MAX_FRACTIONAL_DIGITS = 4;
    private static final List<String> REQUIRED = List.of(
        "связность",
        "условия",
        "понятность",
        "пригодность"
    );
    private static final Map<String, String> DIMENSION_LABELS = Map.of(
        "связность",
        "связность одной темы",
        "условия",
        "отсутствие независимых условий",
        "понятность",
        "понятность при быстром просмотре",
        "пригодность",
        "пригодность деталей"
    );
    private static final int MAX_EVIDENCE_QUOTE_LENGTH = 1_024;
    private static final Pattern NAMED_COEFFICIENT = Pattern.compile(
        "(?<![\\p{L}\\p{N}_])"
            + "(связность|условия|понятность|пригодность)\\s*"
            + "(?:=|≈|~|[-–—:]|равн(?:о|а)|составляет|"
            + "оценивается\\s+как)\\s*"
            + "([+-]?\\d+(?:[.,]\\d+)?)",
        Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE
    );
    private static final Pattern TOTAL = Pattern.compile(
        "(?<![\\p{L}\\p{N}_])"
            + "итогов(?:ая|ый)\\s+оценк[аиу]?\\s*"
            + "(?:=|≈|~|[-–—:]|равн(?:о|а)|составляет|"
            + "получается|вычисляется)\\s*"
            + "([+-]?\\d+(?:[.,]\\d+)?)",
        Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE
    );

    public ProjectionReceipt project(
        SemanticTaskInput input,
        PushSemanticTaskOutput output
    ) {
        SemanticTaskInput requiredInput = Objects.requireNonNull(input, "input");
        PushSemanticTaskOutput requiredOutput = Objects.requireNonNull(
            output,
            "output"
        );
        if (!(requiredInput instanceof ConfigurableEvaluatorTaskInput evaluator)
            || !(requiredOutput instanceof ConfigurableEvaluatorScoreOutput
            scores)) {
            return ProjectionReceipt.unchanged(requiredOutput);
        }

        Map<String, ConfigurableEvaluatorItem> items = evaluator.items().stream()
            .collect(Collectors.toUnmodifiableMap(
                ConfigurableEvaluatorItem::itemRef,
                Function.identity()
            ));
        List<ConfigurableEvaluatorScoreResult> projected = new ArrayList<>(
            scores.results().size()
        );
        int projectedCount = 0;
        for (ConfigurableEvaluatorScoreResult result : scores.results()) {
            ConfigurableEvaluatorItem item = items.get(result.itemRef());
            if (!formatFit(item, result)) {
                projected.add(result);
                continue;
            }
            ResultProjection resultProjection = project(
                item,
                result,
                evaluator.runtimeConfiguration().output().scoreScale()
            );
            if (resultProjection.diagnosticCode() != null) {
                return ProjectionReceipt.rejected(
                    requiredOutput,
                    resultProjection.diagnosticCode()
                );
            }
            projected.add(resultProjection.result());
            projectedCount += resultProjection.result() == result ? 0 : 1;
        }
        if (projectedCount == 0) {
            return ProjectionReceipt.unchanged(requiredOutput);
        }
        return ProjectionReceipt.projected(
            new ConfigurableEvaluatorScoreOutput(
                scores.schemaVersion(),
                scores.evaluatorGroup(),
                scores.evaluatorVersion(),
                projected
            ),
            projectedCount
        );
    }

    private static boolean formatFit(
        ConfigurableEvaluatorItem item,
        ConfigurableEvaluatorScoreResult result
    ) {
        return item != null
            && RULE_CODE.equals(item.ruleCode().name())
            && RULE_CODE.equals(result.ruleCode().name());
    }

    private static ResultProjection project(
        ConfigurableEvaluatorItem item,
        ConfigurableEvaluatorScoreResult result,
        ScoreScale scale
    ) {
        ParsedFormula formula = parse(result.reason());
        if (!formula.namedFormulaPresent()) {
            return ResultProjection.unchanged(result);
        }
        if (!formula.missing().isEmpty()) {
            return ResultProjection.rejected(COEFFICIENTS_MISSING);
        }
        if (formula.ambiguous()) {
            return ResultProjection.rejected(COEFFICIENTS_AMBIGUOUS);
        }
        if (formula.coefficients().values().stream()
            .anyMatch(PushSemanticFormatFitFormulaProjector::outsideUnitInterval)) {
            return ResultProjection.rejected(COEFFICIENT_VALUE_OUT_OF_RANGE);
        }
        if (formula.coefficients().values().stream()
            .anyMatch(PushSemanticFormatFitFormulaProjector::precisionInvalid)) {
            return ResultProjection.rejected(COEFFICIENT_PRECISION_INVALID);
        }
        if (formula.totalMatches().isEmpty()) {
            return ResultProjection.rejected(TOTAL_MISSING);
        }
        if (formula.totalMatches().size() != 1) {
            return ResultProjection.rejected(TOTAL_AMBIGUOUS);
        }

        BigDecimal canonicalScore = REQUIRED.stream()
            .map(formula.coefficients()::get)
            .reduce(BigDecimal.ZERO, BigDecimal::add)
            .divide(BigDecimal.valueOf(REQUIRED.size()))
            .setScale(MAX_FRACTIONAL_DIGITS, RoundingMode.HALF_UP)
            .stripTrailingZeros();
        if (canonicalScore.scale() < 0) {
            canonicalScore = canonicalScore.setScale(0);
        }
        if (!scale.permits(canonicalScore)) {
            return ResultProjection.rejected(FORMULA_SCORE_NOT_ALLOWED);
        }
        NumberMatch total = formula.totalMatches().getFirst();
        String canonicalReason = result.reason().substring(0, total.start())
            + russianDecimal(canonicalScore)
            + result.reason().substring(total.end());
        canonicalReason = explainFormulaOnlyReason(
            canonicalReason,
            formula,
            canonicalScore,
            total
        );
        List<EvaluatorScoreEvidence> canonicalEvidence = result.evidence();
        if (canonicalScore.compareTo(BigDecimal.ONE) < 0
            && canonicalEvidence.isEmpty()) {
            canonicalEvidence = wholeMessageEvidence(item);
            if (canonicalEvidence.isEmpty()) {
                return ResultProjection.rejected(
                    EVIDENCE_SOURCE_UNAVAILABLE
                );
            }
        }
        if (result.score().compareTo(canonicalScore) == 0
            && result.reason().equals(canonicalReason)
            && result.evidence().equals(canonicalEvidence)) {
            return ResultProjection.unchanged(result);
        }
        return ResultProjection.projected(new ConfigurableEvaluatorScoreResult(
            result.itemRef(),
            result.contentHash(),
            result.ruleCode(),
            canonicalScore,
            canonicalReason,
            canonicalEvidence
        ));
    }

    private static String explainFormulaOnlyReason(
        String reason,
        ParsedFormula formula,
        BigDecimal canonicalScore,
        NumberMatch originalTotal
    ) {
        int adjustedTotalEnd = originalTotal.end()
            + russianDecimal(canonicalScore).length()
            - (originalTotal.end() - originalTotal.start());
        if (containsLetter(reason, adjustedTotalEnd)) {
            return reason;
        }
        String prefix = sentencePrefix(reason);
        if (canonicalScore.compareTo(BigDecimal.ONE) == 0) {
            return prefix + "Все четыре свойства сообщения соблюдены.";
        }
        String lowered = REQUIRED.stream()
            .filter(name -> formula.coefficients().get(name)
                .compareTo(BigDecimal.ONE) < 0)
            .map(name -> DIMENSION_LABELS.get(name)
                + " — "
                + russianDecimal(formula.coefficients().get(name)))
            .collect(Collectors.joining("; "));
        return prefix + "Снижены свойства сообщения: " + lowered + ".";
    }

    private static boolean containsLetter(String reason, int offset) {
        return reason.substring(Math.min(offset, reason.length()))
            .codePoints()
            .anyMatch(Character::isLetter);
    }

    private static String sentencePrefix(String reason) {
        String stripped = reason.stripTrailing();
        if (stripped.endsWith(".")
            || stripped.endsWith("!")
            || stripped.endsWith("?")) {
            return stripped + " ";
        }
        return stripped + ". ";
    }

    private static List<EvaluatorScoreEvidence> wholeMessageEvidence(
        ConfigurableEvaluatorItem item
    ) {
        String title = item.content().title();
        String description = item.content().description();
        if (unsafeNonBlankEvidenceSource(title)
            || unsafeNonBlankEvidenceSource(description)) {
            return List.of();
        }
        List<EvaluatorScoreEvidence> evidence = new ArrayList<>(2);
        if (safeEvidenceSource(title)) {
            evidence.add(new EvaluatorScoreEvidence(
                SemanticContentField.TITLE,
                title,
                1
            ));
        }
        if (safeEvidenceSource(description)) {
            evidence.add(new EvaluatorScoreEvidence(
                SemanticContentField.DESCRIPTION,
                description,
                1
            ));
        }
        return List.copyOf(evidence);
    }

    static List<EvaluatorScoreEvidence>
    boundedWholeMessageEvidenceForCompleteFormula(
        ConfigurableEvaluatorItem item,
        String reason
    ) {
        ParsedFormula formula = parse(reason);
        if (!formula.namedFormulaPresent()
            || !formula.missing().isEmpty()
            || formula.ambiguous()
            || formula.totalMatches().size() != 1
            || formula.coefficients().values().stream()
                .anyMatch(PushSemanticFormatFitFormulaProjector
                    ::outsideUnitInterval)
            || formula.coefficients().values().stream()
                .anyMatch(PushSemanticFormatFitFormulaProjector
                    ::precisionInvalid)) {
            return List.of();
        }
        BigDecimal canonicalScore = REQUIRED.stream()
            .map(formula.coefficients()::get)
            .reduce(BigDecimal.ZERO, BigDecimal::add)
            .divide(BigDecimal.valueOf(REQUIRED.size()))
            .setScale(MAX_FRACTIONAL_DIGITS, RoundingMode.HALF_UP)
            .stripTrailingZeros();
        if (canonicalScore.compareTo(BigDecimal.ONE) >= 0) {
            return List.of();
        }
        return wholeMessageEvidence(item);
    }

    private static boolean safeEvidenceSource(String value) {
        return value != null
            && !value.isBlank()
            && value.length() <= MAX_EVIDENCE_QUOTE_LENGTH;
    }

    private static boolean unsafeNonBlankEvidenceSource(String value) {
        return value != null
            && !value.isBlank()
            && value.length() > MAX_EVIDENCE_QUOTE_LENGTH;
    }

    private static ParsedFormula parse(String reason) {
        Map<String, BigDecimal> values = new LinkedHashMap<>();
        Map<String, Integer> occurrences = new LinkedHashMap<>();
        Matcher coefficient = NAMED_COEFFICIENT.matcher(reason);
        while (coefficient.find()) {
            String name = coefficient.group(1).toLowerCase(Locale.ROOT);
            values.put(name, decimal(coefficient.group(2)));
            occurrences.merge(name, 1, Integer::sum);
        }
        List<NumberMatch> totals = new ArrayList<>();
        Matcher total = TOTAL.matcher(reason);
        while (total.find()) {
            totals.add(new NumberMatch(total.start(1), total.end(1)));
        }
        boolean namedPresent = !occurrences.isEmpty();
        List<String> missing = REQUIRED.stream()
            .filter(name -> !occurrences.containsKey(name))
            .toList();
        boolean ambiguous = occurrences.values().stream()
            .anyMatch(count -> count != 1);
        return new ParsedFormula(
            namedPresent,
            Map.copyOf(values),
            missing,
            ambiguous,
            List.copyOf(totals)
        );
    }

    private static BigDecimal decimal(String value) {
        return new BigDecimal(value.replace(',', '.'));
    }

    private static boolean outsideUnitInterval(BigDecimal value) {
        return value.compareTo(BigDecimal.ZERO) < 0
            || value.compareTo(BigDecimal.ONE) > 0;
    }

    private static boolean precisionInvalid(BigDecimal value) {
        return Math.max(value.stripTrailingZeros().scale(), 0)
            > MAX_FRACTIONAL_DIGITS;
    }

    private static String russianDecimal(BigDecimal value) {
        return value.stripTrailingZeros().toPlainString().replace('.', ',');
    }

    private record ParsedFormula(
        boolean namedFormulaPresent,
        Map<String, BigDecimal> coefficients,
        List<String> missing,
        boolean ambiguous,
        List<NumberMatch> totalMatches
    ) {
    }

    private record NumberMatch(int start, int end) {
    }

    private record ResultProjection(
        ConfigurableEvaluatorScoreResult result,
        String diagnosticCode
    ) {

        private static ResultProjection unchanged(
            ConfigurableEvaluatorScoreResult result
        ) {
            return new ResultProjection(result, null);
        }

        private static ResultProjection projected(
            ConfigurableEvaluatorScoreResult result
        ) {
            return new ResultProjection(result, null);
        }

        private static ResultProjection rejected(String diagnosticCode) {
            return new ResultProjection(null, diagnosticCode);
        }
    }

    /**
     * Content-free trace of whether this versioned projector changed or
     * rejected the typed output.
     */
    public record ProjectionReceipt(
        String projectorVersion,
        PushSemanticTaskOutput output,
        int projectedResults,
        String diagnosticCode
    ) {

        public ProjectionReceipt {
            if (!VERSION.equals(projectorVersion)) {
                throw new IllegalArgumentException(
                    "Format-fit projector version is invalid"
                );
            }
            output = Objects.requireNonNull(output, "output");
            if (projectedResults < 0) {
                throw new IllegalArgumentException(
                    "Projected result count is invalid"
                );
            }
            if (diagnosticCode != null && projectedResults != 0) {
                throw new IllegalArgumentException(
                    "Rejected projection cannot report changes"
                );
            }
        }

        public boolean rejected() {
            return diagnosticCode != null;
        }

        private static ProjectionReceipt unchanged(
            PushSemanticTaskOutput output
        ) {
            return new ProjectionReceipt(VERSION, output, 0, null);
        }

        private static ProjectionReceipt projected(
            PushSemanticTaskOutput output,
            int projectedResults
        ) {
            return new ProjectionReceipt(
                VERSION,
                output,
                projectedResults,
                null
            );
        }

        private static ProjectionReceipt rejected(
            PushSemanticTaskOutput output,
            String diagnosticCode
        ) {
            return new ProjectionReceipt(
                VERSION,
                output,
                0,
                Objects.requireNonNull(diagnosticCode, "diagnosticCode")
            );
        }
    }
}
