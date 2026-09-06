package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.scoring.PushNumericRowScoreCalculator;

import com.svedentsov.qa.pushquality.domain.PushEvaluationAggregationContracts.RowDecision;
import com.svedentsov.qa.pushquality.domain.PushEvaluationAggregationContracts.RowInput;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.ProfileRuntimeSnapshot;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.ProfileScorePolicy;
import com.svedentsov.qa.pushquality.domain.PushEvaluationPersistenceContracts.PersistedRowEvaluation;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorResultContracts.EvaluatorResultStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.SemanticState;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts.SemanticCompletion;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts.EvaluatorBinding;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreFormulaContracts.EvaluatorWeight;

import com.svedentsov.qa.pushquality.domain.numeric.PushScoreFormulaContracts.ScoreGroup;

import com.svedentsov.qa.pushquality.domain.numeric.PushScoreDecisionPolicyContracts.ScoreDecisionPolicy;

import com.svedentsov.qa.pushquality.domain.numeric.PushScoreSnapshotContracts.ScoreDecisionPolicySnapshot;

import com.svedentsov.qa.pushquality.domain.numeric.PushScoreDecisionPolicyContracts.ScoreFloorRule;

import com.svedentsov.qa.pushquality.domain.numeric.PushScoreDecisionPolicyContracts.ScoreFloorScope;

import com.svedentsov.qa.pushquality.domain.numeric.PushScoreSnapshotContracts.ScoreFormulaSnapshot;

import com.svedentsov.qa.pushquality.domain.PushEvaluatorResultContracts.EvaluatorResultEnvelope;

import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.Objects;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreSnapshotContracts;

/**
 * Applies managed-profile results without weakening deterministic hard gates.
 */
final class PushProfileRowScoring {

    private PushProfileRowScoring() {
    }

