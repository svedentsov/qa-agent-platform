package com.svedentsov.qa.iam.security;

/** Signals a post-handshake authorization revocation so a long-lived response is cancelled. */
public class SessionAuthorizationRevokedException extends RuntimeException {
    public SessionAuthorizationRevokedException() {
        super("Long-lived session authorization was revoked");
    }
}
