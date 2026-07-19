package com.svedentsov.qa.orchestration.runtime.loop;

import com.svedentsov.qa.orchestration.config.AgentWorkflowProperties;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeCorrelationIds;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeDeadline;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeDeadlineExceededException;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeObservation;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeResult;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import com.svedentsov.qa.orchestration.runtime.transcript.AgentRuntimeRecoverySnapshot;
import com.svedentsov.qa.orchestration.runtime.transcript.AgentRuntimeTranscriptException;
import com.svedentsov.qa.orchestration.runtime.transcript.AgentRuntimeTranscriptFailureCode;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/** Recovery classification and exact safe replay over the same execution step as a fresh turn. */
@Component
class AgentRuntimeRecoveryStep {
    private final AgentRuntimeIterationStep iterationStep;
    private final AgentRuntimeExecutionStep executionStep;
    private final AgentRuntimeRunJournal journal;
    private final AgentRuntimeCompletionStep completionStep;
    private final AgentRuntimeDeadlineGuard deadlineGuard;
    private final AgentWorkflowProperties properties;

    AgentRuntimeRecoveryStep(
            AgentRuntimeIterationStep iterationStep,
            AgentRuntimeExecutionStep executionStep,
            AgentRuntimeRunJournal journal,
            AgentRuntimeCompletionStep completionStep,
            AgentRuntimeDeadlineGuard deadlineGuard,
            AgentWorkflowProperties properties
    ) {
        this.iterationStep = Objects.requireNonNull(iterationStep, "iterationStep");
        this.executionStep = Objects.requireNonNull(executionStep, "executionStep");
        this.journal = Objects.requireNonNull(journal, "journal");
        this.completionStep = Objects.requireNonNull(completionStep, "completionStep");
        this.deadlineGuard = Objects.requireNonNull(deadlineGuard, "deadlineGuard");
        this.properties = Objects.requireNonNull(properties, "properties");
    }

    Mono<AgentRuntimeResult> execute(
            AgentRuntimeRecoverySnapshot recovery,
            UUID taskId,
            List<Map<String, Object>> trace
    ) {
        AgentRuntimeRecoverySnapshot snapshot = Objects.requireNonNull(recovery, "recovery");
        AgentRuntimeState state = snapshot.state();
        AgentRuntimeLoopCursor cursor = new AgentRuntimeLoopCursor(
                state, taskId, trace, snapshot.agentCallCount());
        AgentRuntimeCorrelationIds correlation = snapshot.run().correlation();
        AgentRuntimeDeadline deadline = deadlineGuard.resolve(state, properties.getRuntimeMaxDurationSeconds());

        Mono<AgentRuntimeResult> continuation = Mono.defer(() -> continuation(snapshot, cursor));
        Mono<AgentRuntimeResult> work = deadlineGuard.enforce(
                deadline,
                continuation.flatMap(result -> deadlineGuard.enforce(
                        state, journal.complete(correlation, result), "transcript-terminal")),
                "runtime-recovery"
        );
        return work.onErrorResume(
                AgentRuntimeDeadlineExceededException.class,
                error -> completionStep.timeout(
                                cursor.progress().latest(), trace, correlation, deadline, error)
                        .flatMap(result -> journal.completeAfterDeadline(correlation, result))
        );
    }

    private Mono<AgentRuntimeResult> continuation(
            AgentRuntimeRecoverySnapshot snapshot,
            AgentRuntimeLoopCursor cursor
    ) {
        AgentRuntimeState state = cursor.state();
        if (state.iteration() >= AgentRuntimeLoopLimits.maxIterations(state, properties)) {
            return completionStep.afterBudget(
                    state, cursor.trace(), "Лимит итераций агентского режима исчерпан.", cursor.agentCalls());
        }
        if (snapshot.hasPendingDecision()
                && AgentRuntimeLoopLimits.countsAsCapabilityCall(snapshot.pendingDecision().type())
                && cursor.agentCalls() >= AgentRuntimeLoopLimits.maxAgentCalls(state, properties)) {
            return completionStep.afterBudget(
                    state, cursor.trace(),
                    "Лимит вызовов возможностей агентского режима исчерпан.", cursor.agentCalls());
        }
        if (!snapshot.hasPendingDecision()) {
            return iterationStep.continueFrom(cursor);
        }
        if (snapshot.pendingActionSafety() == null
                || !snapshot.pendingActionSafety().automaticallyResumable()) {
            return Mono.error(new AgentRuntimeTranscriptException(
                    AgentRuntimeTranscriptFailureCode.RECOVERY_ACTION_REQUIRED,
                    "Pending side effect requires an explicit recovery decision."
            ));
        }
        AgentRuntimeCorrelationIds correlation = snapshot.run().correlation().withToolCallId(
                new AgentRuntimeCorrelationIds.ToolCallId(snapshot.pendingToolCallId()));
        return executionStep.execute(
                        cursor,
                        snapshot.pendingDecision(),
                        correlation,
                        AgentRuntimeExecutionStep.Origin.RECOVERY
                )
                .flatMap(outcome -> outcome.observation().status()
                        == AgentRuntimeObservation.Status.PENDING_APPROVAL
                        ? completionStep.pendingApproval(
                                outcome.state(), cursor.trace(), outcome.observation(), outcome.agentCalls())
                        : iterationStep.continueFrom(cursor.advance(outcome.state(), outcome.agentCalls())));
    }
}
