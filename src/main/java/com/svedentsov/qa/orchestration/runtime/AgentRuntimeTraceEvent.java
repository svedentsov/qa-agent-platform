package com.svedentsov.qa.orchestration.runtime;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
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
    public static final String AGENT_EXPERIENCE_MEMORY_RETRIEVED = "agent_experience_memory_retrieved";
    public static final String AGENT_RUNTIME_DECISION = "agent_runtime_decision";
    public static final String AGENT_RUNTIME_OBSERVATION = "agent_runtime_observation";
    public static final String APPROVAL_REQUIRED = "approval_required";
    public static final String AGENT_RUNTIME_FINAL_ANSWER = "agent_runtime_final_answer";
    public static final String AGENT_RUNTIME_FAILED = "agent_runtime_failed";

    public static final String RUNTIME_PROMPT_CACHE_INVALIDATION_REFUSED = "runtime.prompt_cache_invalidation_refused";
    public static final String RUNTIME_TRANSCRIPT_REPAIRED = "runtime.transcript_repaired";
    public static final String RUNTIME_RECOVERABLE_CHECKPOINT = "runtime_recoverable_checkpoint";
    public static final String RUNTIME_CHECKPOINT_RESUMED = "runtime_checkpoint_resumed";
    public static final String RUNTIME_INTERRUPTED = "runtime.interrupted";
    public static final String RUNTIME_CANCELLED = "runtime.cancelled";
    public static final String RUNTIME_CANCELLATION_REQUESTED = "runtime.cancellation_requested";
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
    public static final String SCHEDULED_AGENT_RUNTIME_INCOMPLETE = "scheduled_agent_runtime_incomplete";
    public static final String SCHEDULED_NO_AGENT_EXECUTION = "scheduled_no_agent_execution";
    public static final String SCHEDULED_NO_AGENT_EXECUTION_FAILED = "scheduled_no_agent_execution_failed";
    public static final String SCHEDULED_GATED_AGENT_SKIPPED = "scheduled_gated_agent_skipped";
    public static final String SCHEDULED_GATED_AGENT_WOKE = "scheduled_gated_agent_woke";
    public static final String SCHEDULED_GATED_AGENT_GATE_FAILED = "scheduled_gated_agent_gate_failed";

    public static final String POST_RUN_REVIEW_QUEUED = "post_run_review_queued";
    public static final String POST_RUN_REVIEW_RUNNING = "post_run_review_running";
    public static final String POST_RUN_REVIEW_EVIDENCE_ATTACHED = "post_run_review_evidence_attached";
    public static final String POST_RUN_REVIEW_COMPLETED = "post_run_review_completed";
    public static final String POST_RUN_REVIEW_SKIPPED = "post_run_review_skipped";
    public static final String POST_RUN_REVIEW_FAILED = "post_run_review_failed";
    public static final String POST_RUN_REVIEW_RETRY_QUEUED = "post_run_review_retry_queued";
    public static final String POST_RUN_REVIEW_REPLAY_REQUESTED = "post_run_review_replay_requested";

    private static final Set<String> KNOWN_EVENTS = Collections.unmodifiableSet(new LinkedHashSet<>(List.of(
        ROUTE_DECIDED,
        WORKFLOW_CONTEXT_RETRIEVED,
        WORKFLOW_COMPLETED,
        WORKFLOW_FAILED,
        WORKFLOW_CANCELLED,
        AGENT_RUNTIME_STARTED,
        AGENT_EXPERIENCE_MEMORY_RETRIEVED,
        AGENT_RUNTIME_DECISION,
        AGENT_RUNTIME_OBSERVATION,
        APPROVAL_REQUIRED,
        AGENT_RUNTIME_FINAL_ANSWER,
        AGENT_RUNTIME_FAILED,
        RUNTIME_PROMPT_CACHE_INVALIDATION_REFUSED,
        RUNTIME_TRANSCRIPT_REPAIRED,
        RUNTIME_RECOVERABLE_CHECKPOINT,
        RUNTIME_CHECKPOINT_RESUMED,
        RUNTIME_INTERRUPTED,
        RUNTIME_CANCELLED,
        RUNTIME_CANCELLATION_REQUESTED,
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
        SCHEDULED_AGENT_RUNTIME_INCOMPLETE,
        SCHEDULED_NO_AGENT_EXECUTION,
        SCHEDULED_NO_AGENT_EXECUTION_FAILED,
        SCHEDULED_GATED_AGENT_SKIPPED,
        SCHEDULED_GATED_AGENT_WOKE,
        SCHEDULED_GATED_AGENT_GATE_FAILED,
        POST_RUN_REVIEW_QUEUED,
        POST_RUN_REVIEW_RUNNING,
        POST_RUN_REVIEW_EVIDENCE_ATTACHED,
        POST_RUN_REVIEW_COMPLETED,
        POST_RUN_REVIEW_SKIPPED,
        POST_RUN_REVIEW_FAILED,
        POST_RUN_REVIEW_RETRY_QUEUED,
        POST_RUN_REVIEW_REPLAY_REQUESTED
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
