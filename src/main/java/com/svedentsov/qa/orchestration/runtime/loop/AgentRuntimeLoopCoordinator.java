package com.svedentsov.qa.orchestration.runtime.loop;

import com.svedentsov.qa.orchestration.loop.AgentRuntimeLoopPort;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeResult;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import com.svedentsov.qa.orchestration.runtime.transcript.AgentRuntimeRecoverySnapshot;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Thin inbound coordinator; protocol work is delegated to explicit fresh/recovery/completion steps. */
@Primary
@Service
public class AgentRuntimeLoopCoordinator implements AgentRuntimeLoopPort {
    private final AgentRuntimeRunStep runStep;
    private final AgentRuntimeRecoveryStep recoveryStep;
    private final AgentRuntimeCompletionStep completionStep;

    AgentRuntimeLoopCoordinator(
            AgentRuntimeRunStep runStep,
            AgentRuntimeRecoveryStep recoveryStep,
            AgentRuntimeCompletionStep completionStep
    ) {
        this.runStep = runStep;
        this.recoveryStep = recoveryStep;
        this.completionStep = completionStep;
    }

    @Override
    public Mono<AgentRuntimeResult> run(AgentRuntimeState initialState, UUID taskId,
                                        List<Map<String, Object>> trace) {
        return runStep.execute(initialState, taskId, trace)
                .flatMap(completionStep::verify)
                .switchIfEmpty(completionStep.verify(null));
    }

    @Override
    public Mono<AgentRuntimeResult> resume(AgentRuntimeRecoverySnapshot recovery, UUID taskId,
                                           List<Map<String, Object>> trace) {
        return recoveryStep.execute(recovery, taskId, trace)
                .flatMap(completionStep::verify)
                .switchIfEmpty(completionStep.verify(null));
    }
}
