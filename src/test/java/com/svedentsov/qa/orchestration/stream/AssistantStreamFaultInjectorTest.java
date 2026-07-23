package com.svedentsov.qa.orchestration.stream;

import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;
import reactor.netty.channel.AbortedException;
import reactor.test.StepVerifier;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AssistantStreamFaultInjectorTest {

    @Test
    void armedInjectorDisconnectsExactlyOnceWithoutSubscribingTheFirstBody() {
        AssistantStreamFaultInjector injector = new AssistantStreamFaultInjector(
                true,
                Duration.ofMillis(1)
        );
        AtomicBoolean firstBodySubscribed = new AtomicBoolean();

        StepVerifier.create(injector.beforeFirstEvent(Flux.defer(() -> {
                    firstBodySubscribed.set(true);
                    return Flux.just("must-not-be-emitted");
                })))
                .expectError(AbortedException.class)
                .verify();

        org.assertj.core.api.Assertions.assertThat(firstBodySubscribed).isFalse();
        StepVerifier.create(injector.beforeFirstEvent(Flux.just("durable-replay")))
                .expectNext("durable-replay")
                .verifyComplete();
    }

    @Test
    void disabledInjectorAlwaysPassesThrough() {
        AssistantStreamFaultInjector injector = new AssistantStreamFaultInjector(
                false,
                Duration.ofSeconds(1)
        );

        StepVerifier.create(injector.beforeFirstEvent(Flux.just("normal")))
                .expectNext("normal")
                .verifyComplete();
    }

    @Test
    void rejectsUnboundedFaultDelay() {
        assertThatThrownBy(() -> new AssistantStreamFaultInjector(true, Duration.ofSeconds(31)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("between 1ms and 30s");
    }
}
