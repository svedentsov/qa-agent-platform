package com.svedentsov.qa.audit.security;

import com.svedentsov.qa.audit.query.AuditQueryException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

/** Bounded, subject-scoped limiter dedicated to the Audit read surface. */
@Component
public final class AuditQueryRateLimiter {

    private final boolean enabled;
    private final int queryCapacity;
    private final int sensitiveCapacity;
    private final long windowMillis;
    private final int maxEntries;
    private final Clock clock;
    private final Map<Key, Window> windows = new HashMap<>();

    @Autowired
    public AuditQueryRateLimiter(
            @Value("${app.audit.query.rate-limit.enabled:true}") boolean enabled,
            @Value("${app.audit.query.rate-limit.capacity:120}") int queryCapacity,
            @Value("${app.audit.query.rate-limit.sensitive-capacity:20}") int sensitiveCapacity,
            @Value("${app.audit.query.rate-limit.window:PT1M}") Duration window,
            @Value("${app.audit.query.rate-limit.max-subjects:10000}") int maxEntries
    ) {
        this(enabled, queryCapacity, sensitiveCapacity, window, maxEntries, Clock.systemUTC());
    }

    public AuditQueryRateLimiter(
            boolean enabled,
            int queryCapacity,
            int sensitiveCapacity,
            Duration window,
            int maxEntries,
            Clock clock
    ) {
        if (queryCapacity < 1 || sensitiveCapacity < 1 || maxEntries < 1
                || window == null || window.isZero() || window.isNegative()) {
            throw new IllegalArgumentException("Invalid Audit rate-limit configuration");
        }
        this.enabled = enabled;
        this.queryCapacity = queryCapacity;
        this.sensitiveCapacity = sensitiveCapacity;
        this.windowMillis = window.toMillis();
        this.maxEntries = maxEntries;
        this.clock = clock;
    }

    public synchronized void require(String subjectId, Operation operation) {
        if (!enabled) {
            return;
        }
        if (subjectId == null || subjectId.isBlank() || operation == null) {
            throw AuditQueryException.accessDenied();
        }
        long now = clock.millis();
        long bucket = now / windowMillis;
        Key key = new Key(subjectId, operation);
        Window current = windows.get(key);
        if (current == null || current.bucket() != bucket) {
            evictExpired(bucket);
            if (current == null && windows.size() >= maxEntries) {
                throw AuditQueryException.rateLimited(secondsUntilNextWindow(now));
            }
            current = new Window(bucket, 0);
        }
        int capacity = operation == Operation.SENSITIVE || operation == Operation.EXPORT
                ? sensitiveCapacity : queryCapacity;
        if (current.count() >= capacity) {
            throw AuditQueryException.rateLimited(secondsUntilNextWindow(now));
        }
        windows.put(key, new Window(bucket, current.count() + 1));
    }

    private void evictExpired(long currentBucket) {
        Iterator<Map.Entry<Key, Window>> iterator = windows.entrySet().iterator();
        while (iterator.hasNext()) {
            if (iterator.next().getValue().bucket() < currentBucket) {
                iterator.remove();
            }
        }
    }

    private long secondsUntilNextWindow(long now) {
        long remainingMillis = windowMillis - Math.floorMod(now, windowMillis);
        return Math.max(1, (remainingMillis + 999) / 1000);
    }

    public enum Operation {
        QUERY,
        METADATA,
        SENSITIVE,
        EXPORT
    }

    private record Key(String subjectId, Operation operation) {
    }

    private record Window(long bucket, int count) {
    }
}
