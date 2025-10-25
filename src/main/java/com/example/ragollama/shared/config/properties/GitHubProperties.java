package com.example.ragollama.shared.config.properties;

import jakarta.validation.constraints.NotBlank;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Типобезопасная конфигурация для интеграции с GitHub.
 *
 * @param webhookSecret Секретный ключ для валидации входящих веб-хуков.
 * @param apiToken      Персональный токен доступа (PAT) для аутентификации в API.
 */
@Validated
@ConfigurationProperties(prefix = "app.integrations.github")
public record GitHubProperties(
        @NotBlank String webhookSecret,
        @NotBlank String apiToken
) {
}