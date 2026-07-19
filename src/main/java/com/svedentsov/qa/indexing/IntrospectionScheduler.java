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
@ConditionalOnProperty(name = "app.introspection.enabled", havingValue = "true")
public class IntrospectionScheduler {

    private final CodebaseIndexerService indexerService;

    @Scheduled(cron = "${app.introspection.cron}")
    public Mono<Void> runScheduledIntrospection() {
        log.info("Планировщик запускает фоновую задачу интроспекции...");
        return indexerService.indexCodebaseAsync().then();
    }
}
