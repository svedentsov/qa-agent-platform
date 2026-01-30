package com.example.ragollama.agent;

import com.example.ragollama.agent.dynamic.ExecutionState;
import com.example.ragollama.agent.dynamic.ExecutionStateRepository;
import com.example.ragollama.agent.orchestration.execution.WorkflowStepProcessor;
import com.example.ragollama.agent.orchestration.model.ComputableGraph;
import com.example.ragollama.agent.orchestration.planner.StaticPipelinePlanner;
import com.example.ragollama.optimization.SelfCorrectingPlannerService;
import com.example.ragollama.shared.exception.PipelineContractException;
import com.example.ragollama.shared.exception.ProcessingException;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.*;

@Slf4j
@Service
@RequiredArgsConstructor
public class AgentOrchestratorService {

    private final ExecutionStateRepository executionStateRepository;
    private final WorkflowStepProcessor stepProcessor;
    private final ObjectProvider<StaticPipelinePlanner> staticPipelinePlannerProvider;
    private final ObjectProvider<SelfCorrectingPlannerService> selfCorrectingPlannerServiceProvider;

    @PostConstruct
    public void init() {
        log.info("AgentOrchestratorService initialized.");
    }

    public Mono<List<AgentResult>> invoke(String pipelineName, AgentContext initialContext) {
        Map<String, Object> plannerContextPayload = new HashMap<>(initialContext.payload());
        plannerContextPayload.put("pipelineName", pipelineName);
        AgentContext plannerContext = new AgentContext(plannerContextPayload);

        return staticPipelinePlannerProvider.getObject().plan(plannerContext)
                .flatMap(graph -> startExecution(graph, initialContext, null));
    }

    public Mono<AgentResult> invokeAndGetFinalResult(String pipelineName, AgentContext context) {
        return invoke(pipelineName, context)
                .map(results -> {
                    if (results == null || results.isEmpty()) {
                        throw new PipelineContractException("Pipeline '" + pipelineName + "' returned no result.");
                    }
                    return results.getLast();
                });
    }

    public Mono<List<AgentResult>> invokeWorkflow(String goal, AgentContext initialContext) {
        return selfCorrectingPlannerServiceProvider.getObject().createWorkflow(goal, initialContext.payload())
                .map(ComputableGraph::new)
                .flatMap(graph -> startExecution(graph, initialContext, null));
    }

    public Mono<List<AgentResult>> invokeGraph(ComputableGraph graph, AgentContext initialContext) {
        return startExecution(graph, initialContext, null);
    }

    public Mono<AgentResult> invokeSingle(String agentName, AgentContext context) {
        ComputableGraph.Node singleNode = new ComputableGraph.Node(agentName, agentName, Map.of(), List.of());
        ComputableGraph graph = new ComputableGraph(List.of(singleNode));

        return startExecution(graph, context, null)
                .map(results -> {
                    if (results.isEmpty()) {
                        throw new ProcessingException("Single agent '" + agentName + "' returned no result.");
                    }
                    return results.getFirst();
                });
    }

    @Transactional
    public Mono<Void> resumeExecution(UUID executionId) {
        return executionStateRepository.findById(executionId)
                .flatMap(state -> {
                    if (state.getStatus() == ExecutionState.Status.PENDING_APPROVAL) {
                        state.setStatus(ExecutionState.Status.RUNNING);
                        state.setResumedAfterApproval(true);
                        return executionStateRepository.save(state)
                                .flatMap(this::continueExecutionFromState)
                                .then();
                    }
                    return Mono.empty();
                });
    }

    private Mono<List<AgentResult>> startExecution(ComputableGraph graph, AgentContext initialContext, UUID sessionId) {
        ExecutionState initialState = ExecutionState.builder()
                .sessionId(sessionId)
                .status(ExecutionState.Status.RUNNING)
                .planSteps(graph.nodes())
                .accumulatedContext(new HashMap<>(initialContext.payload()))
                .currentStepIndex(0)
                .executionHistory(new ArrayList<>())
                .build();

        return executionStateRepository.save(initialState)
                .flatMap(this::continueExecutionFromState);
    }

    private Mono<List<AgentResult>> continueExecutionFromState(ExecutionState state) {
        List<ComputableGraph.Node> remainingSteps = state.getPlanSteps()
                .subList(state.getCurrentStepIndex(), state.getPlanSteps().size());

        return Flux.fromIterable(remainingSteps)
                .concatMap(node -> executeAndPersistStep(node, state.getId()))
                .takeWhile(WorkflowStepProcessor.StepProcessingResult::shouldContinue)
                .map(WorkflowStepProcessor.StepProcessingResult::result)
                .collectList()
                .flatMap(results -> finalizeExecution(state.getId(), results));
    }

    private Mono<WorkflowStepProcessor.StepProcessingResult> executeAndPersistStep(ComputableGraph.Node node, UUID executionId) {
        return executionStateRepository.findById(executionId)
                .flatMap(currentState ->
                        stepProcessor.processStep(node, currentState)
                                .flatMap(result -> executionStateRepository.save(currentState).thenReturn(result))
                );
    }

    private Mono<List<AgentResult>> finalizeExecution(UUID executionId, List<AgentResult> recentResults) {
        return executionStateRepository.findById(executionId)
                .flatMap(state -> {
                    if (state.getStatus() == ExecutionState.Status.PENDING_APPROVAL) {
                        List<AgentResult> fullHistory = new ArrayList<>(state.getExecutionHistory());
                        fullHistory.addAll(recentResults);
                        return Mono.just(fullHistory);
                    }
                    if (state.getCurrentStepIndex() >= state.getPlanSteps().size()) {
                        state.setStatus(ExecutionState.Status.COMPLETED);
                        return executionStateRepository.save(state)
                                .map(ExecutionState::getExecutionHistory);
                    }
                    return Mono.just(state.getExecutionHistory());
                });
    }
}
