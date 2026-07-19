package com.svedentsov.qa.orchestration.runtime.loop;

import com.svedentsov.qa.orchestration.config.AgentWorkflowProperties;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeCorrelationIds;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeObservation;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeResult;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeTraceEvent;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionType;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeFinalAnswerArguments;
import com.svedentsov.qa.orchestration.runtime.evidence.AgentRuntimeGroundedFinalGate;
import com.svedentsov.qa.orchestration.runtime.planning.AgentRuntimePlannerRepairException;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/** Advances the runtime one typed decision at a time and delegates every terminal result. */
@Component
class AgentRuntimeIterationStep {
    private final AgentRuntimeDecisionStep decisionStep;
    private final AgentRuntimeExecutionStep executionStep;
    private final AgentRuntimeEvidenceStep evidenceStep;
    private final AgentRuntimeCompletionStep completionStep;
    private final AgentRuntimeControlCommandHandler controlHandler;
    private final AgentRuntimeRunJournal journal;
    private final AgentRuntimeLoopTraceSupport traceSupport;
    private final AgentRuntimeDeadlineGuard deadlineGuard;
    private final AgentWorkflowProperties properties;

    AgentRuntimeIterationStep(
            AgentRuntimeDecisionStep decisionStep,
            AgentRuntimeExecutionStep executionStep,
            AgentRuntimeEvidenceStep evidenceStep,
            AgentRuntimeCompletionStep completionStep,
            AgentRuntimeControlCommandHandler controlHandler,
            AgentRuntimeRunJournal journal,
            AgentRuntimeLoopTraceSupport traceSupport,
            AgentRuntimeDeadlineGuard deadlineGuard,
            AgentWorkflowProperties properties
    ) {
        this.decisionStep = Objects.requireNonNull(decisionStep, "decisionStep");
        this.executionStep = Objects.requireNonNull(executionStep, "executionStep");
        this.evidenceStep = Objects.requireNonNull(evidenceStep, "evidenceStep");
        this.completionStep = Objects.requireNonNull(completionStep, "completionStep");
        this.controlHandler = Objects.requireNonNull(controlHandler, "controlHandler");
        this.journal = Objects.requireNonNull(journal, "journal");
        this.traceSupport = Objects.requireNonNull(traceSupport, "traceSupport");
        this.deadlineGuard = Objects.requireNonNull(deadlineGuard, "deadlineGuard");
        this.properties = Objects.requireNonNull(properties, "properties");
    }

    Mono<AgentRuntimeResult> continueFrom(AgentRuntimeLoopCursor cursor) {
        AgentRuntimeState state = cursor.state();
        AgentRuntimeCompletionStep.TerminalObservation terminal = completionStep.terminalObservation(state);
        if (terminal != null) {
            if (!terminal.successful()) {
                return completionStep.terminalObservation(state, cursor.trace(), cursor.agentCalls(), terminal);
            }
            return evidenceStep.finalVerdict(state, List.of()).flatMap(verdict -> verdict.allowsCompletion()
                    ? completionStep.terminalObservation(state, cursor.trace(), cursor.agentCalls(), terminal)
                    : handleGroundedFinalBlocked(cursor, verdict));
        }
        if (state.iteration() >= AgentRuntimeLoopLimits.maxIterations(state, properties)) {
            return completionStep.afterBudget(
                    state, cursor.trace(), "Лимит итераций агентского режима исчерпан.", cursor.agentCalls());
        }

        AgentRuntimeControlCommandHandler.ControlHandlingResult control =
                controlHandler.handle(state, cursor.taskId(), cursor.trace());
        if (control.terminalControl() != null) {
            return completionStep.cancelled(
                    control.state(), cursor.trace(), cursor.agentCalls(),
                    control.terminalControl().command(), control.terminalControl().answer());
        }
        if (control.state() != state) {
            return continueFrom(cursor.advance(control.state(), cursor.agentCalls()));
        }

        return decisionStep.decide(cursor).flatMap(resolution -> {
            if (resolution instanceof AgentRuntimeDecisionStep.Repair repair) {
                return handlePlannerRepair(cursor, repair.error());
            }
            AgentRuntimeDecisionStep.Selected selected = (AgentRuntimeDecisionStep.Selected) resolution;
            AgentRuntimeState plannerState = selected.plannerState();
            AgentRuntimeDecision decision = selected.decision();
            AgentRuntimeLoopCursor plannerCursor = cursor.advance(plannerState, cursor.agentCalls());
            if (decision.type() == AgentRuntimeDecisionType.CONTROLLED_STOP) {
                return completionStep.controlledStop(
                        plannerState, cursor.trace(), cursor.agentCalls(), decision);
            }
            if (decision.type() == AgentRuntimeDecisionType.FINAL_ANSWER) {
                return handleFinalAnswer(plannerCursor, decision);
            }
            if (AgentRuntimeLoopLimits.countsAsCapabilityCall(decision.type())
                    && cursor.agentCalls() >= AgentRuntimeLoopLimits.maxAgentCalls(plannerState, properties)) {
                return completionStep.afterBudget(
                        plannerState, cursor.trace(),
                        "Лимит вызовов возможностей агентского режима исчерпан.", cursor.agentCalls());
            }
            return executionStep.execute(
                            plannerCursor, decision, selected.correlation(), AgentRuntimeExecutionStep.Origin.FRESH)
                    .flatMap(outcome -> outcome.observation().status()
                            == AgentRuntimeObservation.Status.PENDING_APPROVAL
                            ? completionStep.pendingApproval(
                                    outcome.state(), cursor.trace(), outcome.observation(), outcome.agentCalls())
                            : continueFrom(cursor.advance(outcome.state(), outcome.agentCalls())));
        });
    }

