package com.svedentsov.qa.schedule.dto;

import java.util.List;

public record ScheduleTimelineFilterOptions(
        List<String> statuses,
        List<String> handlers,
        List<String> triggerTypes,
        List<String> targetTypes,
        List<String> projects
) {
    public ScheduleTimelineFilterOptions {
        statuses = statuses == null ? List.of() : List.copyOf(statuses);
        handlers = handlers == null ? List.of() : List.copyOf(handlers);
        triggerTypes = triggerTypes == null ? List.of() : List.copyOf(triggerTypes);
        targetTypes = targetTypes == null ? List.of() : List.copyOf(targetTypes);
        projects = projects == null ? List.of() : List.copyOf(projects);
    }
}
