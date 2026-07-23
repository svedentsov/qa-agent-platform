package com.svedentsov.qa.shared.security.auth;

final class LoginThrottleStorageCapacityException extends RuntimeException {

    LoginThrottleStorageCapacityException() {
        super("Login throttle storage capacity is exhausted");
    }
}
