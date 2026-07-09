package com.svedentsov.qa.orchestration;

import com.svedentsov.qa.agent.AgentPipelineExecutionService;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.orchestration.config.AgentWorkflowProperties;
import com.svedentsov.qa.orchestration.dto.UniversalResponse;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeFailedException;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeTraceEvent;
import com.svedentsov.qa.shared.task.TaskLifecycleService;
import org.junit.jupiter.api.Test;
import reactor.test.StepVerifier;
import reactor.util.context.Context;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AgentWorkflowTraceSupportTest {

    @Test
    void routeTraceNormalizesOnlyStringKeysFromReactorContext() {
        AgentWorkflowTraceSupport support = support();
        Map<Object, Object> routeEvent = new LinkedHashMap<>();
        routeEvent.put("event", "route_decided");
        routeEvent.put(42, "ignored");
        routeEvent.put("details", Map.of("handler", "AGENT_WORKFLOW"));

        List<Map<String, Object>> trace = support.routeTrace(Context.of(
                AgentWorkflowTraceSupport.ROUTE_TRACE_CONTEXT_KEY,
                List.of(routeEvent)
        ));

        assertThat(trace).hasSize(1);
        assertThat(trace.getFirst())
                .containsEntry("event", "route_decided")
                .containsEntry("details", Map.of("handler", "AGENT_WORKFLOW"))
                .doesNotContainKey("42");
    }

    @Test
    @SuppressWarnings("unchecked")
    void routeTraceSnapshotsNestedEventDetailsBeforeExport() {
        AgentWorkflowTraceSupport support = support();
        List<Object> steps = new ArrayList<>(List.of("route"));
        Map<Object, Object> details = new LinkedHashMap<>();
        details.put(7, "seven");
        details.put("steps", steps);
        Map<Object, Object> routeEvent = new LinkedHashMap<>();
        routeEvent.put("event", "route_decided");
        routeEvent.put("message", "done");
        routeEvent.put("details", details);
        routeEvent.put(42, "ignored");

        List<Map<String, Object>> trace = support.routeTrace(Context.of(
                AgentWorkflowTraceSupport.ROUTE_TRACE_CONTEXT_KEY,
                List.of(routeEvent)
        ));

        routeEvent.put("event", "late");
        details.put("late", true);
        steps.add("late");

        Map<String, Object> event = trace.getFirst();
        Map<String, Object> exportedDetails = (Map<String, Object>) event.get("details");
        List<Object> exportedSteps = (List<Object>) exportedDetails.get("steps");

        assertThat(event)
                .containsEntry("event", "route_decided")
                .doesNotContainKey("42");
        assertThat(exportedDetails)
                .containsEntry("7", "seven")
                .doesNotContainKey("late");
        assertThat(exportedSteps).containsExactly("route");
        assertThatThrownBy(() -> trace.add(Map.of("event", "mutation")))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> event.put("mutation", true))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> exportedDetails.put("mutation", true))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> exportedSteps.add("mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    @SuppressWarnings("unchecked")
    void mergeTraceSnapshotsPrefixAndWorkflowTraceBeforeExport() {
        AgentWorkflowTraceSupport support = support();
        List<Object> prefixSteps = new ArrayList<>(List.of("prefix"));
        Map<String, Object> prefixDetails = new LinkedHashMap<>();
        prefixDetails.put("steps", prefixSteps);
        Map<String, Object> prefixEvent = new LinkedHashMap<>();
        prefixEvent.put("event", "route_decided");
        prefixEvent.put("details", prefixDetails);
        List<Map<String, Object>> prefixTrace = new ArrayList<>(List.of(prefixEvent));

        List<Object> workflowSteps = new ArrayList<>(List.of("workflow"));
        Map<String, Object> workflowDetails = new LinkedHashMap<>();
        workflowDetails.put("steps", workflowSteps);
        Map<String, Object> workflowEvent = new LinkedHashMap<>();
        workflowEvent.put("event", "workflow_completed");
        workflowEvent.put("details", workflowDetails);
        List<Map<String, Object>> workflowTrace = new ArrayList<>(List.of(workflowEvent));

        List<Map<String, Object>> merged = support.mergeTrace(prefixTrace, workflowTrace);

        prefixEvent.put("event", "late-prefix");
        prefixDetails.put("late", true);
        prefixSteps.add("late");
        prefixTrace.add(Map.of("event", "late"));
        workflowEvent.put("event", "late-workflow");
        workflowDetails.put("late", true);
        workflowSteps.add("late");
        workflowTrace.add(Map.of("event", "late"));

        Map<String, Object> exportedPrefix = merged.get(0);
        Map<String, Object> exportedWorkflow = merged.get(1);
        Map<String, Object> exportedPrefixDetails = (Map<String, Object>) exportedPrefix.get("details");
        Map<String, Object> exportedWorkflowDetails = (Map<String, Object>) exportedWorkflow.get("details");

        assertThat(merged).hasSize(2);
        assertThat(exportedPrefix).containsEntry("event", "route_decided");
        assertThat(exportedWorkflow).containsEntry("event", "workflow_completed");
        assertThat((List<Object>) exportedPrefixDetails.get("steps")).containsExactly("prefix");
        assertThat((List<Object>) exportedWorkflowDetails.get("steps")).containsExactly("workflow");
        assertThat(exportedPrefixDetails).doesNotContainKey("late");
        assertThat(exportedWorkflowDetails).doesNotContainKey("late");
        assertThatThrownBy(() -> merged.add(Map.of("event", "mutation")))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> exportedPrefix.put("mutation", true))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> exportedWorkflowDetails.put("mutation", true))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void workflowTracePayloadUsesOnlyDedicatedWorkflowTraceAgentResult() {
        AgentWorkflowTraceSupport support = support();
        AgentResult userResult = new AgentResult("agent", AgentResult.Status.SUCCESS, "done", Map.of("answer", "ok"));
        AgentResult traceResult = new AgentResult(
                AgentPipelineExecutionService.PIPELINE_TRACE_AGENT,
                AgentResult.Status.SUCCESS,
                "trace",
                Map.of("stage", "complete")
        );

        List<Map<String, Object>> trace = support.workflowTracePayload(List.of(userResult, traceResult));

        assertThat(trace).hasSize(1);
        assertThat(trace.getFirst())
                .containsEntry("event", AgentRuntimeTraceEvent.WORKFLOW_COMPLETED)
                .containsEntry("message", "Трассировка агентского сценария")
                .containsEntry("details", Map.of("stage", "complete"));
    }

    @Test
    void workflowTraceEventsNormalizesDetailsKeys() {
        AgentWorkflowTraceSupport support = support();
        Map<Object, Object> details = new LinkedHashMap<>();
        details.put(7, "seven");
        details.put("status", "ok");

        StepVerifier.create(support.workflowTraceEvents(List.of(Map.of(
                        "event", "workflow_completed",
                        "message", "done",
                        "details", details
                ))))
                .assertNext(response -> {
                    UniversalResponse.WorkflowTrace trace = (UniversalResponse.WorkflowTrace) response;
                    assertThat(trace.event()).isEqualTo("workflow_completed");
                    assertThat(trace.details())
                            .containsEntry("7", "seven")
                            .containsEntry("status", "ok");
                })
                .verifyComplete();
    }

    @Test
    @SuppressWarnings("unchecked")
    void runtimeExceptionTraceKeepsNonRecoverableRuntimeTraceForFailedFixture() {
        AgentWorkflowTraceSupport support = support();
        List<String> nested = new ArrayList<>(List.of("failed-turn"));
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("fixtureType", "failed-turn");
        details.put("steps", nested);
        Map<String, Object> failedEvent = new LinkedHashMap<>();
        failedEvent.put("event", AgentRuntimeTraceEvent.AGENT_RUNTIME_FAILED);
        failedEvent.put("message", "Невосстанавливаемый сбой");
        failedEvent.put("details", details);

        List<Map<String, Object>> trace = support.runtimeExceptionTrace(
                new AgentRuntimeFailedException("Невосстанавливаемый сбой", List.of(failedEvent))
        );

        details.put("late", true);
        nested.add("late");
        Map<String, Object> exported = trace.getFirst();
        Map<String, Object> exportedDetails = (Map<String, Object>) exported.get("details");
        assertThat(exported)
                .containsEntry("event", AgentRuntimeTraceEvent.AGENT_RUNTIME_FAILED)
                .containsEntry("message", "Невосстанавливаемый сбой");
        assertThat(exportedDetails)
                .containsEntry("fixtureType", "failed-turn")
                .doesNotContainKey("late");
        assertThat((List<String>) exportedDetails.get("steps")).containsExactly("failed-turn");
        assertThatThrownBy(() -> exportedDetails.put("late", true))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void cancellationTraceIsNotDuplicatedAfterTerminalRuntimeControlEvent() {
        AgentWorkflowTraceSupport support = support();
        List<Map<String, Object>> taskTrace = List.of(Map.of(
                "event", AgentRuntimeTraceEvent.RUNTIME_CANCELLED,
                "message", "Агентский режим отменен до завершения текущего хода.",
                "details", Map.of("status", "CANCELLED")
        ));

        assertThat(support.workflowCancellationTrace(taskTrace)).isNull();
        assertThat(support.cancellationMessage(taskTrace))
                .isEqualTo("Агентский режим отменен до завершения текущего хода.");
    }

    @Test
    void taskLifecycleTraceIsConvertedToMapPayload() {
        TaskLifecycleService taskLifecycleService = mock(TaskLifecycleService.class);
        AgentWorkflowTraceSupport support = support(taskLifecycleService);
        UUID taskId = UUID.randomUUID();
        when(taskLifecycleService.workflowTraceEvents(taskId)).thenReturn(List.of(
                new UniversalResponse.WorkflowTrace("runtime.cancelled", "stopped", Map.of("status", "CANCELLED"))
        ));

        List<Map<String, Object>> trace = support.taskLifecycleWorkflowTrace(taskId);

        assertThat(trace).containsExactly(Map.of(
                "event", "runtime.cancelled",
                "message", "stopped",
                "details", Map.of("status", "CANCELLED")
        ));
    }

    private AgentWorkflowTraceSupport support() {
        return support(null);
    }

    private AgentWorkflowTraceSupport support(TaskLifecycleService taskLifecycleService) {
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setEmitTrace(true);
        properties.setTrajectoryEnabled(true);
        return new AgentWorkflowTraceSupport(properties, taskLifecycleService);
    }
}
