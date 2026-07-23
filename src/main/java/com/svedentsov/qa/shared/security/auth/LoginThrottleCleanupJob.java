package com.svedentsov.qa.shared.security.auth;

import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.concurrent.atomic.AtomicBoolean;

@Component
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.REACTIVE)
@ConditionalOnProperty(
        name = "app.security.identity.jwt.enabled",
        havingValue = "false",
        matchIfMissing = true
)
final class LoginThrottleCleanupJob {

    private final LoginAttemptLimiter limiter;
    private final MeterRegistry metrics;
    private final AtomicBoolean running = new AtomicBoolean();

    LoginThrottleCleanupJob(LoginAttemptLimiter limiter, MeterRegistry metrics) {
        this.limiter = limiter;
        this.metrics = metrics;
    }

    @Scheduled(
            fixedDelayString = "${app.security.auth.login-throttle.cleanup-interval:PT10M}",
            initialDelayString = "${app.security.auth.login-throttle.cleanup-interval:PT10M}"
    )
    Mono<Void> purgeExpired() {
        return Mono.defer(() -> {
            if (!running.compareAndSet(false, true)) {
                return Mono.empty();
            }
            return limiter.purgeExpired()
                    .doOnNext(removed -> metrics.summary(
                            "iam.login.throttle.cleanup.removed"
                    ).record(removed))
                    .doOnError(ignored -> metrics.counter(
                            "iam.login.throttle.cleanup.errors"
                    ).increment())
                    .doFinally(ignored -> running.set(false))
                    .then();
        });
    }
}
