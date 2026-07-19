package com.svedentsov.qa.orchestration.runtime.resilience;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeMiddleware;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeObservation;
import com.svedentsov.qa.orchestration.runtime.CapabilityProfile;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapability;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityType;
import com.svedentsov.qa.orchestration.runtime.capability.spi.AgentRuntimeCapabilityDefinition;
import com.svedentsov.qa.orchestration.runtime.capability.spi.AgentRuntimeCapabilityPolicyDecision;
import com.svedentsov.qa.orchestration.runtime.capability.spi.AgentRuntimeCapabilityRegistry;
import com.svedentsov.qa.orchestration.runtime.capability.spi.TypedAgentRuntimeCapability;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionType;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import reactor.core.Disposable;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;
import reactor.test.scheduler.VirtualTimeScheduler;

import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

class AgentRuntimeCapabilityResilienceMiddlewareTest {

    @Test
    void readRetriesOnlyWithinConfiguredBoundUsingVirtualTime() {
        CapabilityResilienceProperties properties = new CapabilityResilienceProperties();
        CapabilityResilienceProperties.Policy read = properties.getBindings().get("session-search");
        read.setMaxAttempts(3);
        read.setRetryDelay(Duration.ofMillis(100));
        read.setMaxRetryDelay(Duration.ofMillis(200));
        read.setRateLimit(100);
        VirtualTimeScheduler timer = VirtualTimeScheduler.create();
        SimpleMeterRegistry meters = new SimpleMeterRegistry();
        AgentRuntimeCapabilityResilienceMiddleware middleware = middleware(
                properties,
                Clock.fixed(Instant.EPOCH, ZoneOffset.UTC),
                meters,
                timer
        );
        AtomicInteger calls = new AtomicInteger();
        AgentRuntimeMiddleware.RuntimeCapabilityExecution execution = () -> Mono.defer(() ->
                calls.incrementAndGet() < 3
                        ? Mono.error(new IOException("temporary dependency failure"))
                        : Mono.just(success()));

        StepVerifier.withVirtualTime(
                        () -> middleware.aroundCapabilityCall(
                                AgentRuntimeDecision.sessionSearch(Map.of(), "test"),
                                null,
                                null,
                                execution
                        ),
                        () -> timer,
                        1
                )
                .thenAwait(Duration.ofMillis(300))
                .assertNext(observation -> {
                    assertThat(observation.status()).isEqualTo(AgentRuntimeObservation.Status.SUCCESS);
                    assertThat(observation.details()).containsEntry("resilienceAttempts", 3);
                })
                .verifyComplete();

        assertThat(calls).hasValue(3);
        assertThat(meters.get("agent_runtime_capability_resilience_retries_total")
                .tag("policy", "session-search")
                .counter().count()).isEqualTo(2.0);
    }

    @Test
    void retryableFailureObservationIsRetriedForRead() {
        CapabilityResilienceProperties properties = new CapabilityResilienceProperties();
        properties.getBindings().get("session-search").setRetryDelay(Duration.ofMillis(10));
        properties.getBindings().get("session-search").setMaxRetryDelay(Duration.ofMillis(10));
        VirtualTimeScheduler timer = VirtualTimeScheduler.create();
        AgentRuntimeCapabilityResilienceMiddleware middleware = middleware(
                properties,
                Clock.fixed(Instant.EPOCH, ZoneOffset.UTC),
                new SimpleMeterRegistry(),
                timer
        );
        AtomicInteger calls = new AtomicInteger();
        AgentRuntimeMiddleware.RuntimeCapabilityExecution execution = () -> Mono.fromSupplier(() ->
                calls.incrementAndGet() == 1
                        ? retryableFailure()
                        : success());

        StepVerifier.withVirtualTime(
                        () -> middleware.aroundCapabilityCall(
                                AgentRuntimeDecision.sessionSearch(Map.of(), "test"), null, null, execution),
                        () -> timer,
                        1
                )
                .thenAwait(Duration.ofMillis(10))
                .expectNextMatches(observation -> observation.status() == AgentRuntimeObservation.Status.SUCCESS)
                .verifyComplete();

        assertThat(calls).hasValue(2);
    }

