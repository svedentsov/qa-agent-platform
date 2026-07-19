package com.svedentsov.qa.orchestration.retirement;

import com.svedentsov.qa.orchestration.runtime.OrchestrationBackgroundProcessSupervisor;
import org.junit.jupiter.api.Test;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.context.support.StaticApplicationContext;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static com.svedentsov.qa.orchestration.retirement.LegacyRetirementContracts.*;
import static org.junit.jupiter.api.Assertions.assertEquals;

class LegacyProbeCoverageSchedulerTest {

    private static final Instant START = Instant.parse("2026-07-12T09:00:00Z");

    @Test
    void failedCoverageWriteIsReportedAndRetriedWithTheExactIncompleteDraft() {
        LegacyRuntimeProbeCatalog.ProbeBinding binding = binding();
        LegacyRuntimeProbeCatalog catalog = new LegacyRuntimeProbeCatalog(List.of(binding));
        RegistrySnapshot registry = registry(binding);
        Clock clock = Clock.fixed(START, ZoneOffset.UTC);
        LegacyObservationTestRepository repository = new LegacyObservationTestRepository();
        repository.failCoverage = true;
        LegacyTrafficRecorder recorder = new LegacyTrafficRecorder(
            registry, repository, new LegacyRetirementHashing());
        LegacyProbeHealthTracker health = new LegacyProbeHealthTracker(clock);
        LegacyProbeCoverageCoordinator coordinator = new LegacyProbeCoverageCoordinator(
            catalog, health, new LegacyRetirementHashing(), START);
        LegacyJavaTrafficObservationAdvisor advisor = new LegacyJavaTrafficObservationAdvisor(
            catalog, recorder, health, clock, Duration.ofMillis(100),
            new OrchestrationBackgroundProcessSupervisor());
        ProxyFactory targetFactory = new ProxyFactory(
            new LegacyJavaTrafficObservationAdvisorTest.ObservedJavaApi(repository));
        targetFactory.setProxyTargetClass(true);
        targetFactory.addAdvisor(advisor);
        Object observedTarget = targetFactory.getProxy();

        StaticApplicationContext context = new StaticApplicationContext();
        context.getBeanFactory().registerSingleton("observedTarget", observedTarget);
        LegacyFinalAdapterObservationPostProcessor finalAdapters =
            new LegacyFinalAdapterObservationPostProcessor(catalog, advisor);
        LegacyProbeWiringVerifier verifier = new LegacyProbeWiringVerifier(
            context, advisor, finalAdapters);
        LegacyProbeCoverageScheduler scheduler = new LegacyProbeCoverageScheduler(
            catalog, verifier, coordinator, health, recorder, clock);
        context.getBeanFactory().registerSingleton("coverageScheduler", scheduler);

        LegacyProbeCoverageScheduler.CoverageRunReport failed = scheduler
            .runOnce(START.plus(Duration.ofMinutes(5))).block();

        assertEquals(1, failed.failedWrites());
        assertEquals(1, health.snapshot(binding).failureCount());
        assertEquals(0, repository.coverage.size());

        repository.failCoverage = false;
        LegacyProbeCoverageScheduler.CoverageRunReport retried = scheduler
            .runOnce(START.plus(Duration.ofMinutes(6))).block();

        assertEquals(0, retried.failedWrites());
        assertEquals(1, repository.coverage.size());
        assertEquals(CoverageStatus.INCOMPLETE, repository.coverage.getFirst().status());
    }

