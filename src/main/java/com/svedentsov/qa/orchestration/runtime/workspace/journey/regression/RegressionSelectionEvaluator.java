package com.svedentsov.qa.orchestration.runtime.workspace.journey.regression;

import org.springframework.stereotype.Component;

import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.regression.RegressionContracts.*;

/** Измеряет recall/precision только при наличии связанного и проверенного эталона. */
@Component
public final class RegressionSelectionEvaluator {

    private final int targetRecall;
    private final int targetPrecision;

    public RegressionSelectionEvaluator(RegressionJourneyProperties properties) {
        RegressionJourneyProperties safe = properties == null ? new RegressionJourneyProperties() : properties;
        this.targetRecall = target(safe.getMinimumRecallBasisPoints(), 9_000);
        this.targetPrecision = target(safe.getMinimumPrecisionBasisPoints(), 7_000);
    }

    public RegressionEvaluation evaluate(
        RegressionPlan plan,
        Optional<SelectionOracle> optionalOracle
    ) {
        if (plan.status() != PlanStatus.READY) {
            return notEvaluated("PLAN_NOT_EVALUATED", List.of());
        }
        if (optionalOracle == null || optionalOracle.isEmpty()) {
            return notEvaluated("ORACLE_MISSING", List.of());
        }
        SelectionOracle oracle = optionalOracle.orElseThrow();
        if (!RegressionHashing.oracleHash(oracle).equals(oracle.oracleHash())) {
            return notEvaluated("ORACLE_HASH_INVALID", oracle.evidence());
        }
        if (!oracle.diffSnapshotHash().equals(plan.diffSnapshotHash())) {
            return notEvaluated("ORACLE_BINDING_MISMATCH", oracle.evidence());
        }
        if (oracle.evidence().stream().noneMatch(item -> item.verified()
            && item.kind() == EvidenceKind.ORACLE)) {
            return notEvaluated("ORACLE_EVIDENCE_MISSING", oracle.evidence());
        }
        if (oracle.relevantTestIds().isEmpty() || oracle.evaluatedUniverse().isEmpty()) {
            return notEvaluated("ORACLE_HAS_NO_POSITIVE_LABELS", oracle.evidence());
        }

        Set<String> selected = new HashSet<>(plan.selectedTests().stream()
            .map(PrioritizedTest::testId)
            .toList());
        if (!oracle.evaluatedUniverse().containsAll(selected)) {
            return notEvaluated("ORACLE_UNIVERSE_INCOMPLETE", oracle.evidence());
        }
        Set<String> truePositiveIds = new HashSet<>(selected);
        truePositiveIds.retainAll(oracle.relevantTestIds());
        int truePositives = truePositiveIds.size();
        int falsePositives = selected.size() - truePositives;
        int falseNegatives = oracle.relevantTestIds().size() - truePositives;
        int recall = basisPoints(truePositives, oracle.relevantTestIds().size());
        int precision = basisPoints(truePositives, selected.size());
        EvaluationStatus status = recall >= targetRecall && precision >= targetPrecision
            ? EvaluationStatus.PASSED
            : EvaluationStatus.FAILED;
        RegressionEvaluation unhashed = new RegressionEvaluation(
            status,
            status == EvaluationStatus.PASSED ? "TARGETS_MET" : "TARGETS_NOT_MET",
            MetricValue.measured(recall),
            MetricValue.measured(precision),
            truePositives,
            falsePositives,
            falseNegatives,
            targetRecall,
            targetPrecision,
            oracle.evidence(),
            "0".repeat(64)
        );
        return withHash(unhashed);
    }

    private RegressionEvaluation notEvaluated(String reason, List<EvidenceRef> evidence) {
        RegressionEvaluation unhashed = new RegressionEvaluation(
            EvaluationStatus.NOT_EVALUATED,
            reason,
            MetricValue.notEvaluated(),
            MetricValue.notEvaluated(),
            0,
            0,
            0,
            targetRecall,
            targetPrecision,
            evidence,
            "0".repeat(64)
        );
        return withHash(unhashed);
    }

    private RegressionEvaluation withHash(RegressionEvaluation value) {
        return new RegressionEvaluation(
            value.status(), value.reasonCode(), value.recall(), value.precision(),
            value.truePositives(), value.falsePositives(), value.falseNegatives(),
            value.targetRecallBasisPoints(), value.targetPrecisionBasisPoints(),
            value.evidence(), RegressionHashing.evaluationHash(value)
        );
    }

    private int basisPoints(int numerator, int denominator) {
        return denominator <= 0 ? 0 : (int) (((long) numerator * 10_000L) / denominator);
    }

    private int target(int configured, int fallback) {
        return configured < 1 || configured > 10_000 ? fallback : configured;
    }
}
