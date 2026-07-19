package com.svedentsov.qa.agent.autonomy;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentPipelineExecutionService;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.shared.exception.PipelineContractException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Map;

@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "app.health-monitor.scheduler.enabled", havingValue = "true")
public class HealthMonitorScheduler {
    private static final String PIPELINE_NAME = "health-monitor-pipeline";

    private final AgentPipelineExecutionService orchestratorService;

    @Scheduled(cron = "${app.health-monitor.scheduler.cron}")
    public Mono<Void> runAutonomousHealthCheck() {
        log.info("Планировщик запускает автономный аудит здоровья проекта...");
        return orchestratorService.runPipeline(PIPELINE_NAME, new AgentContext(Map.of("days", 30)))
                .map(HealthMonitorScheduler::requireSuccessfulResults)
                .doOnSuccess(result -> log.info("Автономный аудит здоровья проекта успешно завершен."))
                .doOnError(ex -> log.error("Автономный аудит здоровья проекта завершился с ошибкой.", ex))
                .then();
    }

    private static List<AgentResult> requireSuccessfulResults(List<AgentResult> results) {
        for (AgentResult result : results) {
            if (result != null && result.status() == AgentResult.Status.FAILURE) {
                throw new PipelineContractException(
                        "Scheduled pipeline '%s' reported FAILURE from agent '%s': %s"
                                .formatted(PIPELINE_NAME, result.agentName(), result.summary())
                );
            }
        }
        return results;
    }
}
