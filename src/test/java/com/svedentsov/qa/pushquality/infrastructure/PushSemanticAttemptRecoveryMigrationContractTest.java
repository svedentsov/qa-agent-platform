package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushSemanticAttemptRecoveryMigrationContractTest {

    private static final Path MIGRATION = Path.of(
            "src/main/resources/db/migration/"
                    + "V590__Terminalize_interrupted_push_semantic_attempts.sql"
    );
    private static final Path CANCELLATION_MIGRATION = Path.of(
            "src/main/resources/db/migration/"
                    + "V591__Terminalize_cancelled_push_semantic_work.sql"
    );
    private static final Path RUNTIME_COORDINATOR = Path.of(
            "src/main/java/com/svedentsov/qa/pushquality/application/"
                    + "PushSemanticStageRuntimeCoordinator.java"
    );
    private static final Path RETRY_POLICY = Path.of(
            "src/main/java/com/svedentsov/qa/pushquality/application/"
                    + "PushSemanticRetryPolicy.java"
    );
    private static final Path ATTEMPT_EXECUTOR = Path.of(
            "src/main/java/com/svedentsov/qa/pushquality/application/"
                    + "PushSemanticStageAttemptExecutor.java"
    );

    @Test
    void terminalizesOnlyInterruptedAttemptsOwnedByTerminalRuns()
            throws IOException {
        String sql = Files.readString(MIGRATION);

        assertThat(sql)
                .contains("attempt.status IN ('QUEUED', 'RUNNING')")
                .contains("'COMPLETED_WITH_WARNINGS'")
                .contains("'FAILED'")
                .contains("'CANCELLED'")
                .contains("status = 'RETRYABLE_FAILURE'")
                .contains("failure_reason_code = 'UNKNOWN_RUNTIME_FAILURE'")
                .contains("completed_at = interrupted.terminal_at")
                .contains("terminal push runs still own active semantic attempts")
                .doesNotContain("DELETE FROM push_semantic_stage_attempts")
                .doesNotContain("TRUNCATE");
    }

    @Test
    void cancellationRepairClosesAttemptsAndRowEvaluations()
            throws IOException {
        String sql = Files.readString(CANCELLATION_MIGRATION);

        assertThat(sql)
                .contains("UPDATE push_semantic_stage_attempts attempt")
                .contains("THEN 'CANCELLED'")
                .contains("UPDATE push_row_evaluations evaluation")
                .contains("THEN 'FAILED'")
                .contains("failure_reason_code")
                .contains("failure_code")
                .contains("terminal push runs still own active semantic attempts")
                .contains("terminal push runs still own active row evaluations")
                .doesNotContain("DELETE FROM push_semantic_stage_attempts")
                .doesNotContain("DELETE FROM push_row_evaluations")
                .doesNotContain("TRUNCATE");
    }

    @Test
    void runtimeSafetyCorrectionRejectsHistoricalUnknownUnderCurrentPolicy()
            throws IOException {
        String coordinator = Files.readString(RUNTIME_COORDINATOR);
        String policy = Files.readString(RETRY_POLICY);
        String executor = Files.readString(ATTEMPT_EXECUTOR);

        assertThat(coordinator)
                .contains("AttemptStatus.FAILED, null, FailureReason.UNKNOWN_RUNTIME_FAILURE")
                .contains("FailureReason.UNKNOWN_RUNTIME_FAILURE")
                .contains("OperationStatus.FAILURE");
        assertThat(policy)
                .contains("UNKNOWN_RUNTIME_FAILURE -> false")
                .contains("mayResumeDurableAttempt")
                .contains("== FailureReason.UNKNOWN_RUNTIME_FAILURE")
                .contains("VERSION = \"semantic-retry-v14\"");
        assertThat(executor)
                .contains("mayResumeDurableAttempt(")
                .contains("freshRetryCall(call, nextAttempt)");
    }
}