    @Test
    void typedCapabilityKeepsDirectFailClosedContractButExposesRawFailureToCentralRetry() {
        CapabilityResilienceProperties properties = new CapabilityResilienceProperties();
        CapabilityResilienceProperties.Policy typedPolicy = new CapabilityResilienceProperties.Policy();
        typedPolicy.setOperation(CapabilityResilienceProperties.Operation.READ);
        typedPolicy.setMaxAttempts(3);
        typedPolicy.setRetryDelay(Duration.ofMillis(10));
        typedPolicy.setMaxRetryDelay(Duration.ofMillis(10));
        typedPolicy.setRateLimit(100);
        properties.getBindings().put("typed-read", typedPolicy);
        AtomicInteger calls = new AtomicInteger();
        TypedAgentRuntimeCapability<String, String> binding = typedReadCapability(calls);
        AgentRuntimeCapabilityRegistry capabilityRegistry = new AgentRuntimeCapabilityRegistry(List.of(binding));
        CapabilityResiliencePolicyRegistry policyRegistry = new CapabilityResiliencePolicyRegistry(
                properties,
                capabilityRegistry
        );
        VirtualTimeScheduler timer = VirtualTimeScheduler.create();
        AgentRuntimeCapabilityResilienceMiddleware middleware = new AgentRuntimeCapabilityResilienceMiddleware(
                policyRegistry,
                Clock.fixed(Instant.EPOCH, ZoneOffset.UTC),
                new SimpleMeterRegistry(),
                timer
        );
        AgentRuntimeDecision decision = AgentRuntimeDecision.callAgent("typed-read", Map.of(), "test");

        StepVerifier.withVirtualTime(
                        () -> middleware.aroundCapabilityCall(
                                decision,
                                null,
                                null,
                                () -> capabilityRegistry.execute(decision, null, null).orElseThrow()
                        ),
                        () -> timer,
                        1
                )
                .thenAwait(Duration.ofMillis(20))
                .expectNextMatches(observation -> observation.status() == AgentRuntimeObservation.Status.SUCCESS
                        && Integer.valueOf(3).equals(observation.details().get("resilienceAttempts")))
                .verifyComplete();

        assertThat(calls).hasValue(3);
    }

    @Test
    void writeDoesNotRetryWithoutExplicitKeyButDoesWithKeyAndPolicy() {
        CapabilityResilienceProperties properties = new CapabilityResilienceProperties();
        CapabilityResilienceProperties.Policy write = properties.getBindings().get("call-agent");
        write.setMaxAttempts(3);
        write.setRetryDelay(Duration.ofMillis(10));
        write.setMaxRetryDelay(Duration.ofMillis(10));
        write.setRateLimit(100);
        VirtualTimeScheduler timer = VirtualTimeScheduler.create();
        AgentRuntimeCapabilityResilienceMiddleware middleware = middleware(
                properties,
                Clock.fixed(Instant.EPOCH, ZoneOffset.UTC),
                new SimpleMeterRegistry(),
                timer
        );

        AtomicInteger unsafeCalls = new AtomicInteger();
        AgentRuntimeObservation guarded = middleware.aroundCapabilityCall(
                AgentRuntimeDecision.callAgent("writer", Map.of(), "test"),
                null,
                null,
                () -> Mono.fromSupplier(() -> {
                    unsafeCalls.incrementAndGet();
                    return retryableFailure();
                })
        ).block();

        assertThat(unsafeCalls).hasValue(1);
        assertThat(guarded).isNotNull();
        assertThat(guarded.details())
                .containsEntry("resilienceAttempts", 1)
                .containsEntry("resilienceWriteRetrySuppressed", true);

        AtomicInteger safeCalls = new AtomicInteger();
        AgentRuntimeDecision idempotentWrite = AgentRuntimeDecision.callAgent(
                "writer",
                Map.of("idempotencyKey", "qa-run-42/write-1"),
                "test"
        );
        StepVerifier.withVirtualTime(
                        () -> middleware.aroundCapabilityCall(
                                idempotentWrite,
                                null,
                                null,
                                () -> Mono.defer(() -> safeCalls.incrementAndGet() < 3
                                        ? Mono.error(new IOException("temporary dependency failure"))
                                        : Mono.just(success()))
                        ),
                        () -> timer,
                        1
                )
                .thenAwait(Duration.ofMillis(20))
                .expectNextMatches(observation -> observation.status() == AgentRuntimeObservation.Status.SUCCESS
                        && Integer.valueOf(3).equals(observation.details().get("resilienceAttempts")))
                .verifyComplete();

        assertThat(safeCalls).hasValue(3);
    }

    @Test
    void timeoutIsNonBlockingBoundedAndSafe() {
        CapabilityResilienceProperties properties = new CapabilityResilienceProperties();
        CapabilityResilienceProperties.Policy read = properties.getBindings().get("session-search");
        read.setTimeout(Duration.ofMillis(100));
        read.setMaxAttempts(1);
        read.setRetryDelay(Duration.ofMillis(10));
        read.setMaxRetryDelay(Duration.ofMillis(10));
        VirtualTimeScheduler timer = VirtualTimeScheduler.create();
        AgentRuntimeCapabilityResilienceMiddleware middleware = middleware(
                properties,
                Clock.fixed(Instant.EPOCH, ZoneOffset.UTC),
                new SimpleMeterRegistry(),
                timer
        );

        StepVerifier.withVirtualTime(
                        () -> middleware.aroundCapabilityCall(
                                AgentRuntimeDecision.sessionSearch(Map.of(), "test"),
                                null,
                                null,
                                Mono::never
                        ),
                        () -> timer,
                        1
                )
                .thenAwait(Duration.ofMillis(100))
                .assertNext(observation -> assertThat(observation.details())
                        .containsEntry("failureCode", "CAPABILITY_TIMEOUT")
                        .containsEntry("resilienceAttempts", 1))
                .verifyComplete();
    }

