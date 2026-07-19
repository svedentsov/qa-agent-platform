package com.svedentsov.qa.orchestration.runtime.workspace.journey.defect;

import org.springframework.stereotype.Component;

import java.util.*;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyContracts.*;

/**
 * Воспроизводимо группирует подтверждённые падения и отдельно отмечает нестабильность.
 */
@Component
public final class FailureClusterer {

    private final int minimumHistoryRuns;
    private final int maximumClusters;

    public FailureClusterer(DefectJourneyProperties properties) {
        DefectJourneyProperties safe = properties == null ? new DefectJourneyProperties() : properties;
        this.minimumHistoryRuns = safe.getMinimumHistoryRuns() < 2
            ? 10
            : safe.getMinimumHistoryRuns();
        this.maximumClusters = safe.getMaximumFailureClusters() < 1
            || safe.getMaximumFailureClusters() > 10_000
            ? 2_000
            : safe.getMaximumFailureClusters();
    }

    public ClusterResult cluster(
        DataScope scope,
        VerifiedRunReceipt run,
        List<FlakinessProfile> profiles
    ) {
        String scopeHash = scope.scopeHash();
        List<TestObservation> failures = run.observations().stream()
            .filter(item -> item.outcome() == TestOutcome.FAILED)
            .toList();
        if (failures.isEmpty()) {
            return ClusterResult.notEvaluated("NO_FAILED_TESTS");
        }
        boolean missingEvidence = failures.stream().anyMatch(item -> item.evidence().stream().noneMatch(evidence ->
            evidence.verified()
                && evidence.kind() == EvidenceKind.FAILURE_LOG
                && evidence.scopeHash().equals(scopeHash)
                && !evidence.observedAt().isAfter(run.verifiedAt())
        ));
        if (missingEvidence) {
            return ClusterResult.notEvaluated("FAILURE_EVIDENCE_MISSING");
        }

        Map<String, FlakinessProfile> validProfiles = new HashMap<>();
        for (FlakinessProfile profile : profiles == null ? List.<FlakinessProfile>of() : profiles) {
            boolean valid = profile.scopeHash().equals(scopeHash)
                && DefectJourneyHashing.flakinessProfileHash(profile).equals(profile.profileHash())
                && profile.evidence().stream().anyMatch(evidence -> evidence.verified()
                && evidence.kind() == EvidenceKind.TEST_HISTORY
                && evidence.scopeHash().equals(scopeHash));
            if (valid && validProfiles.putIfAbsent(profile.testId(), profile) != null) {
                return ClusterResult.notEvaluated("DUPLICATE_TEST_HISTORY");
            }
        }

        Map<String, List<TestObservation>> groups = new TreeMap<>();
        failures.forEach(item -> groups.computeIfAbsent(
            DefectJourneyHashing.failureFingerprint(item), ignored -> new ArrayList<>()
        ).add(item));
        if (groups.size() > maximumClusters) {
            return ClusterResult.notEvaluated("FAILURE_CLUSTER_LIMIT_EXCEEDED");
        }

        Map<String, Set<TestOutcome>> outcomesByTest = new HashMap<>();
        run.observations().forEach(item -> outcomesByTest
            .computeIfAbsent(item.testId(), ignored -> new HashSet<>())
            .add(item.outcome()));
        List<FailureCluster> clusters = new ArrayList<>();
        for (Map.Entry<String, List<TestObservation>> entry : groups.entrySet()) {
            List<TestObservation> observations = entry.getValue().stream()
                .sorted(Comparator.comparing(TestObservation::testId)
                    .thenComparingInt(TestObservation::attempt)
                    .thenComparing(item -> item.observationId().toString()))
                .toList();
            List<String> testIds = observations.stream().map(TestObservation::testId).distinct().sorted().toList();
            List<FlakinessProfile> clusterProfiles = testIds.stream()
                .map(validProfiles::get)
                .filter(java.util.Objects::nonNull)
                .toList();
            ClusterKind kind = kind(testIds, observations, outcomesByTest, clusterProfiles);
            Set<String> evidenceHashes = new HashSet<>();
            observations.forEach(item -> item.evidence().stream()
                .filter(EvidenceRef::verified)
                .filter(evidence -> evidence.scopeHash().equals(scopeHash))
                .map(EvidenceRef::contentHash)
                .forEach(evidenceHashes::add));
            clusterProfiles.forEach(profile -> profile.evidence().stream()
                .filter(EvidenceRef::verified)
                .map(EvidenceRef::contentHash)
                .forEach(evidenceHashes::add));
            FailureCluster unhashed = new FailureCluster(
                "cluster:" + entry.getKey().substring(0, 32),
                entry.getKey(),
                kind,
                testIds,
                observations.stream().map(TestObservation::observationId).toList(),
                clusterProfiles.stream().map(FlakinessProfile::profileHash).sorted().toList(),
                evidenceHashes.stream().sorted().toList(),
                NO_HASH
            );
            clusters.add(new FailureCluster(
                unhashed.clusterId(), unhashed.fingerprintHash(), unhashed.kind(), unhashed.testIds(),
                unhashed.observationIds(), unhashed.profileHashes(), unhashed.evidenceHashes(),
                DefectJourneyHashing.failureClusterHash(unhashed)
            ));
        }
        return ClusterResult.ready(clusters);
    }

    private ClusterKind kind(
        List<String> testIds,
        List<TestObservation> failures,
        Map<String, Set<TestOutcome>> outcomesByTest,
        List<FlakinessProfile> profiles
    ) {
        boolean mixedInRun = testIds.stream().anyMatch(id -> {
            Set<TestOutcome> outcomes = outcomesByTest.getOrDefault(id, Set.of());
            return outcomes.contains(TestOutcome.PASSED) && outcomes.contains(TestOutcome.FAILED);
        });
        boolean flakyHistory = profiles.stream().anyMatch(profile -> profile.observedRuns() >= minimumHistoryRuns
            && profile.failedRuns() > 0
            && profile.failedRuns() < profile.observedRuns()
            && profile.outcomeTransitions() > 0);
        if (mixedInRun || flakyHistory) {
            return ClusterKind.FLAKY;
        }
        return failures.size() >= 2 ? ClusterKind.CONSISTENT_FAILURE : ClusterKind.UNKNOWN;
    }

    public record ClusterResult(boolean evaluated, String reasonCode, List<FailureCluster> clusters) {
        public ClusterResult {
            reasonCode = token(reasonCode, "reasonCode", 120);
            clusters = List.copyOf(clusters == null ? List.of() : clusters);
            if (evaluated == clusters.isEmpty()) {
                throw new IllegalArgumentException("Оценённая кластеризация требует непустой результат");
            }
        }

        static ClusterResult ready(List<FailureCluster> clusters) {
            return new ClusterResult(true, "READY", clusters);
        }

        static ClusterResult notEvaluated(String reasonCode) {
            return new ClusterResult(false, reasonCode, List.of());
        }
    }
}
