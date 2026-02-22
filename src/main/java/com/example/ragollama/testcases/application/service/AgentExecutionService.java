package com.example.ragollama.testcases.application.service;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentOrchestratorService;
import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.agent.history.AgentExecutionHistory;
import com.example.ragollama.agent.history.AgentExecutionHistoryService;
import com.example.ragollama.agent.pipelines.core.service.PipelineEventService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Сервис для запуска агентов в контексте тест-кейсов.
 * Обеспечивает интеграцию с историей выполнения и событиями.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AgentExecutionService {

    private final AgentOrchestratorService orchestratorService;
    private final AgentExecutionHistoryService historyService;
    private final PipelineEventService eventService;

    /**
     * Выполнить агент для тест-кейса.
     *
     * @param agentName  имя агента
     * @param params     параметры выполнения
     * @param testCaseId ID тест-кейса
     * @param projectId  ID проекта
     * @param userName   имя пользователя
     * @return результат выполнения
     */
    public Mono<AgentExecutionResult> executeAgentForTestCase(
            String agentName,
            Map<String, Object> params,
            UUID testCaseId,
            UUID projectId,
            String userName) {
        
        log.info("Executing agent {} for test case {} by user {}", agentName, testCaseId, userName);
        
        // Создаем контекст с параметрами
        Map<String, Object> payload = new HashMap<>(params);
        payload.put("testCaseId", testCaseId);
        payload.put("projectId", projectId);
        payload.put("userName", userName);
        
        AgentContext context = new AgentContext(payload);
        UUID executionId = UUID.randomUUID();
        
        // Начинаем запись истории
        return historyService.startExecutionForTestCase(
                agentName, params, null, executionId, testCaseId, projectId)
            .flatMap(history -> 
                // Выполняем агент
                orchestratorService.invokeAndGetFinalResult(agentName, context)
                    .flatMap(result -> {
                        if (result == null) {
                            return Mono.just(createEmptyResult(history, agentName));
                        }
                        
                        // Завершаем запись истории
                        return historyService.completeExecution(history.getId(), result)
                            .map(completed -> AgentExecutionResult.from(completed, result));
                    })
                    .onErrorResume(error -> {
                        log.error("Agent {} failed for test case {}: {}", 
                                agentName, testCaseId, error.getMessage());
                        return historyService.failExecution(history.getId(), error.getMessage())
                            .map(failed -> AgentExecutionResult.fromError(failed, error.getMessage()));
                    })
            )
            .doOnSuccess(result -> log.info("Agent {} completed for test case {} with status {}", 
                    agentName, testCaseId, result.status()));
    }

    /**
     * Выполнить агент для проекта.
     *
     * @param agentName имя агента
     * @param params    параметры выполнения
     * @param projectId ID проекта
     * @param userName  имя пользователя
     * @return результат выполнения
     */
    public Mono<AgentExecutionResult> executeAgentForProject(
            String agentName,
            Map<String, Object> params,
            UUID projectId,
            String userName) {
        
        log.info("Executing agent {} for project {} by user {}", agentName, projectId, userName);
        
        // Создаем контекст с параметрами
        Map<String, Object> payload = new HashMap<>(params);
        payload.put("projectId", projectId);
        payload.put("userName", userName);
        
        AgentContext context = new AgentContext(payload);
        UUID executionId = UUID.randomUUID();
        
        // Начинаем запись истории
        return historyService.startExecution(agentName, params, null, executionId)
            .flatMap(history -> {
                history.setProjectId(projectId);
                return historyService.getById(history.getId());
            })
            .flatMap(history -> 
                // Выполняем агент
                orchestratorService.invokeAndGetFinalResult(agentName, context)
                    .flatMap(result -> {
                        if (result == null) {
                            return Mono.just(createEmptyResult(history, agentName));
                        }
                        
                        // Завершаем запись истории
                        return historyService.completeExecution(history.getId(), result)
                            .map(completed -> AgentExecutionResult.from(completed, result));
                    })
                    .onErrorResume(error -> {
                        log.error("Agent {} failed for project {}: {}", 
                                agentName, projectId, error.getMessage());
                        return historyService.failExecution(history.getId(), error.getMessage())
                            .map(failed -> AgentExecutionResult.fromError(failed, error.getMessage()));
                    })
            )
            .doOnSuccess(result -> log.info("Agent {} completed for project {} with status {}", 
                    agentName, projectId, result.status()));
    }

    /**
     * Выполнить пайплайн для проекта.
     *
     * @param pipelineName имя пайплайна
     * @param params       параметры выполнения
     * @param projectId    ID проекта
     * @param userName     имя пользователя
     * @return результат выполнения
     */
    public Mono<AgentExecutionResult> executePipelineForProject(
            String pipelineName,
            Map<String, Object> params,
            UUID projectId,
            String userName) {
        
        log.info("Executing pipeline {} for project {} by user {}", pipelineName, projectId, userName);
        
        UUID executionId = UUID.randomUUID();
        
        // Публикуем событие старта
        eventService.publishStarted(executionId, pipelineName);
        
        // Создаем контекст с параметрами
        Map<String, Object> payload = new HashMap<>(params);
        payload.put("projectId", projectId);
        payload.put("userName", userName);
        payload.put("executionId", executionId);
        
        AgentContext context = new AgentContext(payload);
        
        // Выполняем пайплайн
        return orchestratorService.invokeAndGetFinalResult(pipelineName, context)
            .doOnNext(result -> {
                // Публикуем событие завершения этапа
                if (result != null) {
                    eventService.publishStageCompleted(
                        executionId, pipelineName, 
                        0, 1,
                        "completed",
                        result.details()
                    );
                }
            })
            .map(result -> {
                if (result == null) {
                    eventService.publishFailed(executionId, pipelineName, "No results returned");
                    return AgentExecutionResult.empty(executionId, pipelineName);
                }
                
                // Публикуем событие завершения
                eventService.publishCompleted(executionId, pipelineName, result.details());
                
                return new AgentExecutionResult(
                    executionId,
                    pipelineName,
                    result.status() == AgentResult.Status.SUCCESS 
                        ? AgentExecutionHistory.Status.SUCCESS 
                        : AgentExecutionHistory.Status.FAILURE,
                    result.summary(),
                    result.details(),
                    0L,
                    null
                );
            })
            .onErrorResume(error -> {
                log.error("Pipeline {} failed for project {}: {}", 
                        pipelineName, projectId, error.getMessage());
                eventService.publishFailed(executionId, pipelineName, error.getMessage());
                return Mono.just(AgentExecutionResult.fromError(executionId, pipelineName, error.getMessage()));
            })
            .doOnSuccess(result -> log.info("Pipeline {} completed for project {} with status {}", 
                    pipelineName, projectId, result.status()));
    }

    private AgentExecutionResult createEmptyResult(AgentExecutionHistory history, String agentName) {
        return new AgentExecutionResult(
            history.getId(),
            agentName,
            AgentExecutionHistory.Status.FAILURE,
            "No results returned from agent",
            Map.of(),
            0L,
            null
        );
    }

    /**
     * Результат выполнения агента.
     */
    public record AgentExecutionResult(
        UUID executionId,
        String agentName,
        AgentExecutionHistory.Status status,
        String summary,
        Map<String, Object> result,
        long durationMs,
        OffsetDateTime completedAt
    ) {
        public static AgentExecutionResult from(AgentExecutionHistory history, AgentResult result) {
            return new AgentExecutionResult(
                history.getId(),
                history.getAgentName(),
                history.getStatus(),
                history.getSummary(),
                history.getOutputResult(),
                history.getDurationMs() != null ? history.getDurationMs() : 0,
                history.getCompletedAt()
            );
        }

        public static AgentExecutionResult fromError(AgentExecutionHistory history, String errorMessage) {
            return new AgentExecutionResult(
                history.getId(),
                history.getAgentName(),
                AgentExecutionHistory.Status.FAILURE,
                errorMessage,
                Map.of("error", errorMessage),
                history.getDurationMs() != null ? history.getDurationMs() : 0,
                history.getCompletedAt()
            );
        }

        public static AgentExecutionResult fromError(UUID executionId, String agentName, String errorMessage) {
            return new AgentExecutionResult(
                executionId,
                agentName,
                AgentExecutionHistory.Status.FAILURE,
                errorMessage,
                Map.of("error", errorMessage),
                0L,
                null
            );
        }

        public static AgentExecutionResult empty(UUID executionId, String agentName) {
            return new AgentExecutionResult(
                executionId,
                agentName,
                AgentExecutionHistory.Status.FAILURE,
                "No results returned",
                Map.of(),
                0L,
                null
            );
        }
    }
}