    private Mono<AgentRuntimeResult> handleFinalAnswer(
            AgentRuntimeLoopCursor cursor,
            AgentRuntimeDecision decision
    ) {
        String answer = AgentRuntimeFinalAnswerArguments.answerOrEmptyFrom(decision);
        List<UUID> evidenceIds;
        try {
            evidenceIds = AgentRuntimeFinalAnswerArguments.usedEvidenceIdsFrom(decision);
        } catch (IllegalArgumentException invalidManifest) {
            return handleGroundedFinalBlocked(
                    cursor, AgentRuntimeGroundedFinalGate.Verdict.blocked("INVALID_USED_EVIDENCE_MANIFEST"));
        }
        if (completionStep.isPlannerRepairLeak(answer)) {
            return finishSuppressedPlannerRepair(cursor);
        }
        return evidenceStep.finalVerdict(cursor.state(), evidenceIds).flatMap(verdict -> verdict.allowsCompletion()
                ? completionStep.finalAnswer(
                        cursor.state(), cursor.trace(), cursor.agentCalls(), decision, answer, evidenceIds)
                : handleGroundedFinalBlocked(cursor, verdict));
    }

    private Mono<AgentRuntimeResult> handlePlannerRepair(
            AgentRuntimeLoopCursor cursor,
            AgentRuntimePlannerRepairException error
    ) {
        AgentRuntimeState state = cursor.state();
        AgentRuntimeObservation observation = error.observation();
        return deadlineGuard.enforce(
                        state,
                        journal.plannerFailure(
                                traceSupport.correlation(state), observation, state.iteration()),
                        "transcript-planner-failure"
                )
                .flatMap(committed -> {
                    traceSupport.addTrace(
                            cursor.trace(), AgentRuntimeTraceEvent.AGENT_RUNTIME_OBSERVATION,
                            "Агентский режим зафиксировал наблюдение для восстановления планировщика.",
                            traceSupport.withBudgetDetails(
                                    cursor.trace(), traceSupport.observationDetails(committed),
                                    state, cursor.agentCalls()));
                    AgentRuntimeState next = append(state, committed);
                    AgentRuntimeLoopCursor nextCursor = cursor.advance(next, cursor.agentCalls());
                    return next.iteration() >= AgentRuntimeLoopLimits.maxIterations(next, properties)
                            ? finishSuppressedPlannerRepair(nextCursor)
                            : continueFrom(nextCursor);
                });
    }

    private Mono<AgentRuntimeResult> finishSuppressedPlannerRepair(AgentRuntimeLoopCursor cursor) {
        String observed = completionStep.lastSuccessfulObservationSummary(cursor.state());
        if (observed == null || observed.isBlank()) {
            return completionStep.plannerRepairFailure(
                    cursor.state(), cursor.trace(), cursor.agentCalls());
        }
        return evidenceStep.finalVerdict(cursor.state(), List.of()).flatMap(verdict -> verdict.allowsCompletion()
                ? completionStep.plannerRepairObservation(
                        cursor.state(), cursor.trace(), cursor.agentCalls(), observed)
                : completionStep.groundingFailure(
                        cursor.state(), cursor.trace(), cursor.agentCalls(), evidenceStep.reasonCode(verdict)));
    }

    private Mono<AgentRuntimeResult> handleGroundedFinalBlocked(
            AgentRuntimeLoopCursor cursor,
            AgentRuntimeGroundedFinalGate.Verdict verdict
    ) {
        AgentRuntimeState state = cursor.state();
        AgentRuntimeObservation blocked = evidenceStep.blockedObservation(verdict);
        String reason = evidenceStep.reasonCode(verdict);
        return deadlineGuard.enforce(
                        state,
                        journal.plannerFailure(
                                traceSupport.correlation(state), blocked, state.iteration()),
                        "transcript-grounded-final-repair"
                )
                .flatMap(committed -> {
                    traceSupport.addTrace(
                            cursor.trace(), AgentRuntimeTraceEvent.AGENT_RUNTIME_OBSERVATION,
                            "Grounded final gate rejected completion and requested evidence repair.",
                            traceSupport.withBudgetDetails(
                                    cursor.trace(), traceSupport.observationDetails(committed),
                                    state, cursor.agentCalls()));
                    AgentRuntimeState next = append(state, committed);
                    AgentRuntimeLoopCursor nextCursor = cursor.advance(next, cursor.agentCalls());
                    return next.iteration() >= AgentRuntimeLoopLimits.maxIterations(next, properties)
                            ? completionStep.groundingFailure(
                                    next, cursor.trace(), cursor.agentCalls(), reason)
                            : continueFrom(nextCursor);
                });
    }

    private AgentRuntimeState append(AgentRuntimeState state, AgentRuntimeObservation observation) {
        List<AgentRuntimeObservation> observations = new ArrayList<>(state.observations());
        observations.add(observation);
        return new AgentRuntimeState(
                state.request(), state.context(), state.catalog(), observations, state.iteration() + 1);
    }
}