    static PersistedRowEvaluation apply(
        PushEvaluationAggregator aggregator,
        PersistedRowEvaluation source,
        SemanticCompletion semantic,
        ProfileRuntimeSnapshot profile
    ) {
        Objects.requireNonNull(aggregator, "aggregator");
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(semantic, "semantic");
        if (profile == null || !profile.managed()) {
            return source;
        }
        var publishedResults = semantic.evaluatorResults();
        if (publishedResults.isEmpty()) {
            ScoreFormulaSnapshot selectedFormula = profile.scorePolicy()
                == null
                ? null
                : profile.scorePolicy().scoreFormula();
            var rowScoreSnapshot = semantic.scoreSnapshot();
            if (selectedFormula != null
                && (rowScoreSnapshot == null
                || !selectedFormula.formulaDigest().equals(
                    rowScoreSnapshot.formulaDigest()
                ))) {
                return withDecision(
                    source,
                    aggregator.requireReview(source.decision())
                );
            }
            return source;
        }
        var bindings = profile.evaluatorPublication().bindings();
        Set<String> activeEvaluatorCodes = bindings.stream()
            .map(EvaluatorBinding::evaluatorCode)
            .collect(Collectors.toUnmodifiableSet());
        var evaluatorResults = publishedResults.stream()
            .filter(result -> isPublishedBinding(result, bindings))
            .toList();
        boolean excludedPriorResults = evaluatorResults.size()
            != publishedResults.size();
        Set<String> resultCodes = evaluatorResults.stream()
            .map(EvaluatorResultEnvelope::evaluatorCode)
            .collect(Collectors.toUnmodifiableSet());
        boolean activeBindingCoverageComplete = resultCodes
            .equals(activeEvaluatorCodes);
        if (profile.scorePolicy() != null
            && profile.scorePolicy().scoreFormula() != null) {
            boolean semanticIncomplete = semanticIncomplete(
                semantic,
                evaluatorResults,
                excludedPriorResults
            );
            boolean semanticReviewRequired = evaluatorResults
                .stream()
                .anyMatch(result -> "REVIEW".equals(result.outcomeCode()));
            ScoreFormulaSnapshot formula = profile.scorePolicy()
                .scoreFormula();
            var scoreSnapshot = semantic.scoreSnapshot();
            if (scoreSnapshot == null
                || excludedPriorResults
                || !activeBindingCoverageComplete
                || !formula.formulaDigest().equals(
                    scoreSnapshot.formulaDigest()
                )) {
                try {
                    scoreSnapshot = PushNumericRowScoreCalculator.calculate(
                        formula,
                        evaluatorResults
                    );
                } catch (IllegalArgumentException unavailableLineage) {
                    return withDecision(
                        source,
                        aggregator.requireReview(source.decision())
                    );
                }
                if (!formula.formulaDigest().equals(
                    scoreSnapshot.formulaDigest()
                )) {
                    return withDecision(
                        source,
                        aggregator.requireReview(source.decision())
                    );
                }
            }
            if (scoreSnapshot.score() == null) {
                ScoreDecisionPolicySnapshot decisionPolicy =
                    activeDecisionPolicy(
                        profile.scorePolicy().decisionPolicy(),
                        profile.scorePolicy().scoreFormula(),
                        activeEvaluatorCodes
                    );
                if (decisionPolicy != null) {
                    return withDecision(
                        source,
                        aggregator.applyUnavailableNumericPolicy(
                            new RowInput(
                                source.rowId(),
                                source.findings(),
                                Map.of(),
                                semanticIncomplete,
                                semanticReviewRequired
                            ),
                            source.decision(),
                            scoreSnapshot,
                            evaluatorResults,
                            decisionPolicy
                        ).decision()
                    );
                }
                return withDecision(
                    source,
                    aggregator.requireReview(source.decision())
                );
            }
            boolean legacyDecisionPolicy = profile.scorePolicy()
                .decisionPolicy() == null;
            RowInput input = new RowInput(
                source.rowId(),
                source.findings(),
                Map.of(),
                semanticIncomplete,
                semanticReviewRequired
                    || legacyDecisionPolicy
                    && (PushCoreEvaluatorFloorPolicy.requiresReview(
                    evaluatorResults
                )
                        || scoreSnapshot.state()
                        != com.svedentsov.qa.pushquality.domain.numeric
                        .PushScoreSnapshotContracts.ScoreState.COMPLETE)
            );
            ScoreDecisionPolicySnapshot decisionPolicy =
                activeDecisionPolicy(
                    profile.scorePolicy().decisionPolicy(),
                    profile.scorePolicy().scoreFormula(),
                    activeEvaluatorCodes
                );
            RowDecision numericDecision = legacyDecisionPolicy
                ? aggregator.aggregateNumericEvaluatorRow(
                input,
                scoreSnapshot
            )
                : aggregator.aggregateNumericEvaluatorRowWithPolicy(
                input,
                scoreSnapshot,
                evaluatorResults,
                decisionPolicy
            ).decision();
            return withDecision(source, numericDecision);
        }
        if (!activeBindingCoverageComplete || evaluatorResults.isEmpty()) {
            return withDecision(
                source,
                aggregator.requireReview(source.decision())
            );
        }
        ProfileScorePolicy genericPolicy = activeGenericPolicy(
            profile.scorePolicy(),
            activeEvaluatorCodes
        );
        if (genericPolicy != null
            && !genericPolicy.weights().keySet().equals(resultCodes)) {
            return withDecision(
                source,
                aggregator.requireReview(source.decision())
            );
        }
        boolean hasContributingEvaluation = evaluatorResults
            .stream()
            .anyMatch(result -> result.status()
                == EvaluatorResultStatus.COMPLETED
                && result.score() != null);
        if (!hasContributingEvaluation) {
            boolean reviewRequired = evaluatorResults.stream()
                .anyMatch(PushEvaluationAggregator
                    ::requiresEvaluatorReview);
            return reviewRequired
                ? withDecision(
                source,
                aggregator.requireReview(source.decision())
            )
                : source;
        }
        var decision = aggregator.aggregateEvaluatorRow(
            new RowInput(
                source.rowId(),
                source.findings(),
                Map.of(),
                semanticIncomplete(
                    semantic,
                    evaluatorResults,
                    excludedPriorResults
                ),
                evaluatorResults.stream()
                    .anyMatch(result -> "REVIEW".equals(
                        result.outcomeCode()
                    ))
            ),
            evaluatorResults,
            genericPolicy
        );
        return withDecision(source, decision);
    }

    private static boolean isPublishedBinding(
        EvaluatorResultEnvelope result,
        java.util.List<EvaluatorBinding> bindings
    ) {
        return bindings.stream().anyMatch(binding ->
            binding.evaluatorCode().equals(result.evaluatorCode())
                && binding.evaluatorVersionId().equals(
                    result.evaluatorVersionId()
                )
                && binding.evaluatorVersion() == result.evaluatorVersion()
                && binding.definitionDigest().equals(
                    result.definitionDigest()
                )
                && binding.familyCode().equals(result.familyCode())
                && binding.taskType() == result.taskType()
        );
    }

