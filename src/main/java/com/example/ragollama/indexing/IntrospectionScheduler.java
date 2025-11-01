package com.example.ragollama.indexing;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Планировщик для периодического запуска задачи интроспекции (индексации собственной кодовой базы).
 * <p>
 * Активируется свойством {@code app.introspection.enabled=true}.
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "app.introspection.enabled", havingValue = "true")
public class IntrospectionScheduler {

    private final CodebaseIndexerService indexerService;

    /**
     * Запускает полную индексацию собственной кодовой базы по расписанию.
     */
    @Scheduled(cron = "${app.introspection.cron}")
    public void runScheduledIntrospection() {
        log.info("Планировщик запускает фоновую задачу интроспекции...");
        indexerService.indexCodebaseAsync().subscribe();
    }
}
