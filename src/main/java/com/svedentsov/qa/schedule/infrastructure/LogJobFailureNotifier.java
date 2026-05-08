package com.svedentsov.qa.schedule.infrastructure;

import com.svedentsov.qa.schedule.entity.ScheduledJob;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

@Component
public class LogJobFailureNotifier implements JobFailureNotifier {

    private static final Logger log = LoggerFactory.getLogger(LogJobFailureNotifier.class);

    @Override
    public void onJobFailed(ScheduledJob job, Throwable error) {
        log.error("Задача завершилась с ошибкой: id={}, name={}, error={}", job.getId(), job.getName(), error.getMessage());
    }
}
