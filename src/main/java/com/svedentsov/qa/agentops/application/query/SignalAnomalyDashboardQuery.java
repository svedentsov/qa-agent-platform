package com.svedentsov.qa.agentops.application.query;

import java.time.Instant;
import java.util.UUID;

public record SignalAnomalyDashboardQuery(
        UUID projectId,
        UUID modelVersionId,
        Instant start,
        Instant end,
        Instant compareStart,
        Instant compareEnd,
        Instant anomalyStart,
        Instant anomalyEnd,
        String agentName,
        String agentLevel,
        String environment,
        String severity,
        String status,
        String signalCode,
        int limit,
        int relatedRunLimit
) {

    public SignalAnomalyDashboardQuery withSignalCode(String selectedSignalCode) {
        return new SignalAnomalyDashboardQuery(
                projectId,
                modelVersionId,
                start,
                end,
                compareStart,
                compareEnd,
                anomalyStart,
                anomalyEnd,
                agentName,
                agentLevel,
                environment,
                severity,
                status,
                selectedSignalCode,
                limit,
                relatedRunLimit
        );
    }
}
