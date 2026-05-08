package com.svedentsov.qa.schedule.model;

import com.svedentsov.qa.schedule.entity.ScheduledJob;

public interface ResultProducingJobHandler extends JobHandler {

    JobExecutionResult executeWithResult(ScheduledJob job) throws Exception;

    @Override
    default void execute(ScheduledJob job) throws Exception {
        JobExecutionResult result = executeWithResult(job);
        if (!result.success()) {
            throw new IllegalStateException(result.message());
        }
    }
}
