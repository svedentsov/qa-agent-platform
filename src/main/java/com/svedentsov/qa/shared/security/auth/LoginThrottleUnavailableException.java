package com.svedentsov.qa.shared.security.auth;

public final class LoginThrottleUnavailableException extends RuntimeException {

    private final long retryAfterSeconds;

    LoginThrottleUnavailableException(long retryAfterSeconds, Throwable cause) {
        super("Login protection is temporarily unavailable", cause);
        this.retryAfterSeconds = Math.max(1, retryAfterSeconds);
    }

    public long retryAfterSeconds() {
        return retryAfterSeconds;
    }
}
