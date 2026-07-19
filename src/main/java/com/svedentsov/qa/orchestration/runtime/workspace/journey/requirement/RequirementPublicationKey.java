package com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement;

import java.util.Locale;
import java.util.Objects;
import java.util.UUID;

/** One exact, reproducible idempotency key for the approved J1 change set. */
public final class RequirementPublicationKey {

    private RequirementPublicationKey() {
    }

    public static String exact(
            UUID workspaceId,
            UUID journeyId,
            UUID changeSetId,
            String changeSetHash
    ) {
        Objects.requireNonNull(workspaceId, "workspaceId");
        Objects.requireNonNull(journeyId, "journeyId");
        Objects.requireNonNull(changeSetId, "changeSetId");
        String hash = Objects.requireNonNull(changeSetHash, "changeSetHash")
                .trim().toLowerCase(Locale.ROOT);
        if (!hash.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException("changeSetHash must be a SHA-256 hash");
        }
        return "j1-tms:%s:%s:%s:%s".formatted(
                workspaceId, journeyId, changeSetId, hash.substring(0, 16));
    }
}
