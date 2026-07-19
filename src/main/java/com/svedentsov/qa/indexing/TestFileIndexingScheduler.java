package com.svedentsov.qa.indexing;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "app.indexing.test-files.scheduler.enabled", havingValue = "true")
public class TestFileIndexingScheduler {

    private final TestFileIndexerService indexerService;

    @Scheduled(cron = "${app.indexing.test-files.scheduler.cron}")
    public Mono<Void> runScheduledIndexing() {
        log.info("Планировщик инициирует задачу индексации тест-кейсов...");
        return indexerService.indexAllTestFiles()
                .doOnSuccess(count -> log.debug("Фоновая задача индексации успешно завершена."))
                .doOnError(error -> log.error("Критическая ошибка в фоновой задаче индексации.", error))
                .then();
    }
}
