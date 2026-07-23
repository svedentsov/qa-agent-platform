package com.svedentsov.qa.orchestration.runtime.source.tool;

import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SourceToolReadFaultInjectorTest {

    @Test
    void delaysExactlyOneReadAndSubscribesOnlyAfterTheBarrier() {
        SourceToolReadFaultInjector injector = new SourceToolReadFaultInjector(true, Duration.ofMillis(30));
        AtomicInteger subscriptions = new AtomicInteger();

        StepVerifier.withVirtualTime(() -> injector.beforeFirstRead(() -> Mono.fromSupplier(subscriptions::incrementAndGet)))
                .expectSubscription()
                .expectNoEvent(Duration.ofMillis(29))
                .thenAwait(Duration.ofMillis(1))
                .expectNext(1)
                .verifyComplete();

        StepVerifier.create(injector.beforeFirstRead(() -> Mono.fromSupplier(subscriptions::incrementAndGet)))
                .expectNext(2)
                .verifyComplete();
    }

    @Test
    void disabledBarrierPassesThrough() {
        SourceToolReadFaultInjector injector = new SourceToolReadFaultInjector(false, Duration.ofSeconds(1));

        StepVerifier.create(injector.beforeFirstRead(() -> Mono.just("read")))
                .expectNext("read")
                .verifyComplete();
    }

    @Test
    void rejectsUnboundedDelay() {
        assertThatThrownBy(() -> new SourceToolReadFaultInjector(true, Duration.ofSeconds(31)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("between 1ms and 30s");
    }
}
