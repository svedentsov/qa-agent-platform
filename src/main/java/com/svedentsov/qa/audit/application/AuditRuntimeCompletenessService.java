package com.svedentsov.qa.audit.application;

import com.svedentsov.qa.audit.infrastructure.AuditRuntimeCompletenessRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

/** Builds one bounded runtime expectation window; it never infers expectations from Audit itself. */
@Service
public final class AuditRuntimeCompletenessService {

    private static final Duration MINIMUM_WINDOW = Duration.ofHours(1);
    private static final Duration MAXIMUM_WINDOW = Duration.ofDays(30);
    private static final Duration MAXIMUM_GRACE = Duration.ofHours(1);

    private final AuditRuntimeCompletenessRepository repository;
    private final Duration window;
    private final Duration grace;
    private final Clock clock;
    private final AuditRuntimeCompletenessMetrics metrics;

    @Autowired
    public AuditRuntimeCompletenessService(
            AuditRuntimeCompletenessRepository repository,
            @Value("${app.audit.runtime-completeness.window:P1D}")
            Duration window,
            @Value("${app.audit.runtime-completeness.grace:PT2M}")
            Duration grace,
            Optional<AuditRuntimeCompletenessMetrics> metrics
    ) {
        this(repository, window, grace, Clock.systemUTC(), metrics.orElse(null));
    }

    AuditRuntimeCompletenessService(
            AuditRuntimeCompletenessRepository repository,
            Duration window,
            Duration grace,
            Clock clock,
            AuditRuntimeCompletenessMetrics metrics
    ) {
        this.repository = repository;
        this.window = validWindow(window);
        this.grace = validGrace(grace, this.window);
        this.clock = clock;
        this.metrics = metrics;
    }

    public Mono<AuditRuntimeCompletenessSnapshot> snapshot() {
        return Mono.defer(() -> {
            Instant observedAt = clock.instant();
            Instant matureThrough = observedAt.minus(grace);
            Instant windowFrom = observedAt.minus(window);
            return repository.snapshot(windowFrom, matureThrough, observedAt)
                    .doOnNext(value -> {
                        if (metrics != null) {
                            metrics.update(value);
                        }
                    })
                    .doOnError(ignored -> {
                        if (metrics != null) {
                            metrics.unavailable();
                        }
                    });
        });
    }

    private static Duration validWindow(Duration value) {
        if (value == null || value.compareTo(MINIMUM_WINDOW) < 0
                || value.compareTo(MAXIMUM_WINDOW) > 0) {
            throw new IllegalArgumentException("Audit runtime completeness window must be between PT1H and P30D");
        }
        return value;
    }

    private static Duration validGrace(Duration value, Duration window) {
        if (value == null || value.isNegative() || value.isZero()
                || value.compareTo(MAXIMUM_GRACE) > 0 || value.compareTo(window) >= 0) {
            throw new IllegalArgumentException(
                    "Audit runtime completeness grace must be positive, at most PT1H and shorter than the window"
            );
        }
        return value;
    }
}
