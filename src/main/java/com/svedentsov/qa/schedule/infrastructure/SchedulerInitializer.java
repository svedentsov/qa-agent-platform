package com.svedentsov.qa.schedule.infrastructure;

import com.svedentsov.qa.schedule.service.ScheduleService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import reactor.core.scheduler.Schedulers;

import java.time.Duration;

@Component
public class SchedulerInitializer {

    private static final Logger log = LoggerFactory.getLogger(SchedulerInitializer.class);
    private final ScheduleService scheduleService;

    public SchedulerInitializer(ScheduleService scheduleService) {
        this.scheduleService = scheduleService;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void onApplicationReady() {
        log.info("Initializing scheduler service");
        Schedulers.boundedElastic().schedulePeriodically(
                () -> scheduleService.executeDueJobs()
                        .subscribe(),
                0,
                1000,
                java.util.concurrent.TimeUnit.MILLISECONDS
        );
    }
}
