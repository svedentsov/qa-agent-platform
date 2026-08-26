package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushIndividualReevaluationMigrationContractTest {

    private static final Path MIGRATION = Path.of(
            "src/main/resources/db/migration/"
                    + "V482__Create_push_individual_reevaluation_work.sql"
    );
    private static final Path CANCELLATION_MIGRATION = Path.of(
            "src/main/resources/db/migration/"
                    + "V634__Add_cancellable_push_row_evaluations.sql"
    );
    private static final Path CANCELLATION_AUDIT_MIGRATION = Path.of(
            "src/main/resources/db/migration/"
                    + "V635__Register_push_row_evaluation_cancellation_audit.sql"
    );

    @Test
    void migrationAddsRevisionSpecificImmutableRequestAndDisplayFacts()
            throws IOException {
        String ddl = Files.readString(MIGRATION);

        assertThat(ddl)
                .contains("ADD COLUMN request_fingerprint VARCHAR(64)")
                .contains("ADD COLUMN command_reason VARCHAR(500)")
                .contains("ADD COLUMN display_metrics_json JSONB")
                .contains("ADD COLUMN requires_human_review BOOLEAN")
                .contains("evaluation.evaluation_fingerprint")
                .contains("evaluation.idempotency_key_hash")
                .contains("source_row.display_metrics_json")
                .contains("source_row.requires_human_review")
                .contains("request_fingerprint ~ '^[0-9a-f]{64}$'")
                .contains("jsonb_typeof(display_metrics_json) = 'object'")
                .contains("trg_push_row_evaluations_revision_metadata");
    }

    @Test
    void migrationCreatesExactAppendOnlyCommandLedger() throws IOException {
        String ddl = Files.readString(MIGRATION);

        assertThat(ddl)
                .contains("CREATE TABLE push_row_evaluation_commands")
                .contains("command_type IN ('CREATE', 'TECHNICAL_RETRY')")
                .contains("UNIQUE (project_id, idempotency_key_hash)")
                .contains("request_fingerprint VARCHAR(64) NOT NULL")
                .contains("actor_id VARCHAR(200) NOT NULL")
                .contains("reason VARCHAR(500) NOT NULL")
                .contains("reason_code VARCHAR(80) NOT NULL")
                .contains("next_attempt_number INTEGER NOT NULL")
                .contains("trg_push_row_evaluation_commands_append_only")
                .contains("GRANT SELECT, INSERT")
                .doesNotContain("raw_idempotency_key");
    }

    @Test
    void migrationCreatesFencedJobsAndOneActiveOriginConstraint()
            throws IOException {
        String ddl = Files.readString(MIGRATION);

        assertThat(ddl)
                .contains("CREATE TABLE push_row_evaluation_jobs")
                .contains("'READY', 'RUNNING', 'RETRY_WAIT', 'COMPLETED', 'FAILED'")
                .contains("lease_owner VARCHAR(200)")
                .contains("lease_token UUID")
                .contains("lease_expires_at TIMESTAMPTZ")
                .contains("available_at TIMESTAMPTZ NOT NULL")
                .contains("attempt_count INTEGER NOT NULL DEFAULT 0")
                .contains("version BIGINT NOT NULL DEFAULT 0")
                .contains("idx_push_row_evaluation_jobs_claim")
                .contains("idx_push_row_evaluation_jobs_lease_recovery")
                .contains("expired_running_reclaim")
                .contains("active Push row evaluation job lease identity is immutable")
                .contains("uq_push_row_evaluations_active_origin")
                .contains("project_id, root_run_id, origin_row_id")
                .contains("'QUEUED', 'VALIDATING', 'EVALUATING', 'AGGREGATING'");
    }

    @Test
    void failedRevisionCanOnlyRequeueThroughMatchingCommandAndReadyJob()
            throws IOException {
        String ddl = Files.readString(MIGRATION);

        assertThat(ddl)
                .contains("OLD.status IN ('COMPLETED', 'CANCELLED')")
                .contains("OLD.status = 'FAILED'")
                .contains("NEW.status <> 'QUEUED'")
                .contains("command.command_type = 'TECHNICAL_RETRY'")
                .contains("command.next_attempt_number = OLD.attempt_count + 1")
                .contains("job.status = 'READY'")
                .contains("job.last_command_id")
                .contains("push row evaluation snapshot is immutable")
                .contains("push row evaluations cannot be deleted");
    }

    @Test
    void migrationKeepsControlPlaneMetadataBoundedAndRevokesPublicAccess()
            throws IOException {
        String ddl = Files.readString(MIGRATION);

        assertThat(ddl)
                .contains("command_reason !~ '[[:cntrl:]]'")
                .contains("actor_id !~ '[[:cntrl:]]'")
                .contains("reason !~ '[[:cntrl:]]'")
                .contains("REVOKE ALL ON TABLE")
                .contains("push_row_evaluation_commands")
                .contains("push_row_evaluation_jobs")
                .contains("FROM PUBLIC")
                .contains("REVOKE ALL ON FUNCTION")
                .contains("Raw idempotency keys, recipient identifiers, push content")
                .contains("model payloads and model reasoning are prohibited");

        Pattern prohibitedColumn = Pattern.compile(
                "(?im)^\\s*(user_id|title|body|raw_content|model_response|"
                        + "reasoning|chain_of_thought|raw_idempotency_key)\\s+"
        );
        assertThat(prohibitedColumn.matcher(ddl).find()).isFalse();
    }

    @Test
    void cancellationMigrationKeepsCancellationCommandAndJobFenced()
            throws IOException {
        String ddl = Files.readString(CANCELLATION_MIGRATION);

        assertThat(ddl)
                .contains("'CREATE', 'TECHNICAL_RETRY', 'CANCEL'")
                .contains("command_type = 'CANCEL'")
                .contains("result_evaluation_status = 'CANCELLED'")
                .contains("'COMPLETED', 'FAILED', 'CANCELLED'")
                .contains("NEW.last_command_id")
                .contains("command.id = NEW.last_command_id")
                .contains("command.row_evaluation_id = OLD.row_evaluation_id")
                .contains("NEW.version <> OLD.version + 1")
                .contains("ROW_EVALUATION_CANCEL");
    }

    @Test
    void cancellationAuditMigrationRegistersBothClosedSourceContracts()
            throws IOException {
        String ddl = Files.readString(CANCELLATION_AUDIT_MIGRATION);

        assertThat(ddl)
                .contains("pushquality.row_evaluation.cancelled")
                .contains("push_row_evaluation_command")
                .contains(":ROW_EVALUATION_CANCELLED$")
                .contains("ck_audit_source_expectation_contract")
                .contains("ck_audit_runtime_receipt_contract")
                .contains("VALIDATE CONSTRAINT")
                .contains("source_sequence = 0");
    }
}
