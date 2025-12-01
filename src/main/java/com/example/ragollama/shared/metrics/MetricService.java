package com.example.ragollama.shared.metrics;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.DistributionSummary;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.function.Supplier;

/**
 * Сервис для централизованного управления метриками.
 * Поддерживает реактивные таймеры для Mono и Flux, а также синхронные вызовы.
 */
@Service
public class MetricService {

    private final MeterRegistry meterRegistry;
    private final Counter cacheHitCounter;
    private final Counter cacheMissCounter;
    private final Counter emptyRetrievalCounter;
    private final Counter successfulRetrievalCounter;
    private final DistributionSummary retrievedDocumentsSummary;
    private final DistributionSummary trustScoreSummary;
    private final Counter groundedCounter;
    private final Counter ungroundedCounter;
    private final Counter verificationPassedCounter;
    private final Counter verificationFailedCounter;

    public MetricService(MeterRegistry meterRegistry) {
        this.meterRegistry = meterRegistry;
        this.cacheHitCounter = Counter.builder("cache.requests").tag("result", "hit").register(meterRegistry);
        this.cacheMissCounter = Counter.builder("cache.requests").tag("result", "miss").register(meterRegistry);
        this.emptyRetrievalCounter = Counter.builder("rag.retrieval.results").tag("status", "empty").register(meterRegistry);
        this.successfulRetrievalCounter = Counter.builder("rag.retrieval.results").tag("status", "found").register(meterRegistry);
        this.retrievedDocumentsSummary = DistributionSummary.builder("rag.retrieval.documents.count").baseUnit("documents").register(meterRegistry);
        this.trustScoreSummary = DistributionSummary.builder("rag.trust.score").baseUnit("points").scale(100).register(meterRegistry);
        this.groundedCounter = Counter.builder("rag.grounding.checks").tag("result", "grounded").register(meterRegistry);
        this.ungroundedCounter = Counter.builder("rag.grounding.checks").tag("result", "ungrounded").register(meterRegistry);
        this.verificationPassedCounter = Counter.builder("rag.verification.checks").tag("result", "passed").register(meterRegistry);
        this.verificationFailedCounter = Counter.builder("rag.verification.checks").tag("result", "failed").register(meterRegistry);
    }

    /**
     * Реактивный таймер для Mono.
     */
    public <T> Mono<T> recordTimer(String metricName, Supplier<Mono<T>> operation) {
        return Mono.defer(() -> {
            Timer.Sample sample = Timer.start(meterRegistry);
            return operation.get()
                    .doOnTerminate(() -> sample.stop(meterRegistry.timer(metricName)));
        });
    }

    /**
     * Реактивный таймер для Flux.
     * Замеряет время от подписки до завершения (complete или error).
     */
    public <T> Flux<T> recordTimerFlux(String metricName, Supplier<Flux<T>> operation) {
        return Flux.defer(() -> {
            Timer.Sample sample = Timer.start(meterRegistry);
            return operation.get()
                    .doOnTerminate(() -> sample.stop(meterRegistry.timer(metricName)));
        });
    }

    /**
     * Синхронный таймер для блокирующих вызовов.
     */
    public <T> T recordTimerSync(String metricName, Supplier<T> supplier) {
        Timer.Sample sample = Timer.start(meterRegistry);
        try {
            return supplier.get();
        } finally {
            sample.stop(meterRegistry.timer(metricName));
        }
    }

    public void incrementCacheHit() {
        cacheHitCounter.increment();
    }

    public void incrementCacheMiss() {
        cacheMissCounter.increment();
    }

    public void incrementApiError(int status) {
        Counter.builder("api.errors.total").tag("status", String.valueOf(status)).register(meterRegistry).increment();
    }

    public void recordRetrievedDocumentsCount(int count) {
        if (count == 0) emptyRetrievalCounter.increment();
        else successfulRetrievalCounter.increment();
        retrievedDocumentsSummary.record(count);
    }

    public void recordGroundingResult(boolean isGrounded) {
        if (isGrounded) groundedCounter.increment();
        else ungroundedCounter.increment();
    }

    public void recordVerificationResult(boolean isValid) {
        if (isValid) verificationPassedCounter.increment();
        else verificationFailedCounter.increment();
    }

    public void recordTrustScore(int score) {
        trustScoreSummary.record(score);
    }
}
