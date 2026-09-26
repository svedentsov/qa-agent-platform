package com.svedentsov.qa.pushquality.domain.numeric;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorResultContracts
    .EvaluatorApplicability;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorResultContracts
    .EvaluatorExecutionStatus;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/** Versioned profile scoring formula contracts and invariants. */
public final class PushScoreFormulaContracts {
    private PushScoreFormulaContracts() {
    }

    public static final String HISTORICAL_FORMULA_SCHEMA_VERSION =
        "push-profile-score-formula-v2";

    public static final String FORMULA_SCHEMA_VERSION =
        "push-profile-score-formula-v3";

    public static final String FORMULA_ENGINE_VERSION =
        "push-weighted-group-score-v1";

    public static final int MAX_SCORE_GROUPS = 20;

    public static final int MAX_SCORE_EVALUATORS = 120;

    public enum Reducer {
        WEIGHTED_MEAN
    }

    /** How evaluator scores are reduced inside one scoring group. */
    public enum GroupAggregation {
        MAXIMUM,
        AVERAGE,
        MINIMUM,
        P50,
        P95,
        P99
    }

    /** How one evaluator's scores are reduced across rows of an audit. */
    public enum EvaluatorAggregation {
        MAXIMUM,
        AVERAGE,
        MINIMUM,
        P50,
        P95,
        P99
    }

    public enum MissingResultPolicy {
        EXCLUDE_WITH_COVERAGE,
        NO_SCORE_IF_INCOMPLETE
    }

    public enum DisplayRoundingMode {
        HALF_UP
    }

    public record ScoreGroup(
        String groupId,
        String label,
        int weight,
        int order,
        GroupAggregation aggregation,
        @JsonInclude(JsonInclude.Include.ALWAYS)
        Boolean participatesInCalculation,
        @JsonInclude(JsonInclude.Include.NON_NULL)
        Boolean enabled
    ) {

        public ScoreGroup {
            groupId = machineCode(groupId, "groupId", 80);
            label = bounded(label, "label", 160);
            percentageWeight(weight, "group weight");
            aggregation = aggregation == null
                ? GroupAggregation.AVERAGE
                : aggregation;
            participatesInCalculation = participatesInCalculation == null
                || participatesInCalculation;
            if (order < 0 || order > 99) {
                throw new IllegalArgumentException(
                    "group order must be within [0, 99]"
                );
            }
        }
    }

    public record EvaluatorWeight(
        String evaluatorCode,
        UUID evaluatorVersionId,
        @JsonInclude(JsonInclude.Include.ALWAYS)
        String groupId,
        int weight,
        EvaluatorAggregation aggregation,
        @JsonInclude(JsonInclude.Include.ALWAYS)
        Boolean participatesInCalculation,
        @JsonInclude(JsonInclude.Include.NON_NULL)
        Boolean enabled
    ) {

        public EvaluatorWeight {
            evaluatorCode = machineCode(
                evaluatorCode,
                "evaluatorCode",
                120
            );
            Objects.requireNonNull(evaluatorVersionId, "evaluatorVersionId");
            groupId = nullableMachineCode(groupId, "groupId", 80);
            percentageWeight(weight, "evaluator weight");
            aggregation = aggregation == null
                ? EvaluatorAggregation.AVERAGE
                : aggregation;
            participatesInCalculation = participatesInCalculation == null
                || participatesInCalculation;
        }
    }

    /**
     * Contiguous [lowerInclusive, upperExclusive) display interval. The last
     * interval also includes exactly 1.0.
     */
    public record DisplayBand(
        String bandCode,
        String label,
        BigDecimal lowerInclusive,
        BigDecimal upperExclusive,
        String colorToken
    ) {

        public DisplayBand {
            bandCode = machineCode(bandCode, "bandCode", 80);
            label = bounded(label, "label", 160);
            lowerInclusive = fraction(lowerInclusive, "lowerInclusive");
            upperExclusive = fraction(upperExclusive, "upperExclusive");
            if (lowerInclusive.compareTo(upperExclusive) >= 0) {
                throw new IllegalArgumentException(
                    "display band must have a positive interval"
                );
            }
            colorToken = bounded(colorToken, "colorToken", 80);
            if (!colorToken.matches("[a-z][a-z0-9-]*")) {
                throw new IllegalArgumentException(
                    "colorToken must be a safe design token"
                );
            }
        }
    }

