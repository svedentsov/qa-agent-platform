package com.svedentsov.qa.pushquality.evaluatorquality.application;

import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import java.time.Duration;

/** Automatically resumes database-enrolled work. A completed annotation wave is never reported as a published dataset. */
@Service
public final class PushGoldenNativeWorkerProcessor {
    private static final org.slf4j.Logger LOG=org.slf4j.LoggerFactory.getLogger(PushGoldenNativeWorkerProcessor.class);
    private final PushGoldenNativeWorkerPort workers;
    private final PushGoldenPipelineStageStatePort stageStates;
    private final PushGoldenNativeStageWorkflow stages;
    private final String workerId;
    private final Duration leaseDuration;
    private final Duration heartbeat;

    @Autowired public PushGoldenNativeWorkerProcessor(PushGoldenNativeWorkerPort workers,PushGoldenPipelineStageStatePort stageStates,
        PushGoldenNativeStageWorkflow stages,PushGoldenWorkerIdentity identity) {
        this(workers,stageStates,stages,identity.value(),Duration.ofSeconds(90),Duration.ofSeconds(10));
    }
    public PushGoldenNativeWorkerProcessor(PushGoldenNativeWorkerPort workers,PushGoldenPipelineStageStatePort stageStates,
        PushGoldenNativeStageWorkflow stages,String workerId,Duration leaseDuration,Duration heartbeat) {
        if (heartbeat==null || heartbeat.isNegative() || heartbeat.isZero() || leaseDuration==null
            || heartbeat.multipliedBy(3).compareTo(leaseDuration)>=0) throw new IllegalArgumentException("Invalid native worker heartbeat");
        this.workers=workers; this.stageStates=java.util.Objects.requireNonNull(stageStates,"stageStates");
        this.stages=java.util.Objects.requireNonNull(stages,"stages"); this.workerId=workerId;
        this.leaseDuration=leaseDuration; this.heartbeat=heartbeat;
    }
    public Mono<Boolean> processNext() {
        return workers.reconcileTerminalParents().then(workers.claimNext(workerId,leaseDuration).flatMap(work -> {
            Mono<PushGoldenNativeStageWorkflow.Outcome> execution=workers.renewAndProject(work,leaseDuration)
                .then(reconcileStageLease(work))
                .then(stages.advance(work));
            Mono<PushGoldenNativeStageWorkflow.Outcome> renewal=Flux.interval(heartbeat)
                .onBackpressureLatest()
                .concatMap(tick -> workers.renewAndProject(work,leaseDuration).then(reconcileStageLease(work))).then(Mono.never());
            return Mono.firstWithSignal(execution,renewal)
                .flatMap(outcome -> outcome.terminalFailure()
                    ? workers.terminalizeStage(work,outcome.terminalStage(),outcome.failureCode())
                        .then(workers.finishNativeRun(work))
                    : workers.renewAndProject(work,leaseDuration).then(reconcileStageLease(work)).then(workers.defer(work,null,
                        outcome.waiting() ? Duration.ofSeconds(2):Duration.ZERO))
                        .then(workers.finishNativeRun(work)))
                .thenReturn(true).onErrorResume(error -> {
                    if (error instanceof PushQualityFailure failure && failure.code().equals("GOLDEN_INFERENCE_OWNER_FENCED"))
                        return Mono.just(false);
                    if (error instanceof PushQualityFailure failure && failure.code().equals("GOLDEN_NATIVE_CONTROL_RECOVERY_NOT_PROVEN"))
                        return workers.preserveControlFailure(work).thenReturn(true);
                    FailureDiagnostic diagnostic=diagnose(error);
                    // Deliberately omit exception messages, SQL, causes and model content.
                    LOG.error("Native Golden worker failure run={} dataset={} code={} type={} origin={} sqlState={}",
                        work.lease().runId(),work.goldenDatasetId(),diagnostic.code(),diagnostic.type(),diagnostic.origin(),diagnostic.sqlState());
                    return workers.defer(work,diagnostic.code(),Duration.ofSeconds(30))
                        // defer() may have made this dataset terminal. The same fenced owner
                        // can then close the parent once no dataset remains runnable.
                        .then(workers.finishNativeRun(work))
                        .thenReturn(false);
                });
        }).defaultIfEmpty(false));
    }

    /** Keeps an existing durable stage under the same logical operation after a fenced parent reclaim. */
    private Mono<Void> reconcileStageLease(PushGoldenNativeWorkerPort.Work work) {
        var lease=work.lease();
        return stageStates.heartbeat(lease,work.goldenDatasetId())
            .thenMany(stageStates.history(lease,work.goldenDatasetId())
                .filter(attempt -> attempt.state()==PushGoldenPipelineStageStatePort.State.IN_FLIGHT
                    && attempt.leaseUntil()!=null && !attempt.leaseUntil().isAfter(java.time.Instant.now()))
                .concatMap(attempt -> stageStates.reclaimExpired(lease,work.goldenDatasetId(),attempt.stage(),attempt.attempt())))
            .then();
    }

    record FailureDiagnostic(String code,String type,String origin,String sqlState) { }
    static FailureDiagnostic diagnose(Throwable error) {
        String origin="UNAVAILABLE",sqlState="UNAVAILABLE";
        Throwable deepest=error;
        for (int depth=0;deepest.getCause()!=null && deepest.getCause()!=deepest && depth<12;depth++) deepest=deepest.getCause();
        int inspected=0;
        for (Throwable current=error;current!=null && inspected++<12;current=current==current.getCause() ? null:current.getCause()) {
            if (current instanceof io.r2dbc.spi.R2dbcException database && database.getSqlState()!=null
                && database.getSqlState().matches("[A-Z0-9]{5}")) sqlState=database.getSqlState();
            if (origin.equals("UNAVAILABLE")) for (StackTraceElement frame:current.getStackTrace()) {
                if (frame.getClassName().startsWith("com.svedentsov.qa.pushquality.")) {
                    origin=frame.getClassName()+"."+frame.getMethodName()+":"+frame.getLineNumber(); break;
                }
            }
        }
        String type=deepest.getClass().getSimpleName();
        String machineType=type.replaceAll("([a-z])([A-Z])","$1_$2").toUpperCase(java.util.Locale.ROOT).replaceAll("[^A-Z0-9_]","_");
        if (machineType.isEmpty()) machineType="WORKER_FAILURE";
        if (machineType.length()>120) machineType=machineType.substring(0,120);
        return new FailureDiagnostic(error instanceof PushQualityFailure known ? known.code():"GOLDEN_NATIVE_"+machineType,
            type,origin,sqlState);
    }
}
