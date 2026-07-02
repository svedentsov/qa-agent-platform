package com.svedentsov.qa.agent;

import com.svedentsov.qa.agent.dynamic.ExecutionState;
import com.svedentsov.qa.agent.dynamic.ExecutionStateRepository;
import com.svedentsov.qa.agent.orchestration.execution.FailurePolicy;
import com.svedentsov.qa.agent.orchestration.execution.WorkflowBudgetService;
import com.svedentsov.qa.agent.orchestration.execution.WorkflowGraphScheduler;
import com.svedentsov.qa.agent.orchestration.execution.WorkflowStepProcessor;
import com.svedentsov.qa.agent.orchestration.model.ComputableGraph;
import com.svedentsov.qa.agent.orchestration.planner.StaticPipelinePlanner;
import com.svedentsov.qa.optimization.SelfCorrectingPlannerService;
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
public class AgentOrchestratorService {

    public static final String WORKFLOW_TRACE_AGENT = "workflow-trace";

    private final ExecutionStateRepository executionStateRepository;
    private final R2dbcEntityTemplate entityTemplate;
    private final WorkflowStepProcessor stepProcessor;
    private final StaticPipelinePlanner staticPipelinePlanner;
    private final SelfCorrectingPlannerService selfCorrectingPlannerService;
    private final WorkflowBudgetService budgetService;
    private final WorkflowGraphScheduler graphScheduler;

    public Mono<List<AgentResult>> invoke(String pipelineName, AgentContext initialContext) {
        return invoke(pipelineName, initialContext, null);
    }

    public Mono<List<AgentResult>> invoke(String pipelineName, AgentContext initialContext, UUID executionId) {
        Map<String, Object> plannerPayload = new HashMap<>(initialContext.payload());
        plannerPayload.put("pipelineName", pipelineName);

        return staticPipelinePlanner.plan(new AgentContext(plannerPayload))
                .flatMap(graph -> startExecution(graph, initialContext, executionId));
    }

    public Mono<AgentResult> invokeAndGetFinalResult(String pipelineName, AgentContext context) {
        return invoke(pipelineName, context)
                .filter(results -> !results.isEmpty())
                .map(List::getLast)
                .switchIfEmpty(Mono.error(() -> new PipelineContractException("Pipeline " + pipelineName + " produced no results")));
    }

    public Mono<List<AgentResult>> invokeWorkflow(String goal, AgentContext initialContext) {
        return invokeWorkflow(goal, initialContext, null);
    }

    public Mono<List<AgentResult>> invokeWorkflow(String goal, AgentContext initialContext, UUID executionId) {
        AgentContext workflowContext = withWorkflowGoal(initialContext, goal);
        return selfCorrectingPlannerService.createWorkflow(goal, workflowContext.payload())
                .map(ComputableGraph::new)
                .flatMap(graph -> startExecution(graph, workflowContext, executionId));
    }

    public Mono<List<AgentResult>> invokeGraph(ComputableGraph graph, AgentContext initialContext) {
        return startExecution(graph, initialContext, null);
    }

