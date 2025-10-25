package com.example.ragollama.shared.web;

import com.example.ragollama.shared.config.properties.RateLimitingProperties;
import io.github.bucket4j.Bandwidth;
import io.github.bucket4j.Bucket;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Сервис для управления ограничением частоты запросов (rate limiting).
 */
@Service
@RequiredArgsConstructor
public class RateLimitingService {

    private final RateLimitingProperties properties;
    private final Map<String, Bucket> cache = new ConcurrentHashMap<>();

    /**
     * Находит или создает "ведро" для заданного эндпоинта.
     *
     * @param endpoint URI эндпоинта.
     * @return {@link Bucket} или {@code null}, если лимит не настроен или сервис выключен.
     */
    public Bucket resolveBucket(String endpoint) {
        if (!properties.isEnabled()) {
            return null;
        }
        return properties.getLimits().stream()
                .filter(limit -> endpoint.equalsIgnoreCase(limit.getEndpoint()))
                .findFirst()
                .map(limit -> cache.computeIfAbsent(endpoint, e -> createBucket(limit)))
                .orElse(null);
    }

    private Bucket createBucket(RateLimitingProperties.Limit limit) {
        Bandwidth bandwidth = Bandwidth.builder()
                .capacity(limit.getCapacity())
                .refillGreedy(limit.getCapacity(), Duration.ofMinutes(limit.getRefillPeriodMinutes()))
                .build();
        return Bucket.builder().addLimit(bandwidth).build();
    }
}
