package com.example.ragollama.agent.accessibility.tools;

import com.example.ragollama.agent.accessibility.domain.AccessibilityScanner;
import com.example.ragollama.agent.accessibility.model.AccessibilityViolation;
import com.example.ragollama.shared.config.properties.AccessibilityScannerProperties;
import com.example.ragollama.shared.exception.ScannerServiceException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.resilience4j.reactor.circuitbreaker.operator.CircuitBreakerOperator;
import io.github.resilience4j.reactor.retry.RetryOperator;
import io.github.resilience4j.reactor.timelimiter.TimeLimiterOperator;
import io.github.resilience4j.retry.Retry;
import io.github.resilience4j.retry.RetryRegistry;
import io.github.resilience4j.timelimiter.TimeLimiter;
import io.github.resilience4j.timelimiter.TimeLimiterRegistry;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Profile;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Map;

@Slf4j
@Component
@Profile("production")
public class ExternalAccessibilityScannerClient implements AccessibilityScanner {

    private final WebClient webClient;
    private final CircuitBreaker circuitBreaker;
    private final Retry retry;
    private final TimeLimiter timeLimiter;

    private static final String RESILIENCE_CONFIG_NAME = "accessibilityScanner";

    public ExternalAccessibilityScannerClient(
            WebClient.Builder webClientBuilder,
            AccessibilityScannerProperties properties,
            CircuitBreakerRegistry circuitBreakerRegistry,
            RetryRegistry retryRegistry,
            TimeLimiterRegistry timeLimiterRegistry) {
        this.webClient = webClientBuilder.baseUrl(properties.baseUrl()).build();
        this.circuitBreaker = circuitBreakerRegistry.circuitBreaker(RESILIENCE_CONFIG_NAME);
        this.retry = retryRegistry.retry(RESILIENCE_CONFIG_NAME);
        this.timeLimiter = timeLimiterRegistry.timeLimiter(RESILIENCE_CONFIG_NAME);
    }

    @Override
    public Mono<List<AccessibilityViolation>> scan(String htmlContent) {
        Mono<List<AccessibilityViolation>> requestMono = webClient.post()
                .uri("/api/v1/scan")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(Map.of("htmlContent", htmlContent))
                .retrieve()
                .bodyToMono(new ParameterizedTypeReference<>() {
                });

        return requestMono
                .transformDeferred(RetryOperator.of(retry))
                .transformDeferred(TimeLimiterOperator.of(timeLimiter))
                .transformDeferred(CircuitBreakerOperator.of(circuitBreaker))
                .onErrorMap(e -> new ScannerServiceException("Failed to communicate with accessibility scanner.", e));
    }
}
