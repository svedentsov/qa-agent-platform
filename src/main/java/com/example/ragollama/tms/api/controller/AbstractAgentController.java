package com.example.ragollama.tms.api.controller;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.tms.application.service.AgentContextBuilder;
import com.example.ragollama.tms.application.service.AgentExecutionService;
import io.swagger.v3.oas.annotations.Operation;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import reactor.core.publisher.Mono;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Базовый абстрактный контроллер для AI-агентов.
 * Предоставляет унифицированные методы для запуска агентов.
 * 
 * @see AgentExecutionService
 * @see AgentContextBuilder
 */
@Slf4j
@RequiredArgsConstructor
public abstract class AbstractAgentController {

    protected final AgentExecutionService agentExecutionService;
    protected final AgentContextBuilder contextBuilder;

    // ==================== Execute For TestCase ====================

    /**
     * Выполняет агента для тест-кейса.
     *
     * @param agentName  имя агента
     * @param testCaseId ID тест-кейса
     * @param projectId  ID проекта
     * @return результат выполнения
     */
    protected Mono<ResponseEntity<AgentResult>> executeForTestCase(
            String agentName,
            UUID testCaseId,
            UUID projectId) {
        
        AgentContext context = contextBuilder.forTestCaseInProject(testCaseId, projectId);
        return agentExecutionService.executeAgent(agentName, context)
                .map(ResponseEntity::ok);
    }

    /**
     * Выполняет агента для тест-кейса с дополнительными параметрами.
     *
     * @param agentName       имя агента
     * @param testCaseId      ID тест-кейса
     * @param projectId       ID проекта
     * @param additionalParams дополнительные параметры
     * @return результат выполнения
     */
    protected Mono<ResponseEntity<AgentResult>> executeForTestCase(
            String agentName,
            UUID testCaseId,
            UUID projectId,
            Map<String, Object> additionalParams) {
        
        AgentContext context = contextBuilder.create(
                AgentContextBuilder.Params.create()
                        .testCaseId(testCaseId)
                        .projectId(projectId)
                        .inputAll(additionalParams)
        );
        
        return agentExecutionService.executeAgent(agentName, context)
                .map(ResponseEntity::ok);
    }

    // ==================== Execute For Project ====================

    /**
     * Выполняет агента для проекта.
     *
     * @param agentName имя агента
     * @param projectId ID проекта
     * @return результат выполнения
     */
    protected Mono<ResponseEntity<AgentResult>> executeForProject(
            String agentName,
            UUID projectId) {
        
        AgentContext context = contextBuilder.forProject(projectId);
        return agentExecutionService.executeAgent(agentName, context)
                .map(ResponseEntity::ok);
    }

    /**
     * Выполняет агента для проекта с дополнительными параметрами.
     *
     * @param agentName       имя агента
     * @param projectId       ID проекта
     * @param additionalParams дополнительные параметры
     * @return результат выполнения
     */
    protected Mono<ResponseEntity<AgentResult>> executeForProject(
            String agentName,
            UUID projectId,
            Map<String, Object> additionalParams) {
        
        AgentContext context = contextBuilder.create(
                AgentContextBuilder.Params.create()
                        .projectId(projectId)
                        .inputAll(additionalParams)
        );
        
        return agentExecutionService.executeAgent(agentName, context)
                .map(ResponseEntity::ok);
    }

    // ==================== Execute With Context ====================

    /**
     * Выполняет агента с произвольным контекстом.
     *
     * @param agentName имя агента
     * @param context   контекст выполнения
     * @return результат выполнения
     */
    protected Mono<ResponseEntity<AgentResult>> executeWithContext(
            String agentName,
            AgentContext context) {
        
        return agentExecutionService.executeAgent(agentName, context)
                .map(ResponseEntity::ok);
    }

    /**
     * Выполняет агента с параметрами.
     *
     * @param agentName имя агента
     * @param params    параметры выполнения
     * @return результат выполнения
     */
    protected Mono<ResponseEntity<AgentResult>> executeWithParams(
            String agentName,
            AgentContextBuilder.Params params) {
        
        AgentContext context = contextBuilder.create(params);
        return agentExecutionService.executeAgent(agentName, context)
                .map(ResponseEntity::ok);
    }

    // ==================== Execute Parallel ====================

    /**
     * Выполняет несколько агентов параллельно.
     *
     * @param agentNames список имён агентов
     * @param context    общий контекст
     * @return карта результатов по имени агента
     */
    protected Mono<ResponseEntity<Map<String, AgentResult>>> executeParallel(
            java.util.List<String> agentNames,
            AgentContext context) {
        
        java.util.List<Mono<Map.Entry<String, AgentResult>>> monos = agentNames.stream()
                .map(name -> agentExecutionService.executeAgent(name, context)
                        .map(result -> Map.entry(name, result)))
                .toList();
        
        return Mono.zip(monos, results -> {
            Map<String, AgentResult> resultMap = new HashMap<>();
            for (Object obj : results) {
                @SuppressWarnings("unchecked")
                Map.Entry<String, AgentResult> entry = (Map.Entry<String, AgentResult>) obj;
                resultMap.put(entry.getKey(), entry.getValue());
            }
            return resultMap;
        }).map(ResponseEntity::ok);
    }

    // ==================== Helper Methods ====================

    /**
     * Создаёт карту параметров.
     */
    protected Map<String, Object> params(Object... keyValues) {
        Map<String, Object> map = new HashMap<>();
        for (int i = 0; i < keyValues.length; i += 2) {
            if (i + 1 < keyValues.length) {
                map.put(keyValues[i].toString(), keyValues[i + 1]);
            }
        }
        return map;
    }
}