    public Mono<AgentResult> invokeSingle(String agentName, AgentContext context) {
        ComputableGraph.Node node = new ComputableGraph.Node(agentName, agentName, Map.of(), List.of());
        return startExecution(new ComputableGraph(List.of(node)), context, context.sessionId())
                .filter(results -> !results.isEmpty())
                .map(List::getFirst)
                .switchIfEmpty(Mono.error(() -> new ProcessingException("Single agent " + agentName + " execution failed")));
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
                            .noneMatch(result -> "workflow-cancellation".equals(result.agentName()))) {
                        state.getExecutionHistory().add(cancellationResult());
                    }
                    return executionStateRepository.save(state);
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
                    return executionStateRepository.save(state)
                            .flatMap(this::continueExecution);
                })
                .then();
    }

    private Mono<List<AgentResult>> startExecution(ComputableGraph graph, AgentContext initialContext, UUID sessionId) {
        // Если sessionId задан, проверяем существующую запись (для retry механизма)
        if (sessionId != null) {
            return executionStateRepository.findById(sessionId)
                    .flatMap(existingState -> {
                        log.debug("Найдена существующая запись ExecutionState с id={}, удаляем перед retry", sessionId);
                        return executionStateRepository.delete(existingState)
                                .then(createAndStartExecution(graph, initialContext, sessionId));
                    })
                    .switchIfEmpty(createAndStartExecution(graph, initialContext, sessionId));
        }

        // Без sessionId - создаём новую запись
        return createAndStartExecution(graph, initialContext, null);
    }

    private Mono<List<AgentResult>> createAndStartExecution(ComputableGraph graph, AgentContext initialContext, UUID sessionId) {
        OffsetDateTime now = OffsetDateTime.now();
        ComputableGraph scheduledGraph = graphScheduler.schedule(graph);

        ExecutionState.ExecutionStateBuilder builder = ExecutionState.builder()
                .status(ExecutionState.Status.RUNNING)
                .planSteps(scheduledGraph.nodes())
                .accumulatedContext(new HashMap<>(initialContext.payload()))
                .currentStepIndex(0)
                .executionHistory(new ArrayList<>())
                .createdAt(now)
                .updatedAt(now);

        if (sessionId != null) {
            builder.id(sessionId).sessionId(extractSessionId(initialContext));
        }

        ExecutionState state = builder.build();
        Optional<AgentResult> budgetViolation = budgetService.validatePlan(scheduledGraph, initialContext);
        if (budgetViolation.isPresent()) {
            state.setStatus(ExecutionState.Status.FAILED);
            state.getExecutionHistory().add(budgetViolation.get());
            return entityTemplate.insert(state)
                    .map(this::historyWithWorkflowTrace);
        }

        // Используем entityTemplate.insert() для принудительной вставки (не UPDATE)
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
                        return Mono.just(historyWithWorkflowTrace(state));
                    }

                    List<ComputableGraph.Node> planSteps = state.getPlanSteps() == null ? List.of() : state.getPlanSteps();
                    if (state.getCurrentStepIndex() >= planSteps.size()) {
                        state.setStatus(ExecutionState.Status.COMPLETED);
                        return executionStateRepository.save(state).map(this::historyWithWorkflowTrace);
                    }

                    ComputableGraph.Node node = planSteps.get(state.getCurrentStepIndex());
                    return stepProcessor.processStep(node, state)
                            .flatMap(stepResult -> executionStateRepository.save(state)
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
                .flatMap(state -> {
                    String goal = workflowGoal(state);
                    if (goal == null) {
                        return saveRecoveryFailure(state, "Workflow recovery cannot replan without original workflow goal.");
                    }

                    Map<String, Object> replanningContext = new HashMap<>(state.getAccumulatedContext());
                    replanningContext.put("workflowRecoveryActive", true);
                    return selfCorrectingPlannerService.createWorkflow(goal, replanningContext)
                            .map(ComputableGraph::new)
                            .map(graphScheduler::schedule)
                            .flatMap(replannedGraph -> applyReplannedGraph(state, replannedGraph, replanningContext))
                            .onErrorResume(error -> saveRecoveryFailure(
                                    state,
                                    "Workflow recovery replan failed: " + error.getMessage()
                            ));
                });
    }

    private Mono<List<AgentResult>> applyReplannedGraph(
            ExecutionState state,
            ComputableGraph replannedGraph,
            Map<String, Object> replanningContext
    ) {
        List<ComputableGraph.Node> nodes = replannedGraph == null || replannedGraph.nodes() == null
                ? List.of()
                : replannedGraph.nodes();
        if (nodes.isEmpty()) {
            return saveRecoveryFailure(state, "Workflow recovery produced an empty plan.");
        }

        Optional<AgentResult> budgetViolation = budgetService.validatePlan(replannedGraph, new AgentContext(replanningContext));
        if (budgetViolation.isPresent()) {
            state.setStatus(ExecutionState.Status.FAILED);
            state.getExecutionHistory().add(budgetViolation.get());
            appendRecoveryEvent(state, "REPLAN_REJECTED", Map.of("reason", "budgetViolation"));
            return executionStateRepository.save(state).map(this::historyWithWorkflowTrace);
        }

        state.setPlanSteps(nodes);
        state.setCurrentStepIndex(0);
        state.setStatus(ExecutionState.Status.RUNNING);
        context(state).put("workflowReplanApplied", true);
        appendRecoveryEvent(state, "REPLAN_APPLIED", Map.of(
                "stepCount", nodes.size(),
                "agents", nodes.stream().map(ComputableGraph.Node::agentName).toList()
        ));

        return executionStateRepository.save(state)
                .flatMap(saved -> continueExecution(saved.getId()));
    }

    private Mono<List<AgentResult>> saveRecoveryFailure(ExecutionState state, String message) {
        AgentResult result = AgentResult.failure("workflow-recovery", message);
        state.setStatus(ExecutionState.Status.FAILED);
        state.getExecutionHistory().add(result);
        appendRecoveryEvent(state, "REPLAN_FAILED", Map.of("reason", message));
        return executionStateRepository.save(state).map(this::historyWithWorkflowTrace);
    }

    private Mono<List<AgentResult>> finalizeBatch(UUID executionId) {
        return executionStateRepository.findById(executionId)
                .flatMap(state -> {
                    if (state.getStatus() == ExecutionState.Status.FAILED
                            || state.getStatus() == ExecutionState.Status.PENDING_APPROVAL
                            || state.getStatus() == ExecutionState.Status.CANCELLED) {
                        return Mono.just(historyWithWorkflowTrace(state));
                    }
                    List<ComputableGraph.Node> planSteps = state.getPlanSteps() == null ? List.of() : state.getPlanSteps();
                    if (state.getCurrentStepIndex() >= planSteps.size()) {
                        state.setStatus(ExecutionState.Status.COMPLETED);
                        return executionStateRepository.save(state).map(this::historyWithWorkflowTrace);
                    }
                    return Mono.just(historyWithWorkflowTrace(state));
                });
    }

    private List<AgentResult> historyWithWorkflowTrace(ExecutionState state) {
        List<AgentResult> history = new ArrayList<>(state.getExecutionHistory() == null ? List.of() : state.getExecutionHistory());
        workflowTraceResult(state).ifPresent(history::add);
        return history;
    }

    private Optional<AgentResult> workflowTraceResult(ExecutionState state) {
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
                WORKFLOW_TRACE_AGENT,
                AgentResult.Status.SUCCESS,
                "Workflow trace",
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
                .filter(result -> !WORKFLOW_TRACE_AGENT.equals(result.agentName()))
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

    private AgentContext withWorkflowGoal(AgentContext context, String goal) {
        Map<String, Object> payload = new HashMap<>(context == null ? Map.of() : context.payload());
        if (goal != null && !goal.isBlank()) {
            payload.putIfAbsent(FailurePolicy.WORKFLOW_GOAL_KEY, goal);
        }
        if (context == null) {
            return new AgentContext(payload);
        }
        return new AgentContext(context.sessionId(), context.traceId(), payload);
    }

    private String workflowGoal(ExecutionState state) {
        Object value = context(state).get(FailurePolicy.WORKFLOW_GOAL_KEY);
        if (value == null || String.valueOf(value).isBlank()) {
            return null;
        }
        return String.valueOf(value);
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
                "workflow-cancellation",
                AgentResult.Status.FAILURE,
                "Workflow cancelled by user.",
                Map.of("reason", "cancelledByUser")
        );
    }
}
