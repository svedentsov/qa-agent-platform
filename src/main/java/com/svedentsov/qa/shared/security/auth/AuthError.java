package com.svedentsov.qa.shared.security.auth;

import com.fasterxml.jackson.annotation.JsonInclude;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record AuthError(String code, String message, Long retryAfterSeconds) {

    public AuthError(String code, String message) {
        this(code, message, null);
    }
}
