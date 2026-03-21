package com.example.ragollama.tms.infrastructure.config;

import com.example.ragollama.tms.infrastructure.security.CurrentUserResolver;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.reactive.config.WebFluxConfigurer;
import org.springframework.web.reactive.result.method.annotation.ArgumentResolverConfigurer;

/**
 * Конфигурация WebFlux для регистрации кастомных резолверов аргументов.
 */
@Configuration
@RequiredArgsConstructor
public class WebConfig implements WebFluxConfigurer {

    private final CurrentUserResolver currentUserResolver;

    @Override
    public void configureArgumentResolvers(ArgumentResolverConfigurer configurer) {
        configurer.addCustomResolver(currentUserResolver);
    }
}
