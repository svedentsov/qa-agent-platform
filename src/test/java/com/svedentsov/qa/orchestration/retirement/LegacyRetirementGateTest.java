package com.svedentsov.qa.orchestration.retirement;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.retirement.LegacyRetirementContracts.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LegacyRetirementGateTest {

    private static final Instant CUTOFF = Instant.parse("2026-07-11T12:00:00Z");
    private static final LegacyRetirementHashing HASHING = new LegacyRetirementHashing();

    @Test
    void completeThirtyDayProofOnlyRequestsHumanReview() {
        RegistrySnapshot registry = completeRegistry();
        RetirementAssessment assessment = new LegacyRetirementGate().assess(
            registry,
            Optional.of(zeroConsumers(registry)),
            Map.of("legacy.test", zeroTraffic(registry, Duration.ofDays(30))),
            Optional.of(closedWindows(registry)),
            "revision",
            CUTOFF,
            CUTOFF.plus(Duration.ofMinutes(12)));

        assertEquals(RemovalVerdict.READY_FOR_HUMAN_REVIEW, assessment.verdict());
        assertTrue(assessment.blockers().isEmpty());
        assertEquals(RemovalVerdict.READY_FOR_HUMAN_REVIEW,
            assessment.entrypoints().get("legacy.test").verdict());
    }

    @Test
    void anyCallOrShortWindowBlocksRemoval() {
        RegistrySnapshot registry = completeRegistry();
        TrafficWindowSnapshot traffic = new TrafficWindowSnapshot(
            registry.manifestHash(),
            "legacy.test",
            CUTOFF.minus(Duration.ofDays(29)),
            CUTOFF,
            CoverageStatus.COMPLETE,
            1,
            CUTOFF.minusSeconds(60),
            0,
            1,
            1);
        RetirementAssessment assessment = new LegacyRetirementGate().assess(
            registry,
            Optional.of(zeroConsumers(registry)),
            Map.of("legacy.test", traffic),
            Optional.of(closedWindows(registry)),
            "revision",
            CUTOFF,
            CUTOFF.plus(Duration.ofMinutes(12)));

        assertEquals(RemovalVerdict.BLOCKED, assessment.verdict());
        assertTrue(assessment.blockers().stream()
            .anyMatch(blocker -> blocker.code() == BlockerCode.TRAFFIC_OBSERVED));
        assertTrue(assessment.blockers().stream()
            .anyMatch(blocker -> blocker.code() == BlockerCode.WINDOW_TOO_SHORT));
    }

    @Test
    void fullLengthWindowWithAProbeGapStillBlocksRemoval() {
        RegistrySnapshot registry = completeRegistry();
        TrafficWindowSnapshot traffic = new TrafficWindowSnapshot(
            registry.manifestHash(),
            "legacy.test",
            CUTOFF.minus(Duration.ofDays(30)),
            CUTOFF,
            CoverageStatus.INCOMPLETE,
            0,
            null,
            1,
            1,
            0);

        RetirementAssessment assessment = new LegacyRetirementGate().assess(
            registry,
            Optional.of(zeroConsumers(registry)),
            Map.of("legacy.test", traffic),
            Optional.of(closedWindows(registry)),
            "revision",
            CUTOFF,
            CUTOFF.plus(Duration.ofMinutes(12)));

        assertEquals(RemovalVerdict.BLOCKED, assessment.verdict());
        assertTrue(assessment.blockers().stream()
            .anyMatch(blocker -> blocker.code()
                == BlockerCode.TRAFFIC_COVERAGE_INCOMPLETE));
    }

    @Test
    void missingOrUnknownEvidenceNeverMeansZero() {
        RegistrySnapshot registry = completeRegistry();
        RetirementAssessment assessment = new LegacyRetirementGate().assess(
            registry,
            Optional.empty(),
            Map.of(),
            Optional.empty(),
            "revision",
            CUTOFF.minus(Duration.ofMinutes(20)),
            CUTOFF);

        assertEquals(RemovalVerdict.BLOCKED, assessment.verdict());
        assertTrue(assessment.blockers().stream()
            .anyMatch(blocker -> blocker.code() == BlockerCode.CONSUMER_INVENTORY_MISSING));
        assertTrue(assessment.blockers().stream()
            .anyMatch(blocker -> blocker.code() == BlockerCode.TRAFFIC_WINDOW_MISSING));
        assertTrue(assessment.blockers().stream()
            .anyMatch(blocker -> blocker.code() == BlockerCode.CLOSURE_EVIDENCE_MISSING));
        assertTrue(assessment.blockers().stream()
            .anyMatch(blocker -> blocker.code() == BlockerCode.EVIDENCE_CUTOFF_STALE));
    }

    @Test
    void currentCatalogStillCannotBeDeclaredReadyWithoutRuntimeEvidence() {
        RegistrySnapshot registry = LegacyEntrypointRegistry.current();
        RetirementAssessment assessment = new LegacyRetirementGate().assess(
            registry, Optional.empty(), Map.of(), Optional.empty(), "revision", CUTOFF, CUTOFF);

        assertEquals(RemovalVerdict.BLOCKED, assessment.verdict());
        assertTrue(assessment.blockers().stream()
            .anyMatch(blocker -> blocker.code() == BlockerCode.CONSUMER_INVENTORY_MISSING));
        assertTrue(assessment.blockers().stream()
            .anyMatch(blocker -> blocker.code() == BlockerCode.TRAFFIC_WINDOW_MISSING));
        assertTrue(assessment.blockers().stream()
            .anyMatch(blocker -> blocker.code() == BlockerCode.CLOSURE_EVIDENCE_MISSING));
    }

    @Test
    void consumerScanMustMatchTheDeployedSourceRevision() {
        RegistrySnapshot registry = completeRegistry();
        RetirementAssessment assessment = new LegacyRetirementGate().assess(
            registry,
            Optional.of(zeroConsumers(registry)),
            Map.of("legacy.test", zeroTraffic(registry, Duration.ofDays(30))),
            Optional.of(closedWindows(registry)),
            "another-revision",
            CUTOFF,
            CUTOFF.plus(Duration.ofMinutes(12)));

        assertEquals(RemovalVerdict.BLOCKED, assessment.verdict());
        assertTrue(assessment.blockers().stream()
            .anyMatch(blocker -> blocker.code() == BlockerCode.SOURCE_REVISION_MISMATCH));
    }

    private RegistrySnapshot completeRegistry() {
        LegacyEntrypoint entry = new LegacyEntrypoint(
            "legacy.test",
            EntrypointKind.JAVA_API,
            RetirementStage.ORCH_603,
            "LegacyTestApi",
            "invoke()",
            "CurrentTestApi",
            EvidenceRequirement.TRAFFIC_AND_CONSUMERS,
            ProbeStatus.CONNECTED,
            Set.of("probe-test"),
            Set.of("src/main/java/example/LegacyTestApi.java"),
            Set.of("LegacyTestApi"),
            false,
            "test-owner");
        List<LegacyEntrypoint> entries = List.of(entry);
        Set<String> roots = Set.of("src/main/java");
        String hash = HASHING.registryManifest(
            "test-v1", RegistryCompleteness.COMPLETE, Set.of(), roots, entries);
        return new RegistrySnapshot(
            "test-v1", hash, RegistryCompleteness.COMPLETE, Set.of(), roots, entries,
            CUTOFF.minus(Duration.ofDays(31)));
    }

    private ConsumerInventorySnapshot zeroConsumers(RegistrySnapshot registry) {
        InventoryStatus status = InventoryStatus.COMPLETE;
        Set<String> ids = Set.of("legacy.test");
        UUID snapshotId = UUID.randomUUID();
        String hash = HASHING.consumerInventory(
            snapshotId, registry.manifestHash(), "revision", CUTOFF, status,
            registry.requiredScanRoots(), registry.requiredScanRoots(), ids,
            List.of(), Set.of(), List.of());
        return new ConsumerInventorySnapshot(
            snapshotId, registry.manifestHash(), "revision", CUTOFF, status,
            registry.requiredScanRoots(), registry.requiredScanRoots(), ids,
            List.of(), Set.of(), List.of(), hash);
    }

    private ClosureEvidence closedWindows(RegistrySnapshot registry) {
        String decisionHash = HASHING.sha256("approved-decision");
        UUID closureId = UUID.randomUUID();
        String evidenceHash = HASHING.closureEvidence(
            closureId, registry.manifestHash(), ClosureState.CLOSED, ClosureState.CLOSED,
            "change/123", decisionHash, CUTOFF.minusSeconds(60));
        return new ClosureEvidence(
            closureId, registry.manifestHash(), ClosureState.CLOSED,
            ClosureState.CLOSED, "change/123", decisionHash, CUTOFF.minusSeconds(60),
            evidenceHash, "closure-test");
    }

    private TrafficWindowSnapshot zeroTraffic(RegistrySnapshot registry, Duration duration) {
        return new TrafficWindowSnapshot(
            registry.manifestHash(), "legacy.test", CUTOFF.minus(duration), CUTOFF,
            CoverageStatus.COMPLETE, 0, null, 0, 1, 1);
    }
}
