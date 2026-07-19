package com.svedentsov.qa.orchestration.runtime.workspace.journey.regression;

import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.regression.RegressionContracts.*;

/** Целочисленная и полностью детерминированная приоритизация регрессионного набора. */
@Component
public final class RegressionSuitePrioritizer {

    private final int maximumSelectedTests;
    private final String algorithmVersion;

    public RegressionSuitePrioritizer(RegressionJourneyProperties properties) {
        RegressionJourneyProperties safe = properties == null ? new RegressionJourneyProperties() : properties;
        this.maximumSelectedTests = safe.getMaximumSelectedTests() < 1
            || safe.getMaximumSelectedTests() > 10_000
            ? 2_000
            : safe.getMaximumSelectedTests();
        String configuredVersion = safe.getPrioritizationAlgorithmVersion();
        this.algorithmVersion = configuredVersion == null || configuredVersion.isBlank()
            ? "j2-priority-v1"
            : configuredVersion.trim();
    }

    public RegressionPlan prioritize(
        DiffSnapshot diff,
        ChangeImpact impact,
        AffectedTestSet affected
    ) {
        if (diff.changedFiles().isEmpty()) {
            return notEvaluated(diff, impact, affected, "DIFF_EMPTY");
        }
        if (!verifiedEvidence(diff.evidence(), EvidenceKind.SCM_DIFF, diff.diffHash())) {
            return notEvaluated(diff, impact, affected, "DIFF_EVIDENCE_MISSING");
        }
        if (impact.targets().isEmpty()) {
            return notEvaluated(diff, impact, affected, "IMPACT_NOT_ESTABLISHED");
        }
        if (impact.targets().stream().anyMatch(target -> target.kind() != ImpactKind.UNKNOWN
            && target.evidence().stream().noneMatch(this::verifiedImpactEvidence))) {
            return notEvaluated(diff, impact, affected, "IMPACT_EVIDENCE_MISSING");
        }
        if (affected.tests().isEmpty()) {
            return notEvaluated(diff, impact, affected, "AFFECTED_TESTS_MISSING");
        }

        Set<String> targetIds = new HashSet<>(impact.targets().stream().map(ImpactTarget::targetId).toList());
        Set<UnknownArea> impactUnknownAreas = new HashSet<>(impact.unknownAreas());
        Set<UnknownArea> affectedUnknownAreas = new HashSet<>(affected.unknownAreas());
        if (!impactUnknownAreas.equals(affectedUnknownAreas)) {
            return notEvaluated(diff, impact, affected, "UNKNOWN_AREA_SET_MISMATCH");
        }
        Set<String> unknownAreaCodes = new HashSet<>(
            impact.unknownAreas().stream().map(UnknownArea::code).toList()
        );
        for (AffectedTest test : affected.tests()) {
            if (test.evidence().stream().noneMatch(this::verifiedTestMappingEvidence)) {
                return notEvaluated(diff, impact, affected, "AFFECTED_TEST_EVIDENCE_MISSING");
            }
            if (test.impactTargetIds().isEmpty() || !targetIds.containsAll(test.impactTargetIds())) {
                return notEvaluated(diff, impact, affected, "AFFECTED_TEST_BINDING_INVALID");
            }
            if (!unknownAreaCodes.containsAll(test.coveredUnknownAreaCodes())
                || (!test.coveredUnknownAreaCodes().isEmpty()
                    && !test.reasons().contains(SelectionReason.RISK_FALLBACK))) {
                return notEvaluated(diff, impact, affected, "UNKNOWN_AREA_BINDING_INVALID");
            }
        }

        Set<String> coveredUnknownAreaCodes = new HashSet<>(affected.tests().stream()
            .filter(test -> test.reasons().contains(SelectionReason.RISK_FALLBACK))
            .flatMap(test -> test.coveredUnknownAreaCodes().stream())
            .toList());
        boolean unknownTargetExists = impact.targets().stream()
            .anyMatch(target -> target.kind() == ImpactKind.UNKNOWN);
        boolean fallbackExists = affected.tests().stream()
            .anyMatch(test -> test.reasons().contains(SelectionReason.RISK_FALLBACK));
        if (!coveredUnknownAreaCodes.containsAll(unknownAreaCodes)
            || (unknownTargetExists && !fallbackExists)) {
            return notEvaluated(diff, impact, affected, "UNKNOWN_AREA_WITHOUT_FALLBACK");
        }

        List<ScoredTest> scored = affected.tests().stream()
            .map(test -> new ScoredTest(test, score(test)))
            .sorted(Comparator.comparingInt(ScoredTest::score).reversed()
                .thenComparing(item -> item.test().testId())
                .thenComparing(item -> item.test().sourcePath()))
            .toList();
        long mandatoryCount = scored.stream().filter(item -> item.test().mandatory()).count();
        if (mandatoryCount > maximumSelectedTests) {
            return notEvaluated(diff, impact, affected, "MANDATORY_SET_EXCEEDS_LIMIT");
        }

        List<ScoredTest> selected = new ArrayList<>(scored.stream()
            .filter(item -> item.test().mandatory())
            .toList());
        Set<String> selectedIds = new HashSet<>(selected.stream().map(item -> item.test().testId()).toList());
        for (ScoredTest item : scored) {
            if (selected.size() >= maximumSelectedTests) {
                break;
            }
            if (selectedIds.add(item.test().testId())) {
                selected.add(item);
            }
        }
        selected.sort(Comparator.comparingInt(ScoredTest::score).reversed()
            .thenComparing(item -> item.test().testId())
            .thenComparing(item -> item.test().sourcePath()));

        List<PrioritizedTest> prioritized = new ArrayList<>();
        for (int index = 0; index < selected.size(); index++) {
            ScoredTest item = selected.get(index);
            prioritized.add(new PrioritizedTest(
                item.test().testId(),
                index + 1,
                item.score(),
                item.test().mandatory(),
                item.test().reasons(),
                item.test().evidence().stream()
                    .filter(EvidenceRef::verified)
                    .map(EvidenceRef::contentHash)
                    .sorted()
                    .toList()
            ));
        }
        String selectedHash = RegressionHashing.selectedTestSetHash(
            prioritized.stream().map(PrioritizedTest::testId).toList()
        );
        RegressionPlan unhashed = new RegressionPlan(
            diff.snapshotHash(),
            impact.impactHash(),
            affected.testSetHash(),
            algorithmVersion,
            PlanStatus.READY,
            "READY",
            prioritized,
            selectedHash,
            diff.observedAt(),
            "0".repeat(64)
        );
        return withHash(unhashed);
    }

