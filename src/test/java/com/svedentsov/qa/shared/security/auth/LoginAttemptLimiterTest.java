package com.svedentsov.qa.shared.security.auth;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import reactor.core.publisher.Mono;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LoginAttemptLimiterTest {

    @Test
    void usernameFailuresStopDistributedAttackWithoutBlockingUnrelatedAccounts() {
        LoginAttemptLimiter limiter = limiter(properties(100, 2, 100));

        assertAllowed(limiter, "target", "192.0.2.1");
        limiter.onAuthenticationFailure("target", "192.0.2.1").block();
        assertAllowed(limiter, "target", "192.0.2.2");
        limiter.onAuthenticationFailure("target", "192.0.2.2").block();

        assertRejected(limiter, "target", "192.0.2.3");
        assertAllowed(limiter, "unrelated", "198.51.100.4");
    }

    @Test
    void ipRequestBucketStopsUsernameSprayingWithoutGlobalLimiter() {
        LoginAttemptLimiter limiter = limiter(properties(100, 100, 2));

        assertAllowed(limiter, "first", "192.0.2.10");
        assertAllowed(limiter, "second", "192.0.2.10");
        assertRejected(limiter, "third", "192.0.2.10");
        assertAllowed(limiter, "fourth", "198.51.100.10");
    }

    @Test
    void successfulAuthenticationResetsFailuresButNotTheIpRateBucket() {
        AuthSecurityProperties properties = properties(2, 100, 4);
        LoginAttemptLimiter limiter = limiter(properties);

        assertAllowed(limiter, "target", "192.0.2.20");
        limiter.onAuthenticationFailure("target", "192.0.2.20").block();
        assertAllowed(limiter, "target", "192.0.2.20");
        limiter.onAuthenticationFailure("target", "192.0.2.20").block();
        assertRejected(limiter, "target", "192.0.2.20");

        limiter.onAuthenticationSuccess("target", "192.0.2.20").block();

        assertAllowed(limiter, "target", "192.0.2.20");
        assertRejected(limiter, "target", "192.0.2.20");
    }

    @Test
    void inactivityAutomaticallyResetsFailureCountAndPenaltyLevel() {
        AuthSecurityProperties properties = properties(2, 100, 100);
        properties.getLoginThrottle().setUserIpRefill(Duration.ofMinutes(10));
        MutableClock clock = new MutableClock(Instant.parse("2026-07-22T10:00:00Z"));
        LoginAttemptLimiter limiter = new LoginAttemptLimiter(
                properties, new InMemoryLoginThrottleStore(), null, clock
        );

        assertAllowed(limiter, "target", "192.0.2.30");
        limiter.onAuthenticationFailure("target", "192.0.2.30").block();
        assertAllowed(limiter, "target", "192.0.2.30");
        limiter.onAuthenticationFailure("target", "192.0.2.30").block();
        assertRejected(limiter, "target", "192.0.2.30");

        clock.advance(Duration.ofMinutes(11));
        assertAllowed(limiter, "target", "192.0.2.30");
        limiter.onAuthenticationFailure("target", "192.0.2.30").block();
        assertAllowed(limiter, "target", "192.0.2.30");
    }

    @Test
    void storeKeysAreSecretKeyedFingerprintsInsteadOfRawPii() {
        RecordingStore store = new RecordingStore();
        LoginAttemptLimiter limiter = new LoginAttemptLimiter(
                properties(5, 20, 30), store, null, Clock.systemUTC()
        );

        limiter.tryAcquire("User.Name", "192.0.2.44").block();
        limiter.onAuthenticationFailure("User.Name", "192.0.2.44").block();

        assertThat(store.usernameHash.get())
                .hasSize(64)
                .doesNotContainIgnoringCase("user")
                .matches("[0-9a-f]{64}");
        assertThat(store.addressHash.get())
                .hasSize(64)
                .doesNotContain("192.0.2.44")
                .matches("[0-9a-f]{64}");
    }

    @Test
    void storeFailureFailsClosedWithBoundedRetry() {
        LoginThrottleStore failing = new RecordingStore() {
            @Override
            public Mono<Decision> consumeIpRequest(
                    String addressHash, long capacity, Duration refill,
                    Duration entryTtl, long maxTrackedKeys, int cleanupBatchSize,
                    Instant now
            ) {
                return Mono.error(new IllegalStateException("database unavailable"));
            }
        };
        LoginAttemptLimiter limiter = new LoginAttemptLimiter(
                properties(5, 20, 30), failing, null, Clock.systemUTC()
        );

        assertThatThrownBy(() -> limiter.tryAcquire("target", "192.0.2.55").block())
                .isInstanceOf(LoginThrottleUnavailableException.class)
                .hasMessageNotContaining("database unavailable");
    }

    @Test
    void unavailableProtectionResponseUsesServiceUnavailableAndRetryAfter() {
        AuthExceptionHandler handler = new AuthExceptionHandler();

        var response = handler.loginThrottleUnavailable(
                new LoginThrottleUnavailableException(
                        7, new IllegalStateException("database unavailable")
                )
        );

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(response.getHeaders().getFirst(HttpHeaders.RETRY_AFTER)).isEqualTo("7");
        assertThat(response.getBody())
                .isNotNull()
                .satisfies(body -> {
                    assertThat(body.code()).isEqualTo("AUTH_PROTECTION_UNAVAILABLE");
                    assertThat(body.retryAfterSeconds()).isEqualTo(7);
                    assertThat(body.message()).doesNotContain("database unavailable");
                });
    }

    @Test
    void enabledLimiterCannotFallBackToProcessLocalStorage() {
        StaticListableBeanFactory beans = new StaticListableBeanFactory();

        assertThatThrownBy(() -> new LoginAttemptLimiter(
                properties(5, 20, 30),
                beans.getBeanProvider(LoginThrottleStore.class),
                beans.getBeanProvider(io.micrometer.core.instrument.MeterRegistry.class)
        )).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("requires shared PostgreSQL storage");
    }

    private LoginAttemptLimiter limiter(AuthSecurityProperties properties) {
        return new LoginAttemptLimiter(properties);
    }

    private void assertAllowed(LoginAttemptLimiter limiter, String username, String address) {
        assertThat(limiter.tryAcquire(username, address).block())
                .isNotNull()
                .extracting(LoginAttemptLimiter.LoginThrottleDecision::permitted)
                .isEqualTo(true);
    }

    private void assertRejected(LoginAttemptLimiter limiter, String username, String address) {
        assertThat(limiter.tryAcquire(username, address).block())
                .isNotNull()
                .satisfies(decision -> {
                    assertThat(decision.permitted()).isFalse();
                    assertThat(decision.retryAfterSeconds()).isPositive();
                });
    }

    private AuthSecurityProperties properties(long userIp, long username, long ip) {
        AuthSecurityProperties properties = new AuthSecurityProperties();
        AuthSecurityProperties.LoginThrottle throttle = properties.getLoginThrottle();
        throttle.setHmacSecret("unit-test-login-throttle-hmac-key-32-bytes-minimum");
        throttle.setUserIpCapacity(userIp);
        throttle.setUsernameCapacity(username);
        throttle.setIpCapacity(ip);
        throttle.setUserIpRefill(Duration.ofMinutes(10));
        throttle.setUsernameRefill(Duration.ofMinutes(10));
        throttle.setIpRefill(Duration.ofMinutes(10));
        throttle.setInitialLockout(Duration.ofSeconds(30));
        throttle.setMaxLockout(Duration.ofMinutes(10));
        throttle.setMaxTrackedKeys(300);
        return properties;
    }

    private static class RecordingStore implements LoginThrottleStore {
        final AtomicReference<String> usernameHash = new AtomicReference<>();
        final AtomicReference<String> addressHash = new AtomicReference<>();

        @Override
        public Mono<Decision> consumeIpRequest(
                String addressHash, long capacity, Duration refill,
                Duration entryTtl, long maxTrackedKeys, int cleanupBatchSize,
                Instant now
        ) {
            this.addressHash.set(addressHash);
            return Mono.just(Decision.allowed());
        }

        @Override
        public Mono<Decision> checkFailureLock(
                String usernameHash, String userIpHash, Instant now
        ) {
            this.usernameHash.set(usernameHash);
            return Mono.just(Decision.allowed());
        }

        @Override
        public Mono<Void> recordFailure(
                String usernameHash, String userIpHash,
                FailurePolicy policy, Instant now
        ) {
            this.usernameHash.set(usernameHash);
            return Mono.empty();
        }

        @Override
        public Mono<Long> resetFailures(String usernameHash) {
            this.usernameHash.set(usernameHash);
            return Mono.just(0L);
        }

        @Override
        public Mono<Long> purgeExpired(Instant now, int batchSize) {
            return Mono.just(0L);
        }
    }

    private static final class MutableClock extends Clock {
        private Instant instant;

        private MutableClock(Instant instant) {
            this.instant = instant;
        }

        void advance(Duration duration) {
            instant = instant.plus(duration);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return instant;
        }
    }
}
