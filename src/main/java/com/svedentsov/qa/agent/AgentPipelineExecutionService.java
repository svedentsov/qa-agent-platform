package com.svedentsov.qa.agent;

import com.svedentsov.qa.agent.dynamic.ExecutionState;
import com.svedentsov.qa.agent.dynamic.ExecutionStateContextCodec;
import com.svedentsov.qa.agent.dynamic.ExecutionStateRepository;
import com.svedentsov.qa.agent.orchestration.execution.FailurePolicy;
import com.svedentsov.qa.agent.orchestration.execution.WorkflowBudgetService;
import com.svedentsov.qa.agent.orchestration.execution.WorkflowGraphScheduler;
import com.svedentsov.qa.agent.orchestration.execution.WorkflowStepProcessor;
import com.svedentsov.qa.agent.orchestration.model.ComputableGraph;
import com.svedentsov.qa.agent.orchestration.planner.StaticPipelinePlanner;
import com.svedentsov.qa.assistant.contract.AssistantCorrelationContext;
import com.svedentsov.qa.shared.exception.PipelineContractException;
import com.svedentsov.qa.shared.exception.ProcessingException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.r2dbc.core.R2dbcEntityTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.util.*;

@Slf4j
@Service
@RequiredArgsConstructor
public class AgentPipelineExecutionService {

    public static final String PIPELINE_TRACE_AGENT = "pipeline-trace";

    private final ExecutionStateRepository executionStateRepository;
    private final R2dbcEntityTemplate entityTemplate;
    private final WorkflowStepProcessor stepProcessor;
    private final StaticPipelinePlanner staticPipelinePlanner;
    private final WorkflowBudgetService budgetService;
    private final WorkflowGraphScheduler graphScheduler;
    private final ExecutionStateContextCodec executionStateContextCodec;

    public Mono<List<AgentResult>> runPipeline(String pipelineName, AgentContext initialContext) {
        return runPipeline(pipelineName, initialContext, null);
    }

    public Mono<List<AgentResult>> runPipeline(String pipelineName, AgentContext initialContext, UUID executionId) {
        return runPipelineInternal(pipelineName, initialContext, executionId, false);
    }

    public Mono<List<AgentResult>> runPipelineApproved(
            String pipelineName,
            AgentContext initialContext,
            UUID executionId,
            String approvalId
    ) {
        return runPipelineInternal(pipelineName, initialContext, executionId, true);
    }

    private Mono<List<AgentResult>> runPipelineInternal(
            String pipelineName,
            AgentContext initialContext,
            UUID executionId,
            boolean approvalSatisfied
    ) {
        Map<String, Object> plannerPayload = new HashMap<>(initialContext.payload());
        plannerPayload.put("pipelineName", pipelineName);

        return staticPipelinePlanner.plan(new AgentContext(plannerPayload))
                .flatMap(graph -> startExecution(graph, initialContext, executionId, approvalSatisfied));
    }

    public Mono<AgentResult> runPipelineAndGetFinalResult(String pipelineName, AgentContext context) {
        return runPipeline(pipelineName, context)
                .filter(results -> !results.isEmpty())
                .map(List::getLast)
                .switchIfEmpty(Mono.error(() -> new PipelineContractException("Pipeline " + pipelineName + " produced no results")));
    }

    public Mono<List<AgentResult>> runGraph(ComputableGraph graph, AgentContext initialContext) {
        return startExecution(graph, initialContext, null);
    }

    public Mono<AgentResult> runSingleAgent(String agentName, AgentContext context) {
        return runSingleAgentInternal(agentName, context, false);
    }

    public Mono<AgentResult> runSingleAgentApproved(String agentName, AgentContext context, String approvalId) {
        return runSingleAgentInternal(agentName, context, true);
    }

    private Mono<AgentResult> runSingleAgentInternal(
            String agentName,
            AgentContext context,
            boolean approvalSatisfied
    ) {
        ComputableGraph.Node node = new ComputableGraph.Node(agentName, agentName, Map.of(), List.of());
        return startExecution(
                new ComputableGraph(List.of(node)),
                context,
                singleAgentExecutionId(context),
                approvalSatisfied
        )
                .filter(results -> !results.isEmpty())
                .map(List::getFirst)
                .switchIfEmpty(Mono.error(() -> new ProcessingException("Single agent " + agentName + " execution failed")));
    }

