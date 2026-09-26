package com.svedentsov.qa.pushquality.domain.numeric;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.svedentsov.qa.pushquality.domain.PushEvaluationAggregationContracts;
import com.svedentsov.qa.pushquality.domain.StrictJsonInput;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorResultContracts
    .EvaluatorApplicability;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorResultContracts
    .EvaluatorExecutionStatus;

import java.math.BigDecimal;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import static com.svedentsov.qa.pushquality.domain.numeric.PushScoreFormulaContracts.*;

/** Versioned deterministic scoring decision policy contracts. */
public final class PushScoreDecisionPolicyContracts {
    private PushScoreDecisionPolicyContracts() {
    }

    public static final String DECISION_POLICY_SCHEMA_VERSION =
        "push-score-decision-policy-v1";

    public static final int DECISION_POLICY_BAND_COMPARISON_SCALE = 5;

    /** Scope of one common action rule for a score quality zone. */
    public enum ScoreZoneScope {
        ROW,
        GROUP,
        EVALUATOR
    }

    /** Standard red, yellow and green quality zones. */
    public enum ScoreQualityZone {
        LOW,
        MEDIUM,
        HIGH
    }

    /** Action that a common quality-zone rule may add to a decision. */
    public enum ScoreZoneAction {
        WARN,
        REVIEW,
        BLOCK
    }

    /**
     * One common action for a quality zone. The UI represents no action by
     * omitting this rule; NONE is intentionally not part of the persisted
     * contract.
     */
    public record ScoreZoneRule(
        ScoreZoneScope scope,
        ScoreQualityZone zone,
        ScoreZoneAction action
    ) implements StrictJsonInput {

        public ScoreZoneRule {
            scope = Objects.requireNonNull(scope, "scope");
            zone = Objects.requireNonNull(zone, "zone");
            action = Objects.requireNonNull(action, "action");
        }
    }

    /**
     * Verdicts emitted directly by a numeric score band. BLOCK is deliberately
     * not part of this enum; runtime policy rules and platform hard gates may
     * strengthen the resulting release verdict to BLOCK.
     */
    public enum ScoreDecisionVerdict {
        REVIEW,
        WARN,
        PASS
    }

    public enum ScoreFloorScope {
        EVALUATOR,
        GROUP
    }

    /**
     * Comparison used by a continuous score floor. The default
     * {@link #GREATER_THAN_OR_EQUAL} preserves the original minimum-score
     * semantics for profiles published before the operator was introduced.
     */
    public enum ScoreThresholdOperator {
        EQUAL,
        GREATER_THAN,
        GREATER_THAN_OR_EQUAL,
        LESS_THAN,
        LESS_THAN_OR_EQUAL;

        public boolean matches(
            BigDecimal observed,
            BigDecimal threshold
        ) {
            int comparison = Objects.requireNonNull(
                observed,
                "observed"
            ).compareTo(Objects.requireNonNull(threshold, "threshold"));
            return switch (this) {
                case EQUAL -> comparison == 0;
                case GREATER_THAN -> comparison > 0;
                case GREATER_THAN_OR_EQUAL -> comparison >= 0;
                case LESS_THAN -> comparison < 0;
                case LESS_THAN_OR_EQUAL -> comparison <= 0;
            };
        }
    }

    /**
     * The maximum action a continuous score floor may request in v1.
     */
    public enum ReviewAction {
        REVIEW
    }

    /**
     * Contiguous decision interval. Intermediate intervals are upper-open;
     * only the terminal interval may use maxInclusive=1.
     */
    public record RowVerdictBand(
        ScoreDecisionVerdict verdict,
        BigDecimal minInclusive,
        @JsonInclude(JsonInclude.Include.NON_NULL)
        BigDecimal maxExclusive,
        @JsonInclude(JsonInclude.Include.NON_NULL)
        BigDecimal maxInclusive
    ) implements StrictJsonInput {

        public RowVerdictBand {
            verdict = Objects.requireNonNull(verdict, "verdict");
            minInclusive = fraction(minInclusive, "minInclusive");
            requireBandBoundaryPrecision(minInclusive, "minInclusive");
            boolean exclusive = maxExclusive != null;
            boolean inclusive = maxInclusive != null;
            if (exclusive == inclusive) {
                throw new IllegalArgumentException(
                    "row verdict band requires exactly one upper boundary"
                );
            }
            maxExclusive = optionalFraction(
                maxExclusive,
                "maxExclusive"
            );
            maxInclusive = optionalFraction(
                maxInclusive,
                "maxInclusive"
            );
            requireBandBoundaryPrecision(maxExclusive, "maxExclusive");
            requireBandBoundaryPrecision(maxInclusive, "maxInclusive");
            BigDecimal upper = maxExclusive == null
                ? maxInclusive
                : maxExclusive;
            if (minInclusive.compareTo(upper) >= 0
                || maxInclusive != null
                && maxInclusive.compareTo(BigDecimal.ONE) != 0) {
                throw new IllegalArgumentException(
                    "row verdict band boundary is invalid"
                );
            }
        }

        public BigDecimal upperBoundary() {
            return maxExclusive == null ? maxInclusive : maxExclusive;
        }
    }

