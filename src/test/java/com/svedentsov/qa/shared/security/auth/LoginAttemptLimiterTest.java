package com.svedentsov.qa.shared.security.auth;

import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

class LoginAttemptLimiterTest {

    @Test
    void usernameBucketStopsDistributedAttemptsWithoutBlockingUnrelatedAccounts() {
        AuthSecurityProperties properties = properties(100, 2, 100);
        LoginAttemptLimiter limiter = new LoginAttemptLimiter(properties);

        assertThat(limiter.tryAcquire("target", "192.0.2.1").permitted()).isTrue();
        assertThat(limiter.tryAcquire("target", "192.0.2.2").permitted()).isTrue();
        assertThat(limiter.tryAcquire("target", "192.0.2.3").permitted()).isFalse();
        assertThat(limiter.tryAcquire("unrelated", "198.51.100.4").permitted()).isTrue();
    }

    @Test
    void ipBucketStopsUsernameSprayingWithoutCreatingAGlobalLimiter() {
        AuthSecurityProperties properties = properties(100, 100, 2);
        LoginAttemptLimiter limiter = new LoginAttemptLimiter(properties);

        assertThat(limiter.tryAcquire("first", "192.0.2.10").permitted()).isTrue();
        assertThat(limiter.tryAcquire("second", "192.0.2.10").permitted()).isTrue();
        assertThat(limiter.tryAcquire("third", "192.0.2.10").permitted()).isFalse();
        assertThat(limiter.tryAcquire("fourth", "198.51.100.10").permitted()).isTrue();
    }

    @Test
    void userAndIpBucketIsResetOnlyAfterSuccessfulAuthentication() {
        AuthSecurityProperties properties = properties(2, 100, 100);
        LoginAttemptLimiter limiter = new LoginAttemptLimiter(properties);

        assertThat(limiter.tryAcquire("target", "192.0.2.20").permitted()).isTrue();
        assertThat(limiter.tryAcquire("target", "192.0.2.20").permitted()).isTrue();
        assertThat(limiter.tryAcquire("target", "192.0.2.20").permitted()).isFalse();

        limiter.onAuthenticationSuccess("target", "192.0.2.20");

        assertThat(limiter.tryAcquire("target", "192.0.2.20").permitted()).isTrue();
    }

    private AuthSecurityProperties properties(long userIp, long username, long ip) {
        AuthSecurityProperties properties = new AuthSecurityProperties();
        AuthSecurityProperties.LoginThrottle throttle = properties.getLoginThrottle();
        throttle.setUserIpCapacity(userIp);
        throttle.setUsernameCapacity(username);
        throttle.setIpCapacity(ip);
        throttle.setUserIpRefill(Duration.ofMinutes(10));
        throttle.setUsernameRefill(Duration.ofMinutes(10));
        throttle.setIpRefill(Duration.ofMinutes(10));
        throttle.setMaxTrackedKeys(300);
        return properties;
    }
}
