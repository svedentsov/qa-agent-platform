package com.svedentsov.qa.pushquality.worker;

import com.svedentsov.qa.pushquality.dataset.application.PushGoldenWorkingRevisionGateProcessor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;

@Component
@ConditionalOnProperty(
    prefix = "app.pushquality.golden-working-gate-worker",
    name = "enabled",
    havingValue = "true",
    matchIfMissing = true
)
public final class PushGoldenWorkingRevisionGateWorker {
    private static final Logger LOG = LoggerFactory.getLogger(
        PushGoldenWorkingRevisionGateWorker.class
    );
    private final PushGoldenWorkingRevisionGateProcessor processor;
    private final AtomicBoolean polling = new AtomicBoolean();

    public PushGoldenWorkingRevisionGateWorker(
        PushGoldenWorkingRevisionGateProcessor processor
    ) {
        this.processor = Objects.requireNonNull(processor, "processor");
    }

    @Scheduled(
        fixedDelayString = "${app.pushquality.golden-working-gate-worker.poll-delay:PT2S}",
        initialDelayString = "${app.pushquality.golden-working-gate-worker.initial-delay:PT5S}"
    )
    Mono<Void> poll() {
        return Mono.defer(() -> {
            if (!polling.compareAndSet(false, true)) return Mono.empty();
            return processor.processNext()
                .onErrorResume(error -> {
                    // Never log dataset values, model payloads or arbitrary messages.
                    LOG.warn(
                        "GOLDEN_WORKING_GATE_POLL_FAILED type={}",
                        error.getClass().getSimpleName()
                    );
                    return Mono.just(false);
                })
                .doFinally(ignored -> polling.set(false))
                .then();
        });
    }
}
