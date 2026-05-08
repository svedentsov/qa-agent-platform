package com.svedentsov.qa.schedule.dto;

public record JobActionAvailability(
        boolean canRunNow,
        boolean canStop,
        boolean canToggleEnabled,
        boolean canCopyParameters
) {}
