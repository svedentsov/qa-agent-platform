package com.svedentsov.qa.orchestration.runtime;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Collections;
import java.util.Set;

/**
 * Центральный реестр имен событий, которые агентская среда пишет в трассу сценария.
 */
public final class AgentRuntimeTraceEvent {

    public static final String ROUTE_DECIDED = "route_decided";

    public static final String WORKFLOW_CONTEXT_RETRIEVED = "workflow_context_retrieved";
    public static final String WORKFLOW_COMPLETED = "workflow_completed";
    public static final String WORKFLOW_FAILED = "workflow_failed";
    public static final String WORKFLOW_CANCELLED = "workflow_cancelled";

    public static final String AGENT_RUNTIME_STARTED = "agent_runtime_started";
    public static final String AGENT_RUNTIME_DECISION = "agent_runtime_decision";
    public static final String AGENT_RUNTIME_OBSERVATION = "agent_runtime_observation";
    public static final String APPROVAL_REQUIRED = "approval_required";
    public static final String AGENT_RUNTIME_FINAL_ANSWER = "agent_runtime_final_answer";
    public static final String AGENT_RUNTIME_FALLBACK = "agent_runtime_fallback";
    public static final String AGENT_RUNTIME_FAILED = "agent_runtime_failed";

    public static final String RUNTIME_PROMPT_CACHE_INVALIDATION_REFUSED = "runtime.prompt_cache_invalidation_refused";
    public static final String RUNTIME_TRANSCRIPT_REPAIRED = "runtime.transcript_repaired";
    public static final String RUNTIME_RECOVERABLE_CHECKPOINT = "runtime_recoverable_checkpoint";
    public static final String RUNTIME_CHECKPOINT_RESUMED = "runtime_checkpoint_resumed";
    public static final String RUNTIME_INTERRUPTED = "runtime.interrupted";
    public static final String RUNTIME_CANCELLED = "runtime.cancelled";
    public static final String RUNTIME_REJECTED = "runtime.rejected";
    public static final String RUNTIME_STATUS = "runtime.status";

    public static final String AGENT_CHILD_RUNTIME_STARTED = "agent_child_runtime_started";
    public static final String AGENT_CHILD_RUNTIME_RESULT = "agent_child_runtime_result";
    public static final String AGENT_CHILD_RUNTIME_FAILED = "agent_child_runtime_failed";
    public static final String AGENT_CHILD_RUNTIME_PENDING_APPROVAL = "agent_child_runtime_pending_approval";

    public static final String AGENT_RUNTIME_APPROVAL_RESULT_REENTERED = "agent_runtime_approval_result_reentered";
    public static final String AGENT_RUNTIME_APPROVAL_REJECTED_REENTERED = "agent_runtime_approval_rejected_reentered";
    public static final String AGENT_CHILD_APPROVAL_RESULT_REENTERED = "agent_child_approval_result_reentered";
    public static final String AGENT_CHILD_APPROVAL_REJECTED_REENTERED = "agent_child_approval_rejected_reentered";
    public static final String AGENT_BACKGROUND_CHILD_RESULT_REENTERED = "agent_background_child_result_reentered";
    public static final String AGENT_TASK_BOARD_RESULT_REENTERED = "agent_task_board_result_reentered";

    public static final String SCHEDULED_AGENT_RUNTIME_RESULT = "scheduled_agent_runtime_result";
    public static final String SCHEDULED_AGENT_RUNTIME_FALLBACK = "scheduled_agent_runtime_fallback";

    private static final Set<String> KNOWN_EVENTS = Collections.unmodifiableSet(new LinkedHashSet<>(List.of(
            ROUTE_DECIDED,
            WORKFLOW_CONTEXT_RETRIEVED,
            WORKFLOW_COMPLETED,
            WORKFLOW_FAILED,
            WORKFLOW_CANCELLED,
            AGENT_RUNTIME_STARTED,
            AGENT_RUNTIME_DECISION,
            AGENT_RUNTIME_OBSERVATION,
            APPROVAL_REQUIRED,
            AGENT_RUNTIME_FINAL_ANSWER,
            AGENT_RUNTIME_FALLBACK,
            AGENT_RUNTIME_FAILED,
            RUNTIME_PROMPT_CACHE_INVALIDATION_REFUSED,
            RUNTIME_TRANSCRIPT_REPAIRED,
            RUNTIME_RECOVERABLE_CHECKPOINT,
            RUNTIME_CHECKPOINT_RESUMED,
            RUNTIME_INTERRUPTED,
            RUNTIME_CANCELLED,
            RUNTIME_REJECTED,
            RUNTIME_STATUS,
            AGENT_CHILD_RUNTIME_STARTED,
            AGENT_CHILD_RUNTIME_RESULT,
            AGENT_CHILD_RUNTIME_FAILED,
            AGENT_CHILD_RUNTIME_PENDING_APPROVAL,
            AGENT_RUNTIME_APPROVAL_RESULT_REENTERED,
            AGENT_RUNTIME_APPROVAL_REJECTED_REENTERED,
            AGENT_CHILD_APPROVAL_RESULT_REENTERED,
            AGENT_CHILD_APPROVAL_REJECTED_REENTERED,
            AGENT_BACKGROUND_CHILD_RESULT_REENTERED,
            AGENT_TASK_BOARD_RESULT_REENTERED,
            SCHEDULED_AGENT_RUNTIME_RESULT,
            SCHEDULED_AGENT_RUNTIME_FALLBACK
    )));

    private AgentRuntimeTraceEvent() {
    }

    public static Set<String> knownEvents() {
        return KNOWN_EVENTS;
    }

    public static boolean isKnown(String event) {
        return event != null && KNOWN_EVENTS.contains(event);
    }

    public static boolean isTerminalControlEvent(String event) {
        return RUNTIME_REJECTED.equals(event)
                || RUNTIME_INTERRUPTED.equals(event)
                || RUNTIME_CANCELLED.equals(event);
    }

    public static String childRuntimeResultEvent(AgentRuntimeObservation observation) {
        if (observation != null && observation.status() == AgentRuntimeObservation.Status.FAILURE) {
            return AGENT_CHILD_RUNTIME_FAILED;
        }
        if (observation != null && observation.status() == AgentRuntimeObservation.Status.PENDING_APPROVAL) {
            return AGENT_CHILD_RUNTIME_PENDING_APPROVAL;
        }
        return AGENT_CHILD_RUNTIME_RESULT;
    }
}
