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

/**
 * Адаптер, реализующий интерфейс {@link AccessibilityScanner} через вызов
 * внешнего микросервиса по HTTP. Является компонентом инфраструктурного слоя.
 * <p>
 * Эталонная реализация, демонстрирующая интеграцию с внешним API
 * в реактивном стеке с использованием {@link WebClient} и Resilience4j.
 * Все вызовы защищены паттернами Retry, Circuit Breaker и Timeout.
 * <p>
 * Активируется только в профиле `production`.
 */
@Slf4j
@Component
@Profile("production")
public class ExternalAccessibilityScannerClient implements AccessibilityScanner {

    private final WebClient webClient;
    private final CircuitBreaker circuitBreaker;
    private final Retry retry;
    private final TimeLimiter timeLimiter;

    private static final String RESILIENCE_CONFIG_NAME = "accessibilityScanner";

    /**
     * Конструктор для внедрения зависимостей.
     * Использует типобезопасный класс {@link AccessibilityScannerProperties}
     * для получения настроек, что является лучшей практикой по сравнению с @Value.
     *
     * @param webClientBuilder       Глобальный строитель WebClient.
     * @param properties             Типобезопасная конфигурация для сканера.
     * @param circuitBreakerRegistry Реестр Circuit Breaker'ов.
     * @param retryRegistry          Реестр Retry.
     * @param timeLimiterRegistry    Реестр Time Limiter'ов.
     */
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
        log.info("Production-адаптер ExternalAccessibilityScannerClient активирован.");
    }

    /**
     * {@inheritDoc}
     * <p>
     * Вызов оборачивается в операторы Resilience4j для обеспечения
     * отказоустойчивости. В случае критической ошибки после всех попыток,
     * ошибка будет проброшена дальше по реактивной цепочке в виде
     * {@link ScannerServiceException}, что позволяет агенту-потребителю
     * явно обработать сбой.
     *
     * @throws ScannerServiceException если сканер недоступен после всех попыток.
     */
    @Override
    public Mono<List<AccessibilityViolation>> scan(String htmlContent) {
        log.info("Отправка запроса на асинхронное сканирование доступности во внешний сервис...");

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
                .doOnError(e -> log.error("Ошибка при вызове сканера доступности после всех попыток.", e))
                .onErrorMap(e -> new ScannerServiceException("Не удалось связаться со сканером доступности.", e));
    }
}
