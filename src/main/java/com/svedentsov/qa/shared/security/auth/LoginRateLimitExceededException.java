package com.svedentsov.qa.shared.security.auth;

final class LoginRateLimitExceededException extends RuntimeException {

    private final long retryAfterSeconds;

    LoginRateLimitExceededException(long retryAfterSeconds) {
        super("Login rate limit exceeded", null, false, false);
        this.retryAfterSeconds = retryAfterSeconds;
    }

    long retryAfterSeconds() {
        return retryAfterSeconds;
    }
}
