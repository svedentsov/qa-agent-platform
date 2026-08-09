package com.svedentsov.qa.pushquality.domain;

import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ConfigurableEvaluatorOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .EvaluatorRuleCode;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .EvaluatorRuleGroup;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/** Generic execution state for independently configured evaluators. */
public final class PushEvaluatorScoringContracts {

    public static final String SCORE_DEFINITION_VERSION =
            "push-evaluator-equal-weight-score-definition-v1";
    public static final String SCORE_DEFINITION_DIGEST =
            "21c4c9defa860d21037da3f43bfefa54"
                    + "080bac735251cba8ea5621ac5a007211";
    public static final String REDUCER_VERSION =
            "push-evaluator-average-reducer-v1";
    public static final String FORMULA_CODE =
            "EQUAL_COMPLETED_EVALUATOR_AVERAGE_V1";
    public static final String SCORE_POLICY_VERSION =
            "push-evaluator-equal-weight-policy-v1";
    public static final String SCORE_POLICY_DIGEST =
            "b36a6f1867417a9532578a471ed73449"
                    + "49211cd5a3dacb20e24819b2845489db";

    private PushEvaluatorScoringContracts() {
    }

    public enum SemanticAuthority {
        NOT_REQUESTED,
        ADVISORY,
        DECISION_ELIGIBLE
    }

    public enum EvaluationApplicability {
        APPLICABLE,
        NOT_APPLICABLE,
        REVIEW
    }

    public enum SemanticFamilyStatus {
        COMPLETED,
        NOT_CALLED,
        FAILED,
        TIMED_OUT,
        INVALID_OUTPUT
    }

    /** One independently executed group of exact evaluator versions. */
    public record SemanticFamilyObservation(
            EvaluatorRuleGroup family,
            List<EvaluatorRuleCode> expectedRuleCodes,
            SemanticFamilyStatus status,
            ConfigurableEvaluatorOutput output,
            Map<EvaluatorRuleCode, SemanticFamilyStatus> ruleStatuses
    ) {

        public SemanticFamilyObservation {
            EvaluatorRuleGroup requiredFamily = Objects.requireNonNull(
                    family,
                    "family"
            );
            status = Objects.requireNonNull(status, "status");
            List<EvaluatorRuleCode> requiredRules = List.copyOf(
                    Objects.requireNonNull(
                            expectedRuleCodes,
                            "expectedRuleCodes"
                    )
            );
            if (requiredRules.isEmpty()
                    || requiredRules.stream().anyMatch(Objects::isNull)
                    || requiredRules.size() != Set.copyOf(requiredRules).size()
                    || requiredRules.stream().anyMatch(rule ->
                    !rule.family().equals(EvaluatorRuleGroup.GENERAL)
                            && !rule.family().equals(requiredFamily))) {
                throw new IllegalArgumentException(
                        "semantic family expected evaluator coverage is invalid"
                );
            }
            Map<EvaluatorRuleCode, SemanticFamilyStatus> requiredStatuses =
                    Map.copyOf(Objects.requireNonNull(
                            ruleStatuses,
                            "ruleStatuses"
                    ));
            if (!requiredStatuses.keySet().equals(Set.copyOf(requiredRules))
                    || requiredStatuses.values().stream()
                    .anyMatch(Objects::isNull)) {
                throw new IllegalArgumentException(
                        "semantic statuses must cover exact evaluators"
                );
            }
            if (status == SemanticFamilyStatus.COMPLETED) {
                if (output == null
                        || !output.evaluatorGroup().equals(requiredFamily)
                        || output.results().stream().anyMatch(result ->
                        !requiredRules.contains(result.ruleCode()))) {
                    throw new IllegalArgumentException(
                            "completed evaluator output is invalid"
                    );
                }
                List<EvaluatorRuleCode> actual = output.results().stream()
                        .map(result -> result.ruleCode())
                        .toList();
                if (actual.size() != Set.copyOf(actual).size()) {
                    throw new IllegalArgumentException(
                            "one evaluation cannot repeat an evaluator"
                    );
                }
            } else if (output != null) {
                throw new IllegalArgumentException(
                        "incomplete evaluator group cannot carry output"
                );
            }
            family = requiredFamily;
            expectedRuleCodes = requiredRules;
            ruleStatuses = requiredStatuses;
        }

        public SemanticFamilyObservation(
                EvaluatorRuleGroup family,
                List<EvaluatorRuleCode> expectedRuleCodes,
                SemanticFamilyStatus status,
                ConfigurableEvaluatorOutput output
        ) {
            this(
                    family,
                    expectedRuleCodes,
                    status,
                    output,
                    defaultRuleStatuses(expectedRuleCodes, status, output)
            );
        }

        public static SemanticFamilyObservation completed(
                List<EvaluatorRuleCode> expectedRuleCodes,
                ConfigurableEvaluatorOutput output
        ) {
            Objects.requireNonNull(output, "output");
            return new SemanticFamilyObservation(
                    output.evaluatorGroup(),
                    expectedRuleCodes,
                    SemanticFamilyStatus.COMPLETED,
                    output
            );
        }

        private static Map<EvaluatorRuleCode, SemanticFamilyStatus>
        defaultRuleStatuses(
                List<EvaluatorRuleCode> expectedRuleCodes,
                SemanticFamilyStatus status,
                ConfigurableEvaluatorOutput output
        ) {
            Set<EvaluatorRuleCode> completed = output == null
                    ? Set.of()
                    : output.results().stream()
                    .map(result -> result.ruleCode())
                    .collect(Collectors.toUnmodifiableSet());
            return Objects.requireNonNull(
                            expectedRuleCodes,
                            "expectedRuleCodes"
                    ).stream()
                    .collect(Collectors.toUnmodifiableMap(
                            rule -> rule,
                            rule -> completed.contains(rule)
                                    ? SemanticFamilyStatus.COMPLETED
                                    : status == SemanticFamilyStatus.COMPLETED
                                    ? SemanticFamilyStatus.NOT_CALLED
                                    : status
                    ));
        }
    }

    public record SemanticEvaluation(
            SemanticAuthority authority,
            List<SemanticFamilyObservation> families
    ) {

        public SemanticEvaluation {
            authority = Objects.requireNonNull(authority, "authority");
            families = List.copyOf(Objects.requireNonNull(
                    families,
                    "families"
            ));
            if (families.stream().anyMatch(Objects::isNull)
                    || families.stream()
                    .map(SemanticFamilyObservation::family)
                    .distinct().count() != families.size()) {
                throw new IllegalArgumentException(
                        "semantic evaluator groups must be unique"
                );
            }
            Set<EvaluatorRuleCode> expected = new HashSet<>();
            for (SemanticFamilyObservation family : families) {
                for (EvaluatorRuleCode rule : family.expectedRuleCodes()) {
                    if (!expected.add(rule)) {
                        throw new IllegalArgumentException(
                                "evaluator is expected by two groups"
                        );
                    }
                }
            }
            if (authority == SemanticAuthority.NOT_REQUESTED
                    && !families.isEmpty()) {
                throw new IllegalArgumentException(
                        "not-requested evaluation has no groups"
                );
            }
        }

        public static SemanticEvaluation notRequested() {
            return new SemanticEvaluation(
                    SemanticAuthority.NOT_REQUESTED,
                    List.of()
            );
        }
    }
}
