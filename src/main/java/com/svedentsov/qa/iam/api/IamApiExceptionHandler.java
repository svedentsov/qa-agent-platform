package com.svedentsov.qa.iam.api;

import com.svedentsov.qa.iam.application.IamValidationException;
import com.svedentsov.qa.shared.security.auth.AuthError;
import com.svedentsov.qa.shared.security.auth.InvalidCredentialsException;
import com.svedentsov.qa.shared.security.auth.LoginThrottleUnavailableException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.bind.support.WebExchangeBindException;

@RestControllerAdvice(basePackages = "com.svedentsov.qa.iam")
public class IamApiExceptionHandler {

    @ExceptionHandler(InvalidCredentialsException.class)
    ResponseEntity<AuthError> invalidCredentials() {
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                .body(new AuthError("INVALID_CREDENTIALS", "Invalid username or password."));
    }

    @ExceptionHandler(IamValidationException.class)
    ResponseEntity<AuthError> validation(IamValidationException exception) {
        return ResponseEntity.badRequest()
                .body(new AuthError(exception.code(), exception.getMessage()));
    }

    @ExceptionHandler(IamApiException.class)
    ResponseEntity<AuthError> api(IamApiException exception) {
        return ResponseEntity.status(exception.status())
                .body(new AuthError(exception.code(), exception.getMessage()));
    }

    @ExceptionHandler(LoginThrottleUnavailableException.class)
    ResponseEntity<AuthError> loginThrottleUnavailable(
            LoginThrottleUnavailableException exception
    ) {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .header(
                        HttpHeaders.RETRY_AFTER,
                        String.valueOf(exception.retryAfterSeconds())
                )
                .body(new AuthError(
                        "AUTH_PROTECTION_UNAVAILABLE",
                        "Sign-in protection is temporarily unavailable. Try again later.",
                        exception.retryAfterSeconds()
                ));
    }

    @ExceptionHandler({WebExchangeBindException.class, MethodArgumentNotValidException.class})
    ResponseEntity<AuthError> requestValidation() {
        return ResponseEntity.badRequest()
                .body(new AuthError("IAM_VALIDATION_FAILED", "Request validation failed."));
    }
}