    /**
     * Profile-owned lower-bound rule. A selected evaluator outside the score
     * formula must be opted in explicitly; it can affect a decision only when
     * {@code hardGate} is enabled. Exact-score=1 semantics remain forbidden.
     */
    public record ScoreFloorRule(
        ScoreFloorScope scope,
        List<String> targets,
        BigDecimal minimumScore,
        ScoreThresholdOperator operator,
        ReviewAction onBreach,
        boolean allowAdvisory,
        boolean hardGate
    ) implements StrictJsonInput {

        public ScoreFloorRule {
            scope = Objects.requireNonNull(scope, "scope");
            List<String> normalizedTargets = immutableBounded(
                targets,
                "floor targets",
                1,
                120
            ).stream().map(target -> machineCode(
                target,
                "floor target",
                120
            )).toList();
            if (Set.copyOf(normalizedTargets).size()
                != normalizedTargets.size()) {
                throw new IllegalArgumentException(
                    "floor targets must be unique"
                );
            }
            targets = normalizedTargets;
            minimumScore = fraction(minimumScore, "minimumScore");
            if (minimumScore.compareTo(BigDecimal.ONE) == 0) {
                throw new IllegalArgumentException(
                    "continuous score floor cannot require exact 1.0"
                );
            }
            operator = operator == null
                ? ScoreThresholdOperator.GREATER_THAN_OR_EQUAL
                : operator;
            onBreach = Objects.requireNonNull(onBreach, "onBreach");
            if (scope == ScoreFloorScope.GROUP && allowAdvisory) {
                throw new IllegalArgumentException(
                    "group floor cannot opt into non-scoring evaluators"
                );
            }
        }
    }

    /**
     * Batch policy can only preserve or worsen the worst row verdict.
     */
    public record BatchDecisionPolicy(
        boolean inheritWorstRowVerdict,
        PushEvaluationAggregationContracts.Verdict partialFailureAction,
        PushEvaluationAggregationContracts.Verdict incompleteAuditAction,
        BigDecimal minimumScore,
        PushEvaluationAggregationContracts.Verdict belowMinimumAction
    ) implements StrictJsonInput {

        public BatchDecisionPolicy {
            if (!inheritWorstRowVerdict) {
                throw new IllegalArgumentException(
                    "batch policy must inherit the worst row verdict"
                );
            }
            partialFailureAction = batchAction(
                partialFailureAction,
                "partialFailureAction"
            );
            incompleteAuditAction = batchAction(
                incompleteAuditAction,
                "incompleteAuditAction"
            );
            minimumScore = fraction(minimumScore, "batch minimumScore");
            belowMinimumAction = batchAction(
                belowMinimumAction,
                "belowMinimumAction"
            );
        }

        private static PushEvaluationAggregationContracts.Verdict batchAction(
            PushEvaluationAggregationContracts.Verdict action,
            String field
        ) {
            action = Objects.requireNonNull(action, field);
            if (action == PushEvaluationAggregationContracts.Verdict.PASS) {
                throw new IllegalArgumentException(
                    field + " must worsen a batch verdict"
                );
            }
            return action;
        }
    }

