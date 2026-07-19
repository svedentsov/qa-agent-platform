package com.svedentsov.qa.orchestration.runtime.loop;

import com.svedentsov.qa.orchestration.config.AgentWorkflowProperties;
import com.svedentsov.qa.orchestration.determinism.OrchestrationIdSource;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeCorrelationIds;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeTraceEvent;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionType;
import com.svedentsov.qa.orchestration.runtime.planning.AgentRuntimePlanner;
import com.svedentsov.qa.orchestration.runtime.planning.AgentRuntimePlannerRepairException;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Objects;
import java.util.UUID;

/** Resolves one planner decision without executing it or completing the turn. */
@Component
class AgentRuntimeDecisionStep {
    private static final String TOOL_CALL_NAMESPACE = "agent-runtime-tool-call";

    private final AgentRuntimePlanner planner;
    private final OrderedAgentRuntimeDecisionPolicy decisionPolicy;
    private final AgentRuntimeTranscriptSanitizer transcriptSanitizer;
    private final AgentRuntimeLoopTraceSupport traceSupport;
    private final AgentRuntimeDeadlineGuard deadlineGuard;
    private final AgentRuntimeEvidenceStep evidenceStep;
    private final AgentWorkflowProperties properties;
    private final OrchestrationIdSource idSource;

    AgentRuntimeDecisionStep(
            AgentRuntimePlanner planner,
            OrderedAgentRuntimeDecisionPolicy decisionPolicy,
            AgentRuntimeTranscriptSanitizer transcriptSanitizer,
            AgentRuntimeLoopTraceSupport traceSupport,
            AgentRuntimeDeadlineGuard deadlineGuard,
            AgentRuntimeEvidenceStep evidenceStep,
            AgentWorkflowProperties properties,
            OrchestrationIdSource idSource
    ) {
        this.planner = Objects.requireNonNull(planner, "planner");
        this.decisionPolicy = Objects.requireNonNull(decisionPolicy, "decisionPolicy");
        this.transcriptSanitizer = Objects.requireNonNull(transcriptSanitizer, "transcriptSanitizer");
        this.traceSupport = Objects.requireNonNull(traceSupport, "traceSupport");
        this.deadlineGuard = Objects.requireNonNull(deadlineGuard, "deadlineGuard");
        this.evidenceStep = Objects.requireNonNull(evidenceStep, "evidenceStep");
        this.properties = Objects.requireNonNull(properties, "properties");
        this.idSource = Objects.requireNonNull(idSource, "idSource");
    }

    Mono<Resolution> decide(AgentRuntimeLoopCursor cursor) {
        AgentRuntimeTranscriptSanitizer.SanitizationResult sanitization =
                transcriptSanitizer.sanitize(cursor.state());
        AgentRuntimeState plannerState = sanitization.state();
        if (sanitization.repaired()) {
            traceSupport.addTrace(
                    cursor.trace(),
                    AgentRuntimeTraceEvent.RUNTIME_TRANSCRIPT_REPAIRED,
                    "Агентский режим восстановил историю наблюдений, видимую провайдеру, перед вызовом планировщика.",
                    traceSupport.withBudgetDetails(
                            cursor.trace(), sanitization.traceDetails(), plannerState, cursor.agentCalls())
            );
        }

        Mono<PlannerOutcome> selected = deadlineGuard.enforce(
                        plannerState,
                        evidenceStep.sourceCompletionDecision(plannerState),
                        "source-completion-evidence"
                )
                .flatMap(sourceCompletion -> sourceCompletion
                        .map(decision -> Mono.just(PlannerOutcome.selected(decision)))
                        .orElseGet(() -> decisionPolicy.prePlannerDecision(plannerState)
                                .map(decision -> Mono.just(PlannerOutcome.selected(decision)))
                                .orElseGet(() -> deadlineGuard.enforce(
                                        plannerState,
                                        Mono.defer(() -> planner.decide(plannerState)),
                                        "planner-decision"
                                ).map(PlannerOutcome::selected)
                                        .onErrorResume(AgentRuntimePlannerRepairException.class,
                                                error -> Mono.just(PlannerOutcome.repair(error))))));

        return selected.map(outcome -> {
            if (outcome.repair() != null) {
                return new Repair(outcome.repair());
            }
            AgentRuntimeDecision decision = decisionPolicy.enforce(outcome.decision(), plannerState);
            boolean willExecute = decision.type() != AgentRuntimeDecisionType.CONTROLLED_STOP
                    && decision.type() != AgentRuntimeDecisionType.FINAL_ANSWER
                    && !(AgentRuntimeLoopLimits.countsAsCapabilityCall(decision.type())
                    && cursor.agentCalls() >= AgentRuntimeLoopLimits.maxAgentCalls(plannerState, properties));
            AgentRuntimeCorrelationIds correlation = traceSupport.correlation(plannerState);
            if (willExecute && correlation != null) {
                correlation = nextToolCorrelation(correlation);
            }
            traceSupport.addTrace(
                    cursor.trace(),
                    AgentRuntimeTraceEvent.AGENT_RUNTIME_DECISION,
                    "Агентский режим выбрал следующее действие.",
                    traceSupport.withBudgetDetails(
                            cursor.trace(),
                            traceSupport.decisionDetails(decision, plannerState),
                            plannerState,
                            cursor.agentCalls(),
                            decision.providerUsage()),
                    correlation
            );
            return new Selected(plannerState, decision, correlation);
        });
    }

    private AgentRuntimeCorrelationIds nextToolCorrelation(AgentRuntimeCorrelationIds base) {
        IllegalArgumentException last = null;
        for (int attempt = 0; attempt < 16; attempt++) {
            UUID candidate = Objects.requireNonNull(idSource.next(TOOL_CALL_NAMESPACE), "toolCallId");
            try {
                return base.withToolCallId(new AgentRuntimeCorrelationIds.ToolCallId(candidate));
            } catch (IllegalArgumentException collision) {
                last = collision;
            }
        }
        throw new IllegalStateException("Unable to allocate a distinct runtime tool-call id.", last);
    }

    sealed interface Resolution permits Selected, Repair {
    }

    record Selected(
            AgentRuntimeState plannerState,
            AgentRuntimeDecision decision,
            AgentRuntimeCorrelationIds correlation
    ) implements Resolution {
    }

    record Repair(AgentRuntimePlannerRepairException error) implements Resolution {
    }

    private record PlannerOutcome(
            AgentRuntimeDecision decision,
            AgentRuntimePlannerRepairException repair
    ) {
        private PlannerOutcome {
            if ((decision == null) == (repair == null)) {
                throw new IllegalArgumentException("Planner outcome must contain exactly one value.");
            }
        }

        static PlannerOutcome selected(AgentRuntimeDecision decision) {
            return new PlannerOutcome(Objects.requireNonNull(decision, "decision"), null);
        }

        static PlannerOutcome repair(AgentRuntimePlannerRepairException repair) {
            return new PlannerOutcome(null, Objects.requireNonNull(repair, "repair"));
        }
    }
}
