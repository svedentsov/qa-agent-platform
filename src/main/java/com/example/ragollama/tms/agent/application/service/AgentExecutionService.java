package com.example.ragollama.tms.agent.application.service;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentOrchestratorService;
import com.example.ragollama.agent.AgentResult;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

/**
 * Сервис для запуска агентов в контексте тест-кейсов.
 * Обеспечивает прямой вызов агентов через оркестратор.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AgentExecutionService {

    private final AgentOrchestratorService orchestratorService;

    /**
     * Выполнить агент с готовым контекстом.
     * Использует invokeSingle для прямого вызова агента без пайплайна.
     *
     * @param agentName имя агента
     * @param context   контекст выполнения
     * @return результат выполнения агента
     */
    public Mono<AgentResult> executeAgent(String agentName, AgentContext context) {
        log.info("Executing agent {} with context", agentName);

        return orchestratorService.invokeSingle(agentName, context)
                .doOnNext(result -> log.info("Agent {} completed with status {}",
                        agentName, result != null ? result.status() : "null"))
                .onErrorResume(error -> {
                    log.error("Agent {} failed: {}", agentName, error.getMessage());
                    return Mono.just(AgentResult.failure(agentName, error.getMessage()));
                });
    }
}
