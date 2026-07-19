package com.svedentsov.qa.orchestration.conversation.projection;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class ConversationProjectionMigrationContractTest {

    private static final Path MIGRATION = Path.of(
            "src/main/resources/db/migration/V345__Create_conversation_projection_outbox.sql");

    @Test
    void definesVersionedOutboxInboxTriggersAndSkipLockedClaimIndexes() throws IOException {
        String sql = Files.readString(MIGRATION);

        assertThat(sql)
                .contains("CREATE TABLE IF NOT EXISTS conversation_projection_outbox")
                .contains("'USER_TURN_ACCEPTED_V1', 'ASSISTANT_TURN_COMMITTED_V1'")
                .contains("CREATE TABLE IF NOT EXISTS conversation_projection_inbox")
                .contains("PRIMARY KEY (event_id, consumer_name)")
                .contains("trg_enqueue_user_turn_accepted_projection")
                .contains("trg_enqueue_assistant_message_committed_projection")
                .contains("trg_enqueue_assistant_turn_committed_projection")
                .contains("attempt_count BETWEEN 0 AND max_attempts")
                .contains("idx_conversation_projection_available")
                .contains("idx_conversation_projection_expired_claim");
    }

    @Test
    void repositoryUsesAtomicSkipLockedClaimAndCompareAndSetSettlement() throws IOException {
        String source = Files.readString(Path.of(
                "src/main/java/com/svedentsov/qa/orchestration/conversation/projection/ConversationProjectionRepository.java"));

        assertThat(source)
                .contains("FOR UPDATE SKIP LOCKED")
                .contains("attempt_count = outbox.attempt_count + 1")
                .contains("claim_token = :claimToken")
                .contains("optimistic_version = :expectedVersion")
                .contains("WHEN attempt_count >= max_attempts THEN 'DEAD_LETTER'")
                .contains("ON CONFLICT (event_id, consumer_name) DO UPDATE");
    }
}
