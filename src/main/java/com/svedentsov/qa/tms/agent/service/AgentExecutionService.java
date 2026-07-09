package com.svedentsov.qa.tms.agent.service;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentPipelineExecutionService;
import com.svedentsov.qa.agent.AgentResult;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

/**
 * Executes registered agents in a test-case context.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AgentExecutionService {

    private final AgentPipelineExecutionService orchestratorService;

    /**
     * Runs a single agent directly through the static pipeline executor.
     */
    public Mono<AgentResult> executeAgent(String agentName, AgentContext context) {
        log.info("Executing agent {} with context", agentName);

        return orchestratorService.runSingleAgent(agentName, context)
                .doOnNext(result -> log.info("Agent {} completed with status {}",
                        agentName, result != null ? result.status() : "null"))
                .onErrorResume(error -> {
                    log.error("Agent {} failed: {}", agentName, error.getMessage());
                    return Mono.just(AgentResult.failure(agentName, error.getMessage()));
                });
    }
}