    /**
     * Typed, non-executable profile decision contract. Historical
     * publications may have no such object and remain on their legacy engine;
     * every newly compiled numeric publication must carry one explicitly.
     */
    public record ScoreDecisionPolicy(
        String schemaVersion,
        List<RowVerdictBand> rowVerdictBands,
        List<ScoreFloorRule> floorRules,
        ReviewAction incompleteResultAction,
        BatchDecisionPolicy batchPolicy,
        String platformHardGatePolicyVersion,
        @JsonInclude(JsonInclude.Include.NON_EMPTY)
        List<ScoreZoneRule> zoneRules
    ) implements StrictJsonInput {

        public ScoreDecisionPolicy {
            if (!DECISION_POLICY_SCHEMA_VERSION.equals(schemaVersion)) {
                throw new IllegalArgumentException(
                    "unsupported score decision policy schema"
                );
            }
            rowVerdictBands = immutableBounded(
                rowVerdictBands,
                "rowVerdictBands",
                3,
                3
            );
            floorRules = immutableBounded(
                floorRules,
                "floorRules",
                0,
                120
            );
            incompleteResultAction = Objects.requireNonNull(
                incompleteResultAction,
                "incompleteResultAction"
            );
            batchPolicy = Objects.requireNonNull(
                batchPolicy,
                "batchPolicy"
            );
            platformHardGatePolicyVersion = bounded(
                platformHardGatePolicyVersion,
                "platformHardGatePolicyVersion",
                80
            );
            zoneRules = zoneRules == null
                ? List.of()
                : immutableBounded(zoneRules, "zoneRules", 0, 9);
            if (!PushEvaluationAggregationContracts.HARD_GATE_POLICY_VERSION
                .equals(platformHardGatePolicyVersion)) {
                throw new IllegalArgumentException(
                    "unsupported platform hard-gate policy version"
                );
            }
            validateVerdictBands(rowVerdictBands);
            validateUniqueFloorTargets(floorRules);
            validateUniqueZoneRules(zoneRules);
        }

        /**
         * Validates target lineage against the exact selected profile and its
         * scoring membership. Raw formula definitions may still describe
         * outside targets as non-scoring; profile publication retains those
         * selected evaluators outside the numeric formula.
         */
        public void validateAgainst(
            ScoreFormulaDefinition formula,
            Set<String> selectedEvaluatorCodes
        ) {
            ScoreFormulaDefinition requiredFormula = Objects.requireNonNull(
                formula,
                "formula"
            );
            Set<String> selected = Set.copyOf(Objects.requireNonNull(
                selectedEvaluatorCodes,
                "selectedEvaluatorCodes"
            ));
            Set<String> formulaEvaluators = requiredFormula
                .evaluatorWeights().stream()
                .map(EvaluatorWeight::evaluatorCode)
                .collect(java.util.stream.Collectors.toUnmodifiableSet());
            Set<String> groups = requiredFormula.groups().stream()
                .map(ScoreGroup::groupId)
                .collect(java.util.stream.Collectors.toUnmodifiableSet());
            if (!zoneRules.isEmpty()) {
                validateStandardZoneBands(requiredFormula.displayBands());
            }
            for (ScoreFloorRule rule : floorRules) {
                if (rule.scope() == ScoreFloorScope.GROUP) {
                    if (!groups.containsAll(rule.targets())) {
                        throw new IllegalArgumentException(
                            "group floor target is absent from score formula"
                        );
                    }
                    continue;
                }
                if (!selected.containsAll(rule.targets())) {
                    throw new IllegalArgumentException(
                        "evaluator floor target is absent from profile"
                    );
                }
                boolean hasAdvisoryTarget = rule.targets().stream()
                    .anyMatch(target -> !formulaEvaluators.contains(target));
                if (hasAdvisoryTarget && !rule.allowAdvisory()) {
                    throw new IllegalArgumentException(
                        "non-scoring evaluator floor requires explicit opt-in"
                    );
                }
            }
        }

        private static void validateVerdictBands(
            List<RowVerdictBand> bands
        ) {
            BigDecimal expectedLower = BigDecimal.ZERO;
            ScoreDecisionVerdict[] expectedVerdicts = {
                ScoreDecisionVerdict.REVIEW,
                ScoreDecisionVerdict.WARN,
                ScoreDecisionVerdict.PASS
            };
            for (int index = 0; index < bands.size(); index++) {
                RowVerdictBand band = bands.get(index);
                boolean terminal = index == bands.size() - 1;
                if (band.verdict() != expectedVerdicts[index]
                    || band.minInclusive().compareTo(expectedLower) != 0
                    || terminal != (band.maxInclusive() != null)) {
                    throw new IllegalArgumentException(
                        "row verdict bands must be REVIEW/WARN/PASS and contiguous"
                    );
                }
                expectedLower = band.upperBoundary();
            }
            if (expectedLower.compareTo(BigDecimal.ONE) != 0) {
                throw new IllegalArgumentException(
                    "row verdict bands must cover the full [0, 1] range"
                );
            }
        }

        private static void validateUniqueFloorTargets(
            List<ScoreFloorRule> rules
        ) {
            Set<String> targets = new HashSet<>();
            for (ScoreFloorRule rule : rules) {
                for (String target : rule.targets()) {
                    if (!targets.add(rule.scope().name() + ':' + target)) {
                        throw new IllegalArgumentException(
                            "decision policy floor target is duplicated"
                        );
                    }
                }
            }
        }

        private static void validateUniqueZoneRules(
            List<ScoreZoneRule> rules
        ) {
            Set<String> keys = new HashSet<>();
            for (ScoreZoneRule rule : rules) {
                String key = rule.scope().name() + ':' + rule.zone().name();
                if (!keys.add(key)) {
                    throw new IllegalArgumentException(
                        "decision policy zone rule is duplicated"
                    );
                }
            }
        }

        private static void validateStandardZoneBands(
            List<DisplayBand> displayBands
        ) {
            Set<String> supported = displayBands.stream()
                .map(DisplayBand::bandCode)
                .collect(java.util.stream.Collectors.toSet());
            if (!supported.equals(Set.of("LOW", "MEDIUM", "HIGH"))) {
                throw new IllegalArgumentException(
                    "zone rules require exactly LOW, MEDIUM and HIGH "
                        + "display bands"
                );
            }
        }
    }

