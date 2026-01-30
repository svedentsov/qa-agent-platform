package com.example.ragollama.shared.aop;

import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.resilience4j.reactor.circuitbreaker.operator.CircuitBreakerOperator;
import io.github.resilience4j.reactor.retry.RetryOperator;
import io.github.resilience4j.retry.Retry;
import io.github.resilience4j.retry.RetryConfig;
import io.github.resilience4j.retry.RetryRegistry;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.springframework.dao.TransientDataAccessResourceException;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Duration;

@Aspect
@Component
@Slf4j
@RequiredArgsConstructor
public class DatabaseResilienceAspect {

    private final CircuitBreakerRegistry circuitBreakerRegistry;
    private final RetryRegistry retryRegistry;
    private CircuitBreaker dbCircuitBreaker;
    private Retry neo4jRetry;

    @PostConstruct
    public void init() {
        this.dbCircuitBreaker = circuitBreakerRegistry.circuitBreaker("database");

        RetryConfig neo4jConfig = RetryConfig.custom()
                .maxAttempts(3)
                .waitDuration(Duration.ofMillis(500))
                .retryExceptions(TransientDataAccessResourceException.class)
                .build();
        this.neo4jRetry = retryRegistry.retry("neo4jRetry", neo4jConfig);
    }

    @Around("@annotation(com.example.ragollama.shared.aop.ResilientDatabaseOperation)")
    public Object applyResilience(ProceedingJoinPoint joinPoint) throws Throwable {
        Object returnValue = joinPoint.proceed();

        if (returnValue instanceof Mono<?> mono) {
            return mono.transformDeferred(RetryOperator.of(neo4jRetry))
                    .transformDeferred(CircuitBreakerOperator.of(dbCircuitBreaker))
                    .doOnError(e -> log.error("Resilient operation failed: {}", e.getMessage()));
        }

        if (returnValue instanceof Flux<?> flux) {
            return flux.transformDeferred(RetryOperator.of(neo4jRetry))
                    .transformDeferred(CircuitBreakerOperator.of(dbCircuitBreaker))
                    .doOnError(e -> log.error("Resilient flux operation failed: {}", e.getMessage()));
        }

        return returnValue;
    }
}
