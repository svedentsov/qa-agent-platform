package com.svedentsov.qa.orchestration.runtime.workspace.journey.regression;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.regression.RegressionCiApprovalCoordinator.ApprovalDecision;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.regression.RegressionCiApprovalCoordinator.ApprovalState;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.regression.RegressionCiApprovalCoordinator.DecisionCommand;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.regression.RegressionCiApprovalCoordinator.RegistrationCommand;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.regression.RegressionCiApprovalCoordinator.WaitCommand;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.regression.RegressionContracts.CiApprovalTarget;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.regression.RegressionContracts.EvidenceIntegrity;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.regression.RegressionContracts.EvidenceKind;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.regression.RegressionContracts.EvidenceRef;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.regression.RegressionContracts.ServerCiApprovalClaim;
import com.svedentsov.qa.shared.exception.AccessDeniedException;
import com.svedentsov.qa.shared.security.RequestIdentity;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import io.r2dbc.spi.Row;
import io.r2dbc.spi.RowMetadata;
import org.junit.jupiter.api.Test;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.r2dbc.core.RowsFetchSpec;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiFunction;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class RegressionCiApprovalCoordinatorUnitTest {

    private static final Instant NOW = Instant.parse("2026-07-14T09:00:00Z");
    private static final UUID WORKSPACE_ID = uuid("workspace");
    private static final UUID RUN_ID = uuid("run");
    private static final UUID PAUSE_ID = uuid("pause");
    private static final UUID APPROVAL_ID = uuid("approval");
    private static final UUID PLAN_STEP_ID = uuid("plan-step");
    private static final UUID PLAN_TASK_ID = uuid("plan-task");
    private static final UUID CI_STEP_ID = uuid("ci-step");
    private static final UUID CI_TASK_ID = uuid("ci-task");
    private static final UUID CI_REQUEST_ID = uuid("ci-request");
    private static final UUID RESUME_ID = uuid("resume");
    private static final UUID PROJECT_ID = uuid("project");
    private static final UUID SESSION_ID = uuid("session");

    @Test
    void exercisesRegistrationLookupRenewDecisionResumeAndClaimVerification() {
        Fixture fixture = new Fixture();
        SecurityContextAccessor identities = mock(SecurityContextAccessor.class);
        when(identities.getCurrentTrustedIdentity()).thenReturn(Mono.just(
            new RequestIdentity("reviewer", "reviewer-42", List.of(), List.of())));
        RegressionCiApprovalCoordinator coordinator = new RegressionCiApprovalCoordinator(
            fixture.database(), new ObjectMapper(), identities);

        var registration = coordinator.register(
            new RegistrationCommand(WORKSPACE_ID, RUN_ID, fixture.target)).block();
        assertThat(registration).isNotNull();
        assertThat(registration.pauseId()).isEqualTo(PAUSE_ID);
        assertThat(registration.createdNew()).isTrue();
        assertThat(coordinator.find(null).block()).isNull();
        assertThat(coordinator.find(PAUSE_ID).block().selectedTestIds())
            .containsExactly("example.CheckoutTest", "example.RefundTest");
        assertThat(coordinator.findByAssistantRun(
            uuid("assistant-run"), WORKSPACE_ID, "tenant-qa", PROJECT_ID, SESSION_ID).block())
            .isNotNull();
        assertThat(coordinator.findByAssistantRun(
            null, WORKSPACE_ID, "tenant-qa", PROJECT_ID, SESSION_ID).block()).isNull();
        assertThat(coordinator.belongsToScope(
            PAUSE_ID, WORKSPACE_ID, "tenant-qa", PROJECT_ID, SESSION_ID).block()).isTrue();

        var pending = coordinator.waitForApproval(
            new WaitCommand(PAUSE_ID, CI_TASK_ID, "ci-worker", 7)).block();
        assertThat(pending.approvalState()).isEqualTo("PENDING");
        assertThat(coordinator.renew(PAUSE_ID, "renew-1").block()).isNotNull();

        var rejected = coordinator.decide(new DecisionCommand(
            PAUSE_ID, APPROVAL_ID, ApprovalDecision.REJECTED,
            "insufficient evidence", "reject-1")).block();
        assertThat(rejected.approvalState()).isEqualTo(ApprovalState.REJECTED);

        fixture.resetPending();
        assertThatThrownBy(() -> coordinator.decide(new DecisionCommand(
            PAUSE_ID, uuid("stale-approval"), ApprovalDecision.APPROVED,
            "stale", "stale-1")).block())
            .isInstanceOf(SecurityException.class)
            .hasMessage("J2_CI_APPROVAL_IS_NOT_CURRENT");
        fixture.taskStatus.set("QUEUED");
        assertThatThrownBy(() -> coordinator.decide(new DecisionCommand(
            PAUSE_ID, APPROVAL_ID, ApprovalDecision.APPROVED,
            "wrong task state", "wrong-state-1")).block())
            .isInstanceOf(IllegalStateException.class)
            .hasMessage("J2_CI_APPROVAL_TASK_NOT_WAITING");

        fixture.resetPending();
        var approved = coordinator.decide(new DecisionCommand(
            PAUSE_ID, APPROVAL_ID, ApprovalDecision.APPROVED,
            "all checks passed", "approve-1")).block();
        assertThat(approved.approvalState()).isEqualTo(ApprovalState.APPROVED);
        assertThat(approved.resumeId()).contains(RESUME_ID);

        ServerCiApprovalClaim claim = coordinator.approvedClaim(PAUSE_ID).block();
        assertThat(claim).isEqualTo(fixture.claim);
        assertThat(coordinator.verify(claim).block().claim()).isEqualTo(claim);
        ServerCiApprovalClaim foreign = new ServerCiApprovalClaim(
            uuid("foreign-approval"), claim.target(), claim.authorityId(), claim.approvedBy(),
            claim.approvalTokenHash(), claim.evidence(), claim.approvedAt(), claim.expiresAt());
        assertThatThrownBy(() -> coordinator.verify(foreign).block())
            .isInstanceOf(SecurityException.class)
            .hasMessage("J2_CI_APPROVAL_CLAIM_MISMATCH");

        fixture.taskStatus.set("WAITING_APPROVAL");
        var resumedWait = coordinator.waitForApproval(
            new WaitCommand(PAUSE_ID, CI_TASK_ID, "ci-worker", 8)).block();
        assertThat(resumedWait.taskStatus()).isEqualTo("QUEUED");

        fixture.selectedTestsJson.set("[]");
        assertThatThrownBy(() -> coordinator.find(PAUSE_ID).block())
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("J2_CI_APPROVAL_SELECTED_TESTS_INVALID");
    }

    @Test
    void deniesAnUntrustedDecisionActor() {
        Fixture fixture = new Fixture();
        SecurityContextAccessor identities = mock(SecurityContextAccessor.class);
        when(identities.getCurrentTrustedIdentity()).thenReturn(Mono.empty());
        RegressionCiApprovalCoordinator coordinator = new RegressionCiApprovalCoordinator(
            fixture.database(), new ObjectMapper(), identities);

        assertThatThrownBy(() -> coordinator.decide(new DecisionCommand(
            PAUSE_ID, APPROVAL_ID, ApprovalDecision.REJECTED,
            "not authorized", "reject-untrusted")).block())
            .isInstanceOf(AccessDeniedException.class)
            .hasMessage("J2_CI_APPROVAL_TRUSTED_ACTOR_REQUIRED");
    }

    private static final class Fixture {
        private final CiApprovalTarget target = target();
        private final AtomicReference<ApprovalState> approvalState =
            new AtomicReference<>(ApprovalState.PENDING);
        private final AtomicReference<String> taskStatus = new AtomicReference<>("WAITING_APPROVAL");
        private final AtomicReference<UUID> resumeId = new AtomicReference<>();
        private final AtomicReference<String> selectedTestsJson = new AtomicReference<>(
            "[\"example.CheckoutTest\",\"example.RefundTest\"]");
        private final ServerCiApprovalClaim claim = claim(target);
        private final String approvalHash = RegressionHashing.ciApprovalHash(claim);

        private void resetPending() {
            approvalState.set(ApprovalState.PENDING);
            taskStatus.set("WAITING_APPROVAL");
            resumeId.set(null);
        }

        private DatabaseClient database() {
            DatabaseClient database = mock(DatabaseClient.class);
            when(database.sql(anyString())).thenAnswer(invocation ->
                executeSpec(invocation.getArgument(0)));
            return database;
        }

        @SuppressWarnings({"unchecked", "rawtypes"})
        private DatabaseClient.GenericExecuteSpec executeSpec(String sql) {
            DatabaseClient.GenericExecuteSpec spec = mock(DatabaseClient.GenericExecuteSpec.class);
            Map<String, Object> bindings = new LinkedHashMap<>();
            when(spec.bind(anyString(), any())).thenAnswer(invocation -> {
                bindings.put(invocation.getArgument(0), invocation.getArgument(1));
                return spec;
            });
            when(spec.bindNull(anyString(), any())).thenAnswer(invocation -> {
                bindings.put(invocation.getArgument(0), null);
                return spec;
            });
            when(spec.map(any(BiFunction.class))).thenAnswer(invocation -> {
                BiFunction<Row, RowMetadata, Object> mapper = invocation.getArgument(0);
                RowsFetchSpec rows = mock(RowsFetchSpec.class);
                when(rows.one()).thenReturn(Mono.defer(() -> {
                    transition(sql, bindings);
                    return Mono.just(mapper.apply(row(values()), mock(RowMetadata.class)));
                }));
                return rows;
            });
            return spec;
        }

        private void transition(String sql, Map<String, Object> bindings) {
            if (sql.contains("decide_workspace_regression_ci_approval")) {
                approvalState.set(ApprovalState.valueOf((String) bindings.get("decision")));
            }
            if (sql.contains("resume_workspace_regression_ci_after_approval")) {
                taskStatus.set("QUEUED");
                resumeId.set(RESUME_ID);
            }
        }

        private Map<String, Object> values() {
            Map<String, Object> values = new LinkedHashMap<>();
            values.put("pause_id", PAUSE_ID);
            values.put("approval_id", APPROVAL_ID);
            values.put("plan_step_id", PLAN_STEP_ID);
            values.put("plan_task_id", PLAN_TASK_ID);
            values.put("ci_step_id", CI_STEP_ID);
            values.put("ci_task_id", CI_TASK_ID);
            values.put("ci_request_id", CI_REQUEST_ID);
            values.put("ci_idempotency_key", target.ciIdempotencyKey());
            values.put("journey_id", RUN_ID);
            values.put("workspace_id", WORKSPACE_ID);
            values.put("run_id", RUN_ID);
            values.put("scope_hash", target.scopeHash());
            values.put("assessment_hash", target.assessmentHash());
            values.put("plan_hash", target.regressionPlanHash());
            values.put("selected_test_set_hash", target.selectedTestSetHash());
            values.put("ci_configuration_hash", target.ciConfigurationHash());
            values.put("configuration_hash", target.ciConfigurationHash());
            values.put("target_hash", target.targetHash());
            values.put("ordered_test_ids_json", selectedTestsJson.get());
            values.put("requested_by", "run-owner");
            values.put("requested_at", NOW.minusSeconds(30));
            values.put("expires_at", claim.expiresAt());
            values.put("task_status", taskStatus.get());
            values.put("approval_state", approvalState.get().name());
            values.put("decided_by", approvalState.get() == ApprovalState.PENDING
                ? null : claim.approvedBy());
            values.put("decided_at", approvalState.get() == ApprovalState.PENDING
                ? null : claim.approvedAt());
            values.put("resume_id", resumeId.get());
            values.put("database_now", NOW);
            values.put("created_new", true);
            values.put("resumed_new", true);
            values.put("exact_scope", true);
            values.put("decision_id", uuid("decision"));
            values.put("evidence_id", claim.evidence().evidenceId());
            values.put("evidence_content_hash", claim.evidence().contentHash());
            values.put("evidence_source", claim.evidence().source());
            values.put("authority_id", claim.authorityId());
            values.put("approval_token_hash", claim.approvalTokenHash());
            values.put("verifier_id", "postgres-j2-ci-approval-verifier-v1");
            values.put("verified_at", claim.approvedAt());
            values.put("approval_hash", approvalHash);
            values.put("approval_target_hash", target.targetHash());
            return values;
        }
    }

    private static Row row(Map<String, Object> values) {
        Row row = mock(Row.class);
        when(row.get(anyString(), any(Class.class))).thenAnswer(invocation ->
            values.get(invocation.getArgument(0)));
        return row;
    }

    private static CiApprovalTarget target() {
        CiApprovalTarget unhashed = new CiApprovalTarget(
            "1".repeat(64), WORKSPACE_ID, RUN_ID, CI_STEP_ID, CI_REQUEST_ID,
            "j2-ci-unit", "2".repeat(64), "3".repeat(64), "4".repeat(64),
            "5".repeat(64), "0".repeat(64));
        return new CiApprovalTarget(
            unhashed.scopeHash(), unhashed.workspaceId(), unhashed.journeyId(),
            unhashed.ciStepId(), unhashed.ciRequestId(), unhashed.ciIdempotencyKey(),
            unhashed.assessmentHash(), unhashed.regressionPlanHash(),
            unhashed.selectedTestSetHash(), unhashed.ciConfigurationHash(),
            RegressionHashing.ciApprovalTargetHash(unhashed));
    }

    private static ServerCiApprovalClaim claim(CiApprovalTarget target) {
        EvidenceRef evidence = new EvidenceRef(
            uuid("evidence"), EvidenceKind.APPROVAL, target.targetHash(),
            EvidenceIntegrity.VERIFIED, "postgres-j2-ci-approval", APPROVAL_ID.toString(), NOW);
        return new ServerCiApprovalClaim(
            APPROVAL_ID, target, "workspace-approval-authority", "reviewer-42",
            sha("approval-token"), evidence, NOW, NOW.plusSeconds(1_200));
    }

    private static UUID uuid(String value) {
        return UUID.nameUUIDFromBytes(value.getBytes(StandardCharsets.UTF_8));
    }

    private static String sha(String value) {
        try {
            return java.util.HexFormat.of().formatHex(java.security.MessageDigest
                .getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception error) {
            throw new IllegalStateException(error);
        }
    }
}
