package com.svedentsov.qa.schedule.dto;

import java.time.Instant;
import java.util.List;

public record JobExecutionHistoryResponse(
        Long scheduledJobId,
        Instant from,
        Instant to,
        String status,
        List<JobExecutionHistoryRow> items,
        PageMeta page
) {}