    private UUID singleAgentExecutionId(AgentContext context) {
        if (context == null) {
            return null;
        }
        Object correlation = context.payload().get(AssistantCorrelationContext.CONTEXT_KEY);
        if (correlation instanceof AssistantCorrelationContext typedCorrelation) {
            Object executionId = typedCorrelation.toTraceMap().get("executionId");
            if (executionId instanceof UUID uuid) {
                return uuid;
            }
            if (executionId instanceof String value) {
                try {
                    return UUID.fromString(value);
                } catch (IllegalArgumentException ignored) {
                    // Fall back to the legacy session-scoped execution coordinate below.
                }
            }
        }
        return context.sessionId();
    }

    @Transactional
    public Mono<Void> cancelExecution(UUID executionId) {
        if (executionId == null) {
            return Mono.empty();
        }
        return executionStateRepository.findById(executionId)
                .filter(state -> state.getStatus() == ExecutionState.Status.RUNNING
                        || state.getStatus() == ExecutionState.Status.PENDING_APPROVAL)
                .flatMap(state -> {
                    state.setStatus(ExecutionState.Status.CANCELLED);
                    state.setResumedAfterApproval(false);
                    if (state.getAccumulatedContext() != null) {
                        state.getAccumulatedContext().put("cancellationRequested", true);
                        state.getAccumulatedContext().put("cancellationReason", "cancelledByUser");
                    }
                    if (state.getExecutionHistory() != null && state.getExecutionHistory().stream()
                            .noneMatch(result -> "pipeline-cancellation".equals(result.agentName()))) {
                        state.getExecutionHistory().add(cancellationResult());
                    }
                    return saveState(state);
                })
                .then();
    }

    @Transactional
    public Mono<Void> resumeExecution(UUID executionId) {
        return executionStateRepository.findById(executionId)
                .filter(state -> state.getStatus() == ExecutionState.Status.PENDING_APPROVAL)
                .flatMap(state -> {
                    state.setStatus(ExecutionState.Status.RUNNING);
                    state.setResumedAfterApproval(true);
                    return saveState(state)
                            .flatMap(this::continueExecution);
                })
                .then();
    }

    private Mono<List<AgentResult>> startExecution(ComputableGraph graph, AgentContext initialContext, UUID sessionId) {
        return startExecution(graph, initialContext, sessionId, false);
    }

    private Mono<List<AgentResult>> startExecution(
            ComputableGraph graph,
            AgentContext initialContext,
            UUID sessionId,
            boolean approvalSatisfied
    ) {
        // Reuse the supplied sessionId for retries by replacing the previous execution state.
        if (sessionId != null) {
            return executionStateRepository.findById(sessionId)
                    .flatMap(existingState -> {
                        log.debug("Existing ExecutionState id={} found, replacing before retry", sessionId);
                        return executionStateRepository.delete(existingState)
                                .then(createAndStartExecution(graph, initialContext, sessionId, approvalSatisfied));
                    })
                    .switchIfEmpty(createAndStartExecution(graph, initialContext, sessionId, approvalSatisfied));
        }

        // Without a sessionId, create a new execution state.
        return createAndStartExecution(graph, initialContext, null, approvalSatisfied);
    }

    private Mono<List<AgentResult>> createAndStartExecution(
            ComputableGraph graph,
            AgentContext initialContext,
            UUID sessionId,
            boolean approvalSatisfied
    ) {
        OffsetDateTime now = OffsetDateTime.now();
        ComputableGraph scheduledGraph = graphScheduler.schedule(graph);

        ExecutionState.ExecutionStateBuilder builder = ExecutionState.builder()
                .status(ExecutionState.Status.RUNNING)
                .planSteps(scheduledGraph.nodes())
                .accumulatedContext(executionStateContextCodec.durableSnapshot(initialContext.payload()))
                .sessionId(extractSessionId(initialContext))
                .traceId(initialContext.traceId())
                .currentStepIndex(0)
                .resumedAfterApproval(approvalSatisfied)
                .executionHistory(new ArrayList<>())
                .createdAt(now)
                .updatedAt(now);

        if (sessionId != null) {
            builder.id(sessionId);
        }

        ExecutionState state = builder.build();
        Optional<AgentResult> budgetViolation = budgetService.validatePlan(scheduledGraph, initialContext);
        if (budgetViolation.isPresent()) {
            state.setStatus(ExecutionState.Status.FAILED);
            state.getExecutionHistory().add(budgetViolation.get());
            return entityTemplate.insert(state)
                    .map(this::historyWithPipelineTrace);
        }

        // Use insert to force a new row instead of UPDATE.
        return entityTemplate.insert(state)
                .flatMap(this::continueExecution);
    }

