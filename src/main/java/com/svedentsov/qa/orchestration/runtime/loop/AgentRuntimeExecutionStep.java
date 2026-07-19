package com.svedentsov.qa.orchestration.runtime.loop;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.orchestration.improvement.contract.ImprovementContractValues;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeCorrelationIds;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeDeadlineExceededException;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeObservation;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;
import com.svedentsov.qa.orchestration.runtime.execution.CapabilityExecutionEngine;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** One shared decision/checkpoint/execute/evidence/observation path for fresh and recovered turns. */
@Component
class AgentRuntimeExecutionStep {
    private final CapabilityExecutionEngine executionEngine;
    private final AgentRuntimeEvidenceStep evidenceStep;
    private final AgentRuntimeRunJournal journal;
    private final AgentRuntimeLoopTraceSupport traceSupport;
    private final AgentRuntimeDeadlineGuard deadlineGuard;

    AgentRuntimeExecutionStep(
            CapabilityExecutionEngine executionEngine,
            AgentRuntimeEvidenceStep evidenceStep,
            AgentRuntimeRunJournal journal,
            AgentRuntimeLoopTraceSupport traceSupport,
            AgentRuntimeDeadlineGuard deadlineGuard
    ) {
        this.executionEngine = Objects.requireNonNull(executionEngine, "executionEngine");
        this.evidenceStep = Objects.requireNonNull(evidenceStep, "evidenceStep");
        this.journal = Objects.requireNonNull(journal, "journal");
        this.traceSupport = Objects.requireNonNull(traceSupport, "traceSupport");
        this.deadlineGuard = Objects.requireNonNull(deadlineGuard, "deadlineGuard");
    }

    Mono<Outcome> execute(
            AgentRuntimeLoopCursor cursor,
            AgentRuntimeDecision decision,
            AgentRuntimeCorrelationIds correlation,
            Origin origin
    ) {
        Objects.requireNonNull(cursor, "cursor");
        Objects.requireNonNull(decision, "decision");
        Objects.requireNonNull(origin, "origin");
        AgentRuntimeState baseState = cursor.state();
        AgentRuntimeState executionState = evidenceStep.prepare(
                decision,
                withExecutionCorrelation(baseState, correlation),
                correlation
        );
        return deadlineGuard.enforce(
                        baseState,
                        journal.decision(correlation, decision, baseState.iteration()),
                        "transcript-decision"
                )
                .then(Mono.defer(() -> deadlineGuard.enforce(
                        executionState,
                        executionEngine.execute(decision, executionState, cursor.taskId())
                                .switchIfEmpty(Mono.fromSupplier(() -> executionFailure(
                                        decision, new IllegalStateException("Capability execution returned no observation."))))
                                .onErrorResume(error -> error instanceof AgentRuntimeDeadlineExceededException
                                        ? Mono.error(error)
                                        : Mono.just(executionFailure(decision, error))),
                        "capability-execution"
                )))
                .flatMap(observation -> deadlineGuard.enforce(
                        executionState,
                        evidenceStep.persist(
                                decision, executionState, observation, correlation, baseState.iteration()),
                        "evidence-persistence"
                ))
                .flatMap(observation -> {
                    int nextAgentCalls = observation.status() == AgentRuntimeObservation.Status.PENDING_APPROVAL
                            ? cursor.agentCalls()
                            : AgentRuntimeLoopLimits.countsAsCapabilityCall(decision.type())
                            ? cursor.agentCalls() + 1 : cursor.agentCalls();
                    return deadlineGuard.enforce(
                                    baseState,
                                    journal.observation(
                                            correlation, decision, observation,
                                            baseState.iteration(), nextAgentCalls),
                                    "transcript-observation"
                            )
                            .map(committed -> committedOutcome(
                                    cursor, baseState, committed, correlation, nextAgentCalls, origin));
                });
    }

    private Outcome committedOutcome(
            AgentRuntimeLoopCursor cursor,
            AgentRuntimeState baseState,
            AgentRuntimeObservation observation,
            AgentRuntimeCorrelationIds correlation,
            int nextAgentCalls,
            Origin origin
    ) {
        String message = origin == Origin.RECOVERY
                ? "Агентский режим восстановил точный незавершённый read-only вызов после перезапуска."
                : traceSupport.observationTraceMessage(observation);
        traceSupport.addTrace(
                cursor.trace(),
                traceSupport.observationEvent(observation),
                message,
                traceSupport.observationDetails(observation),
                correlation
        );
        AgentRuntimeState nextState = new AgentRuntimeState(
                baseState.request(),
                baseState.context(),
                baseState.catalog(),
                appendObservation(baseState.observations(), observation),
                baseState.iteration() + 1
        );
        cursor.progress().record(nextState);
        return new Outcome(nextState, nextAgentCalls, observation);
    }

    private AgentRuntimeState withExecutionCorrelation(
            AgentRuntimeState state,
            AgentRuntimeCorrelationIds correlation
    ) {
        if (state == null || state.context() == null || correlation == null) return state;
        Map<String, Object> payload = new LinkedHashMap<>(state.context().payload());
        payload.put(AgentRuntimeCorrelationIds.CONTEXT_KEY, correlation);
        AgentContext context = new AgentContext(
                state.context().sessionId(), state.context().traceId(), payload);
        return new AgentRuntimeState(
                state.request(), context, state.catalog(), state.observations(), state.iteration());
    }

    private AgentRuntimeObservation executionFailure(AgentRuntimeDecision decision, Throwable error) {
        String capability = decision.target() == null || decision.target().isBlank()
                ? decision.type().name() : decision.target();
        String category = ImprovementContractValues.safeErrorSummary(error);
        return new AgentRuntimeObservation(
                capability,
                AgentRuntimeObservation.Status.FAILURE,
                "Capability execution failed: " + category,
                Map.of("executionFailure", true, "errorType", category)
        );
    }

    private List<AgentRuntimeObservation> appendObservation(
            List<AgentRuntimeObservation> observations,
            AgentRuntimeObservation observation
    ) {
        List<AgentRuntimeObservation> result = new ArrayList<>(observations == null ? List.of() : observations);
        result.add(observation);
        return result;
    }

    enum Origin {
        FRESH,
        RECOVERY
    }

    record Outcome(
            AgentRuntimeState state,
            int agentCalls,
            AgentRuntimeObservation observation
    ) {
    }
}
