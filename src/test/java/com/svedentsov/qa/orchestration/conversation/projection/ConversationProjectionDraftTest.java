package com.svedentsov.qa.orchestration.conversation.projection;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class ConversationProjectionDraftTest {

    @Test
    void factoriesProduceStableKeysAndVersionedPayloads() {
        UUID sessionId = UUID.randomUUID();
        UUID branchId = UUID.randomUUID();
        UUID turnId = UUID.randomUUID();
        UUID assistantId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        Instant now = Instant.parse("2026-07-11T10:15:30Z");

        ConversationProjectionDraft user = ConversationProjectionDraft.userAccepted(
                sessionId, branchId, turnId, taskId, now);
        ConversationProjectionDraft assistant = ConversationProjectionDraft.assistantCommitted(
                sessionId, branchId, turnId, assistantId, taskId,
                "SUCCEEDED", "a".repeat(64), now);

        assertThat(user.eventKey()).isEqualTo("USER_TURN_ACCEPTED_V1:" + turnId);
        assertThat(user.payloadJson())
                .contains("\"schemaVersion\":1")
                .contains("\"eventType\":\"USER_TURN_ACCEPTED_V1\"")
                .contains(turnId.toString());
        assertThat(assistant.eventKey()).isEqualTo("ASSISTANT_TURN_COMMITTED_V1:" + assistantId);
        assertThat(assistant.payloadJson())
                .contains("\"eventType\":\"ASSISTANT_TURN_COMMITTED_V1\"")
                .contains("\"outcome\":\"SUCCEEDED\"")
                .contains("\"evidenceManifestHash\":\"" + "a".repeat(64) + "\"");
    }
}
