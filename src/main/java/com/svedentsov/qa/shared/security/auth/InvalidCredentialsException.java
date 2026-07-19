package com.svedentsov.qa.shared.security.auth;

public final class InvalidCredentialsException extends RuntimeException {

    public InvalidCredentialsException() {
        super("Invalid credentials", null, false, false);
    }
}
