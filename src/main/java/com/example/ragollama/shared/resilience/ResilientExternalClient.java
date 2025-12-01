package com.example.ragollama.shared.resilience;

import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.resilience4j.reactor.circuitbreaker.operator.CircuitBreakerOperator;
import io.github.resilience4j.reactor.retry.RetryOperator;
import io.github.resilience4j.reactor.timelimiter.TimeLimiterOperator;
import io.github.resilience4j.retry.Retry;
import io.github.resilience4j.retry.RetryRegistry;
import io.github.resilience4j.timelimiter.TimeLimiter;
import io.github.resilience4j.timelimiter.TimeLimiterRegistry;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Универсальный декоратор для обеспечения отказоустойчивости внешних вызовов.
 * <p>
 * Позволяет обернуть любой реактивный вызов (Mono) в цепочку Retry -> TimeLimiter -> CircuitBreaker.
 * Конфигурации загружаются динамически по имени сервиса.
 */
@Component
@RequiredArgsConstructor
public class ResilientExternalClient {

    private final CircuitBreakerRegistry circuitBreakerRegistry;
    private final RetryRegistry retryRegistry;
    private final TimeLimiterRegistry timeLimiterRegistry;

    // Кэш операторов для повышения производительности
    private final Map<String, ResilienceOperators> operatorsCache = new ConcurrentHashMap<>();

    private record ResilienceOperators(
            Retry retry,
            TimeLimiter timeLimiter,
            CircuitBreaker circuitBreaker
    ) {}

    /**
     * Выполняет внешний вызов с применением политик отказоустойчивости.
     *
     * @param serviceName Имя сервиса (ключ в application.yml, например, "jira").
     * @param operation   Поставщик Mono с вызовом.
     * @param <T>         Тип возвращаемого значения.
     * @return Mono с результатом или ошибкой (если все попытки исчерпаны).
     */
    public <T> Mono<T> execute(String serviceName, Mono<T> operation) {
        ResilienceOperators ops = operatorsCache.computeIfAbsent(serviceName, this::createOperators);

        return operation
                .transformDeferred(RetryOperator.of(ops.retry()))
                .transformDeferred(TimeLimiterOperator.of(ops.timeLimiter()))
                .transformDeferred(CircuitBreakerOperator.of(ops.circuitBreaker()));
    }

    private ResilienceOperators createOperators(String name) {
        // Resilience4j автоматически берет дефолтный конфиг, если именованный не найден
        return new ResilienceOperators(
                retryRegistry.retry(name),
                timeLimiterRegistry.timeLimiter(name),
                circuitBreakerRegistry.circuitBreaker(name)
        );
    }
}
