package com.svedentsov.qa.orchestration.runtime.source.tool;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;

/** Disabled-by-default, one-shot barrier for exercising accept-to-retrieval ACL races. */
@Component
public final class SourceToolReadFaultInjector {

    private final AtomicBoolean delayBeforeFirstRead;
    private final Duration delay;

    public SourceToolReadFaultInjector(
            @Value("${app.testing.source-tool.delay-before-first-read:false}")
            boolean delayBeforeFirstRead,
            @Value("${app.testing.source-tool.read-delay:PT10S}")
            Duration delay
    ) {
        this.delayBeforeFirstRead = new AtomicBoolean(delayBeforeFirstRead);
        this.delay = requireDelay(delay);
    }

    public <T> Mono<T> beforeFirstRead(Supplier<Mono<T>> normalRead) {
        Supplier<Mono<T>> read = Objects.requireNonNull(normalRead, "normalRead");
        return Mono.defer(() -> delayBeforeFirstRead.compareAndSet(true, false)
                ? Mono.delay(delay).then(Mono.defer(read))
                : Mono.defer(read));
    }

    private Duration requireDelay(Duration value) {
        Duration candidate = Objects.requireNonNull(value, "readDelay");
        if (candidate.isNegative() || candidate.isZero() || candidate.compareTo(Duration.ofSeconds(30)) > 0) {
            throw new IllegalArgumentException("source tool test read delay must be between 1ms and 30s");
        }
        return candidate;
    }
}
