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
@ConditionalOnProperty(name = "app.curation.scheduler.enabled", havingValue = "true")
public class KnowledgeCurationScheduler {
    private final AgentPipelineExecutionService orchestratorService;

    @Scheduled(cron = "${app.curation.scheduler.cron}")
    public void runScheduledCuration() {
        log.info("Планировщик запускает фоновую задачу курирования базы знаний...");
        orchestratorService.runPipeline("knowledge-curation-pipeline", new AgentContext(Map.of()))
                .subscribe(
                        result -> log.info("Задача курирования успешно завершена."),
                        ex -> log.error("Задача курирования завершилась с ошибкой.", ex)
                );
    }
}
