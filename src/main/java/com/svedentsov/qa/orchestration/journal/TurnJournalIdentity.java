package com.svedentsov.qa.orchestration.journal;

import java.nio.charset.StandardCharsets;
import java.util.Objects;
import java.util.UUID;

/**
 * Converts the transport id of a client turn into the canonical journal identity.
 *
 * <p>The client turn id is also the durable USER-message id for a new chat turn.
 * The canonical journal deliberately uses a different deterministic id because the
 * database keeps message, branch, session and journal coordinates distinct.  The
 * mapping is stable across retries, so it does not weaken idempotency.</p>
 */
public final class TurnJournalIdentity {

    private static final String COMMAND_NAMESPACE = "turn-journal-command-v1|";

    private TurnJournalIdentity() {
    }

    /**
     * Returns the canonical journal/command id for the external client-turn id.
     * The journal model intentionally uses the same canonical value for both its
     * aggregate and command identity; both are separate from the transport id.
     */
    public static UUID canonicalIdForClientTurn(UUID clientTurnId) {
        UUID source = Objects.requireNonNull(clientTurnId, "clientTurnId");
        return UUID.nameUUIDFromBytes((COMMAND_NAMESPACE + source).getBytes(StandardCharsets.UTF_8));
    }
}
