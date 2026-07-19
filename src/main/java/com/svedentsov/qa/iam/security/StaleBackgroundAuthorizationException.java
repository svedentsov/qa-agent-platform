package com.svedentsov.qa.iam.security;

import com.svedentsov.qa.shared.exception.AccessDeniedException;

/** A queued human operation no longer has the access under which it was prepared. */
public final class StaleBackgroundAuthorizationException extends AccessDeniedException {

    public StaleBackgroundAuthorizationException() {
        super("Queued operation authorization is stale or outside its resource scope");
    }
}
