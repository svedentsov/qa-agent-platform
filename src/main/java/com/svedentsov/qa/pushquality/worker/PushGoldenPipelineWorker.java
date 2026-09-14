package com.svedentsov.qa.pushquality.worker;

import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenNativeWorkerProcessor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;
import java.util.concurrent.atomic.AtomicBoolean;

/** Spring owns lifecycle/cancellation. The database, not this local poll guard, owns execution. */
@Component
public final class PushGoldenPipelineWorker {
    private static final Logger LOG=LoggerFactory.getLogger(PushGoldenPipelineWorker.class);
    private final PushGoldenNativeWorkerProcessor processor;
    private final AtomicBoolean polling=new AtomicBoolean();
    public PushGoldenPipelineWorker(PushGoldenNativeWorkerProcessor processor) { this.processor=processor; }
    @Scheduled(fixedDelayString="${app.pushquality.golden-pipeline-worker.poll-delay:PT2S}",
        initialDelayString="${app.pushquality.golden-pipeline-worker.initial-delay:PT5S}")
    Mono<Void> poll() {
        return Mono.defer(() -> {
            if (!polling.compareAndSet(false,true)) return Mono.empty();
            return processor.processNext().onErrorResume(error -> {
                // Never log request/response values or arbitrary exception messages.
                LOG.warn("GOLDEN_NATIVE_WORKER_POLL_FAILED type={}",error.getClass().getSimpleName());
                return Mono.just(false);
            }).doFinally(ignored -> polling.set(false)).then();
        });
    }
}
