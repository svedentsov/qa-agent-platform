package com.svedentsov.qa.schedule.dto;

import java.util.List;

public record ScheduleAuditResponse(
        Long scheduledJobId,
        List<ScheduleAuditEventResponse> items,
        PageMeta page
) {}