    private static boolean semanticIncomplete(
        SemanticCompletion semantic,
        java.util.List<EvaluatorResultEnvelope> activeResults,
        boolean priorResultsExcluded
    ) {
        if (!priorResultsExcluded) {
            return semantic.state() != SemanticState.COMPLETED;
        }
        return activeResults.stream().anyMatch(result ->
            result.status() == EvaluatorResultStatus.FAILED
                || result.status() == EvaluatorResultStatus.UNAVAILABLE
                || result.status() == EvaluatorResultStatus.ABSTAINED
        );
    }

    private static ProfileScorePolicy activeGenericPolicy(
        ProfileScorePolicy policy,
        Set<String> activeEvaluatorCodes
    ) {
        if (policy == null) {
            return null;
        }
        Map<String, Integer> weights = policy.weights().entrySet().stream()
            .filter(entry -> activeEvaluatorCodes.contains(entry.getKey()))
            .collect(Collectors.toUnmodifiableMap(
                Map.Entry::getKey,
                Map.Entry::getValue
            ));
        return new ProfileScorePolicy(
            weights,
            policy.rowThreshold(),
            policy.batchThreshold(),
            policy.reaction(),
            null,
            null
        );
    }

    private static ScoreDecisionPolicySnapshot activeDecisionPolicy(
        ScoreDecisionPolicySnapshot snapshot,
        ScoreFormulaSnapshot formula,
        Set<String> activeEvaluatorCodes
    ) {
        if (snapshot == null) {
            return null;
        }
        var formulaDefinition = formula.definition();
        Set<String> enabledGroupIds = formulaDefinition.groups().stream()
            .filter(formulaDefinition::isEnabled)
            .map(ScoreGroup::groupId)
            .collect(Collectors.toUnmodifiableSet());
        Set<String> enabledFormulaEvaluatorCodes = formulaDefinition
            .evaluatorWeights().stream()
            .filter(formulaDefinition::isEnabled)
            .map(EvaluatorWeight::evaluatorCode)
            .filter(activeEvaluatorCodes::contains)
            .collect(Collectors.toUnmodifiableSet());
        Set<String> enabledEvaluatorCodes = activeEvaluatorCodes.stream()
            .filter(code -> formulaDefinition.evaluatorWeights().stream()
                .noneMatch(weight -> weight.evaluatorCode().equals(code))
                || enabledFormulaEvaluatorCodes.contains(code))
            .collect(Collectors.toUnmodifiableSet());
        ScoreDecisionPolicy policy = snapshot.definition();
        var filteredFloors = policy.floorRules().stream()
            .map(rule -> activeFloorRule(
                rule,
                enabledEvaluatorCodes,
                enabledGroupIds
            ))
            .filter(Objects::nonNull)
            .toList();
        if (filteredFloors.equals(policy.floorRules())) {
            return snapshot;
        }
        return new ScoreDecisionPolicySnapshot(
            snapshot.snapshotVersion(),
            new ScoreDecisionPolicy(
                policy.schemaVersion(),
                policy.rowVerdictBands(),
                filteredFloors,
                policy.incompleteResultAction(),
                policy.batchPolicy(),
                policy.platformHardGatePolicyVersion(),
                policy.zoneRules()
            ),
            snapshot.policyDigest()
        );
    }

    private static ScoreFloorRule activeFloorRule(
        ScoreFloorRule rule,
        Set<String> activeEvaluatorCodes,
        Set<String> enabledGroupIds
    ) {
        var targets = rule.targets().stream()
            .filter(rule.scope() == ScoreFloorScope.GROUP
                ? enabledGroupIds::contains
                : activeEvaluatorCodes::contains)
            .toList();
        if (targets.isEmpty()) {
            return null;
        }
        return targets.equals(rule.targets())
            ? rule
            : new ScoreFloorRule(
                rule.scope(),
                targets,
                rule.minimumScore(),
                rule.operator(),
                rule.onBreach(),
                rule.allowAdvisory(),
                rule.hardGate()
            );
    }

    private static PersistedRowEvaluation withDecision(
        PersistedRowEvaluation source,
        RowDecision decision
    ) {
        return new PersistedRowEvaluation(
            source.rowId(),
            source.originRowId(),
            source.contentRevisionId(),
            source.rowEvaluationId(),
            source.rowNumber(),
            source.userIdHmac(),
            source.contentHash(),
            source.evaluationFingerprint(),
            source.findings(),
            decision,
            source.duplicateSignal(),
            source.contentMeasurements(),
            source.evaluatedAt()
        );
    }
}
