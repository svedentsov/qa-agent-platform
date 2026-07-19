package com.svedentsov.qa.orchestration.conversation.projection;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

record ConversationProjectionEvent(
        UUID eventId,
        String eventKey,
        ConversationProjectionEventType eventType,
        int schemaVersion,
        UUID sessionId,
        UUID branchId,
        UUID turnId,
        UUID userMessageId,
        UUID assistantMessageId,
        UUID taskId,
        String payloadJson,
        ConversationProjectionStatus status,
        Instant availableAt,
        String claimedBy,
        UUID claimToken,
        Instant claimedAt,
        Instant leaseExpiresAt,
        int attemptCount,
        int maxAttempts,
        String lastErrorCode,
        String lastErrorMessage,
        Instant createdAt,
        Instant updatedAt,
        Instant publishedAt,
        Instant deadLetteredAt,
        long optimisticVersion
) {
    public ConversationProjectionEvent {
        Objects.requireNonNull(eventId, "eventId");
        eventKey = requireText(eventKey, "eventKey");
        Objects.requireNonNull(eventType, "eventType");
        if (schemaVersion != 1) {
            throw new IllegalArgumentException("Only conversation projection schema version 1 is supported");
        }
        Objects.requireNonNull(sessionId, "sessionId");
        Objects.requireNonNull(branchId, "branchId");
        Objects.requireNonNull(turnId, "turnId");
        Objects.requireNonNull(userMessageId, "userMessageId");
        payloadJson = requireText(payloadJson, "payloadJson");
        Objects.requireNonNull(status, "status");
        Objects.requireNonNull(availableAt, "availableAt");
        Objects.requireNonNull(createdAt, "createdAt");
        Objects.requireNonNull(updatedAt, "updatedAt");
        if ((eventType == ConversationProjectionEventType.ASSISTANT_TURN_COMMITTED_V1)
                != (assistantMessageId != null)) {
            throw new IllegalArgumentException("assistantMessageId must match the projection event type");
        }
        if (attemptCount < 0 || maxAttempts < 1 || attemptCount > maxAttempts) {
            throw new IllegalArgumentException("attemptCount must be between zero and maxAttempts");
        }
        if (optimisticVersion < 0) {
            throw new IllegalArgumentException("optimisticVersion must be non-negative");
        }
        boolean claimed = status == ConversationProjectionStatus.CLAIMED;
        boolean completeClaim = claimedBy != null && claimToken != null && claimedAt != null && leaseExpiresAt != null;
        boolean anyClaim = claimedBy != null || claimToken != null || claimedAt != null || leaseExpiresAt != null;
        if ((claimed && !completeClaim) || (!claimed && anyClaim)) {
            throw new IllegalArgumentException("claim coordinates must be present only for CLAIMED events");
        }
        if (claimed && !leaseExpiresAt.isAfter(claimedAt)) {
            throw new IllegalArgumentException("leaseExpiresAt must be after claimedAt");
        }
        if ((status == ConversationProjectionStatus.PUBLISHED) != (publishedAt != null)
                || (status == ConversationProjectionStatus.DEAD_LETTER) != (deadLetteredAt != null)) {
            throw new IllegalArgumentException("terminal timestamps must match status");
        }
    }

    public UUID projectedMessageId() {
        return assistantMessageId == null ? userMessageId : assistantMessageId;
    }

    private static String requireText(String value, String name) {
        String normalized = Objects.requireNonNull(value, name).trim();
        if (normalized.isEmpty()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        return normalized;
    }
}
