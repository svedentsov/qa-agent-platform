package com.svedentsov.qa.orchestration.stream;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.netty.channel.AbortedException;

import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Disabled-by-default, one-shot transport fault used by real-backend recovery tests.
 *
 * <p>The fault is configured only through trusted server startup properties. Request text,
 * headers and user payloads cannot arm it. On the first eligible response the body is never
 * subscribed, so no business event or heartbeat is emitted; the already-started durable command
 * continues independently and a retry can replay it with the same client turn id.</p>
 */
@Component
public final class AssistantStreamFaultInjector {

    private final AtomicBoolean disconnectBeforeFirstEvent;
    private final Duration disconnectDelay;

    public AssistantStreamFaultInjector(
            @Value("${app.testing.assistant-stream.disconnect-before-first-event:false}")
            boolean disconnectBeforeFirstEvent,
            @Value("${app.testing.assistant-stream.disconnect-delay:PT1S}")
            Duration disconnectDelay
    ) {
        this.disconnectBeforeFirstEvent = new AtomicBoolean(disconnectBeforeFirstEvent);
        this.disconnectDelay = requireDelay(disconnectDelay);
    }

    public <T> Flux<T> beforeFirstEvent(Flux<T> normalBody) {
        Flux<T> source = Objects.requireNonNull(normalBody, "normalBody");
        return Flux.defer(() -> {
            if (!disconnectBeforeFirstEvent.compareAndSet(true, false)) {
                return source;
            }
            return Mono.delay(disconnectDelay)
                    .thenMany(Flux.error(AbortedException.beforeSend()));
        });
    }

    private Duration requireDelay(Duration value) {
        Duration delay = Objects.requireNonNull(value, "disconnectDelay");
        if (delay.isNegative() || delay.isZero() || delay.compareTo(Duration.ofSeconds(30)) > 0) {
            throw new IllegalArgumentException(
                    "assistant stream test disconnect delay must be between 1ms and 30s"
            );
        }
        return delay;
    }
}
