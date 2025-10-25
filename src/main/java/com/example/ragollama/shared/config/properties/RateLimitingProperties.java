package com.example.ragollama.shared.config.properties;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.util.List;

/**
 * Типобезопасная конфигурация для сервиса ограничения частоты запросов.
 */
@Validated
@ConfigurationProperties(prefix = "app.rate-limiting")
@Getter
@Setter // Используем Getter/Setter, чтобы Spring мог заполнить поля
public class RateLimitingProperties {

    private boolean enabled;
    @NotEmpty
    private List<Limit> limits;

    /**
     * Конфигурация одного лимита.
     */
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