    private Mono<List<AgentResult>> continueExecution(ExecutionState state) {
        return continueExecution(state.getId());
    }

    private Mono<List<AgentResult>> continueExecution(UUID executionId) {
        return executionStateRepository.findById(executionId)
                .flatMap(state -> {
                    if (state.getStatus() == ExecutionState.Status.FAILED
                            || state.getStatus() == ExecutionState.Status.PENDING_APPROVAL
                            || state.getStatus() == ExecutionState.Status.CANCELLED
                            || state.getStatus() == ExecutionState.Status.COMPLETED) {
                        return Mono.just(historyWithPipelineTrace(state));
                    }

                    List<ComputableGraph.Node> planSteps = state.getPlanSteps() == null ? List.of() : state.getPlanSteps();
                    if (state.getCurrentStepIndex() >= planSteps.size()) {
                        state.setStatus(ExecutionState.Status.COMPLETED);
                        return saveState(state).map(this::historyWithPipelineTrace);
                    }

                    ComputableGraph.Node node = planSteps.get(state.getCurrentStepIndex());
                    return stepProcessor.processStep(node, state)
                            .flatMap(stepResult -> saveState(state)
                                    .thenReturn(stepResult))
                            .flatMap(stepResult -> {
                                if (stepResult.replanRequested()) {
                                    return replanAndContinue(executionId);
                                }
                                if (!stepResult.shouldContinue()) {
                                    return finalizeBatch(executionId);
                                }
                                return continueExecution(executionId);
                            });
                });
    }

    private Mono<List<AgentResult>> replanAndContinue(UUID executionId) {
        return executionStateRepository.findById(executionId)
                .flatMap(state -> saveRecoveryFailure(
                        state,
                        "Dynamic pipeline replanning has been removed. Dynamic goals must be executed through the agent runtime loop."
                ));
    }

    private Mono<List<AgentResult>> saveRecoveryFailure(ExecutionState state, String message) {
        AgentResult result = AgentResult.failure("pipeline-recovery", message);
        state.setStatus(ExecutionState.Status.FAILED);
        state.getExecutionHistory().add(result);
        appendRecoveryEvent(state, "REPLAN_FAILED", Map.of("reason", message));
        return saveState(state).map(this::historyWithPipelineTrace);
    }

    private Mono<List<AgentResult>> finalizeBatch(UUID executionId) {
        return executionStateRepository.findById(executionId)
                .flatMap(state -> {
                    if (state.getStatus() == ExecutionState.Status.FAILED
                            || state.getStatus() == ExecutionState.Status.PENDING_APPROVAL
                            || state.getStatus() == ExecutionState.Status.CANCELLED) {
                        return Mono.just(historyWithPipelineTrace(state));
                    }
                    List<ComputableGraph.Node> planSteps = state.getPlanSteps() == null ? List.of() : state.getPlanSteps();
                    if (state.getCurrentStepIndex() >= planSteps.size()) {
                        state.setStatus(ExecutionState.Status.COMPLETED);
                        return saveState(state).map(this::historyWithPipelineTrace);
                    }
                    return Mono.just(historyWithPipelineTrace(state));
                });
    }

    private List<AgentResult> historyWithPipelineTrace(ExecutionState state) {
        List<AgentResult> history = new ArrayList<>(state.getExecutionHistory() == null ? List.of() : state.getExecutionHistory());
        pipelineTraceResult(state).ifPresent(history::add);
        return history;
    }

