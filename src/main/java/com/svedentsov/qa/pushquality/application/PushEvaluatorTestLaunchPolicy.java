package com.svedentsov.qa.pushquality.application;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

/** Rollout control only, not a quota/usage authority and not permission to invoke a provider. */
@Component
public final class PushEvaluatorTestLaunchPolicy {
    private final boolean commandsEnabled;
    private final boolean workerEnabled;

    public PushEvaluatorTestLaunchPolicy(
        @Value("${app.pushquality.evaluator-test-run-api.commands-enabled:false}") boolean commandsEnabled,
        @Value("${app.pushquality.evaluator-test-run-worker.enabled:false}") boolean workerEnabled) {
        this.commandsEnabled=commandsEnabled; this.workerEnabled=workerEnabled;
    }

    public Mono<Void> requireLaunchEnabled() {
        return Mono.defer(()->{
            if (!commandsEnabled) return Mono.error(new PushQualityFailure(PushQualityFailure.FailureKind.SERVICE_UNAVAILABLE,"TEST_LAUNCH_DISABLED"));
            if (!workerEnabled) return Mono.error(new PushQualityFailure(PushQualityFailure.FailureKind.SERVICE_UNAVAILABLE,"TEST_WORKER_DISABLED"));
            return Mono.empty();
        });
    }
}
