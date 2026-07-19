package com.svedentsov.qa.orchestration.retirement;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import static com.svedentsov.qa.orchestration.retirement.LegacyRetirementContracts.CoverageStatus;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LegacyProbeCoverageCoordinatorTest {

    private static final Instant START = Instant.parse("2026-07-12T09:00:00Z");

    @Test
    void firstIntervalIsBaselineAndOnlyFollowingHealthyIntervalIsComplete() {
        Fixture fixture = fixture();
        LegacyProbeCoverageCoordinator.CoverageDraft baseline = fixture.coordinator().prepare(
            fixture.binding(),
            LegacyProbeWiringVerifier.ProbeWiringStatus.connected(),
            START.plus(Duration.ofMinutes(5))).orElseThrow();

        assertEquals(CoverageStatus.INCOMPLETE, baseline.status());
        assertFalse(baseline.late());
        fixture.coordinator().confirmStored(baseline);

        LegacyProbeCoverageCoordinator.CoverageDraft healthy = fixture.coordinator().prepare(
            fixture.binding(),
            LegacyProbeWiringVerifier.ProbeWiringStatus.connected(),
            START.plus(Duration.ofMinutes(10))).orElseThrow();

        assertEquals(CoverageStatus.COMPLETE, healthy.status());
        assertEquals(0, healthy.failedEventCount());
    }

    @Test
    void deliveryFailureMakesTheNextStoredIntervalIncomplete() {
        Fixture fixture = fixture();
        LegacyProbeCoverageCoordinator.CoverageDraft baseline = fixture.coordinator().prepare(
            fixture.binding(),
            LegacyProbeWiringVerifier.ProbeWiringStatus.connected(),
            START.plus(Duration.ofMinutes(5))).orElseThrow();
        fixture.coordinator().confirmStored(baseline);
        fixture.health().recordDeliveryFailure(
            fixture.binding(), START.plus(Duration.ofMinutes(6)));

        LegacyProbeCoverageCoordinator.CoverageDraft failed = fixture.coordinator().prepare(
            fixture.binding(),
            LegacyProbeWiringVerifier.ProbeWiringStatus.connected(),
            START.plus(Duration.ofMinutes(10))).orElseThrow();

        assertEquals(CoverageStatus.INCOMPLETE, failed.status());
        assertEquals(1, failed.failedEventCount());
        fixture.coordinator().confirmStored(failed);
    }

    @Test
    void lateRunCannotBackfillMoreThanTenMinutesAndExactFailureRetryIsStable() {
        Fixture fixture = fixture();
        LegacyProbeCoverageCoordinator.CoverageDraft late = fixture.coordinator().prepare(
            fixture.binding(),
            LegacyProbeWiringVerifier.ProbeWiringStatus.connected(),
            START.plus(Duration.ofMinutes(30))).orElseThrow();

        assertEquals(CoverageStatus.INCOMPLETE, late.status());
        assertTrue(late.late());
        assertEquals(Duration.ofMinutes(10), Duration.between(late.startedAt(), late.endedAt()));
        LegacyProbeCoverageCoordinator.CoverageDraft retry = fixture.coordinator().prepare(
            fixture.binding(),
            LegacyProbeWiringVerifier.ProbeWiringStatus.connected(),
            START.plus(Duration.ofMinutes(31))).orElseThrow();
        assertSame(late, retry);
        assertEquals(late.idempotencyKey(), retry.idempotencyKey());
    }

    private Fixture fixture() {
        LegacyRuntimeProbeCatalog.ProbeBinding binding = new LegacyRuntimeProbeCatalog.ProbeBinding(
            "legacy.test.coverage",
            "orch603:spring_aop:legacy.test.coverage",
            LegacyRuntimeProbeCatalog.ProbeMechanism.SPRING_AOP,
            LegacyJavaTrafficObservationAdvisorTest.ObservedJavaApi.class.getName(),
            List.of(new LegacyRuntimeProbeCatalog.JavaMethodRule(
                "load", List.of(java.util.UUID.class.getName()), false)),
            LegacyRuntimeProbeCatalog.HttpRule.none());
        LegacyRuntimeProbeCatalog catalog = new LegacyRuntimeProbeCatalog(List.of(binding));
        Clock clock = Clock.fixed(START, ZoneOffset.UTC);
        LegacyProbeHealthTracker health = new LegacyProbeHealthTracker(clock);
        LegacyProbeCoverageCoordinator coordinator = new LegacyProbeCoverageCoordinator(
            catalog, health, new LegacyRetirementHashing(), START);
        return new Fixture(binding, health, coordinator);
    }

    private record Fixture(
        LegacyRuntimeProbeCatalog.ProbeBinding binding,
        LegacyProbeHealthTracker health,
        LegacyProbeCoverageCoordinator coordinator
    ) {
    }
}