    @Test
    void bulkheadRejectsExcessWorkAndReleasesPermitOnCancellation() {
        CapabilityResilienceProperties properties = new CapabilityResilienceProperties();
        properties.getBindings().get("session-search").setMaxConcurrentCalls(1);
        AgentRuntimeCapabilityResilienceMiddleware middleware = middleware(
                properties,
                Clock.fixed(Instant.EPOCH, ZoneOffset.UTC),
                new SimpleMeterRegistry(),
                VirtualTimeScheduler.create()
        );
        AgentRuntimeDecision decision = AgentRuntimeDecision.sessionSearch(Map.of(), "test");

        Disposable first = middleware.aroundCapabilityCall(decision, null, null, Mono::never).subscribe();
        assertThat(middleware.inFlight("session-search")).isEqualTo(1);

        AgentRuntimeObservation rejected = middleware.aroundCapabilityCall(
                decision, null, null, () -> Mono.just(success())).block();
        assertThat(rejected).isNotNull();
        assertThat(rejected.details()).containsEntry("failureCode", "CAPABILITY_BULKHEAD_FULL");

        first.dispose();
        assertThat(middleware.inFlight("session-search")).isZero();
        assertThat(middleware.aroundCapabilityCall(
                decision, null, null, () -> Mono.just(success())).block())
                .extracting(AgentRuntimeObservation::status)
                .isEqualTo(AgentRuntimeObservation.Status.SUCCESS);
    }

    @Test
    void fixedWindowRateLimitUsesInjectedClock() {
        CapabilityResilienceProperties properties = new CapabilityResilienceProperties();
        CapabilityResilienceProperties.Policy read = properties.getBindings().get("session-search");
        read.setRateLimit(1);
        read.setRateWindow(Duration.ofSeconds(1));
        read.setMaxAttempts(1);
        MutableClock clock = new MutableClock(Instant.EPOCH);
        AgentRuntimeCapabilityResilienceMiddleware middleware = middleware(
                properties,
                clock,
                new SimpleMeterRegistry(),
                VirtualTimeScheduler.create()
        );
        AgentRuntimeDecision decision = AgentRuntimeDecision.sessionSearch(Map.of(), "test");

        assertThat(middleware.aroundCapabilityCall(
                decision, null, null, () -> Mono.just(success())).block())
                .extracting(AgentRuntimeObservation::status)
                .isEqualTo(AgentRuntimeObservation.Status.SUCCESS);
        AgentRuntimeObservation limited = middleware.aroundCapabilityCall(
                decision, null, null, () -> Mono.just(success())).block();
        assertThat(limited).isNotNull();
        assertThat(limited.details()).containsEntry("failureCode", "CAPABILITY_RATE_LIMITED");

        clock.advance(Duration.ofSeconds(1));
        assertThat(middleware.aroundCapabilityCall(
                decision, null, null, () -> Mono.just(success())).block())
                .extracting(AgentRuntimeObservation::status)
                .isEqualTo(AgentRuntimeObservation.Status.SUCCESS);
    }

    @Test
    void resilienceIsInnermostSoLogicalCallMiddlewareRunsOnceAcrossRetries() {
        CapabilityResilienceProperties properties = new CapabilityResilienceProperties();
        CapabilityResilienceProperties.Policy read = properties.getBindings().get("session-search");
        read.setMaxAttempts(2);
        read.setRetryDelay(Duration.ofMillis(10));
        read.setMaxRetryDelay(Duration.ofMillis(10));
        VirtualTimeScheduler timer = VirtualTimeScheduler.create();
        AgentRuntimeCapabilityResilienceMiddleware resilience = middleware(
                properties,
                Clock.fixed(Instant.EPOCH, ZoneOffset.UTC),
                new SimpleMeterRegistry(),
                timer
        );
        List<String> order = new ArrayList<>();
        AtomicInteger calls = new AtomicInteger();
        AgentRuntimeDecision decision = AgentRuntimeDecision.sessionSearch(Map.of(), "test");

        Mono<AgentRuntimeObservation> logicalCall = Mono.defer(() -> {
            order.add("audit-before");
            return resilience.aroundCapabilityCall(
                    decision,
                    null,
                    null,
                    () -> Mono.defer(() -> {
                        int current = calls.incrementAndGet();
                        order.add("execute-" + current);
                        return current == 1
                                ? Mono.error(new IOException("temporary"))
                                : Mono.just(success());
                    })
            ).doOnSuccess(ignored -> order.add("audit-after"));
        });

        StepVerifier.withVirtualTime(() -> logicalCall, () -> timer, 1)
                .thenAwait(Duration.ofMillis(10))
                .expectNextMatches(observation -> observation.status() == AgentRuntimeObservation.Status.SUCCESS)
                .verifyComplete();

        assertThat(order).containsExactly("audit-before", "execute-1", "execute-2", "audit-after");
        assertThat(resilience.getOrder()).isEqualTo(AgentRuntimeCapabilityResilienceMiddleware.ORDER);
    }

