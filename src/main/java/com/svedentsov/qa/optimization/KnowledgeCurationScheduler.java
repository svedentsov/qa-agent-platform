package com.svedentsov.qa.optimization;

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

@Component
@Slf4j
@RequiredArgsConstructor
@ConditionalOnProperty(name = "app.curation.scheduler.enabled", havingValue = "true")
public class KnowledgeCurationScheduler {
    private static final String PIPELINE_NAME = "knowledge-curation-pipeline";

    private final AgentPipelineExecutionService orchestratorService;

    @Scheduled(cron = "${app.curation.scheduler.cron}")
    public Mono<Void> runScheduledCuration() {
        log.info("Планировщик запускает фоновую задачу курирования базы знаний...");
        return orchestratorService.runPipeline(PIPELINE_NAME, new AgentContext(Map.of()))
                .map(KnowledgeCurationScheduler::requireSuccessfulResults)
                .doOnSuccess(result -> log.info("Задача курирования успешно завершена."))
                .doOnError(ex -> log.error("Задача курирования завершилась с ошибкой.", ex))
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
