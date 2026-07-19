package com.svedentsov.qa.optimization;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "app.optimization.index.enabled", havingValue = "true")
public class IndexOptimizerScheduler {

    private final IndexOptimizerService indexOptimizerService;

    @Scheduled(cron = "${app.optimization.index.cron}")
    public Mono<Void> runScheduledIndexOptimization() {
        log.info("Планировщик запускает фоновую задачу оптимизации индекса...");
        return indexOptimizerService.runOptimizationAsync();
    }
}
