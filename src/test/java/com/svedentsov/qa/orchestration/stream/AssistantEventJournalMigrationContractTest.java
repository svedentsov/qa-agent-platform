package com.svedentsov.qa.orchestration.stream;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class AssistantEventJournalMigrationContractTest {

    @Test
    void journalIsOrderedOwnedAndAppendOnly() throws Exception {
        String sql = Files.readString(Path.of(
                "src/main/resources/db/migration/V343__Create_assistant_event_stream_journal.sql"
        ));

        assertThat(sql)
                .contains("owner_user_id")
                .contains("request_fingerprint")
                .contains("UNIQUE (stream_id, sequence)")
                .contains("envelope_hash")
                .contains("trg_immutable_assistant_turn_event_journal")
                .contains("append-only");
    }
}
