package com.svedentsov.qa.pushquality.worker;

import com.svedentsov.qa.pushquality.application.FencedLeaseRunner.FenceStatus;
import com.svedentsov.qa.pushquality.application.PushEvaluatorTestRunProcessor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;

/** Disabled until diagnostic launch/quota/rollout gates are explicitly enabled. */
@Component
@ConditionalOnProperty(prefix="app.pushquality.evaluator-test-run-worker",name="enabled",havingValue="true",matchIfMissing=false)
public final class PushEvaluatorTestRunWorker {
    private static final Logger LOGGER=LoggerFactory.getLogger(PushEvaluatorTestRunWorker.class);
    private final PushEvaluatorTestRunProcessor processor;
    private final AtomicBoolean polling=new AtomicBoolean();
    public PushEvaluatorTestRunWorker(PushEvaluatorTestRunProcessor processor) { this.processor=Objects.requireNonNull(processor); }

    @Scheduled(fixedDelayString="${app.pushquality.evaluator-test-run-worker.poll-delay:PT2S}",initialDelayString="${app.pushquality.evaluator-test-run-worker.initial-delay:PT5S}")
    Mono<Void> poll() {
        return Mono.defer(()->{
            if (!polling.compareAndSet(false,true)) return Mono.empty();
            return processor.processNext().doOnNext(outcome->{
                if (outcome.status()==FenceStatus.FAILED) LOGGER.warn("Diagnostic worker stopped before completion; durable recovery is pending");
            }).onErrorResume(ignored->{
                LOGGER.warn("Diagnostic worker could not claim or release work; durable recovery is pending");
                return Mono.empty();
            }).doFinally(ignored->polling.set(false)).then();
        });
    }
}
