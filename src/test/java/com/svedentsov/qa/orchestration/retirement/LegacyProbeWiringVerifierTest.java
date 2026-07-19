package com.svedentsov.qa.orchestration.retirement;

import com.svedentsov.qa.orchestration.runtime.OrchestrationBackgroundProcessSupervisor;
import org.junit.jupiter.api.Test;
import org.springframework.context.support.StaticApplicationContext;
import reactor.core.publisher.Mono;

import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

class LegacyProbeWiringVerifierTest {

    @Test
    void connectedRegistryDeclarationCannotProduceHealthyCoverageWithoutLiveComponents() {
        Clock clock = Clock.systemUTC();
        LegacyObservationTestRepository repository = new LegacyObservationTestRepository();
        LegacyTrafficRecorder recorder = new LegacyTrafficRecorder(
            LegacyEntrypointRegistry.current(), repository, new LegacyRetirementHashing());
        LegacyProbeHealthTracker health = new LegacyProbeHealthTracker(clock);
        LegacyJavaTrafficObservationAdvisor advisor = new LegacyJavaTrafficObservationAdvisor(
            LegacyRuntimeProbeCatalog.current(), recorder, health, clock, Duration.ofMillis(100),
            new OrchestrationBackgroundProcessSupervisor());
        LegacyFinalAdapterObservationPostProcessor finalAdapters =
            new LegacyFinalAdapterObservationPostProcessor(
                LegacyRuntimeProbeCatalog.current(), advisor);
        StaticApplicationContext emptyContext = new StaticApplicationContext();
        LegacyProbeWiringVerifier verifier = new LegacyProbeWiringVerifier(
            emptyContext, advisor, finalAdapters);

        LegacyProbeWiringVerifier.ProbeWiringStatus status = verifier.verify(
            LegacyRuntimeProbeCatalog.current().requireBinding(
                "legacy.http.universal.ask"));

        assertFalse(status.healthy());
        assertTrue(status.detail().contains("scheduler"));
    }

    @Test
    void finalTargetBehindJdkProxyIsResolvedThroughItsInterface() {
        Clock clock = Clock.systemUTC();
        LegacyRuntimeProbeCatalog.ProbeBinding binding =
            new LegacyRuntimeProbeCatalog.ProbeBinding(
                "legacy.compat.assistant-conversation-boundary",
                "orch603:spring_aop:legacy.compat.assistant-conversation-boundary",
                LegacyRuntimeProbeCatalog.ProbeMechanism.SPRING_AOP,
                FinalObservedJavaApi.class.getName(),
                List.of(new LegacyRuntimeProbeCatalog.JavaMethodRule(
                    "load", List.of(UUID.class.getName()), false)),
                LegacyRuntimeProbeCatalog.HttpRule.none());
        LegacyRuntimeProbeCatalog catalog = new LegacyRuntimeProbeCatalog(List.of(binding));
        LegacyObservationTestRepository repository = new LegacyObservationTestRepository();
        LegacyJavaTrafficObservationAdvisor advisor = new LegacyJavaTrafficObservationAdvisor(
            catalog,
            new LegacyTrafficRecorder(
                LegacyEntrypointRegistry.current(), repository,
                new LegacyRetirementHashing()),
            new LegacyProbeHealthTracker(clock),
            clock,
            Duration.ofMillis(100),
            new OrchestrationBackgroundProcessSupervisor());
        LegacyFinalAdapterObservationPostProcessor finalAdapters =
            new LegacyFinalAdapterObservationPostProcessor(catalog, advisor);
        Object observed = finalAdapters.postProcessAfterInitialization(
            new FinalObservedJavaApi(), "finalObservedJavaApi");
        StaticApplicationContext context = new StaticApplicationContext();
        context.getBeanFactory().registerSingleton(
            "legacyProbeCoverageScheduler", mock(LegacyProbeCoverageScheduler.class));
        context.getBeanFactory().registerSingleton("finalObservedJavaApi", observed);
        LegacyProbeWiringVerifier verifier = new LegacyProbeWiringVerifier(
            context, advisor, finalAdapters);

        LegacyProbeWiringVerifier.ProbeWiringStatus status = verifier.verify(binding);

        assertTrue(status.healthy(), status.detail());
    }

    interface FinalObservedPort {
        Mono<String> load(UUID correlationId);
    }

    static final class FinalObservedJavaApi implements FinalObservedPort {
        @Override
        public Mono<String> load(UUID correlationId) {
            return Mono.just("observed");
        }
    }
}
