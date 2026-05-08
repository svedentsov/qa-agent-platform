package com.svedentsov.qa.schedule.dto;

import com.svedentsov.qa.schedule.model.JobStatus;

public record RelatedScheduleMapping(
        Long jobId,
        String jobName,
        String cronExpression,
        String timeZone,
        boolean enabled,
        JobStatus status
) {
}
