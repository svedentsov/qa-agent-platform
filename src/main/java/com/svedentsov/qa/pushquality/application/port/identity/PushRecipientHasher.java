package com.svedentsov.qa.pushquality.application.port.identity;

import java.util.UUID;

/**
 * Produces the project-scoped, non-reversible recipient identity.
 */
@FunctionalInterface
public interface PushRecipientHasher {

    String hash(UUID projectId, String rawUserId);
}
