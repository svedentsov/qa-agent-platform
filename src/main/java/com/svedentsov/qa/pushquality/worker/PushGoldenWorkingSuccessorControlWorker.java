package com.svedentsov.qa.pushquality.worker;

import com.svedentsov.qa.pushquality.dataset.application.PushGoldenWorkingSuccessorControlProcessor;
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
    prefix = "app.pushquality.golden-working-control-worker",
    name = "enabled",
    havingValue = "true",
    matchIfMissing = true
)
public final class PushGoldenWorkingSuccessorControlWorker {
    private static final Logger LOG = LoggerFactory.getLogger(
        PushGoldenWorkingSuccessorControlWorker.class
    );
    private final PushGoldenWorkingSuccessorControlProcessor processor;
    private final AtomicBoolean polling = new AtomicBoolean();

    public PushGoldenWorkingSuccessorControlWorker(
        PushGoldenWorkingSuccessorControlProcessor processor
    ) {
        this.processor = Objects.requireNonNull(processor, "processor");
    }

    @Scheduled(
        fixedDelayString = "${app.pushquality.golden-working-control-worker.poll-delay:PT2S}",
        initialDelayString = "${app.pushquality.golden-working-control-worker.initial-delay:PT7S}"
    )
    Mono<Void> poll() {
        return Mono.defer(() -> {
            if (!polling.compareAndSet(false, true)) return Mono.empty();
            return processor.processNext()
                .onErrorResume(error -> {
                    LOG.warn(
                        "GOLDEN_WORKING_CONTROL_POLL_FAILED type={}",
                        error.getClass().getSimpleName()
                    );
                    return Mono.just(false);
                })
                .doFinally(ignored -> polling.set(false))
                .then();
        });
    }
}
