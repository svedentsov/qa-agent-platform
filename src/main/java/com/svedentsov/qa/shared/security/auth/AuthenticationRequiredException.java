package com.svedentsov.qa.shared.security.auth;

final class AuthenticationRequiredException extends RuntimeException {

    AuthenticationRequiredException() {
        super("Authentication required", null, false, false);
    }
}
