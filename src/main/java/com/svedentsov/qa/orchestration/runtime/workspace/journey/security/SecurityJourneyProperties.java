package com.svedentsov.qa.orchestration.runtime.workspace.journey.security;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/** Пороговые значения J5, влияющие на подтверждение и итоговую оценку. */
@Component
@ConfigurationProperties(prefix = "app.agent-workflow.security-journey")
public class SecurityJourneyProperties {

    private int maximumScenarios = 10_000;
    private int minimumConfirmedSastConfidenceBasisPoints = 8_000;

    public int getMaximumScenarios() {
        return maximumScenarios;
    }

    public void setMaximumScenarios(int maximumScenarios) {
        this.maximumScenarios = maximumScenarios;
    }

    public int getMinimumConfirmedSastConfidenceBasisPoints() {
        return minimumConfirmedSastConfidenceBasisPoints;
    }

    public void setMinimumConfirmedSastConfidenceBasisPoints(int value) {
        this.minimumConfirmedSastConfidenceBasisPoints = value;
    }
}
