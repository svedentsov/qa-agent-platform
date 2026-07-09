package com.svedentsov.qa.optimization;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentPipelineExecutionService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.Map;

@Component
@Slf4j
@RequiredArgsConstructor
@ConditionalOnProperty(name = "app.optimization.guardian.scheduler.enabled", havingValue = "true")
public class KnowledgeGuardianScheduler {

    private final AgentPipelineExecutionService orchestratorService;

    @Scheduled(cron = "${app.optimization.guardian.scheduler.cron}")
    public void runScheduledConsistencyCheck() {
        log.info("Планировщик запускает фоновую задачу аудита консистентности базы знаний...");
        orchestratorService.runPipeline("knowledge-guardian-pipeline", new AgentContext(Map.of()))
                .subscribe(
                        result -> log.info("Задача аудита консистентности успешно завершена."),
                        ex -> log.error("Задача аудита консистентности завершилась с ошибкой.", ex)
                );
    }
}
