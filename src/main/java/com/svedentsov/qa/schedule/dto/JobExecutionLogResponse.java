package com.svedentsov.qa.schedule.dto;

import java.util.List;

public record JobExecutionLogResponse(
        Long jobExecutionId,
        List<JobExecutionLogEntryResponse> items,
        PageMeta page
) {}
