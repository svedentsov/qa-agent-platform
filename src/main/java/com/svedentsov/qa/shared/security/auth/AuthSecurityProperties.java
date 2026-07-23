package com.svedentsov.qa.shared.security.auth;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;

@Validated
@ConfigurationProperties(prefix = "app.security.auth")
public class AuthSecurityProperties {

    @Valid
    @NotNull
    private LoginThrottle loginThrottle = new LoginThrottle();

    @Valid
    @NotNull
    private Cookie sessionCookie = new Cookie("QA_AGENT_SESSION", true);

    @Valid
    @NotNull
    private Cookie csrfCookie = new Cookie("XSRF-TOKEN", false);

    public LoginThrottle getLoginThrottle() {
        return loginThrottle;
    }

    public void setLoginThrottle(LoginThrottle loginThrottle) {
        this.loginThrottle = loginThrottle;
    }

    public Cookie getSessionCookie() {
        return sessionCookie;
    }

    public void setSessionCookie(Cookie sessionCookie) {
        this.sessionCookie = sessionCookie;
    }

    public Cookie getCsrfCookie() {
        return csrfCookie;
    }

    public void setCsrfCookie(Cookie csrfCookie) {
        this.csrfCookie = csrfCookie;
    }

    public static class LoginThrottle {

        private boolean enabled = true;

        @NotBlank
        private String hmacSecret = "local-development-only-login-throttle-hmac-key";

        @Min(1)
        private long userIpCapacity = 5;

        @NotNull
        private Duration userIpRefill = Duration.ofMinutes(15);

        @Min(1)
        private long usernameCapacity = 20;

        @NotNull
        private Duration usernameRefill = Duration.ofMinutes(15);

        @Min(1)
        private long ipCapacity = 30;

        @NotNull
        private Duration ipRefill = Duration.ofMinutes(15);

        @Min(100)
        @Max(1_000_000)
        private long maxTrackedKeys = 20_000;

        @NotNull
        private Duration entryTtl = Duration.ofHours(1);

        @NotNull
        private Duration initialLockout = Duration.ofSeconds(30);

        @NotNull
        private Duration maxLockout = Duration.ofMinutes(15);

        @Min(10)
        @Max(10_000)
        private int cleanupBatchSize = 500;

        @NotNull
        private Duration cleanupInterval = Duration.ofMinutes(10);

        @NotNull
        private Duration backendRetryAfter = Duration.ofSeconds(5);

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public String getHmacSecret() {
            return hmacSecret;
        }

        public void setHmacSecret(String hmacSecret) {
            this.hmacSecret = hmacSecret;
        }

        public long getUserIpCapacity() {
            return userIpCapacity;
        }

        public void setUserIpCapacity(long userIpCapacity) {
            this.userIpCapacity = userIpCapacity;
        }

        public Duration getUserIpRefill() {
            return userIpRefill;
        }

        public void setUserIpRefill(Duration userIpRefill) {
            this.userIpRefill = userIpRefill;
        }

        public long getUsernameCapacity() {
            return usernameCapacity;
        }

        public void setUsernameCapacity(long usernameCapacity) {
            this.usernameCapacity = usernameCapacity;
        }

        public Duration getUsernameRefill() {
            return usernameRefill;
        }

        public void setUsernameRefill(Duration usernameRefill) {
            this.usernameRefill = usernameRefill;
        }

        public long getIpCapacity() {
            return ipCapacity;
        }

        public void setIpCapacity(long ipCapacity) {
            this.ipCapacity = ipCapacity;
        }

        public Duration getIpRefill() {
            return ipRefill;
        }

        public void setIpRefill(Duration ipRefill) {
            this.ipRefill = ipRefill;
        }

        public long getMaxTrackedKeys() {
            return maxTrackedKeys;
        }

        public void setMaxTrackedKeys(long maxTrackedKeys) {
            this.maxTrackedKeys = maxTrackedKeys;
        }

        public Duration getEntryTtl() {
            return entryTtl;
        }

        public void setEntryTtl(Duration entryTtl) {
            this.entryTtl = entryTtl;
        }

        public Duration getInitialLockout() {
            return initialLockout;
        }

        public void setInitialLockout(Duration initialLockout) {
            this.initialLockout = initialLockout;
        }

        public Duration getMaxLockout() {
            return maxLockout;
        }

        public void setMaxLockout(Duration maxLockout) {
            this.maxLockout = maxLockout;
        }

        public int getCleanupBatchSize() {
            return cleanupBatchSize;
        }

        public void setCleanupBatchSize(int cleanupBatchSize) {
            this.cleanupBatchSize = cleanupBatchSize;
        }

        public Duration getCleanupInterval() {
            return cleanupInterval;
        }

        public void setCleanupInterval(Duration cleanupInterval) {
            this.cleanupInterval = cleanupInterval;
        }

        public Duration getBackendRetryAfter() {
            return backendRetryAfter;
        }

        public void setBackendRetryAfter(Duration backendRetryAfter) {
            this.backendRetryAfter = backendRetryAfter;
        }
    }

    public static class Cookie {

        @NotBlank
        private String name;

        @NotBlank
        private String path = "/";

        @NotBlank
        private String sameSite = "Lax";

        private boolean secure;
        private boolean httpOnly;

        public Cookie() {
        }

        private Cookie(String name, boolean httpOnly) {
            this.name = name;
            this.httpOnly = httpOnly;
        }

        public String getName() {
            return name;
        }

        public void setName(String name) {
            this.name = name;
        }

        public String getPath() {
            return path;
        }

        public void setPath(String path) {
            this.path = path;
        }

        public String getSameSite() {
            return sameSite;
        }

        public void setSameSite(String sameSite) {
            this.sameSite = sameSite;
        }

        public boolean isSecure() {
            return secure;
        }

        public void setSecure(boolean secure) {
            this.secure = secure;
        }

        public boolean isHttpOnly() {
            return httpOnly;
        }

        public void setHttpOnly(boolean httpOnly) {
            this.httpOnly = httpOnly;
        }
    }
}
