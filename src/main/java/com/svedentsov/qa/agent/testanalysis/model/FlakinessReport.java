package com.svedentsov.qa.agent.testanalysis.model;

import java.time.OffsetDateTime;
import java.util.List;

public record FlakinessReport(
        OffsetDateTime generatedAt,
        int analysisPeriodDays,
        double flakinessThreshold,
        List<FlakyTestInfo> flakyTests
) {
}
