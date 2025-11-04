package com.example.ragollama.optimization;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentOrchestratorService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * Планировщик для периодического запуска задачи проактивного курирования базы знаний.
 * <p>
 * Активируется свойством {@code app.curation.scheduler.enabled=true}.
 * В периоды низкой нагрузки запускает конвейер, который находит "сырые"
 * документы и обогащает их метаданными (summary, keywords, KVI score).
 */
@Component
@Slf4j
@RequiredArgsConstructor
@ConditionalOnProperty(name = "app.curation.scheduler.enabled", havingValue = "true")
public class KnowledgeCurationScheduler {
    private final AgentOrchestratorService orchestratorService;

    /**
     * Запускает конвейер `knowledge-curation-pipeline` по расписанию,
     * заданному в `application.yml` через свойство `app.curation.scheduler.cron`.
     */
    @Scheduled(cron = "${app.curation.scheduler.cron}")
    public void runScheduledCuration() {
        log.info("Планировщик запускает фоновую задачу курирования базы знаний...");
        orchestratorService.invoke("knowledge-curation-pipeline", new AgentContext(Map.of()))
                .subscribe(
                        result -> log.info("Задача курирования успешно завершена."),
                        ex -> log.error("Задача курирования завершилась с ошибкой.", ex)
                );
    }
}
