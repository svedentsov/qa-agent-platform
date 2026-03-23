package com.example.ragollama.tms.agent.api.controller;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.tms.agent.application.service.AgentContextBuilder;
import com.example.ragollama.tms.agent.application.service.AgentExecutionService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import reactor.core.publisher.Mono;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Базовый абстрактный контроллер для AI-агентов.
 * Предоставляет унифицированные методы для запуска агентов.
 * <p>
 * Наследники должны быть аннотированы @RestController и вызывать super() в конструкторе,
 * либо использовать @RequiredArgsConstructor с final полями для agentExecutionService и contextBuilder.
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
    protected Mono<ResponseEntity<AgentResult>> executeForTestCase(String agentName, UUID testCaseId, UUID projectId) {
        AgentContext context = contextBuilder.forTestCaseInProject(testCaseId, projectId);
        return agentExecutionService.executeAgent(agentName, context)
                .map(ResponseEntity::ok);
    }

    /**
     * Выполняет агента для тест-кейса с дополнительными параметрами.
     *
     * @param agentName        имя агента
     * @param testCaseId       ID тест-кейса
     * @param projectId        ID проекта
     * @param additionalParams дополнительные параметры
     * @return результат выполнения
     */
    protected Mono<ResponseEntity<AgentResult>> executeForTestCase(String agentName, UUID testCaseId, UUID projectId, Map<String, Object> additionalParams) {
        AgentContext context = contextBuilder.create(
                AgentContextBuilder.Params.create()
                        .testCaseId(testCaseId)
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
    protected Mono<ResponseEntity<AgentResult>> executeWithContext(String agentName, AgentContext context) {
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
            List<String> agentNames,
            AgentContext context) {

        List<Mono<Map.Entry<String, AgentResult>>> monos = agentNames.stream()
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
}
