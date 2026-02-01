package com.example.ragollama.indexing;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "app.indexing.test-files.scheduler.enabled", havingValue = "true")
public class TestFileIndexingScheduler {

    private final TestFileIndexerService indexerService;

    @Scheduled(cron = "${app.indexing.test-files.scheduler.cron}")
    public void runScheduledIndexing() {
        log.info("Планировщик инициирует задачу индексации тест-кейсов...");
        indexerService.indexAllTestFiles()
                .subscribe(
                        count -> log.debug("Фоновая задача индексации успешно завершена."),
                        error -> log.error("Критическая ошибка в фоновой задаче индексации.", error)
                );
    }
}
