package com.svedentsov.qa.schedule.infrastructure;

import com.svedentsov.qa.schedule.service.ScheduleService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.concurrent.atomic.AtomicBoolean;

@Component
public class SchedulerInitializer {

    private static final Logger log = LoggerFactory.getLogger(SchedulerInitializer.class);
    private final ScheduleService scheduleService;
    private final AtomicBoolean dueJobsPolling = new AtomicBoolean();
    private final AtomicBoolean dueRetriesPolling = new AtomicBoolean();

    public SchedulerInitializer(ScheduleService scheduleService) {
        this.scheduleService = scheduleService;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void onApplicationReady() {
        log.info("Schedule service initialized");
    }

    @Scheduled(fixedDelay = 1000)
    public Mono<Void> pollDueJobs() {
        return Mono.defer(() -> {
            if (!dueJobsPolling.compareAndSet(false, true)) {
                return Mono.empty();
            }
            return scheduleService.executeDueJobs()
                    .then()
                    .doOnError(error -> log.error("Failed to execute due scheduled jobs", error))
                    .doFinally(signalType -> dueJobsPolling.set(false));
        });
    }

    @Scheduled(fixedDelay = 1000)
    public Mono<Void> pollDueRetries() {
        return Mono.defer(() -> {
            if (!dueRetriesPolling.compareAndSet(false, true)) {
                return Mono.empty();
            }
            return scheduleService.executeDueRetries()
                    .then()
                    .doOnError(error -> log.error("Failed to execute due scheduled retries", error))
                    .doFinally(signalType -> dueRetriesPolling.set(false));
        });
    }
}
