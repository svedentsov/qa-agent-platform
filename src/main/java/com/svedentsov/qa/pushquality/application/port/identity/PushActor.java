package com.svedentsov.qa.pushquality.application.port.identity;

import java.util.Objects;
import java.util.Optional;

/**
 * A trusted actor identity without platform-specific roles or authorities.
 */
public record PushActor(
    String userId,
    Optional<String> username,
    TrustLevel trustLevel
) {

    public PushActor {
        Objects.requireNonNull(username, "username");
        Objects.requireNonNull(trustLevel, "trustLevel");
    }

    public boolean trustedForWorkflow() {
        return trustLevel != TrustLevel.CLIENT_ASSERTED;
    }

    public enum TrustLevel {
        CLIENT_ASSERTED,
        AUTHENTICATED,
        SERVER_FIXED,
        SERVER_INTERNAL
    }
}
