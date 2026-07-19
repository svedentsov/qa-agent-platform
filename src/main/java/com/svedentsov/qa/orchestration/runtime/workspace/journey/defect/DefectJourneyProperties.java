package com.svedentsov.qa.orchestration.runtime.workspace.journey.defect;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * Измеримые пределы анализа J3.
 */
@Component
@ConfigurationProperties(prefix = "app.agent-workflow.defect-journey")
public class DefectJourneyProperties {

    private int minimumHistoryRuns = 10;
    private int minimumRootCauseConfidenceBasisPoints = 7_000;
    private int maximumFailureClusters = 2_000;

    public int getMinimumHistoryRuns() {
        return minimumHistoryRuns;
    }

    public void setMinimumHistoryRuns(int minimumHistoryRuns) {
        this.minimumHistoryRuns = minimumHistoryRuns;
    }

    public int getMinimumRootCauseConfidenceBasisPoints() {
        return minimumRootCauseConfidenceBasisPoints;
    }

    public void setMinimumRootCauseConfidenceBasisPoints(int value) {
        this.minimumRootCauseConfidenceBasisPoints = value;
    }

    public int getMaximumFailureClusters() {
        return maximumFailureClusters;
    }

    public void setMaximumFailureClusters(int maximumFailureClusters) {
        this.maximumFailureClusters = maximumFailureClusters;
    }
}
