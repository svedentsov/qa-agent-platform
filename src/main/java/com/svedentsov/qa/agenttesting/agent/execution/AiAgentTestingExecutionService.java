package com.svedentsov.qa.agenttesting.agent.execution;

import com.svedentsov.qa.agenttesting.agent.core.AiAgentTestingContext;
import com.svedentsov.qa.agenttesting.agent.core.AiAgentTestingExecutionReport;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
@Slf4j
public class AiAgentTestingExecutionService {

    private final StrategyResolver strategyResolver;

    public AiAgentTestingExecutionService(StrategyResolver strategyResolver) {
        this.strategyResolver = strategyResolver;
    }

    public Mono<AiAgentTestingExecutionReport> execute(
            AiAgentTestingContext context,
            AiAgentTestingExecutionPlan plan
    ) {
        UUID executionId = context != null && context.runId() != null
                ? context.runId()
                : UUID.randomUUID();
        AiAgentTestingContext safeContext = safeContext(context, executionId);

        AiAgentTestingExecutionMode resolvedMode = plan == null
                ? AiAgentTestingExecutionMode.ADAPTIVE
                : plan.mode();
        AiAgentTestingExecutionPlan safePlan = plan == null
                ? new AiAgentTestingExecutionPlan(resolvedMode, List.of(), false)
                : plan;

        log.info(
                "AI Agent Testing execution started for agent={} mode={} skills={}",
                safeContext.agentName(),
                safePlan.mode(),
                safePlan.skillNames()
        );

        AiAgentTestingExecutionStrategy strategy = strategyResolver.resolve(resolvedMode);
        log.debug("AI Agent Testing strategy selected: {}", strategy.getClass().getSimpleName());

        Map<String, Object> metadata = Map.of(
                "executionId", executionId,
                "requestedMode", safePlan.mode().name(),
                "requestedSkills", safePlan.skillNames(),
                "failFast", safePlan.failFast(),
                "plannedAt", OffsetDateTime.now().toString()
        );

        return strategy.execute(safeContext, safePlan)
                .map(report -> report.withMetadata(metadata))
                .doOnNext(report -> log.info(
                        "AI Agent Testing execution completed for agent={} mode={} success={} fail={}",
                        safeContext.agentName(),
                        report.mode(),
                        report.successCount(),
                        report.failureCount()
                ))
                .onErrorResume(error -> {
                    log.error("AI Agent Testing execution failed for agent={} mode={}: {}",
                            safeContext.agentName(),
                            safePlan.mode(),
                            error.getMessage(),
                            error
                    );
                    return Mono.error(new IllegalStateException("AI Agent Testing execution failed: " + error.getMessage(), error));
                });
    }

    private AiAgentTestingContext safeContext(AiAgentTestingContext context, UUID runId) {
        if (context == null) {
            return new AiAgentTestingContext(
                    runId,
                    "unknown-agent",
                    null,
                    null,
                    Map.of(),
                    Map.of(),
                    Map.of(),
                    Map.of(),
                    Map.of(),
                    Map.of(),
                    Map.of(),
                    Map.of(),
                    Map.of()
            );
        }

        return new AiAgentTestingContext(
                runId,
                safeAgentName(context.agentName()),
                context.scenarioId(),
                context.scenarioVersionId(),
                context.inputPayload(),
                context.expectedBehavior(),
                context.policyConstraints(),
                context.qualityProfile(),
                context.modelConfig(),
                context.parsedOutput(),
                context.metrics(),
                context.baseline(),
                context.metadata()
                        .entrySet()
                        .stream()
                        .filter(entry -> !"executionId".equals(entry.getKey()))
                        .collect(java.util.stream.Collectors.toMap(
                                Map.Entry::getKey,
                                Map.Entry::getValue,
                                (left, right) -> left,
                                java.util.LinkedHashMap::new
                        ))
        );
    }

    private String safeAgentName(String agentName) {
        return (agentName == null || agentName.isBlank()) ? "unknown-agent" : agentName;
    }
}

