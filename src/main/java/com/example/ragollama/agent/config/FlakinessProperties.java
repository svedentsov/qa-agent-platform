package com.example.ragollama.agent.config;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties(prefix = "app.analysis.flakiness")
public record FlakinessProperties(
        @Min(1) @Max(100) double failureRateThreshold,
        @Min(2) long minRunsThreshold
) {
}
