package com.svedentsov.qa.agent.analytics.model;

import java.util.List;

public record RegressionRiskReport(
        List<FileRiskProfile> riskProfiles
) {
}