    @Test
    void metricTagsUseOnlyBoundedPolicyAndFixedOutcomeDimensions() {
        CapabilityResilienceProperties properties = new CapabilityResilienceProperties();
        SimpleMeterRegistry meters = new SimpleMeterRegistry();
        CapabilityResiliencePolicyRegistry registry = registry(properties);
        AgentRuntimeCapabilityResilienceMiddleware middleware = new AgentRuntimeCapabilityResilienceMiddleware(
                registry,
                Clock.fixed(Instant.EPOCH, ZoneOffset.UTC),
                meters,
                VirtualTimeScheduler.create()
        );
        middleware.aroundCapabilityCall(
                AgentRuntimeDecision.sessionSearch(Map.of(), "test"),
                null,
                null,
                () -> Mono.just(success())
        ).block();

        Set<String> allowedTagKeys = Set.of("policy", "outcome", "cause", "kind");
        meters.getMeters().forEach(meter -> {
            assertThat(meter.getId().getTags())
                    .allSatisfy(tag -> assertThat(allowedTagKeys).contains(tag.getKey()));
            String policy = meter.getId().getTag("policy");
            if (policy != null) {
                assertThat(registry.policyIds()).contains(policy);
                assertThat(policy).doesNotContain("runtime-target", "sessionId", "taskId");
            }
        });
    }

    private AgentRuntimeCapabilityResilienceMiddleware middleware(
            CapabilityResilienceProperties properties,
            Clock clock,
            MeterRegistry meters,
            VirtualTimeScheduler timer
    ) {
        return new AgentRuntimeCapabilityResilienceMiddleware(registry(properties), clock, meters, timer);
    }

    private CapabilityResiliencePolicyRegistry registry(CapabilityResilienceProperties properties) {
        return new CapabilityResiliencePolicyRegistry(
                properties,
                new AgentRuntimeCapabilityRegistry(List.of())
        );
    }

    private static AgentRuntimeObservation success() {
        return new AgentRuntimeObservation(
                "SESSION_SEARCH",
                AgentRuntimeObservation.Status.SUCCESS,
                "ok",
                Map.of()
        );
    }

    private static AgentRuntimeObservation retryableFailure() {
        return new AgentRuntimeObservation(
                "SESSION_SEARCH",
                AgentRuntimeObservation.Status.FAILURE,
                "temporary failure",
                Map.of("failureCode", "DEPENDENCY_TRANSIENT", "retryable", true)
        );
    }

    private static TypedAgentRuntimeCapability<String, String> typedReadCapability(AtomicInteger calls) {
        AgentCapability capability = new AgentCapability(
                "typed-read",
                AgentCapabilityType.TOOL_AGENT,
                "Typed read",
                CapabilityProfile.AGENT,
                true,
                false,
                false,
                null,
                Map.of(),
                List.of("read")
        );
        AgentRuntimeCapabilityDefinition definition = new AgentRuntimeCapabilityDefinition(
                capability,
                Set.of(AgentRuntimeDecisionType.CALL_AGENT),
                null
        );
        return new TypedAgentRuntimeCapability<>(
                definition,
                context -> "input",
                (input, context) -> AgentRuntimeCapabilityPolicyDecision.allow(),
                (input, context) -> Mono.defer(() -> calls.incrementAndGet() < 3
                        ? Mono.error(new IOException("temporary typed read failure"))
                        : Mono.just("ok")),
                (output, context) -> new AgentRuntimeObservation(
                        "typed-read",
                        AgentRuntimeObservation.Status.SUCCESS,
                        output,
                        Map.of()
                )
        );
    }

    private static final class MutableClock extends Clock {
        private Instant instant;

        private MutableClock(Instant instant) {
            this.instant = instant;
        }

        private void advance(Duration duration) {
            instant = instant.plus(duration);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return instant;
        }
    }
}
