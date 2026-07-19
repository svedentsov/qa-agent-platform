package com.svedentsov.qa.orchestration.conversation.projection;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ConversationProjectionEventBoundaryTest {

    @Test
    void pendingUserAndAssistantEventsProjectCorrectMessage() {
        ConversationProjectionEvent user = event(
                ConversationProjectionEventType.USER_TURN_ACCEPTED_V1,
                ConversationProjectionStatus.PENDING, null, null, null, null, null, null);
        ConversationProjectionEvent assistant = event(
                ConversationProjectionEventType.ASSISTANT_TURN_COMMITTED_V1,
                ConversationProjectionStatus.PENDING, UUID.randomUUID(), null, null, null, null, null);

        assertThat(user.projectedMessageId()).isEqualTo(user.userMessageId());
        assertThat(assistant.projectedMessageId()).isEqualTo(assistant.assistantMessageId());
    }

    @Test
    void eventTypeSchemaAndAttemptCountersAreStrict() {
        assertInvalid(ConversationProjectionEventType.USER_TURN_ACCEPTED_V1,
                ConversationProjectionStatus.PENDING, UUID.randomUUID(), null, null, null, null, null);
        assertInvalid(ConversationProjectionEventType.ASSISTANT_TURN_COMMITTED_V1,
                ConversationProjectionStatus.PENDING, null, null, null, null, null, null);
        assertConstructionFails(-1, 3, 0, 1, null, null);
        assertConstructionFails(0, 0, 0, 1, null, null);
        assertConstructionFails(4, 3, 0, 1, null, null);
        assertConstructionFails(0, 3, -1, 1, null, null);
        assertConstructionFails(0, 3, 0, 2, null, null);
    }

    @Test
    void claimCoordinatesMustBeCompleteExclusiveAndChronological() {
        Instant claimedAt = Instant.now();
        UUID token = UUID.randomUUID();
        ConversationProjectionEvent claimed = event(
                ConversationProjectionEventType.USER_TURN_ACCEPTED_V1,
                ConversationProjectionStatus.CLAIMED, null, "worker", token,
                claimedAt, claimedAt.plusSeconds(10), null);
        assertThat(claimed.claimToken()).isEqualTo(token);

        assertInvalid(ConversationProjectionEventType.USER_TURN_ACCEPTED_V1,
                ConversationProjectionStatus.CLAIMED, null, null, token, claimedAt, claimedAt.plusSeconds(1), null);
        assertInvalid(ConversationProjectionEventType.USER_TURN_ACCEPTED_V1,
                ConversationProjectionStatus.CLAIMED, null, "worker", null, claimedAt, claimedAt.plusSeconds(1), null);
        assertInvalid(ConversationProjectionEventType.USER_TURN_ACCEPTED_V1,
                ConversationProjectionStatus.CLAIMED, null, "worker", token, null, claimedAt.plusSeconds(1), null);
        assertInvalid(ConversationProjectionEventType.USER_TURN_ACCEPTED_V1,
                ConversationProjectionStatus.CLAIMED, null, "worker", token, claimedAt, null, null);
        assertInvalid(ConversationProjectionEventType.USER_TURN_ACCEPTED_V1,
                ConversationProjectionStatus.PENDING, null, "worker", null, null, null, null);
        assertInvalid(ConversationProjectionEventType.USER_TURN_ACCEPTED_V1,
                ConversationProjectionStatus.CLAIMED, null, "worker", token, claimedAt, claimedAt, null);
    }

    @Test
    void terminalTimestampsMustExactlyMatchStatus() {
        Instant now = Instant.now();
        assertThat(event(ConversationProjectionEventType.USER_TURN_ACCEPTED_V1,
                ConversationProjectionStatus.PUBLISHED, null, null, null, null, null, now).publishedAt())
                .isEqualTo(now);
        assertThat(event(ConversationProjectionEventType.USER_TURN_ACCEPTED_V1,
                ConversationProjectionStatus.DEAD_LETTER, null, null, null, null, null, now).deadLetteredAt())
                .isEqualTo(now);

        assertInvalid(ConversationProjectionEventType.USER_TURN_ACCEPTED_V1,
                ConversationProjectionStatus.PUBLISHED, null, null, null, null, null, null);
        assertConstructionFails(0, 3, 0, 1, now, null);
        assertConstructionFails(0, 3, 0, 1, null, now);
    }

    private void assertConstructionFails(
            int attempts,
            int maxAttempts,
            long optimisticVersion,
            int schemaVersion,
            Instant publishedAt,
            Instant deadLetteredAt
    ) {
        assertThatThrownBy(() -> base(
                ConversationProjectionEventType.USER_TURN_ACCEPTED_V1,
                ConversationProjectionStatus.PENDING, null, null, null, null, null,
                attempts, maxAttempts, optimisticVersion, schemaVersion, publishedAt, deadLetteredAt))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private void assertInvalid(
            ConversationProjectionEventType type,
            ConversationProjectionStatus status,
            UUID assistantId,
            String claimedBy,
            UUID claimToken,
            Instant claimedAt,
            Instant leaseExpiresAt,
            Instant terminalAt
    ) {
        assertThatThrownBy(() -> event(
                type, status, assistantId, claimedBy, claimToken, claimedAt, leaseExpiresAt, terminalAt))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private ConversationProjectionEvent event(
            ConversationProjectionEventType type,
            ConversationProjectionStatus status,
            UUID assistantId,
            String claimedBy,
            UUID claimToken,
            Instant claimedAt,
            Instant leaseExpiresAt,
            Instant terminalAt
    ) {
        return base(type, status, assistantId, claimedBy, claimToken, claimedAt, leaseExpiresAt,
                0, 3, 0, 1,
                status == ConversationProjectionStatus.PUBLISHED ? terminalAt : null,
                status == ConversationProjectionStatus.DEAD_LETTER ? terminalAt : null);
    }

    private ConversationProjectionEvent base(
            ConversationProjectionEventType type,
            ConversationProjectionStatus status,
            UUID assistantId,
            String claimedBy,
            UUID claimToken,
            Instant claimedAt,
            Instant leaseExpiresAt,
            int attempts,
            int maxAttempts,
            long optimisticVersion,
            int schemaVersion,
            Instant publishedAt,
            Instant deadLetteredAt
    ) {
        Instant now = Instant.now();
        return new ConversationProjectionEvent(
                UUID.randomUUID(), "event-key", type, schemaVersion,
                UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                assistantId, null, "{}", status, now,
                claimedBy, claimToken, claimedAt, leaseExpiresAt,
                attempts, maxAttempts, null, null, now, now,
                publishedAt, deadLetteredAt, optimisticVersion);
    }
}
