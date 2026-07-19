package com.svedentsov.qa.orchestration.runtime;

import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentRuntimeTraceEventTest {

    @Test
    void exposesStableKnownTraceTaxonomy() {
        Set<String> events = AgentRuntimeTraceEvent.knownEvents();

        assertThat(events)
                .contains(
                        AgentRuntimeTraceEvent.ROUTE_DECIDED,
                        AgentRuntimeTraceEvent.WORKFLOW_CONTEXT_RETRIEVED,
                        AgentRuntimeTraceEvent.WORKFLOW_COMPLETED,
                        AgentRuntimeTraceEvent.WORKFLOW_FAILED,
                        AgentRuntimeTraceEvent.WORKFLOW_CANCELLED,
                        AgentRuntimeTraceEvent.AGENT_RUNTIME_STARTED,
                        AgentRuntimeTraceEvent.AGENT_EXPERIENCE_MEMORY_RETRIEVED,
                        AgentRuntimeTraceEvent.AGENT_RUNTIME_DECISION,
                        AgentRuntimeTraceEvent.AGENT_RUNTIME_OBSERVATION,
                        AgentRuntimeTraceEvent.APPROVAL_REQUIRED,
                        AgentRuntimeTraceEvent.AGENT_RUNTIME_FINAL_ANSWER,
                        AgentRuntimeTraceEvent.AGENT_RUNTIME_FAILED,
                        AgentRuntimeTraceEvent.RUNTIME_PROMPT_CACHE_INVALIDATION_REFUSED,
                        AgentRuntimeTraceEvent.RUNTIME_RECOVERABLE_CHECKPOINT,
                        AgentRuntimeTraceEvent.RUNTIME_CHECKPOINT_RESUMED,
                        AgentRuntimeTraceEvent.RUNTIME_INTERRUPTED,
                        AgentRuntimeTraceEvent.RUNTIME_CANCELLED,
                        AgentRuntimeTraceEvent.RUNTIME_CANCELLATION_REQUESTED,
                        AgentRuntimeTraceEvent.RUNTIME_REJECTED,
                        AgentRuntimeTraceEvent.RUNTIME_STATUS,
                        AgentRuntimeTraceEvent.AGENT_CHILD_RUNTIME_STARTED,
                        AgentRuntimeTraceEvent.AGENT_CHILD_RUNTIME_RESULT,
                        AgentRuntimeTraceEvent.AGENT_CHILD_RUNTIME_FAILED,
                        AgentRuntimeTraceEvent.AGENT_CHILD_RUNTIME_PENDING_APPROVAL,
                        AgentRuntimeTraceEvent.AGENT_RUNTIME_APPROVAL_RESULT_REENTERED,
                        AgentRuntimeTraceEvent.AGENT_RUNTIME_APPROVAL_REJECTED_REENTERED,
                        AgentRuntimeTraceEvent.AGENT_CHILD_APPROVAL_RESULT_REENTERED,
                        AgentRuntimeTraceEvent.AGENT_CHILD_APPROVAL_REJECTED_REENTERED,
                        AgentRuntimeTraceEvent.AGENT_BACKGROUND_CHILD_RESULT_REENTERED,
                        AgentRuntimeTraceEvent.AGENT_TASK_BOARD_RESULT_REENTERED,
                        AgentRuntimeTraceEvent.SCHEDULED_AGENT_RUNTIME_RESULT,
                        AgentRuntimeTraceEvent.SCHEDULED_AGENT_RUNTIME_INCOMPLETE
                );
        assertThat(events).allSatisfy(event -> assertThat(event).isNotBlank());
        assertThatThrownBy(() -> events.add("new_unreviewed_event"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void recognizesTerminalControlEvents() {
        assertThat(AgentRuntimeTraceEvent.isTerminalControlEvent(AgentRuntimeTraceEvent.RUNTIME_REJECTED)).isTrue();
        assertThat(AgentRuntimeTraceEvent.isTerminalControlEvent(AgentRuntimeTraceEvent.RUNTIME_INTERRUPTED)).isTrue();
        assertThat(AgentRuntimeTraceEvent.isTerminalControlEvent(AgentRuntimeTraceEvent.RUNTIME_CANCELLED)).isTrue();
        assertThat(AgentRuntimeTraceEvent.isTerminalControlEvent(
                AgentRuntimeTraceEvent.RUNTIME_CANCELLATION_REQUESTED)).isFalse();
        assertThat(AgentRuntimeTraceEvent.isTerminalControlEvent(AgentRuntimeTraceEvent.RUNTIME_STATUS)).isFalse();
    }

    @Test
    void mapsChildRuntimeResultEventFromObservationStatus() {
        assertThat(AgentRuntimeTraceEvent.childRuntimeResultEvent(observation(AgentRuntimeObservation.Status.SUCCESS)))
                .isEqualTo(AgentRuntimeTraceEvent.AGENT_CHILD_RUNTIME_RESULT);
        assertThat(AgentRuntimeTraceEvent.childRuntimeResultEvent(observation(AgentRuntimeObservation.Status.FAILURE)))
                .isEqualTo(AgentRuntimeTraceEvent.AGENT_CHILD_RUNTIME_FAILED);
        assertThat(AgentRuntimeTraceEvent.childRuntimeResultEvent(observation(AgentRuntimeObservation.Status.PENDING_APPROVAL)))
                .isEqualTo(AgentRuntimeTraceEvent.AGENT_CHILD_RUNTIME_PENDING_APPROVAL);
        assertThat(AgentRuntimeTraceEvent.childRuntimeResultEvent(null))
                .isEqualTo(AgentRuntimeTraceEvent.AGENT_CHILD_RUNTIME_RESULT);
    }

    private AgentRuntimeObservation observation(AgentRuntimeObservation.Status status) {
        return new AgentRuntimeObservation("test-capability", status, "summary", java.util.Map.of());
    }
}
