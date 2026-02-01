package com.example.ragollama.agent.config;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.util.Map;

@Validated
@ConfigurationProperties(prefix = "app.finops.quotas")
public record QuotaProperties(
        boolean enabled,
        @NotBlank String defaultTier,
        @NotNull Map<String, Tier> tiers,
        @NotNull Costs costs
) {
    public record Tier(@Positive long totalTokensLimit) {
    }

    public record Costs(double input, double output) {
    }
}
