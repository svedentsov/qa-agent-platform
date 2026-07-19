package com.svedentsov.qa.shared.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.lang.NonNull;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.reactive.CorsConfigurationSource;
import org.springframework.web.cors.reactive.UrlBasedCorsConfigurationSource;
import org.springframework.web.reactive.config.CorsRegistry;
import org.springframework.web.reactive.config.WebFluxConfigurer;

import java.util.Arrays;
import java.util.List;

@Configuration
public class WebFluxConfig implements WebFluxConfigurer {

    private final String[] allowedOriginPatterns;

    public WebFluxConfig(@Value(
            "${app.security.cors.allowed-origin-patterns:http://localhost:*,http://127.0.0.1:*}"
    ) String configuredAllowedOriginPatterns) {
        this.allowedOriginPatterns = Arrays.stream(configuredAllowedOriginPatterns.split(","))
                .map(String::trim)
                .filter(pattern -> !pattern.isEmpty())
                .map(pattern -> pattern.endsWith(":*")
                        ? pattern.substring(0, pattern.length() - 2) + ":[*]"
                        : pattern)
                .toArray(String[]::new);
    }

    @Override
    public void addCorsMappings(@NonNull CorsRegistry registry) {
        // CorsRegistration starts with an allow-all origin default. Passing an
        // empty vararg does not clear that default and, together with credential
        // cookies, makes every mapped request fail validation. An empty
        // production allowlist means same-origin only, so do not register a
        // cross-origin handler mapping at all.
        if (allowedOriginPatterns.length == 0) {
            return;
        }
        registry.addMapping("/**")
                .allowedOriginPatterns(allowedOriginPatterns)
                .allowedMethods("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS")
                .allowedHeaders("*")
                .allowCredentials(true)
                .maxAge(3600);
    }

    /**
     * Spring Security runs before annotated WebFlux handlers, so preflight
     * requests need the same policy available directly to its CorsWebFilter.
     */
    @Bean
    CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration configuration = new CorsConfiguration();
        configuration.setAllowedOriginPatterns(List.of(allowedOriginPatterns));
        configuration.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        configuration.setAllowedHeaders(List.of(CorsConfiguration.ALL));
        configuration.setAllowCredentials(true);
        configuration.setMaxAge(3600L);
        configuration.setExposedHeaders(List.of(HttpHeaders.RETRY_AFTER));
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", configuration);
        return source;
    }
}
