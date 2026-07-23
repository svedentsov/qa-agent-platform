package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.agent.AgentContext;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;
import reactor.test.scheduler.VirtualTimeScheduler;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;

class AgentRuntimeDeadlineTest {

    @Test
    void injectedTimeSourceControlsDeadlineEnforcement() {
        Instant now = Instant.parse("2026-07-12T00:00:00Z");
        AgentRuntimeDeadline deadline = new AgentRuntimeDeadline(now.plusSeconds(30));

        StepVerifier.create(deadline.enforce(Mono.just("accepted"), "test", () -> now))
                .expectNext("accepted")
                .verifyComplete();
    }

    @Test
    void inheritedDeadlineCanOnlyNarrowConfiguredBudget() {
        Instant now = Instant.parse("2026-07-10T10:00:00Z");
        AgentContext shorter = new AgentRuntimeDeadline(now.plusSeconds(7)).attach(new AgentContext(Map.of()));
        AgentContext longer = new AgentRuntimeDeadline(now.plusSeconds(90)).attach(new AgentContext(Map.of()));

        assertThat(AgentRuntimeDeadline.resolve(shorter, 30, now).expiresAt())
                .isEqualTo(now.plusSeconds(7));
        assertThat(AgentRuntimeDeadline.resolve(longer, 30, now).expiresAt())
                .isEqualTo(now.plusSeconds(30));
    }

    @Test
    void contextUsesDurableIsoScalarAndRoundTripsWithoutFreshBudget() {
        Instant expiresAt = Instant.parse("2026-07-10T10:00:30Z");
        AgentContext context = new AgentRuntimeDeadline(expiresAt).attach(new AgentContext(Map.of("key", "value")));

        assertThat(context.payload().get(AgentRuntimeDeadline.CONTEXT_KEY))
                .isEqualTo("2026-07-10T10:00:30Z");
        assertThat(AgentRuntimeDeadline.from(context)).contains(new AgentRuntimeDeadline(expiresAt));
    }

    @Test
    void malformedInheritedDeadlineFailsClosedInsteadOfGrantingFreshBudget() {
        Instant now = Instant.parse("2026-07-10T10:00:00Z");
        AgentContext context = new AgentContext(Map.of(AgentRuntimeDeadline.CONTEXT_KEY, "not-an-instant"));

        AgentRuntimeDeadline resolved = AgentRuntimeDeadline.resolve(context, 120, now);

        assertThat(resolved.expiresAt()).isEqualTo(now);
        assertThat(resolved.expired(now)).isTrue();
    }

    @Test
    void expiredDeadlineFailsBeforeSubscribingToWork() {
        AtomicBoolean subscribed = new AtomicBoolean();
        AgentRuntimeDeadline deadline = new AgentRuntimeDeadline(Instant.now().minusSeconds(1));

        StepVerifier.create(deadline.enforce(
                        Mono.defer(() -> {
                            subscribed.set(true);
                            return Mono.just("late");
                        }),
                        "unit-stage"
                ))
                .expectErrorSatisfies(error -> {
                    assertThat(error).isInstanceOf(AgentRuntimeDeadlineExceededException.class);
                    assertThat(((AgentRuntimeDeadlineExceededException) error).stage())
                            .isEqualTo("unit-stage");
                })
                .verify();

        assertThat(subscribed).isFalse();
    }

    @Test
    void fluxSignalsDoNotResetTheAbsoluteDeadline() {
        Instant startedAt = Instant.parse("2026-07-20T00:00:00Z");

        StepVerifier.withVirtualTime(() -> {
                    VirtualTimeScheduler scheduler = VirtualTimeScheduler.get();
                    AgentRuntimeDeadline deadline = new AgentRuntimeDeadline(startedAt.plusMillis(100));
                    return deadline.enforce(
                            Flux.interval(Duration.ofMillis(30), scheduler),
                            "stream-stage",
                            () -> startedAt.plusMillis(scheduler.now(TimeUnit.MILLISECONDS))
                    );
                })
                .expectSubscription()
                .thenAwait(Duration.ofMillis(99))
                .expectNext(0L, 1L, 2L)
                .thenAwait(Duration.ofMillis(1))
                .expectErrorSatisfies(error ->
                        assertThat(error).isInstanceOf(AgentRuntimeDeadlineExceededException.class))
                .verify();
    }
}
