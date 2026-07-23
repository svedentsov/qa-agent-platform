package com.svedentsov.qa.shared.security.auth;

import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.text.Normalizer;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Objects;

/**
 * Layered login protection. Every request consumes a shared IP token, while
 * only invalid credentials increment account and account/network failure
 * counters. Successful authentication resets all failure state for the login,
 * but never resets the source request-rate bucket.
 */
@Component
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.REACTIVE)
@ConditionalOnProperty(
        name = "app.security.identity.jwt.enabled",
        havingValue = "false",
        matchIfMissing = true
)
public class LoginAttemptLimiter {

    private static final String DECISION_METRIC = "iam.login.throttle.decisions";
    private static final String RESET_METRIC = "iam.login.throttle.resets";

    private final AuthSecurityProperties.LoginThrottle properties;
    private final LoginThrottleStore store;
    private final MeterRegistry metrics;
    private final Clock clock;
    private final byte[] hmacKey;

    @Autowired
    public LoginAttemptLimiter(
            AuthSecurityProperties properties,
            ObjectProvider<LoginThrottleStore> stores,
            ObjectProvider<MeterRegistry> meterRegistries
    ) {
        this(
                properties,
                resolveStore(properties, stores),
                meterRegistries.getIfAvailable(),
                Clock.systemUTC()
        );
    }

    /** Isolated unit-test constructor. Full application contexts use PostgreSQL. */
    public LoginAttemptLimiter(AuthSecurityProperties properties) {
        this(properties, new InMemoryLoginThrottleStore(), null, Clock.systemUTC());
    }

    LoginAttemptLimiter(
            AuthSecurityProperties properties,
            LoginThrottleStore store,
            MeterRegistry metrics,
            Clock clock
    ) {
        this.properties = Objects.requireNonNull(properties, "properties").getLoginThrottle();
        this.store = Objects.requireNonNull(store, "store");
        this.metrics = metrics;
        this.clock = Objects.requireNonNull(clock, "clock");
        validate(this.properties);
        this.hmacKey = keyBytes(this.properties);
    }

    public Mono<LoginThrottleDecision> tryAcquire(String username, String remoteAddress) {
        if (!properties.isEnabled()) {
            return Mono.just(LoginThrottleDecision.allowed());
        }

        Keys keys = keys(username, remoteAddress);
        Instant now = clock.instant();
        return store.consumeIpRequest(
                        keys.addressHash(),
                        properties.getIpCapacity(),
                        properties.getIpRefill(),
                        properties.getEntryTtl(),
                        properties.getMaxTrackedKeys(),
                        properties.getCleanupBatchSize(),
                        now
                )
                .flatMap(ipDecision -> {
                    if (!ipDecision.permitted()) {
                        decision("ip_request", "rejected");
                        return Mono.just(LoginThrottleDecision.rejected(
                                ipDecision.retryAfterSeconds()
                        ));
                    }
                    decision("ip_request", "allowed");
                    return store.checkFailureLock(
                                    keys.usernameHash(), keys.userIpHash(), now
                            )
                            .map(failureDecision -> {
                                decision(
                                        "failure_lock",
                                        failureDecision.permitted() ? "allowed" : "rejected"
                                );
                                return failureDecision.permitted()
                                        ? LoginThrottleDecision.allowed()
                                        : LoginThrottleDecision.rejected(
                                                failureDecision.retryAfterSeconds()
                                        );
                            });
                })
                .onErrorMap(this::unavailable);
    }

    public Mono<Void> onAuthenticationFailure(String username, String remoteAddress) {
        if (!properties.isEnabled()) {
            return Mono.empty();
        }
        Keys keys = keys(username, remoteAddress);
        LoginThrottleStore.FailurePolicy policy = new LoginThrottleStore.FailurePolicy(
                properties.getUsernameCapacity(),
                properties.getUsernameRefill(),
                properties.getUserIpCapacity(),
                properties.getUserIpRefill(),
                properties.getInitialLockout(),
                properties.getMaxLockout(),
                properties.getEntryTtl(),
                properties.getMaxTrackedKeys(),
                properties.getCleanupBatchSize()
        );
        return store.recordFailure(
                        keys.usernameHash(), keys.userIpHash(), policy, clock.instant()
                )
                .doOnSuccess(ignored -> decision("failure_counter", "recorded"))
                .onErrorMap(this::unavailable);
    }

    public Mono<Void> onAuthenticationSuccess(String username, String remoteAddress) {
        return resetFailures(username, "authentication_success").then();
    }

    public Mono<LoginThrottleResetResult> resetFailures(String username, String trigger) {
        String usernameHash = usernameHash(username);
        if (!properties.isEnabled()) {
            return Mono.just(new LoginThrottleResetResult(usernameHash, 0));
        }
        String boundedTrigger = boundedTag(trigger);
        return store.resetFailures(usernameHash)
                .map(removed -> new LoginThrottleResetResult(usernameHash, removed))
                .doOnSuccess(ignored -> reset(boundedTrigger, "success"))
                .doOnError(ignored -> reset(boundedTrigger, "failure"))
                .onErrorMap(this::unavailable);
    }

    Mono<Long> purgeExpired() {
        return store.purgeExpired(clock.instant(), properties.getCleanupBatchSize())
                .onErrorMap(this::unavailable);
    }