    private Optional<AgentResult> pipelineTraceResult(ExecutionState state) {
        if (!isAgentMode(state)) {
            return Optional.empty();
        }

        Map<String, Object> details = new LinkedHashMap<>();
        details.put("executionId", state.getId() == null ? null : state.getId().toString());
        details.put("sessionId", state.getSessionId() == null ? null : state.getSessionId().toString());
        details.put("status", state.getStatus() == null ? null : state.getStatus().name());
        details.put("currentStepIndex", state.getCurrentStepIndex());
        details.put("plan", tracePlan(state.getPlanSteps()));
        details.put("steps", traceSteps(state.getExecutionHistory()));

        Map<String, Object> context = context(state);
        copyTraceField(context, details, FailurePolicy.WORKFLOW_RECOVERY_TRACE_KEY);
        copyTraceField(context, details, FailurePolicy.LAST_FAILURE_REPORT_KEY);
        copyTraceField(context, details, "workflowReplanApplied");
        copyTraceField(context, details, "workflowOutputConflicts");

        return Optional.of(new AgentResult(
                PIPELINE_TRACE_AGENT,
                AgentResult.Status.SUCCESS,
                "Pipeline trace",
                details
        ));
    }

    private List<Map<String, Object>> tracePlan(List<ComputableGraph.Node> nodes) {
        if (nodes == null || nodes.isEmpty()) {
            return List.of();
        }
        return nodes.stream()
                .map(node -> {
                    Map<String, Object> item = new LinkedHashMap<>();
                    item.put("stepId", node.id());
                    item.put("agentName", node.agentName());
                    item.put("dependencies", node.dependencies() == null ? List.of() : node.dependencies());
                    return item;
                })
                .toList();
    }

    private List<Map<String, Object>> traceSteps(List<AgentResult> history) {
        if (history == null || history.isEmpty()) {
            return List.of();
        }
        return history.stream()
                .filter(result -> !PIPELINE_TRACE_AGENT.equals(result.agentName()))
                .map(result -> {
                    Map<String, Object> item = new LinkedHashMap<>();
                    item.put("agentName", result.agentName());
                    item.put("status", result.status() == null ? null : result.status().name());
                    item.put("summary", result.summary());
                    return item;
                })
                .toList();
    }

    private void copyTraceField(Map<String, Object> source, Map<String, Object> target, String key) {
        if (source.containsKey(key)) {
            target.put(key, source.get(key));
        }
    }

    private boolean isAgentMode(ExecutionState state) {
        Object mode = context(state).get("mode");
        return mode != null && "AGENT".equalsIgnoreCase(String.valueOf(mode));
    }

    @SuppressWarnings("unchecked")
    private void appendRecoveryEvent(ExecutionState state, String action, Map<String, Object> details) {
        Map<String, Object> context = context(state);
        Object rawTrace = context.get(FailurePolicy.WORKFLOW_RECOVERY_TRACE_KEY);
        List<Map<String, Object>> trace = rawTrace instanceof List<?>
                ? new ArrayList<>((List<Map<String, Object>>) rawTrace)
                : new ArrayList<>();

        Map<String, Object> event = new LinkedHashMap<>();
        event.put("action", action);
        event.put("timestamp", OffsetDateTime.now().toString());
        event.put("details", details == null ? Map.of() : details);
        trace.add(event);
        context.put(FailurePolicy.WORKFLOW_RECOVERY_TRACE_KEY, trace);
    }

    private Map<String, Object> context(ExecutionState state) {
        if (state.getAccumulatedContext() == null) {
            state.setAccumulatedContext(new HashMap<>());
        }
        return state.getAccumulatedContext();
    }

    private Mono<ExecutionState> saveState(ExecutionState state) {
        state.setAccumulatedContext(executionStateContextCodec.durableSnapshot(state.getAccumulatedContext()));
        return executionStateRepository.save(state);
    }

    private UUID extractSessionId(AgentContext context) {
        if (context == null) {
            return null;
        }
        if (context.sessionId() != null) {
            return context.sessionId();
        }
        Object sessionId = context.payload() != null ? context.payload().get("sessionId") : null;
        if (sessionId instanceof UUID uuid) {
            return uuid;
        }
        if (sessionId instanceof String string && !string.isBlank()) {
            try {
                return UUID.fromString(string);
            } catch (IllegalArgumentException ignored) {
                return null;
            }
        }
        return null;
    }

    private AgentResult cancellationResult() {
        return new AgentResult(
                "pipeline-cancellation",
                AgentResult.Status.FAILURE,
                "Pipeline cancelled by user.",
                Map.of("reason", "cancelledByUser")
        );
    }
}
