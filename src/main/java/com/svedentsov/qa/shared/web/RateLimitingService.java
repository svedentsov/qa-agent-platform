package com.svedentsov.qa.shared.web;

import com.svedentsov.qa.shared.config.properties.RateLimitingProperties;
import io.github.bucket4j.Bandwidth;
import io.github.bucket4j.Bucket;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.Comparator;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

@Service
@RequiredArgsConstructor
public class RateLimitingService {

    private final RateLimitingProperties properties;
    private final Map<BucketKey, CacheEntry> cache = new ConcurrentHashMap<>();

    public Bucket resolveBucket(String endpoint, String subjectKey) {
        if (!properties.isEnabled()) {
            return null;
        }
        return properties.getLimits().stream()
                .filter(limit -> endpoint.equalsIgnoreCase(limit.getEndpoint()))
                .findFirst()
                .map(limit -> resolveBucket(new BucketKey(endpoint.toLowerCase(), subjectKey), limit))
                .orElse(null);
    }

    /** Compatibility path for genuinely anonymous traffic. */
    public Bucket resolveBucket(String endpoint) {
        return resolveBucket(endpoint, "anonymous");
    }

    int cachedBucketCount() {
        return cache.size();
    }

    private Bucket resolveBucket(BucketKey key, RateLimitingProperties.Limit limit) {
        CacheEntry existing = cache.get(key);
        if (existing != null) {
            existing.touch();
            return existing.bucket();
        }
        evictOldestIfFull();
        CacheEntry resolved = cache.computeIfAbsent(key, ignored -> new CacheEntry(createBucket(limit)));
        resolved.touch();
        return resolved.bucket();
    }

    private void evictOldestIfFull() {
        if (cache.size() < properties.getMaxBuckets()) {
            return;
        }
        synchronized (cache) {
            while (cache.size() >= properties.getMaxBuckets()) {
                cache.entrySet().stream()
                        .min(Comparator.comparingLong(entry -> entry.getValue().lastAccessNanos()))
                        .map(Map.Entry::getKey)
                        .ifPresent(cache::remove);
                if (cache.isEmpty()) {
                    return;
                }
            }
        }
    }

    private Bucket createBucket(RateLimitingProperties.Limit limit) {
        Bandwidth bandwidth = Bandwidth.builder()
                .capacity(limit.getCapacity())
                .refillGreedy(limit.getCapacity(), Duration.ofMinutes(limit.getRefillPeriodMinutes()))
                .build();
        return Bucket.builder().addLimit(bandwidth).build();
    }

    private record BucketKey(String endpoint, String subjectKey) {
        private BucketKey {
            subjectKey = subjectKey == null || subjectKey.isBlank() ? "anonymous" : subjectKey.trim();
        }
    }

    private static final class CacheEntry {
        private final Bucket bucket;
        private final AtomicLong lastAccessNanos = new AtomicLong(System.nanoTime());

        private CacheEntry(Bucket bucket) {
            this.bucket = bucket;
        }

        private Bucket bucket() {
            return bucket;
        }

        private long lastAccessNanos() {
            return lastAccessNanos.get();
        }

        private void touch() {
            lastAccessNanos.set(System.nanoTime());
        }
    }
}
