package com.example.ragollama.agent;

import com.example.ragollama.agent.dynamic.ExecutionState;
import com.example.ragollama.agent.dynamic.ExecutionStateRepository;
import com.example.ragollama.agent.orchestration.execution.WorkflowStepProcessor;
import com.example.ragollama.agent.orchestration.model.ComputableGraph;
import com.example.ragollama.agent.orchestration.planner.StaticPipelinePlanner;
import com.example.ragollama.optimization.SelfCorrectingPlannerService;
import com.example.ragollama.shared.exception.PipelineContractException;
import com.example.ragollama.shared.exception.ProcessingException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.r2dbc.core.R2dbcEntityTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class AgentOrchestratorService {

    private final ExecutionStateRepository executionStateRepository;
    private final R2dbcEntityTemplate entityTemplate;
    private final WorkflowStepProcessor stepProcessor;
    private final StaticPipelinePlanner staticPipelinePlanner;
    private final SelfCorrectingPlannerService selfCorrectingPlannerService;

    public Mono<List<AgentResult>> invoke(String pipelineName, AgentContext initialContext) {
        Map<String, Object> plannerPayload = new HashMap<>(initialContext.payload());
        plannerPayload.put("pipelineName", pipelineName);

        return staticPipelinePlanner.plan(new AgentContext(plannerPayload))
                .flatMap(graph -> startExecution(graph, initialContext, null));
    }

    public Mono<AgentResult> invokeAndGetFinalResult(String pipelineName, AgentContext context) {
        return invoke(pipelineName, context)
                .filter(results -> !results.isEmpty())
                .map(List::getLast)
                .switchIfEmpty(Mono.error(() -> new PipelineContractException("Pipeline " + pipelineName + " produced no results")));
    }

    public Mono<List<AgentResult>> invokeWorkflow(String goal, AgentContext initialContext) {
        return selfCorrectingPlannerService.createWorkflow(goal, initialContext.payload())
                .map(ComputableGraph::new)
                .flatMap(graph -> startExecution(graph, initialContext, null));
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
        
        ExecutionState.ExecutionStateBuilder builder = ExecutionState.builder()
                .status(ExecutionState.Status.RUNNING)
                .planSteps(graph.nodes())
                .accumulatedContext(new HashMap<>(initialContext.payload()))
                .currentStepIndex(0)
                .executionHistory(new ArrayList<>())
                .createdAt(now)
                .updatedAt(now);
        
        if (sessionId != null) {
            builder.id(sessionId).sessionId(sessionId);
        }
        
        ExecutionState state = builder.build();

        // Используем entityTemplate.insert() для принудительной вставки (не UPDATE)
        return entityTemplate.insert(state)
                .flatMap(this::continueExecution);
    }

    private Mono<List<AgentResult>> continueExecution(ExecutionState state) {
        return Flux.defer(() -> Flux.fromIterable(getRemainingSteps(state)))
                .concatMap(node -> executeStep(node, state.getId()))
                .takeWhile(WorkflowStepProcessor.StepProcessingResult::shouldContinue)
                .map(WorkflowStepProcessor.StepProcessingResult::result)
                .collectList()
                .flatMap(newResults -> finalizeBatch(state.getId()));
    }

    private List<ComputableGraph.Node> getRemainingSteps(ExecutionState state) {
        return state.getPlanSteps().subList(state.getCurrentStepIndex(), state.getPlanSteps().size());
    }

    private Mono<WorkflowStepProcessor.StepProcessingResult> executeStep(ComputableGraph.Node node, UUID executionId) {
        return executionStateRepository.findById(executionId)
                .flatMap(state -> stepProcessor.processStep(node, state)
                        .flatMap(stepResult -> executionStateRepository.save(state)
                                .thenReturn(stepResult)));
    }

    private Mono<List<AgentResult>> finalizeBatch(UUID executionId) {
        return executionStateRepository.findById(executionId)
                .flatMap(state -> {
                    if (state.getCurrentStepIndex() >= state.getPlanSteps().size()) {
                        state.setStatus(ExecutionState.Status.COMPLETED);
                        return executionStateRepository.save(state).map(ExecutionState::getExecutionHistory);
                    }
                    return Mono.just(state.getExecutionHistory());
                });
    }
}
