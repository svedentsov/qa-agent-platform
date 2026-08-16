package com.svedentsov.qa.pushquality.worker;

import com.svedentsov.qa.pushquality.dataset.application.PushDatasetTestRunProcessor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;

@Component
@ConditionalOnProperty(
    prefix = "app.pushquality.dataset-test-run-worker",
    name = "enabled",
    havingValue = "true",
    matchIfMissing = true
)
public final class PushDatasetTestRunWorker {

    private final PushDatasetTestRunProcessor processor;
    private final AtomicBoolean polling = new AtomicBoolean();

    public PushDatasetTestRunWorker(PushDatasetTestRunProcessor processor) {
        this.processor = Objects.requireNonNull(processor, "processor");
    }

    @Scheduled(
        fixedDelayString = "${app.pushquality.dataset-test-run-worker.poll-delay:PT2S}",
        initialDelayString = "${app.pushquality.dataset-test-run-worker.initial-delay:PT5S}"
    )
    Mono<Void> poll() {
        return Mono.defer(() -> {
            if (!polling.compareAndSet(false, true)) return Mono.empty();
            return processor.processNext()
                .onErrorResume(ignored -> Mono.empty())
                .doFinally(ignored -> polling.set(false))
                .then();
        });
    }
}
