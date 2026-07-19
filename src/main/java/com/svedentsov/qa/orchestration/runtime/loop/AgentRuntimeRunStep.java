package com.svedentsov.qa.orchestration.runtime.loop;

import com.svedentsov.qa.orchestration.config.AgentWorkflowProperties;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeCorrelationIds;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeDeadline;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeDeadlineExceededException;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeResult;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/** Fresh-run lifecycle: durable begin, shared iteration path and fail-closed terminal commit. */
@Component
class AgentRuntimeRunStep {
    private final AgentRuntimeIterationStep iterationStep;
    private final AgentRuntimeRunJournal journal;
    private final AgentRuntimeCompletionStep completionStep;
    private final AgentRuntimeLoopTraceSupport traceSupport;
    private final AgentRuntimeDeadlineGuard deadlineGuard;
    private final AgentWorkflowProperties properties;

    AgentRuntimeRunStep(
            AgentRuntimeIterationStep iterationStep,
            AgentRuntimeRunJournal journal,
            AgentRuntimeCompletionStep completionStep,
            AgentRuntimeLoopTraceSupport traceSupport,
            AgentRuntimeDeadlineGuard deadlineGuard,
            AgentWorkflowProperties properties
    ) {
        this.iterationStep = Objects.requireNonNull(iterationStep, "iterationStep");
        this.journal = Objects.requireNonNull(journal, "journal");
        this.completionStep = Objects.requireNonNull(completionStep, "completionStep");
        this.traceSupport = Objects.requireNonNull(traceSupport, "traceSupport");
        this.deadlineGuard = Objects.requireNonNull(deadlineGuard, "deadlineGuard");
        this.properties = Objects.requireNonNull(properties, "properties");
    }

    Mono<AgentRuntimeResult> execute(
            AgentRuntimeState state,
            UUID taskId,
            List<Map<String, Object>> trace
    ) {
        AgentRuntimeLoopCursor cursor = new AgentRuntimeLoopCursor(state, taskId, trace, 0);
        AgentRuntimeDeadline deadline = deadlineGuard.resolve(state, properties.getRuntimeMaxDurationSeconds());
        AgentRuntimeCorrelationIds correlation = traceSupport.correlation(state);
        Mono<AgentRuntimeResult> work = deadlineGuard.enforce(
                deadline,
                deadlineGuard.enforce(state, journal.begin(state), "transcript-start")
                        .flatMap(started -> iterationStep.continueFrom(cursor.advance(started, 0)))
                        .flatMap(result -> deadlineGuard.enforce(
                                state, journal.complete(correlation, result), "transcript-terminal")),
                "runtime-turn"
        );
        return work.onErrorResume(
                AgentRuntimeDeadlineExceededException.class,
                error -> completionStep.timeout(
                                cursor.progress().latest(), trace, correlation, deadline, error)
                        .flatMap(result -> journal.completeAfterDeadline(correlation, result))
        );
    }
}