    @Test
    void scheduledPublisherBuildsASeparateCoverageRunForEachSubscription() {
        LegacyRuntimeProbeCatalog.ProbeBinding binding = binding();
        LegacyRuntimeProbeCatalog catalog = new LegacyRuntimeProbeCatalog(List.of(binding));
        RegistrySnapshot registry = registry(binding);
        MutableClock clock = new MutableClock(START.plus(Duration.ofMinutes(5)));
        LegacyObservationTestRepository repository = new LegacyObservationTestRepository();
        LegacyTrafficRecorder recorder = new LegacyTrafficRecorder(
            registry, repository, new LegacyRetirementHashing());
        LegacyProbeHealthTracker health = new LegacyProbeHealthTracker(clock);
        LegacyProbeCoverageCoordinator coordinator = new LegacyProbeCoverageCoordinator(
            catalog, health, new LegacyRetirementHashing(), START);
        LegacyJavaTrafficObservationAdvisor advisor = new LegacyJavaTrafficObservationAdvisor(
            catalog, recorder, health, clock, Duration.ofMillis(100),
            new OrchestrationBackgroundProcessSupervisor());
        ProxyFactory targetFactory = new ProxyFactory(
            new LegacyJavaTrafficObservationAdvisorTest.ObservedJavaApi(repository));
        targetFactory.setProxyTargetClass(true);
        targetFactory.addAdvisor(advisor);
        Object observedTarget = targetFactory.getProxy();

        StaticApplicationContext context = new StaticApplicationContext();
        context.getBeanFactory().registerSingleton("observedTarget", observedTarget);
        LegacyProbeWiringVerifier verifier = new LegacyProbeWiringVerifier(
            context, advisor, new LegacyFinalAdapterObservationPostProcessor(catalog, advisor));
        LegacyProbeCoverageScheduler scheduler = new LegacyProbeCoverageScheduler(
            catalog, verifier, coordinator, health, recorder, clock);

        var scheduledPublisher = scheduler.persistCoverageIntervals();
        scheduledPublisher.block();

        clock.setInstant(START.plus(Duration.ofMinutes(10)));
        scheduledPublisher.block();

        assertEquals(2, repository.coverage.size());
        assertEquals(CoverageStatus.INCOMPLETE, repository.coverage.getFirst().status());
        assertEquals(START.plus(Duration.ofMinutes(5)), repository.coverage.getFirst().endedAt());
        assertEquals(START.plus(Duration.ofMinutes(10)), repository.coverage.get(1).endedAt());
    }

    private LegacyRuntimeProbeCatalog.ProbeBinding binding() {
        return new LegacyRuntimeProbeCatalog.ProbeBinding(
            "legacy.test.scheduler",
            "orch603:spring_aop:legacy.test.scheduler",
            LegacyRuntimeProbeCatalog.ProbeMechanism.SPRING_AOP,
            LegacyJavaTrafficObservationAdvisorTest.ObservedJavaApi.class.getName(),
            List.of(new LegacyRuntimeProbeCatalog.JavaMethodRule(
                "load", List.of(UUID.class.getName()), false)),
            LegacyRuntimeProbeCatalog.HttpRule.none());
    }

    private RegistrySnapshot registry(LegacyRuntimeProbeCatalog.ProbeBinding binding) {
        LegacyEntrypoint entry = new LegacyEntrypoint(
            binding.entrypointId(),
            EntrypointKind.JAVA_API,
            RetirementStage.ORCH_603,
            "ObservedJavaApi",
            "load",
            "replacement",
            EvidenceRequirement.TRAFFIC_AND_CONSUMERS,
            ProbeStatus.CONNECTED,
            Set.of(binding.probeId()),
            Set.of("src/main/java/example/ObservedJavaApi.java"),
            Set.of("ObservedJavaApi"),
            true,
            "test");
        List<LegacyEntrypoint> entries = List.of(entry);
        Set<String> roots = Set.of("src/main/java");
        LegacyRetirementHashing hashing = new LegacyRetirementHashing();
        String manifest = hashing.registryManifest(
            "test", RegistryCompleteness.COMPLETE, Set.of(), roots, entries);
        return new RegistrySnapshot(
            "test", manifest, RegistryCompleteness.COMPLETE, Set.of(), roots, entries, START);
    }

    private static final class MutableClock extends Clock {

        private final AtomicReference<Instant> instant;

        private MutableClock(Instant initialInstant) {
            this.instant = new AtomicReference<>(initialInstant);
        }

        private void setInstant(Instant nextInstant) {
            instant.set(nextInstant);
        }

        @Override
        public ZoneOffset getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(java.time.ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return instant.get();
        }
    }
}