    /** Scope of a profile-owned local quality-band override. */
    public enum ScoreBandScope {
        GROUP,
        EVALUATOR
    }

    /** Lower bounds for the red, yellow and green quality ranges. */
    public record ScoreBandOverride(
        ScoreBandScope scope,
        String target,
        BigDecimal redLowerInclusive,
        BigDecimal yellowLowerInclusive,
        BigDecimal greenLowerInclusive
    ) {

        public ScoreBandOverride {
            scope = Objects.requireNonNull(scope, "scope");
            target = machineCode(
                target,
                scope == ScoreBandScope.GROUP ? "group target" : "evaluator target",
                scope == ScoreBandScope.GROUP ? 80 : 120
            );
            redLowerInclusive = fraction(
                redLowerInclusive,
                "redLowerInclusive"
            );
            yellowLowerInclusive = fraction(
                yellowLowerInclusive,
                "yellowLowerInclusive"
            );
            greenLowerInclusive = fraction(
                greenLowerInclusive,
                "greenLowerInclusive"
            );
            if (redLowerInclusive.compareTo(yellowLowerInclusive) > 0
                || yellowLowerInclusive.compareTo(greenLowerInclusive) > 0
                || greenLowerInclusive.compareTo(BigDecimal.ONE) >= 0) {
                throw new IllegalArgumentException(
                    "score band override bounds must satisfy "
                        + "0 <= red <= yellow <= green < 1"
                );
            }
        }

        public String bandCode(BigDecimal score) {
            Objects.requireNonNull(score, "score");
            return score.compareTo(greenLowerInclusive) >= 0
                ? "HIGH"
                : score.compareTo(yellowLowerInclusive) >= 0
                    ? "MEDIUM"
                    : "LOW";
        }
    }

    public record RoundingPolicy(
        DisplayRoundingMode mode,
        int displayScale
    ) {

        public RoundingPolicy {
            Objects.requireNonNull(mode, "mode");
            if (displayScale < 0 || displayScale > 3) {
                throw new IllegalArgumentException(
                    "displayScale must be within [0, 3]"
                );
            }
        }

        public RoundingMode javaMode() {
            return switch (mode) {
                case HALF_UP -> RoundingMode.HALF_UP;
            };
        }
    }

