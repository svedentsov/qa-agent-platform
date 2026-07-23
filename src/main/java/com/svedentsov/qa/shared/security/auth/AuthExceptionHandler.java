package com.svedentsov.qa.shared.security.auth;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice(assignableTypes = AuthController.class)
@ConditionalOnProperty(
        name = "app.security.identity.jwt.enabled",
        havingValue = "false",
        matchIfMissing = true
)
public class AuthExceptionHandler {

    @ExceptionHandler(AuthenticationRequiredException.class)
    ResponseEntity<AuthError> authenticationRequired() {
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                .body(new AuthError("AUTHENTICATION_REQUIRED", "Authentication is required."));
    }

    @ExceptionHandler(InvalidCredentialsException.class)
    ResponseEntity<AuthError> invalidCredentials() {
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                .body(new AuthError("INVALID_CREDENTIALS", "Invalid username or password."));
    }

    @ExceptionHandler(LoginRateLimitExceededException.class)
    ResponseEntity<AuthError> loginRateLimitExceeded(LoginRateLimitExceededException exception) {
        long retryAfterSeconds = exception.retryAfterSeconds();
        return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                .header(HttpHeaders.RETRY_AFTER, String.valueOf(retryAfterSeconds))
                .header("X-Rate-Limit-Retry-After-Seconds", String.valueOf(retryAfterSeconds))
                .body(new AuthError(
                        "TOO_MANY_ATTEMPTS",
                        "Too many sign-in attempts. Try again later.",
                        retryAfterSeconds
                ));
    }

    @ExceptionHandler(LoginThrottleUnavailableException.class)
    ResponseEntity<AuthError> loginThrottleUnavailable(
            LoginThrottleUnavailableException exception
    ) {
        long retryAfterSeconds = exception.retryAfterSeconds();
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .header(HttpHeaders.RETRY_AFTER, String.valueOf(retryAfterSeconds))
                .body(new AuthError(
                        "AUTH_PROTECTION_UNAVAILABLE",
                        "Sign-in protection is temporarily unavailable. Try again later.",
                        retryAfterSeconds
                ));
    }
}
