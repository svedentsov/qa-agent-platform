package com.svedentsov.qa.orchestration.durability;

import java.time.Instant;
import java.util.Objects;

/** Storage-neutral lifecycle shared by at-least-once durable queues and outboxes. */
public enum ReliableQueueStatus {
    PENDING(false, false, true),
    CLAIMED(false, true, false),
    RETRY_WAIT(false, false, true),
    COMPLETED(true, false, false),
    DEAD_LETTER(true, false, false);

    private final boolean terminal;
    private final boolean leaseOwned;
    private final boolean claimable;

    ReliableQueueStatus(boolean terminal, boolean leaseOwned, boolean claimable) {
        this.terminal = terminal;
        this.leaseOwned = leaseOwned;
        this.claimable = claimable;
    }

    public boolean terminal() {
        return terminal;
    }

    public boolean leaseOwned() {
        return leaseOwned;
    }

    public boolean claimableAt(Instant availableAt, Instant now) {
        Instant eligibleAt = Objects.requireNonNull(availableAt, "availableAt");
        Instant observedAt = Objects.requireNonNull(now, "now");
        return claimable && !observedAt.isBefore(eligibleAt);
    }

    /** Status-changing transitions only; heartbeat and metadata updates retain the same status. */
    public boolean allowsTransitionTo(ReliableQueueStatus target) {
        ReliableQueueStatus next = Objects.requireNonNull(target, "target");
        return switch (this) {
            case PENDING -> next == CLAIMED || next == DEAD_LETTER;
            case CLAIMED -> next == RETRY_WAIT || next == COMPLETED || next == DEAD_LETTER;
            case RETRY_WAIT -> next == CLAIMED || next == DEAD_LETTER;
            case COMPLETED, DEAD_LETTER -> false;
        };
    }
}