    private Keys keys(String username, String remoteAddress) {
        String usernameHash = usernameHash(username);
        String addressHash = hmac("network\0" + normalize(remoteAddress));
        String userIpHash = hmac("login-network\0" + usernameHash + '\0' + addressHash);
        return new Keys(usernameHash, addressHash, userIpHash);
    }

    private String usernameHash(String username) {
        return hmac("login\0" + normalize(username));
    }

    private String normalize(String value) {
        String candidate = value == null ? "unknown" : value.trim();
        return Normalizer.normalize(candidate, Normalizer.Form.NFKC)
                .toLowerCase(Locale.ROOT);
    }

    private String hmac(String value) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(hmacKey, "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(value.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException impossible) {
            throw new IllegalStateException("HmacSHA256 is unavailable", impossible);
        }
    }

    private byte[] keyBytes(AuthSecurityProperties.LoginThrottle throttle) {
        String configured = throttle.getHmacSecret();
        if (!throttle.isEnabled() && (configured == null || configured.isBlank())) {
            return "disabled-login-throttle-hmac-key".getBytes(StandardCharsets.UTF_8);
        }
        return configured.getBytes(StandardCharsets.UTF_8);
    }

    private RuntimeException unavailable(Throwable failure) {
        if (failure instanceof LoginThrottleUnavailableException unavailable) {
            return unavailable;
        }
        String outcome = failure instanceof LoginThrottleStorageCapacityException
                ? "capacity_exhausted"
                : "backend_error";
        decision("store", outcome);
        return new LoginThrottleUnavailableException(
                ceilSeconds(properties.getBackendRetryAfter()), failure
        );
    }

    private void decision(String scope, String outcome) {
        if (metrics != null) {
            metrics.counter(
                    DECISION_METRIC,
                    "scope", boundedTag(scope),
                    "outcome", boundedTag(outcome)
            ).increment();
        }
    }

    private void reset(String trigger, String outcome) {
        if (metrics != null) {
            metrics.counter(
                    RESET_METRIC,
                    "trigger", trigger,
                    "outcome", boundedTag(outcome)
            ).increment();
        }
    }

    private String boundedTag(String value) {
        if (value == null || value.isBlank()) {
            return "unknown";
        }
        String normalized = value.trim().toLowerCase(Locale.ROOT);
        return normalized.length() <= 48 ? normalized : normalized.substring(0, 48);
    }

    private void validate(AuthSecurityProperties.LoginThrottle throttle) {
        if (throttle.getUserIpCapacity() < 1
                || throttle.getUsernameCapacity() < 1
                || throttle.getIpCapacity() < 1
                || throttle.getMaxTrackedKeys() < 3
                || throttle.getCleanupBatchSize() < 1) {
            throw new IllegalArgumentException("Login throttle limits must be positive");
        }
        requirePositive(throttle.getUserIpRefill(), "userIpRefill");
        requirePositive(throttle.getUsernameRefill(), "usernameRefill");
        requirePositive(throttle.getIpRefill(), "ipRefill");
        requirePositive(throttle.getEntryTtl(), "entryTtl");
        requirePositive(throttle.getInitialLockout(), "initialLockout");
        requirePositive(throttle.getMaxLockout(), "maxLockout");
        requirePositive(throttle.getBackendRetryAfter(), "backendRetryAfter");
        if (throttle.getMaxLockout().compareTo(throttle.getInitialLockout()) < 0) {
            throw new IllegalArgumentException(
                    "Login throttle maxLockout must not be shorter than initialLockout"
            );
        }
        if (throttle.isEnabled()) {
            String secret = throttle.getHmacSecret();
            if (secret == null || secret.getBytes(StandardCharsets.UTF_8).length < 32) {
                throw new IllegalArgumentException(
                        "Login throttle HMAC secret must contain at least 32 bytes"
                );
            }
        }
    }

    private void requirePositive(Duration value, String name) {
        if (value == null || value.isZero() || value.isNegative()) {
            throw new IllegalArgumentException("Login throttle " + name + " must be positive");
        }
    }

    private static long ceilSeconds(Duration duration) {
        long seconds = duration.toSeconds();
        return Math.max(1, seconds + (duration.minusSeconds(seconds).isZero() ? 0 : 1));
    }

    private static LoginThrottleStore resolveStore(
            AuthSecurityProperties properties,
            ObjectProvider<LoginThrottleStore> stores
    ) {
        LoginThrottleStore configured = stores.getIfAvailable();
        if (configured != null) {
            return configured;
        }
        if (properties.getLoginThrottle().isEnabled()) {
            throw new IllegalStateException(
                    "Enabled login throttling requires shared PostgreSQL storage"
            );
        }
        return new InMemoryLoginThrottleStore();
    }

    public record LoginThrottleDecision(boolean permitted, long retryAfterSeconds) {

        static LoginThrottleDecision allowed() {
            return new LoginThrottleDecision(true, 0);
        }

        static LoginThrottleDecision rejected(long retryAfterSeconds) {
            return new LoginThrottleDecision(false, Math.max(1, retryAfterSeconds));
        }
    }

    public record LoginThrottleResetResult(String principalFingerprint, long removedStates) {
    }

    private record Keys(String usernameHash, String addressHash, String userIpHash) {
    }
}
