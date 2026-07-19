package com.svedentsov.qa.orchestration.retirement;

import com.svedentsov.qa.orchestration.runtime.OrchestrationBackgroundProcessSupervisor;
import com.svedentsov.qa.shared.reactive.BackgroundTaskSupervisor;
import org.junit.jupiter.api.Test;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.aop.support.AopUtils;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.context.annotation.Role;
import reactor.core.publisher.Mono;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static com.svedentsov.qa.orchestration.retirement.LegacyRetirementContracts.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

class LegacyJavaTrafficObservationAdvisorTest {

    private static final Instant NOW = Instant.parse("2026-07-12T09:00:00Z");
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);

    @Test
    @SuppressWarnings("unchecked")
    void springAdvisorConstructionDoesNotEagerlyResolveRuntimeDependencies() {
        ObjectProvider<LegacyTrafficRecorder> recorder = mock(ObjectProvider.class);
        ObjectProvider<LegacyProbeHealthTracker> health = mock(ObjectProvider.class);
        ObjectProvider<Clock> clock = mock(ObjectProvider.class);
        ObjectProvider<BackgroundTaskSupervisor> background = mock(ObjectProvider.class);

        LegacyJavaTrafficObservationAdvisor advisor =
            new LegacyJavaTrafficObservationAdvisor(recorder, health, clock, background);

        advisor.getPointcut();
        advisor.getAdvice();
        assertEquals(
            BeanDefinition.ROLE_INFRASTRUCTURE,
            LegacyJavaTrafficObservationAdvisor.class.getAnnotation(Role.class).value());
        verifyNoInteractions(recorder, health, clock, background);
    }

    @Test
    void reactiveAndSynchronousJavaCallsWriteTheirExactReceiptFirst() {
        Fixture fixture = fixture(false);
        ObservedJavaApi proxy = fixture.proxy();

        assertEquals("value", proxy.load(UUID.randomUUID()).block());
        assertEquals("sync", proxy.sync(UUID.randomUUID()));

        assertEquals(2, fixture.repository().traffic.size());
        assertEquals(2, fixture.target().businessCalls.get());
        assertTrue(fixture.target().receiptExistedBeforeBusiness.get());
        assertTrue(fixture.repository().traffic.stream()
            .allMatch(event -> event.probeId().equals(fixture.binding().probeId())));
    }

    @Test
    void failedJavaReceiptKeepsBusinessAliveButMakesCoverageIncomplete() {
        Fixture fixture = fixture(true);

        assertEquals("value", fixture.proxy().load(UUID.randomUUID()).block());

        assertEquals(1, fixture.target().businessCalls.get());
        assertEquals(1, fixture.health().snapshot(fixture.binding()).failureCount());
        LegacyProbeCoverageCoordinator coordinator = new LegacyProbeCoverageCoordinator(
            new LegacyRuntimeProbeCatalog(List.of(fixture.binding())),
            fixture.health(),
            new LegacyRetirementHashing(),
            NOW);
        LegacyProbeCoverageCoordinator.CoverageDraft coverage = coordinator.prepare(
            fixture.binding(),
            LegacyProbeWiringVerifier.ProbeWiringStatus.connected(),
            NOW.plus(Duration.ofMinutes(5))).orElseThrow();
        assertEquals(CoverageStatus.INCOMPLETE, coverage.status());
        assertEquals(1, coverage.failedEventCount());
    }

    @Test
    void finalCompatibilityAdapterUsesSafeJdkProxyAndStillWritesReceipt() {
        LegacyRuntimeProbeCatalog.ProbeBinding binding = new LegacyRuntimeProbeCatalog.ProbeBinding(
            "legacy.test.final-adapter",
            "orch603:spring_aop:legacy.test.final-adapter",
            LegacyRuntimeProbeCatalog.ProbeMechanism.SPRING_AOP,
            FinalObservedJavaApi.class.getName(),
            List.of(new LegacyRuntimeProbeCatalog.JavaMethodRule(
                "load", List.of(UUID.class.getName()), false)),
            LegacyRuntimeProbeCatalog.HttpRule.none());
        LegacyRuntimeProbeCatalog catalog = new LegacyRuntimeProbeCatalog(List.of(binding));
        LegacyObservationTestRepository repository = new LegacyObservationTestRepository();
        LegacyTrafficRecorder recorder = new LegacyTrafficRecorder(
            registry(binding), repository, new LegacyRetirementHashing());
        LegacyProbeHealthTracker health = new LegacyProbeHealthTracker(CLOCK);
        LegacyJavaTrafficObservationAdvisor advisor = new LegacyJavaTrafficObservationAdvisor(
            catalog, recorder, health, CLOCK, Duration.ofSeconds(2),
            new OrchestrationBackgroundProcessSupervisor());
        LegacyFinalAdapterObservationPostProcessor postProcessor =
            new LegacyFinalAdapterObservationPostProcessor(catalog, advisor);

        Object observed = postProcessor.postProcessAfterInitialization(
            new FinalObservedJavaApi(), "finalObservedJavaApi");

        assertTrue(AopUtils.isJdkDynamicProxy(observed));
        assertTrue(postProcessor.isInstalled(observed, binding));
        assertEquals("final", ((FinalObservedPort) observed).load(UUID.randomUUID()).block());
        assertEquals(1, repository.traffic.size());
        assertEquals(binding.probeId(), repository.traffic.getFirst().probeId());
    }

    private Fixture fixture(boolean failTraffic) {
        LegacyRuntimeProbeCatalog.ProbeBinding binding = new LegacyRuntimeProbeCatalog.ProbeBinding(
            "legacy.test.java",
            "orch603:spring_aop:legacy.test.java",
            LegacyRuntimeProbeCatalog.ProbeMechanism.SPRING_AOP,
            ObservedJavaApi.class.getName(),
            List.of(
                new LegacyRuntimeProbeCatalog.JavaMethodRule(
                    "load", List.of(UUID.class.getName()), false),
                new LegacyRuntimeProbeCatalog.JavaMethodRule(
                    "sync", List.of(UUID.class.getName()), false)),
            LegacyRuntimeProbeCatalog.HttpRule.none());
        LegacyRuntimeProbeCatalog catalog = new LegacyRuntimeProbeCatalog(List.of(binding));
        RegistrySnapshot registry = registry(binding);
        LegacyObservationTestRepository repository = new LegacyObservationTestRepository();
        repository.failTraffic = failTraffic;
        LegacyTrafficRecorder recorder = new LegacyTrafficRecorder(
            registry, repository, new LegacyRetirementHashing());
        LegacyProbeHealthTracker health = new LegacyProbeHealthTracker(CLOCK);
        LegacyJavaTrafficObservationAdvisor advisor = new LegacyJavaTrafficObservationAdvisor(
            catalog, recorder, health, CLOCK, Duration.ofSeconds(2),
            new OrchestrationBackgroundProcessSupervisor());
        ObservedJavaApi target = new ObservedJavaApi(repository);
        ProxyFactory factory = new ProxyFactory(target);
        factory.setProxyTargetClass(true);
        factory.addAdvisor(advisor);
        return new Fixture(
            (ObservedJavaApi) factory.getProxy(), target, repository, health, binding);
    }

    private RegistrySnapshot registry(LegacyRuntimeProbeCatalog.ProbeBinding binding) {
        LegacyEntrypoint entry = new LegacyEntrypoint(
            binding.entrypointId(),
            EntrypointKind.JAVA_API,
            RetirementStage.ORCH_603,
            "ObservedJavaApi",
            "load/sync",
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
            "test", RegistryCompleteness.INCOMPLETE, Set.of("test"), roots, entries);
        return new RegistrySnapshot(
            "test",
            manifest,
            RegistryCompleteness.INCOMPLETE,
            Set.of("test"),
            roots,
            entries,
            NOW);
    }

    static class ObservedJavaApi {
        private final LegacyObservationTestRepository repository;
        private final AtomicInteger businessCalls = new AtomicInteger();
        private final AtomicBoolean receiptExistedBeforeBusiness = new AtomicBoolean();

        ObservedJavaApi(LegacyObservationTestRepository repository) {
            this.repository = repository;
        }

        public Mono<String> load(UUID correlationId) {
            return Mono.defer(() -> {
                receiptExistedBeforeBusiness.set(!repository.traffic.isEmpty());
                businessCalls.incrementAndGet();
                return Mono.just("value");
            });
        }

        public String sync(UUID correlationId) {
            receiptExistedBeforeBusiness.set(!repository.traffic.isEmpty());
            businessCalls.incrementAndGet();
            return "sync";
        }
    }

    interface FinalObservedPort {
        Mono<String> load(UUID correlationId);
    }

    static final class FinalObservedJavaApi implements FinalObservedPort {
        @Override
        public Mono<String> load(UUID correlationId) {
            return Mono.just("final");
        }
    }

    private record Fixture(
        ObservedJavaApi proxy,
        ObservedJavaApi target,
        LegacyObservationTestRepository repository,
        LegacyProbeHealthTracker health,
        LegacyRuntimeProbeCatalog.ProbeBinding binding
    ) {
    }
}
