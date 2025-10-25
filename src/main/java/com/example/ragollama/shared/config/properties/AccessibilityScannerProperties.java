package com.example.ragollama.shared.config.properties;

import jakarta.validation.constraints.NotBlank;
import org.hibernate.validator.constraints.URL;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Типобезопасная конфигурация для клиента сканера доступности.
 *
 * @param baseUrl Базовый URL внешнего сервиса сканирования.
 */
@Validated
@ConfigurationProperties(prefix = "app.integrations.accessibility-scanner")
public record AccessibilityScannerProperties(
        @NotBlank @URL String baseUrl
) {
}
