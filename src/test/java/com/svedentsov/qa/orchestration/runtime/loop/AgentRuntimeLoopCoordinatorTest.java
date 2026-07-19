package com.svedentsov.qa.orchestration.runtime.loop;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeResult;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeStatus;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import com.svedentsov.qa.orchestration.runtime.transcript.AgentRuntimeRecoverySnapshot;
import com.svedentsov.qa.orchestration.config.AgentWorkflowProperties;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.List;
import java.util.UUID;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AgentRuntimeLoopCoordinatorTest {

    @Test
    void freshAndRecoveryPathsUseSeparateStepsAndSameCompletionInvariant() {
        AgentRuntimeRunStep run = mock(AgentRuntimeRunStep.class);
        AgentRuntimeRecoveryStep recovery = mock(AgentRuntimeRecoveryStep.class);
        AgentRuntimeState state = mock(AgentRuntimeState.class);
        AgentRuntimeRecoverySnapshot snapshot = mock(AgentRuntimeRecoverySnapshot.class);
        UUID taskId = UUID.randomUUID();
        AgentRuntimeResult result = new AgentRuntimeResult(
                "done", false, List.of(), List.of(), AgentRuntimeStatus.COMPLETED,
                java.util.List.of());
        when(run.execute(state, taskId, List.of())).thenReturn(Mono.just(result));
        when(recovery.execute(snapshot, taskId, List.of())).thenReturn(Mono.just(result));
        AgentRuntimeLoopCoordinator coordinator = coordinator(run, recovery);

        StepVerifier.create(coordinator.run(state, taskId, List.of())).expectNext(result).verifyComplete();
        StepVerifier.create(coordinator.resume(snapshot, taskId, List.of())).expectNext(result).verifyComplete();

        verify(run).execute(state, taskId, List.of());
        verify(recovery).execute(snapshot, taskId, List.of());
    }

    @Test
    void missingTypedResultFailsClosed() {
        AgentRuntimeRunStep run = mock(AgentRuntimeRunStep.class);
        AgentRuntimeRecoveryStep recovery = mock(AgentRuntimeRecoveryStep.class);
        when(run.execute(null, null, List.of())).thenReturn(Mono.justOrEmpty(null));

        StepVerifier.create(coordinator(run, recovery).run(null, null, List.of()))
                .expectErrorMessage("runtime loop produced no typed result")
                .verify();
    }

    private AgentRuntimeLoopCoordinator coordinator(
            AgentRuntimeRunStep run,
            AgentRuntimeRecoveryStep recovery
    ) {
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        AgentRuntimeLoopTraceSupport traceSupport =
                new AgentRuntimeLoopTraceSupport(properties, () -> java.time.Instant.EPOCH);
        return new AgentRuntimeLoopCoordinator(
                run, recovery, new AgentRuntimeCompletionStep(traceSupport, properties));
    }
}
