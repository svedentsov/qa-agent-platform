package com.example.ragollama.agent.config;

import jakarta.validation.constraints.Positive;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties(prefix = "app.analysis.cost-model")
public record CostProperties(
        @Positive double perDevHour,
        @Positive double perSupportTicket,
        @Positive double perLostUser
) {
}