    private RegressionPlan notEvaluated(
        DiffSnapshot diff,
        ChangeImpact impact,
        AffectedTestSet affected,
        String reason
    ) {
        RegressionPlan unhashed = new RegressionPlan(
            diff.snapshotHash(),
            impact.impactHash(),
            affected.testSetHash(),
            algorithmVersion,
            PlanStatus.NOT_EVALUATED,
            reason,
            List.of(),
            RegressionHashing.selectedTestSetHash(List.of()),
            diff.observedAt(),
            "0".repeat(64)
        );
        return withHash(unhashed);
    }

    private RegressionPlan withHash(RegressionPlan value) {
        return new RegressionPlan(
            value.diffSnapshotHash(), value.impactHash(), value.affectedTestSetHash(),
            value.algorithmVersion(), value.status(), value.reasonCode(), value.selectedTests(),
            value.selectedTestSetHash(), value.plannedAt(), RegressionHashing.planHash(value)
        );
    }

    private int score(AffectedTest test) {
        int result = test.mandatory() ? 50_000 : 0;
        result += test.risk().weight() * 10_000;
        result += test.confidenceBasisPoints();
        result += test.historicalFailureBasisPoints() / 2;
        result += Math.min(2_000, test.flakinessBasisPoints() / 5);
        result += test.reasons().stream().mapToInt(this::reasonWeight).sum();
        result -= (int) Math.min(5_000, test.estimatedDurationMillis() / 1_000);
        return Math.max(0, result);
    }

    private int reasonWeight(SelectionReason reason) {
        return switch (reason) {
            case DIRECT_FILE_MAPPING -> 8_000;
            case CONTRACT_MAPPING -> 7_000;
            case DEPENDENCY_MAPPING -> 6_000;
            case REQUIREMENT_MAPPING -> 5_000;
            case HISTORICAL_FAILURE -> 3_000;
            case RISK_FALLBACK -> 9_000;
            case MANUAL_MANDATORY -> 10_000;
        };
    }

    private boolean verifiedEvidence(List<EvidenceRef> evidence, EvidenceKind kind, String contentHash) {
        return evidence.stream().anyMatch(item -> item.verified()
            && item.kind() == kind
            && item.contentHash().equals(contentHash));
    }

    private boolean verifiedImpactEvidence(EvidenceRef evidence) {
        return evidence.verified() && switch (evidence.kind()) {
            case STATIC_ANALYSIS, DEPENDENCY_GRAPH, CONTRACT, REQUIREMENT, COVERAGE -> true;
            default -> false;
        };
    }

    private boolean verifiedTestMappingEvidence(EvidenceRef evidence) {
        return evidence.verified() && switch (evidence.kind()) {
            case TEST_MAPPING, TEST_HISTORY, COVERAGE -> true;
            default -> false;
        };
    }

    private record ScoredTest(AffectedTest test, int score) {
    }
}
