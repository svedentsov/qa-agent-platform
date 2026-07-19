package com.svedentsov.qa.shared.llm;

import com.svedentsov.qa.shared.metrics.MetricService;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.resilience4j.reactor.circuitbreaker.operator.CircuitBreakerOperator;
import io.github.resilience4j.reactor.retry.RetryOperator;
import io.github.resilience4j.reactor.timelimiter.TimeLimiterOperator;
import io.github.resilience4j.retry.Retry;
import io.github.resilience4j.retry.RetryRegistry;
import io.github.resilience4j.timelimiter.TimeLimiter;
import io.github.resilience4j.timelimiter.TimeLimiterRegistry;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import org.springframework.ai.ollama.api.OllamaChatOptions;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.function.Supplier;

@Component
@RequiredArgsConstructor
public class ResilientLlmExecutor {

    private final MetricService metricService;
    private final CircuitBreakerRegistry circuitBreakerRegistry;
    private final RetryRegistry retryRegistry;
    private final TimeLimiterRegistry timeLimiterRegistry;

    private static final String OLLAMA_CONFIG_NAME = "ollama";
    private CircuitBreaker circuitBreaker;
    private Retry retry;
    private TimeLimiter timeLimiter;

    @PostConstruct
    public void init() {
        this.circuitBreaker = circuitBreakerRegistry.circuitBreaker(OLLAMA_CONFIG_NAME);
        this.retry = retryRegistry.retry(OLLAMA_CONFIG_NAME);
        this.timeLimiter = timeLimiterRegistry.timeLimiter(OLLAMA_CONFIG_NAME);
    }

    public <T> Mono<T> execute(Supplier<Mono<T>> monoSupplier) {
        return execute(monoSupplier, null);
    }

    public <T> Mono<T> execute(Supplier<Mono<T>> monoSupplier, OllamaChatOptions effectiveOptions) {
        return metricService.recordTimer("llm.requests", () ->
                standardMono(monoSupplier)
        );
    }

    public <T> Flux<T> executeStream(Supplier<Flux<T>> fluxSupplier) {
        return executeStream(fluxSupplier, null);
    }

    public <T> Flux<T> executeStream(Supplier<Flux<T>> fluxSupplier, OllamaChatOptions effectiveOptions) {
        return metricService.recordTimerFlux("llm.requests.stream", () ->
                standardFlux(fluxSupplier)
        );
    }

    private <T> Mono<T> standardMono(Supplier<Mono<T>> supplier) {
        return Mono.defer(supplier)
                .transformDeferred(RetryOperator.of(retry))
                .transformDeferred(TimeLimiterOperator.of(timeLimiter))
                .transformDeferred(CircuitBreakerOperator.of(circuitBreaker));
    }

    private <T> Flux<T> standardFlux(Supplier<Flux<T>> supplier) {
        return Flux.defer(supplier)
                .transformDeferred(RetryOperator.of(retry))
                .transformDeferred(TimeLimiterOperator.of(timeLimiter))
                .transformDeferred(CircuitBreakerOperator.of(circuitBreaker));
    }

}
