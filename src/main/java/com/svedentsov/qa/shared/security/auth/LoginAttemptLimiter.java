package com.svedentsov.qa.shared.security.auth;

import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import io.github.bucket4j.Bandwidth;
import io.github.bucket4j.Bucket;
import io.github.bucket4j.ConsumptionProbe;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HexFormat;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

/**
 * Bounded, per-instance login protection. The address bucket limits username
 * spraying, the username bucket limits distributed attacks on one account, and
 * the tighter username/address bucket avoids one global limiter becoming a DoS
 * point for unrelated users.
 */
@Component
@ConditionalOnProperty(
        name = "app.security.identity.jwt.enabled",
        havingValue = "false",
        matchIfMissing = true
)
public class LoginAttemptLimiter {

    private final AuthSecurityProperties.LoginThrottle properties;
    private final Cache<String, Bucket> userIpBuckets;
    private final Cache<String, Bucket> usernameBuckets;
    private final Cache<String, Bucket> ipBuckets;

    public LoginAttemptLimiter(AuthSecurityProperties properties) {
        this.properties = properties.getLoginThrottle();
        validate(this.properties);
        long perCacheMaximum = Math.max(100, this.properties.getMaxTrackedKeys() / 3);
        this.userIpBuckets = cache(perCacheMaximum, this.properties.getEntryTtl());
        this.usernameBuckets = cache(perCacheMaximum, this.properties.getEntryTtl());
        this.ipBuckets = cache(perCacheMaximum, this.properties.getEntryTtl());
    }

    public LoginThrottleDecision tryAcquire(String username, String remoteAddress) {
        if (!properties.isEnabled()) {
            return LoginThrottleDecision.allowed();
        }

        String addressKey = fingerprint(normalize(remoteAddress));
        String usernameKey = fingerprint(normalize(username));
        String userIpKey = fingerprint(usernameKey + '\n' + addressKey);
        ConsumptionProbe ipProbe = bucket(
                ipBuckets,
                addressKey,
                properties.getIpCapacity(),
                properties.getIpRefill()
        ).tryConsumeAndReturnRemaining(1);
        if (!ipProbe.isConsumed()) {
            return LoginThrottleDecision.rejected(waitSeconds(ipProbe));
        }

        ConsumptionProbe usernameProbe = bucket(
                usernameBuckets,
                usernameKey,
                properties.getUsernameCapacity(),
                properties.getUsernameRefill()
        ).tryConsumeAndReturnRemaining(1);
        if (!usernameProbe.isConsumed()) {
            return LoginThrottleDecision.rejected(waitSeconds(usernameProbe));
        }

        ConsumptionProbe userIpProbe = bucket(
                userIpBuckets,
                userIpKey,
                properties.getUserIpCapacity(),
                properties.getUserIpRefill()
        ).tryConsumeAndReturnRemaining(1);
        if (!userIpProbe.isConsumed()) {
            return LoginThrottleDecision.rejected(waitSeconds(userIpProbe));
        }
        return LoginThrottleDecision.allowed();
    }

    public void onAuthenticationSuccess(String username, String remoteAddress) {
        if (properties.isEnabled()) {
            String usernameKey = fingerprint(normalize(username));
            String addressKey = fingerprint(normalize(remoteAddress));
            usernameBuckets.invalidate(usernameKey);
            userIpBuckets.invalidate(fingerprint(usernameKey + '\n' + addressKey));
        }
    }

    private Cache<String, Bucket> cache(long maximumSize, Duration ttl) {
        return CacheBuilder.newBuilder()
                .maximumSize(maximumSize)
                .expireAfterAccess(ttl)
                .build();
    }

    private Bucket bucket(Cache<String, Bucket> cache, String key, long capacity, Duration refill) {
        try {
            return cache.get(key, () -> Bucket.builder()
                    .addLimit(Bandwidth.builder()
                            .capacity(capacity)
                            .refillGreedy(capacity, refill)
                            .build())
                    .build());
        } catch (java.util.concurrent.ExecutionException exception) {
            throw new IllegalStateException("Unable to initialize login throttle", exception);
        }
    }

    private long waitSeconds(ConsumptionProbe probe) {
        long nanos = probe.getNanosToWaitForRefill();
        long seconds = TimeUnit.NANOSECONDS.toSeconds(nanos);
        return Math.max(1, seconds + (nanos % 1_000_000_000L == 0 ? 0 : 1));
    }

    private String normalize(String value) {
        return value == null ? "unknown" : value.trim().toLowerCase(Locale.ROOT);
    }

    private String fingerprint(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is unavailable", impossible);
        }
    }

    private void validate(AuthSecurityProperties.LoginThrottle throttle) {
        if (throttle.getUserIpRefill().isZero()
                || throttle.getUserIpRefill().isNegative()
                || throttle.getUsernameRefill().isZero()
                || throttle.getUsernameRefill().isNegative()
                || throttle.getIpRefill().isZero()
                || throttle.getIpRefill().isNegative()
                || throttle.getEntryTtl().isZero()
                || throttle.getEntryTtl().isNegative()) {
            throw new IllegalArgumentException("Login throttle durations must be positive");
        }
    }

    public record LoginThrottleDecision(boolean permitted, long retryAfterSeconds) {

        static LoginThrottleDecision allowed() {
            return new LoginThrottleDecision(true, 0);
        }

        static LoginThrottleDecision rejected(long retryAfterSeconds) {
            return new LoginThrottleDecision(false, retryAfterSeconds);
        }
    }
}
