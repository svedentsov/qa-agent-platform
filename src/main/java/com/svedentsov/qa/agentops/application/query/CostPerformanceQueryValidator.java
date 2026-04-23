package com.svedentsov.qa.agentops.application.query;

import com.svedentsov.qa.agentops.api.dto.request.CostPerformanceQuery;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Set;

@Component
public class CostPerformanceQueryValidator {

    private static final Set<String> SUPPORTED_GRANULARITIES = Set.of("hour", "day", "week");

    public void validate(CostPerformanceQuery query) {
        if (query.start() == null || query.end() == null) {
            throw new IllegalArgumentException("start and end are required");
        }
        if (query.start().isAfter(query.end())) {
            throw new IllegalArgumentException("start must be before end");
        }
        if (!SUPPORTED_GRANULARITIES.contains(query.granularity())) {
            throw new IllegalArgumentException("granularity must be one of: hour, day, week");
        }
        if ((query.compareStart() == null) != (query.compareEnd() == null)) {
            throw new IllegalArgumentException("compareStart and compareEnd must be provided together");
        }
        if (query.compareStart() != null && query.compareStart().isAfter(query.compareEnd())) {
            throw new IllegalArgumentException("compareStart must be before compareEnd");
        }
        Duration requested = Duration.between(query.start(), query.end());
        if (requested.toDays() > 365) {
            throw new IllegalArgumentException("period is too large; max supported is 365 days");
        }
    }
}
