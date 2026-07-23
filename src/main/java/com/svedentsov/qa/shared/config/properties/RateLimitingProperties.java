package com.svedentsov.qa.shared.config.properties;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.util.List;

@Validated
@ConfigurationProperties(prefix = "app.rate-limiting")
@Getter
@Setter
public class RateLimitingProperties {

    private boolean enabled;
    @Min(100)
    private int maxBuckets = 10_000;
    @NotEmpty
    private List<Limit> limits;

    @Getter
    @Setter
    public static class Limit {
        @NotBlank
        private String endpoint;
        @Min(1)
        private long capacity;
        @Min(1)
        private long refillPeriodMinutes;
    }
}