    /**
     * Explicit materialization of the current numeric behavior used for the
     * first successor publication. It is a migration baseline, not a new
     * calibrated threshold proposal.
     */
    public static ScoreDecisionPolicy migratedCurrentBehaviorDecisionPolicy() {
        return new ScoreDecisionPolicy(
            DECISION_POLICY_SCHEMA_VERSION,
            List.of(
                new RowVerdictBand(
                    ScoreDecisionVerdict.REVIEW,
                    BigDecimal.ZERO,
                    new BigDecimal("0.65"),
                    null
                ),
                new RowVerdictBand(
                    ScoreDecisionVerdict.WARN,
                    new BigDecimal("0.65"),
                    new BigDecimal("0.80"),
                    null
                ),
                new RowVerdictBand(
                    ScoreDecisionVerdict.PASS,
                    new BigDecimal("0.80"),
                    null,
                    BigDecimal.ONE
                )
            ),
            List.of(new ScoreFloorRule(
                ScoreFloorScope.EVALUATOR,
                List.of(
                    "TOV_MESSAGE_SPECIFICITY",
                    "TOV_PART_COHERENCE",
                    "TOV_PART_INDEPENDENCE",
                    "TOV_METAPHOR_NATURALNESS",
                    "TOV_SEMANTIC_REDUNDANCY",
                    "TOV_PRAGMATIC_APPROPRIATENESS",
                    "TOV_RUSSIAN_ORTHOGRAPHY",
                    "TOV_RUSSIAN_SYNTAX",
                    "TOV_RUSSIAN_GOVERNMENT",
                    "TOV_RUSSIAN_AGREEMENT",
                    "TOV_RUSSIAN_COLLOCATION"
                ),
                new BigDecimal("0.75"),
                ScoreThresholdOperator.GREATER_THAN_OR_EQUAL,
                ReviewAction.REVIEW,
                false,
                false
            )),
            ReviewAction.REVIEW,
            new BatchDecisionPolicy(
                true,
                PushEvaluationAggregationContracts.Verdict.REVIEW,
                PushEvaluationAggregationContracts.Verdict.REVIEW,
                BigDecimal.ZERO,
                PushEvaluationAggregationContracts.Verdict.REVIEW
            ),
            PushEvaluationAggregationContracts.HARD_GATE_POLICY_VERSION,
            List.of()
        );
    }

    private static BigDecimal optionalFraction(
        BigDecimal value,
        String field
    ) {
        return value == null ? null : fraction(value, field);
    }

    private static BigDecimal fraction(BigDecimal value, String field) {
        Objects.requireNonNull(value, field);
        if (value.compareTo(BigDecimal.ZERO) < 0
            || value.compareTo(BigDecimal.ONE) > 0
            || value.stripTrailingZeros().scale() > 12) {
            throw new IllegalArgumentException(
                field + " must be a decimal within [0, 1]"
            );
        }
        return value.stripTrailingZeros();
    }

    private static void requireBandBoundaryPrecision(
        BigDecimal value,
        String field
    ) {
        if (value != null && value.stripTrailingZeros().scale()
            > DECISION_POLICY_BAND_COMPARISON_SCALE) {
            throw new IllegalArgumentException(
                field + " supports at most "
                    + DECISION_POLICY_BAND_COMPARISON_SCALE
                    + " fractional digits"
            );
        }
    }

    private static String machineCode(
        String value,
        String field,
        int maxLength
    ) {
        String normalized = bounded(value, field, maxLength).toUpperCase();
        if (!normalized.matches("[A-Z][A-Z0-9_]*")) {
            throw new IllegalArgumentException(field + " is invalid");
        }
        return normalized;
    }

    private static String bounded(
        String value,
        String field,
        int maxLength
    ) {
        String normalized = Objects.requireNonNull(value, field).trim();
        if (normalized.isEmpty() || normalized.length() > maxLength) {
            throw new IllegalArgumentException(field + " is invalid");
        }
        return normalized;
    }

    private static <T> List<T> immutableBounded(
        List<T> values,
        String field,
        int minimum,
        int maximum
    ) {
        List<T> copy = List.copyOf(Objects.requireNonNull(values, field));
        if (copy.size() < minimum || copy.size() > maximum
            || copy.stream().anyMatch(Objects::isNull)) {
            throw new IllegalArgumentException(field + " has invalid size");
        }
        return copy;
    }
}