    /**
     * Typed profile-owned formula. It contains no SQL, JavaScript or free-form
     * executable expression.
     */
    public record ScoreFormulaDefinition(
        String schemaVersion,
        Reducer reducer,
        List<ScoreGroup> groups,
        List<EvaluatorWeight> evaluatorWeights,
        MissingResultPolicy missingResultPolicy,
        BigDecimal minimumCoverage,
        List<DisplayBand> displayBands,
        RoundingPolicy roundingPolicy,
        @JsonInclude(JsonInclude.Include.NON_EMPTY)
        List<ScoreBandOverride> scoreBandOverrides
    ) {

        public ScoreFormulaDefinition {
            if (!FORMULA_SCHEMA_VERSION.equals(schemaVersion)
                && !HISTORICAL_FORMULA_SCHEMA_VERSION.equals(
                    schemaVersion
                )) {
                throw new IllegalArgumentException(
                    "unsupported score formula schema"
                );
            }
            reducer = Objects.requireNonNull(reducer, "reducer");
            groups = immutableBounded(
                groups,
                "groups",
                0,
                MAX_SCORE_GROUPS
            );
            evaluatorWeights = immutableBounded(
                evaluatorWeights,
                "evaluatorWeights",
                1,
                MAX_SCORE_EVALUATORS
            );
            missingResultPolicy = Objects.requireNonNull(
                missingResultPolicy,
                "missingResultPolicy"
            );
            minimumCoverage = fraction(
                minimumCoverage,
                "minimumCoverage"
            );
            if (minimumCoverage.signum() == 0) {
                throw new IllegalArgumentException(
                    "minimumCoverage must be positive"
                );
            }
            displayBands = immutableBounded(
                displayBands,
                "displayBands",
                1,
                10
            );
            scoreBandOverrides = scoreBandOverrides == null
                ? List.of()
                : immutableBounded(
                    scoreBandOverrides,
                    "scoreBandOverrides",
                    0,
                    MAX_SCORE_GROUPS + MAX_SCORE_EVALUATORS
                );
            roundingPolicy = Objects.requireNonNull(
                roundingPolicy,
                "roundingPolicy"
            );
            boolean currentSchema = FORMULA_SCHEMA_VERSION.equals(
                schemaVersion
            );
            if (groups.stream().anyMatch(group ->
                currentSchema != (group.enabled() != null))
                || evaluatorWeights.stream().anyMatch(weight ->
                currentSchema != (weight.enabled() != null))) {
                throw new IllegalArgumentException(
                    "formula enabled status does not match schema"
                );
            }
            validateGroups(schemaVersion, groups, evaluatorWeights);
            validateBands(displayBands);
            validateBandOverrides(
                scoreBandOverrides,
                groups,
                evaluatorWeights
            );
        }

        /** Authoring invariant, separate from decoding immutable historical snapshots. */
        public int participatingTopLevelWeight() {
            return groups.stream().filter(group -> Boolean.TRUE.equals(group.participatesInCalculation())
                    && isEnabled(group))
                .mapToInt(ScoreGroup::weight).sum()
                + evaluatorWeights.stream().filter(binding -> binding.groupId() == null)
                    .filter(binding -> HISTORICAL_FORMULA_SCHEMA_VERSION.equals(schemaVersion)
                        || Boolean.TRUE.equals(binding.participatesInCalculation())
                        && isEnabled(binding))
                    .mapToInt(EvaluatorWeight::weight).sum();
        }

        public boolean isEnabled(ScoreGroup group) {
            Objects.requireNonNull(group, "group");
            return HISTORICAL_FORMULA_SCHEMA_VERSION.equals(schemaVersion)
                || Boolean.TRUE.equals(group.enabled());
        }

        public boolean isEnabled(EvaluatorWeight weight) {
            Objects.requireNonNull(weight, "weight");
            if (FORMULA_SCHEMA_VERSION.equals(schemaVersion)
                && !Boolean.TRUE.equals(weight.enabled())) {
                return false;
            }
            if (weight.groupId() == null) {
                return true;
            }
            return groups.stream()
                .filter(group -> group.groupId().equals(weight.groupId()))
                .findFirst()
                .map(this::isEnabled)
                .orElseThrow(() -> new IllegalArgumentException(
                    "evaluator references an unknown score group"
                ));
        }

        public void requireBalancedParticipatingWeights() {
            if (participatingTopLevelWeight() != 100) {
                throw new IllegalArgumentException("top-level group and standalone weights must sum to 100");
            }
            if (FORMULA_SCHEMA_VERSION.equals(schemaVersion)
                && groups.stream().anyMatch(group ->
                    isEnabled(group)
                        && Boolean.TRUE.equals(
                            group.participatesInCalculation()
                        )
                        && participatingGroupWeight(group.groupId()) != 100
                )) {
                throw new IllegalArgumentException(
                    "enabled evaluator weights in each participating group must sum to 100"
                );
            }
        }

        public int participatingGroupWeight(String groupId) {
            return evaluatorWeights.stream()
                .filter(weight -> groupId.equals(weight.groupId()))
                .filter(weight -> HISTORICAL_FORMULA_SCHEMA_VERSION.equals(
                    schemaVersion
                ) || Boolean.TRUE.equals(weight.enabled())
                    && Boolean.TRUE.equals(
                        weight.participatesInCalculation()
                    ))
                .mapToInt(EvaluatorWeight::weight)
                .sum();
        }

        private static void validateGroups(
            String schemaVersion,
            List<ScoreGroup> groups,
            List<EvaluatorWeight> bindings
        ) {
            Set<String> groupIds = new HashSet<>();
            Set<Integer> orders = new HashSet<>();
            for (ScoreGroup group : groups) {
                if (!groupIds.add(group.groupId())
                    || !orders.add(group.order())) {
                    throw new IllegalArgumentException(
                        "score groups must have unique ids and order"
                    );
                }
            }
            Set<String> evaluators = new HashSet<>();
            for (EvaluatorWeight binding : bindings) {
                if (!evaluators.add(binding.evaluatorCode())) {
                    throw new IllegalArgumentException(
                        "each evaluator must belong to one formula participant"
                    );
                }
                if (binding.groupId() != null && !groupIds.contains(binding.groupId())) {
                    throw new IllegalArgumentException(
                        "evaluator references an unknown score group"
                    );
                }
            }
            if (HISTORICAL_FORMULA_SCHEMA_VERSION.equals(schemaVersion)) {
                for (String groupId : groupIds) {
                int evaluatorWeight = bindings.stream()
                    .filter(binding -> groupId.equals(binding.groupId()))
                    .mapToInt(EvaluatorWeight::weight)
                    .sum();
                if (evaluatorWeight != 100) {
                    throw new IllegalArgumentException(
                        "evaluator weights in every group must sum to 100"
                    );
                }
                }
            }
        }

        private static void validateBands(List<DisplayBand> bands) {
            Set<String> codes = new HashSet<>();
            BigDecimal expectedLower = BigDecimal.ZERO;
            for (DisplayBand band : bands) {
                if (!codes.add(band.bandCode())
                    || band.lowerInclusive().compareTo(expectedLower) != 0) {
                    throw new IllegalArgumentException(
                        "display bands must be unique and contiguous"
                    );
                }
                expectedLower = band.upperExclusive();
            }
            if (expectedLower.compareTo(BigDecimal.ONE) != 0) {
                throw new IllegalArgumentException(
                    "display bands must cover the full [0, 1] range"
                );
            }
        }

        private static void validateBandOverrides(
            List<ScoreBandOverride> overrides,
            List<ScoreGroup> groups,
            List<EvaluatorWeight> evaluatorWeights
        ) {
            Set<String> groupIds = groups.stream()
                .map(ScoreGroup::groupId)
                .collect(java.util.stream.Collectors.toSet());
            Set<String> evaluatorCodes = evaluatorWeights.stream()
                .map(EvaluatorWeight::evaluatorCode)
                .collect(java.util.stream.Collectors.toSet());
            Set<String> keys = new HashSet<>();
            for (ScoreBandOverride override : overrides) {
                String target = override.scope() + ":" + override.target();
                if (!keys.add(target)) {
                    throw new IllegalArgumentException(
                        "score band overrides must be unique per target"
                    );
                }
                boolean known = override.scope() == ScoreBandScope.GROUP
                    ? groupIds.contains(override.target())
                    : evaluatorCodes.contains(override.target());
                if (!known) {
                    throw new IllegalArgumentException(
                        "score band override target is not in the formula"
                    );
                }
            }
        }
    }

    private static void percentageWeight(int value, String field) {
        if (value < 1 || value > 100) {
            throw new IllegalArgumentException(
                field + " must be within [1, 100]"
            );
        }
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

    private static String nullableMachineCode(
        String value,
        String field,
        int maxLength
    ) {
        return value == null ? null : machineCode(value, field, maxLength);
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
