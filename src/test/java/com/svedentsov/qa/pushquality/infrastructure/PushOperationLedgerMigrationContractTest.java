package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushOperationLedgerMigrationContractTest {

    private static final Path MIGRATION = Path.of(
            "src/main/resources/db/migration/"
                    + "V512__Create_push_operation_ledger_contract.sql"
    );

    @Test
    void operationLedgerExtendsAtomicLedgersAndExposesOnlySafeIdentity() throws IOException {
        String migration = Files.readString(MIGRATION);

        assertThat(migration)
                .contains(
                        "ALTER TABLE push_evaluation_run_commands",
                        "ALTER TABLE push_row_evaluation_commands",
                        "ALTER TABLE push_corrected_run_inputs",
                        "ALTER TABLE push_evaluation_exports",
                        "ALTER TABLE push_personalization_decisions",
                        "ALTER TABLE push_personalization_send_events",
                        "ALTER TABLE push_personalization_outcomes",
                        "ADD COLUMN operation_generation BIGINT NOT NULL DEFAULT 0",
                        "ADD COLUMN request_fingerprint VARCHAR(64)",
                        "DISABLE TRIGGER trg_push_evaluation_run_commands_append_only",
                        "ENABLE TRIGGER trg_push_evaluation_run_commands_append_only",
                        "DISABLE TRIGGER trg_push_personalization_decisions_immutable",
                        "ENABLE TRIGGER trg_push_personalization_decisions_immutable",
                        "DISABLE TRIGGER trg_push_personalization_send_events_immutable",
                        "ENABLE TRIGGER trg_push_personalization_send_events_immutable",
                        "DISABLE TRIGGER trg_push_personalization_outcomes_immutable",
                        "ENABLE TRIGGER trg_push_personalization_outcomes_immutable",
                        "default_push_operation_request_fingerprint_ref11",
                        "NEW.request_fingerprint := NEW.idempotency_key_hash",
                        "guard_push_export_operation_identity_ref11",
                        "NEW.operation_generation IS DISTINCT FROM OLD.operation_generation",
                        "CREATE VIEW push_quality_operation_ledger_v1 AS",
                        "'ROW_EVALUATION_CREATE'",
                        "'ROW_TECHNICAL_RETRY'",
                        "'CORRECTED_EXPORT_CREATE'",
                        "operation_generation",
                        "idempotency_key_hash",
                        "request_fingerprint",
                        "REVOKE ALL ON TABLE push_quality_operation_ledger_v1 FROM PUBLIC",
                        "REVOKE ALL ON TABLE push_quality_operation_ledger_v1 FROM qa_runtime",
                        "GRANT SELECT ON TABLE push_quality_operation_ledger_v1 TO qa_runtime"
                )
                .doesNotContain(
                        "idempotency_key TEXT",
                        "raw_idempotency_key",
                        "title TEXT",
                        "body TEXT",
                        "raw_content",
                        "request_payload",
                        "model_response",
                        "reasoning",
                        "chain_of_thought"
                );
    }
}
