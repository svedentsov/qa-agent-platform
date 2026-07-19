package com.svedentsov.qa.orchestration.runtime.workspace.verification;

import io.r2dbc.spi.R2dbcException;
import io.r2dbc.spi.Row;
import io.r2dbc.spi.RowMetadata;
import org.junit.jupiter.api.Test;
import org.mockito.invocation.InvocationOnMock;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.r2dbc.core.RowsFetchSpec;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.BiFunction;

import static com.svedentsov.qa.orchestration.runtime.workspace.verification.WorkspaceVerificationCommands.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.RETURNS_SELF;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class WorkspaceVerificationRepositoryUnitTest {

    @Test
    void persistsAndReadsEvidenceChecksAndFindingsWithTheirTrustBoundaries() {
        Fixture fixture = new Fixture();

        StepVerifier.create(fixture.repository.acceptEvidence(new AcceptExecutionEvidence(
                        fixture.evidenceId, fixture.executionReceiptId, EvidenceKind.CHECK, "evidence-1")))
                .assertNext(receipt -> {
                    assertThat(receipt.verified()).isTrue();
                    assertThat(receipt.fencingToken()).isEqualTo(7L);
                })
                .verifyComplete();
        StepVerifier.create(fixture.repository.recordManualCheck(new RecordManualCheck(
                        fixture.checkId, fixture.workspaceId, "api", "Observed manually", "tester", "check-manual")))
                .assertNext(check -> {
                    assertThat(check.origin()).isEqualTo(EvidenceOrigin.MANUAL_NOTE);
                    assertThat(check.verifiedPassed()).isFalse();
                })
                .verifyComplete();
        StepVerifier.create(fixture.repository.recordVerifiedCheck(new RecordVerifiedCheck(
                        fixture.checkId, fixture.evidenceId, "api", "Verified", "check-verified")))
                .assertNext(WorkspaceCheck::verifiedPassed)
                .verifyComplete();
        StepVerifier.create(fixture.repository.transitionCheck(new TransitionCheck(
                        fixture.checkId, 1L, VerificationStatus.PASSED, null, "Evidence accepted", "check-transition")))
                .assertNext(WorkspaceCheck::verifiedPassed)
                .verifyComplete();
        verify(fixture.lastSpec("transition_workspace_check")).bindNull("evidenceId", UUID.class);
        StepVerifier.create(fixture.repository.findCheck(fixture.checkId))
                .assertNext(WorkspaceCheck::verifiedPassed)
                .verifyComplete();

        StepVerifier.create(fixture.repository.recordManualFinding(new RecordManualFinding(
                        fixture.findingId, fixture.workspaceId, "visual", "medium", "Observed manually", "tester", "finding-manual")))
                .assertNext(finding -> {
                    assertThat(finding.origin()).isEqualTo(EvidenceOrigin.MANUAL_OBSERVATION);
                    assertThat(finding.confirmed()).isFalse();
                })
                .verifyComplete();
        StepVerifier.create(fixture.repository.recordVerifiedFinding(new RecordVerifiedFinding(
                        fixture.findingId, fixture.evidenceId, "visual", "medium", "Confirmed", "finding-verified")))
                .assertNext(WorkspaceFinding::confirmed)
                .verifyComplete();
        StepVerifier.create(fixture.repository.transitionFinding(new TransitionFinding(
                        fixture.findingId, 1L, VerificationStatus.PASSED, null, "Evidence accepted", "finding-transition")))
                .assertNext(WorkspaceFinding::confirmed)
                .verifyComplete();
        verify(fixture.lastSpec("transition_workspace_finding")).bindNull("evidenceId", UUID.class);
        StepVerifier.create(fixture.repository.findFinding(fixture.findingId))
                .assertNext(WorkspaceFinding::confirmed)
                .verifyComplete();
    }

    @Test
    void persistsDefectAndRetestLifecycleCommandsAndReturnsTypedRecords() {
        Fixture fixture = new Fixture();

        StepVerifier.create(fixture.repository.openDefect(new OpenDefect(
                        fixture.defectId, fixture.findingId, "high", "defect-open")))
                .assertNext(defect -> assertThat(defect.status()).isEqualTo(DefectStatus.OPEN))
                .verifyComplete();
        StepVerifier.create(fixture.repository.linkFix(new LinkFix(
                        fixture.defectId, 1L, "fix:42", "defect-fix")))
                .assertNext(defect -> assertThat(defect.fixReference()).isEqualTo("fix:42"))
                .verifyComplete();
        StepVerifier.create(fixture.repository.closeDefect(new CloseDefect(
                        fixture.defectId, 2L, fixture.retestId, "defect-close")))
                .assertNext(defect -> {
                    assertThat(defect.status()).isEqualTo(DefectStatus.CLOSED);
                    assertThat(defect.currentRetestRunId()).isEqualTo(fixture.retestId);
                })
                .verifyComplete();
        StepVerifier.create(fixture.repository.findDefect(fixture.defectId))
                .assertNext(defect -> assertThat(defect.integrity()).isEqualTo(EvidenceIntegrity.VERIFIED))
                .verifyComplete();

        StepVerifier.create(fixture.repository.startRetest(new StartRetest(
                        fixture.retestId, fixture.defectId, fixture.executionRunId, 2L, "retest-start")))
                .assertNext(retest -> assertThat(retest.executionRunId()).isEqualTo(fixture.executionRunId))
                .verifyComplete();
        StepVerifier.create(fixture.repository.completeRetest(new CompleteRetest(
                        fixture.retestId, 1L, fixture.evidenceId, "retest-complete")))
                .assertNext(retest -> assertThat(retest.status()).isEqualTo(VerificationStatus.PASSED))
                .verifyComplete();
        StepVerifier.create(fixture.repository.transitionRetest(new TransitionRetest(
                        fixture.retestId, 2L, VerificationStatus.PASSED, "Accepted", "retest-transition")))
                .assertNext(retest -> assertThat(retest.evidenceReceiptId()).isEqualTo(fixture.evidenceId))
                .verifyComplete();
        StepVerifier.create(fixture.repository.findRetest(fixture.retestId))
                .assertNext(retest -> assertThat(retest.sourceRunId()).isNotEqualTo(retest.executionRunId()))
                .verifyComplete();
    }

    @Test
    void mapsMissingRowsAndDatabaseFailuresToSafeReasonCodes() {
        Fixture missing = new Fixture();
        missing.empty = true;

        StepVerifier.create(missing.repository.acceptEvidence(new AcceptExecutionEvidence(
                        missing.evidenceId, missing.executionReceiptId, EvidenceKind.CHECK, "missing")))
                .expectErrorSatisfies(error -> assertThat(error)
                        .isInstanceOfSatisfying(WorkspaceVerificationException.class,
                                mapped -> assertThat(mapped.reasonCode()).isEqualTo("EVIDENCE_NOT_CREATED")))
                .verify();

        Fixture conflict = new Fixture();
        R2dbcException conflictError = mock(R2dbcException.class);
        when(conflictError.getSqlState()).thenReturn("40001");
        conflict.failure = conflictError;
        StepVerifier.create(conflict.repository.recordVerifiedCheck(new RecordVerifiedCheck(
                        conflict.checkId, conflict.evidenceId, "api", "Verified", "conflict")))
                .expectErrorSatisfies(error -> assertThat(error)
                        .isInstanceOfSatisfying(WorkspaceVerificationException.class,
                                mapped -> assertThat(mapped.reasonCode()).isEqualTo("CAS_VERSION_CONFLICT")))
                .verify();

        Fixture unavailable = new Fixture();
        unavailable.failure = new IllegalStateException("connection lost");
        StepVerifier.create(unavailable.repository.recordVerifiedFinding(new RecordVerifiedFinding(
                        unavailable.findingId, unavailable.evidenceId, "visual", "medium", "Confirmed", "offline")))
                .expectErrorSatisfies(error -> assertThat(error)
                        .isInstanceOfSatisfying(WorkspaceVerificationException.class,
                                mapped -> assertThat(mapped.reasonCode()).isEqualTo("VERIFICATION_STORAGE_UNAVAILABLE")))
                .verify();
    }

    private static final class Fixture {

        private final DatabaseClient databaseClient = mock(DatabaseClient.class);
        private final UUID evidenceId = UUID.fromString("00000000-0000-0000-0000-000000000701");
        private final UUID executionReceiptId = UUID.fromString("00000000-0000-0000-0000-000000000702");
        private final UUID workspaceId = UUID.fromString("00000000-0000-0000-0000-000000000703");
        private final UUID runId = UUID.fromString("00000000-0000-0000-0000-000000000704");
        private final UUID executionRunId = UUID.fromString("00000000-0000-0000-0000-000000000705");
        private final UUID stepId = UUID.fromString("00000000-0000-0000-0000-000000000706");
        private final UUID taskId = UUID.fromString("00000000-0000-0000-0000-000000000707");
        private final UUID checkId = UUID.fromString("00000000-0000-0000-0000-000000000708");
        private final UUID findingId = UUID.fromString("00000000-0000-0000-0000-000000000709");
        private final UUID defectId = UUID.fromString("00000000-0000-0000-0000-000000000710");
        private final UUID retestId = UUID.fromString("00000000-0000-0000-0000-000000000711");
        private final Map<String, DatabaseClient.GenericExecuteSpec> specs = new HashMap<>();
        private boolean empty;
        private Throwable failure;
        private final PostgresWorkspaceVerificationRepository repository;

        private Fixture() {
            when(databaseClient.sql(anyString())).thenAnswer(this::query);
            repository = new PostgresWorkspaceVerificationRepository(databaseClient);
        }

        @SuppressWarnings({"unchecked", "rawtypes"})
        private Object query(InvocationOnMock invocation) {
            String sql = invocation.getArgument(0, String.class);
            DatabaseClient.GenericExecuteSpec spec = mock(DatabaseClient.GenericExecuteSpec.class, RETURNS_SELF);
            specs.put(sql, spec);
            when(spec.map(any(BiFunction.class))).thenAnswer(mapping -> map(sql, mapping));
            return spec;
        }

        private DatabaseClient.GenericExecuteSpec lastSpec(String fragment) {
            return specs.entrySet().stream()
                    .filter(entry -> entry.getKey().contains(fragment))
                    .reduce((first, second) -> second)
                    .orElseThrow()
                    .getValue();
        }

        @SuppressWarnings({"unchecked", "rawtypes"})
        private Object map(String sql, InvocationOnMock invocation) {
            if (failure != null) {
                return rows(Mono.error(failure));
            }
            if (empty) {
                return rows(Mono.empty());
            }
            BiFunction<Row, RowMetadata, Object> mapper = invocation.getArgument(0);
            Object mapped = mapper.apply(row(valuesFor(sql)), mock(RowMetadata.class));
            return rows(Mono.just(mapped));
        }

        @SuppressWarnings({"unchecked", "rawtypes"})
        private RowsFetchSpec<Object> rows(Mono<Object> result) {
            RowsFetchSpec<Object> rows = mock(RowsFetchSpec.class);
            when(rows.one()).thenReturn(result);
            return rows;
        }

        private Map<String, Object> valuesFor(String sql) {
            if (sql.contains("accept_workspace_execution_evidence")) {
                return evidenceValues();
            }
            if (sql.contains("manual_check")) {
                return checkValues(true);
            }
            if (sql.contains("verified_check") || sql.contains("transition_workspace_check")
                    || sql.contains("workspace_checks")) {
                return checkValues(false);
            }
            if (sql.contains("manual_finding")) {
                return findingValues(true);
            }
            if (sql.contains("verified_finding") || sql.contains("transition_workspace_finding")
                    || sql.contains("workspace_findings")) {
                return findingValues(false);
            }
            if (sql.contains("close_verified_workspace_defect")) {
                return defectValues(true);
            }
            if (sql.contains("workspace_defect") || sql.contains("workspace_defects")) {
                return defectValues(false);
            }
            if (sql.contains("workspace_retest") || sql.contains("retest_run")) {
                return retestValues();
            }
            throw new AssertionError("Unexpected SQL: " + sql);
        }

        private Map<String, Object> evidenceValues() {
            Map<String, Object> values = commonValues();
            values.put("id", evidenceId);
            values.put("worker_id", "worker-a");
            values.put("fencing_token", 7L);
            values.put("execution_receipt_id", executionReceiptId);
            values.put("evidence_kind", EvidenceKind.CHECK.name());
            values.put("origin", EvidenceOrigin.EXECUTION_RECEIPT.name());
            values.put("integrity", EvidenceIntegrity.VERIFIED.name());
            values.put("result_status", VerificationStatus.PASSED.name());
            values.put("content_hash", "a".repeat(64));
            values.put("source_receipt_digest", "b".repeat(64));
            values.put("observed_at", timestamp());
            values.put("verified_at", timestamp());
            return values;
        }

        private Map<String, Object> checkValues(boolean manual) {
            Map<String, Object> values = commonValues();
            values.put("id", checkId);
            values.put("execution_step_id", stepId);
            values.put("check_type", "api");
            values.put("status", (manual ? VerificationStatus.UNKNOWN : VerificationStatus.PASSED).name());
            values.put("evidence_origin", (manual ? EvidenceOrigin.MANUAL_NOTE : EvidenceOrigin.EXECUTION_RECEIPT).name());
            values.put("evidence_integrity", (manual ? EvidenceIntegrity.MANUAL_UNVERIFIED : EvidenceIntegrity.VERIFIED).name());
            values.put("evidence_receipt_id", evidenceId);
            values.put("version", 1L);
            return values;
        }

        private Map<String, Object> findingValues(boolean manual) {
            Map<String, Object> values = commonValues();
            values.put("id", findingId);
            values.put("finding_type", "visual");
            values.put("severity", "medium");
            values.put("summary", "Confirmed observation");
            values.put("status", (manual ? VerificationStatus.UNKNOWN : VerificationStatus.PASSED).name());
            values.put("evidence_origin", (manual ? EvidenceOrigin.MANUAL_OBSERVATION : EvidenceOrigin.EXECUTION_RECEIPT).name());
            values.put("evidence_integrity", (manual ? EvidenceIntegrity.MANUAL_UNVERIFIED : EvidenceIntegrity.VERIFIED).name());
            values.put("evidence_receipt_id", evidenceId);
            values.put("version", 1L);
            return values;
        }

        private Map<String, Object> defectValues(boolean closed) {
            Map<String, Object> values = commonValues();
            values.put("id", defectId);
            values.put("source_run_id", runId);
            values.put("source_finding_id", findingId);
            values.put("original_evidence_receipt_id", evidenceId);
            values.put("severity", "high");
            values.put("status", (closed ? DefectStatus.CLOSED : DefectStatus.OPEN).name());
            values.put("fix_reference", "fix:42");
            values.put("current_retest_run_id", retestId);
            values.put("evidence_origin", EvidenceOrigin.EXECUTION_RECEIPT.name());
            values.put("evidence_integrity", EvidenceIntegrity.VERIFIED.name());
            values.put("version", 2L);
            values.put("opened_at", timestamp());
            values.put("fixed_at", timestamp());
            values.put("closed_at", closed ? timestamp() : null);
            return values;
        }

        private Map<String, Object> retestValues() {
            Map<String, Object> values = commonValues();
            values.put("id", retestId);
            values.put("defect_id", defectId);
            values.put("source_run_id", runId);
            values.put("execution_run_id", executionRunId);
            values.put("fix_reference", "fix:42");
            values.put("status", VerificationStatus.PASSED.name());
            values.put("execution_receipt_id", executionReceiptId);
            values.put("evidence_receipt_id", evidenceId);
            values.put("version", 2L);
            return values;
        }

        private Map<String, Object> commonValues() {
            Map<String, Object> values = new HashMap<>();
            values.put("workspace_id", workspaceId);
            values.put("run_id", runId);
            values.put("step_id", stepId);
            values.put("task_id", taskId);
            values.put("ready_at", timestamp());
            values.put("started_at", timestamp());
            values.put("finished_at", timestamp());
            values.put("created_at", timestamp());
            values.put("updated_at", timestamp());
            return values;
        }

        private Instant timestamp() {
            return Instant.parse("2026-07-12T10:00:00Z");
        }

        private Row row(Map<String, Object> values) {
            Row row = mock(Row.class);
            when(row.get(anyString(), any())).thenAnswer(invocation -> values.get(invocation.getArgument(0)));
            return row;
        }
    }
}
