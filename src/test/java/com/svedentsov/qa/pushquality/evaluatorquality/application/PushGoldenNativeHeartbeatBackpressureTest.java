package com.svedentsov.qa.pushquality.evaluatorquality.application;

import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class PushGoldenNativeHeartbeatBackpressureTest {
    @Test void slowRenewalDoesNotCancelTheCommittedResponseApplication() {
        var worker=mock(PushGoldenNativeWorkerPort.class);
        var stages=mock(PushGoldenNativeStageWorkflow.class);
        var work=new PushGoldenNativeWorkerPort.Work(new PushGoldenInferencePort.Lease(UUID.randomUUID(),UUID.randomUUID(),UUID.randomUUID(),
            "heartbeat-test",UUID.randomUUID(),1),UUID.randomUUID(),null);
        when(worker.reconcileTerminalParents()).thenReturn(Mono.empty());
        when(worker.claimNext(anyString(),any())).thenReturn(Mono.just(work));
        var renewals=new AtomicInteger();
        when(worker.renewAndProject(eq(work),any())).thenAnswer(ignored->Mono.defer(()->renewals.getAndIncrement()==1
            ? Mono.delay(Duration.ofSeconds(60)).then():Mono.empty()));
        when(stages.advance(work)).thenAnswer(ignored->Mono.delay(Duration.ofSeconds(45))
            .thenReturn(PushGoldenNativeStageWorkflow.Outcome.progressed()));
        when(worker.defer(eq(work),nullable(String.class),any())).thenReturn(Mono.empty());
        when(worker.finishNativeRun(work)).thenReturn(Mono.empty());
        var stageStates=mock(PushGoldenPipelineStageStatePort.class);
        when(stageStates.heartbeat(any(),any())).thenReturn(Mono.empty());
        when(stageStates.history(any(),any())).thenReturn(Flux.empty());
        var processor=new PushGoldenNativeWorkerProcessor(worker,stageStates,stages,"heartbeat-test",
            Duration.ofSeconds(90),Duration.ofSeconds(10));
        StepVerifier.withVirtualTime(processor::processNext).thenAwait(Duration.ofSeconds(46)).expectNext(true).verifyComplete();
        verify(worker,never()).defer(eq(work),notNull(),any());
        verify(stages).advance(work);
        verify(worker).finishNativeRun(work);
    }
}
