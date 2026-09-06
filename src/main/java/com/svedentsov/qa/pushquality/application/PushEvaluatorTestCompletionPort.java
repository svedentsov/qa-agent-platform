package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushEvaluatorResultContracts.EvaluatorResultEnvelope;
import reactor.core.publisher.Mono;

/** Fenced atomic result/item/run projection. Provider accounting stays in the common attempt runtime. */
public interface PushEvaluatorTestCompletionPort {
    Mono<PushEvaluatorTestRunPort.Snapshot> complete(PushEvaluatorTestWorkPort.Lease lease,
        PushEvaluatorTestRunPort.SelectedItem item,EvaluatorResultEnvelope result,String failureCode);
    Mono<PushEvaluatorTestRunPort.Snapshot> failRemaining(PushEvaluatorTestWorkPort.Lease lease,String failureCode);
    Mono<PushEvaluatorTestRunPort.Snapshot> reconcile(PushEvaluatorTestWorkPort.Lease lease);
}
