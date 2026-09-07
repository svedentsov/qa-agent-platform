package com.svedentsov.qa.pushquality.application;

import reactor.core.publisher.Mono;

/** Fenced metadata-only cancellation and late accounting; never grants input or provider access. */
public interface PushEvaluatorTestCancellationPort {
    Mono<PushEvaluatorTestRunPort.Snapshot> reconcile(PushEvaluatorTestWorkPort.Lease lease);
}
