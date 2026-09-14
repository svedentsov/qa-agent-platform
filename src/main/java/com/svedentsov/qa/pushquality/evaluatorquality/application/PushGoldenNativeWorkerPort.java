package com.svedentsov.qa.pushquality.evaluatorquality.application;

import reactor.core.publisher.Mono;
import java.time.Duration;
import java.util.UUID;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenInferencePort.Lease;

/** Server-owned scheduling; none of these ownership credentials is a browser command. */
public interface PushGoldenNativeWorkerPort {
    String TECHNICAL_FAILURE_EXHAUSTED_CODE = "GOLDEN_NATIVE_TECHNICAL_FAILURE_EXHAUSTED";

    record Work(Lease lease,UUID goldenDatasetId,UUID waveId) { }
    Mono<Void> reconcileTerminalParents();
    Mono<Work> claimNext(String workerId,Duration leaseDuration);
    Mono<Void> renewAndProject(Work work,Duration leaseDuration);
    Mono<Void> defer(Work work,String failureCode,Duration delay);
    /** Final, evidence-backed stage failure; it never retries or starts another worker path. */
    Mono<Void> terminalizeStage(Work work,PushGoldenPipelineStageStatePort.Stage stage,String failureCode);
    Mono<Void> finishNativeRun(Work work);
    Mono<Void> preserveControlFailure(Work work);
    Mono<Void> projectMaterialization(Work work,UUID candidateId);
}
