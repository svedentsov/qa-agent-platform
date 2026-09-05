package com.svedentsov.qa.orchestration.runtime.workspace.journey.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.WorkspaceJourneyCapabilityContracts.ParentArtifactReference;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.WorkspaceJourneyCapabilityContracts.ParentArtifactSet;
import com.svedentsov.qa.shared.security.RequestIdentity;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import io.r2dbc.spi.ConnectionFactories;
import io.r2dbc.spi.R2dbcException;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.r2dbc.core.DatabaseClient;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.security.J5DangerousApprovalCoordinator.*;
import static com.svedentsov.qa.orchestration.runtime.workspace.journey.security.J5SecurityLaunchManifestRepository.*;
import static com.svedentsov.qa.orchestration.runtime.workspace.journey.security.SecurityExecutionAttemptRepository.*;
import static com.svedentsov.qa.orchestration.runtime.workspace.journey.security.SecurityJourneyContracts.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@Testcontainers(disabledWithoutDocker = true)
class J5OperationalPostgresTest {

    private static final DockerImageName PGVECTOR_IMAGE = DockerImageName
        .parse("pgvector/pgvector:pg16")
        .asCompatibleSubstituteFor("postgres");

    private static final String REQUESTER = "security-requester";
    private static final String REVIEWER = "independent-security-reviewer";
    private static final String WORKER = "j5-sandbox-worker";
    private static final long FENCING_TOKEN = 7L;

    @Container
    static final PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>(PGVECTOR_IMAGE)
        .withDatabaseName("qa_agent_platform")
        .withUsername("qa")
        .withPassword("qa");

    private final ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();

    @Test
    void executionManifestAndIndependentApprovalRemainExactRecoverableAndImmutable()
        throws Exception {
        migrate();
        SecurityJourneySnapshot planned = SecurityJourneyTestFixtures.planned(false);
        SecurityJourneySnapshot approved = SecurityJourneyTestFixtures.approved(false);
        assertThat(planned.plan().dangerousScenarioIds()).isNotEmpty();
        assertThat(approved.stage()).isEqualTo(JourneyStage.DANGEROUS_ACTIONS_APPROVED);

        Scope scope = new Scope(
            planned.scope().workspaceId(), UUID.randomUUID(), planned.scope().tenantId(),
            UUID.randomUUID(), UUID.randomUUID());
        WorkspaceExecution execution;
        try (Connection connection = connection()) {
            seedWorkspace(connection, scope);
            appendSnapshot(connection, planned);
            appendSnapshot(connection, approved);
            execution = seedWorkspaceExecution(connection, scope, planned);
        }

        verifyExecutionAttemptLedger(approved);
        verifyLaunchManifest(scope, execution, approved);
        verifyDangerousApproval(scope, execution, planned);
    }

    private void verifyExecutionAttemptLedger(SecurityJourneySnapshot snapshot) throws Exception {
        SecurityExecutionRequest request = SecurityJourneyTestFixtures.executionRequest(snapshot);
        SecurityExecutionHandle handle = SecurityJourneyTestFixtures.handle(request);
        AuthoritativeSecurityExecution official = SecurityJourneyTestFixtures.authoritative(
            snapshot, request, handle, "", false, List.of());
        PostgresSecurityExecutionAttemptRepository repository = executionRepository();

        Attempt reserved = repository.reserve(request, request.requestedAt()).block();
        assertThat(reserved).isNotNull();
        assertThat(reserved.state()).isEqualTo(State.RESERVED);
        assertThat(reserved.handle()).isEmpty();
        assertThat(reserved.official()).isEmpty();

        PostgresSecurityExecutionAttemptRepository restarted = executionRepository();
        Attempt replayedReservation = restarted.reserve(request, request.requestedAt()).block();
        assertThat(replayedReservation).isEqualTo(reserved);

        SecurityExecutionRequest sameIdDifferentRequest = new SecurityExecutionRequest(
            request.requestId(), request.idempotencyKey(), request.binding(),
            request.orderedScenarioIds(), request.requestedAt().plusSeconds(1));
        assertR2dbcSqlState(() -> restarted.reserve(
            sameIdDifferentRequest, request.requestedAt().plusSeconds(1)).block(), "23505");
        SecurityExecutionRequest sameKeyDifferentId = new SecurityExecutionRequest(
            UUID.randomUUID(), request.idempotencyKey(), request.binding(),
            request.orderedScenarioIds(), request.requestedAt().plusSeconds(2));
        assertR2dbcSqlState(() -> restarted.reserve(
            sameKeyDifferentId, request.requestedAt().plusSeconds(2)).block(), "23505");

        ExecutionBinding wrongBinding = new ExecutionBinding(
            request.binding().scopeHash(), request.binding().sourceBundleHash(),
            request.binding().planHash(), request.binding().generatedTestBundleHash(),
            request.binding().environmentHash(), request.binding().approvalHash(),
            request.binding().scenarioSetHash(), differentHash(request.binding().bindingHash()));
        SecurityExecutionRequest wrongBoundRequest = new SecurityExecutionRequest(
            request.requestId(), request.idempotencyKey(), wrongBinding,
            request.orderedScenarioIds(), request.requestedAt());
        assertR2dbcSqlState(() -> restarted.recordHandle(
            wrongBoundRequest, handle, handle.acceptedAt()).block(), "23514");

        SecurityExecutionHandle wrongBoundHandle = new SecurityExecutionHandle(
            handle.provider(), handle.project(), handle.externalRunId(),
            wrongBinding.bindingHash(), handle.acceptedAt());
        assertR2dbcSqlState(() -> restarted.recordHandle(
            request, wrongBoundHandle, handle.acceptedAt()).block(), "23514");

        Attempt withHandle = restarted.recordHandle(request, handle, handle.acceptedAt()).block();
        assertThat(withHandle).isNotNull();
        assertThat(withHandle.state()).isEqualTo(State.HANDLE_RECORDED);
        assertThat(withHandle.handle()).contains(handle);
        assertThat(withHandle.official()).isEmpty();
        assertThat(restarted.recordHandle(request, handle, handle.acceptedAt()).block())
            .isEqualTo(withHandle);

        Attempt recoveredHandle = executionRepository().findByHandle(handle).block();
        assertThat(recoveredHandle).isEqualTo(withHandle);
        SecurityExecutionHandle differentHandle = new SecurityExecutionHandle(
            handle.provider(), handle.project(), handle.externalRunId() + "-different",
            handle.requestBindingHash(), handle.acceptedAt());
        assertR2dbcSqlState(() -> restarted.recordHandle(
            request, differentHandle, handle.acceptedAt()).block(), "23505");

        AuthoritativeSecurityExecution wrongHandleOfficial = authoritativeWith(
            official, differentHandle, official.binding());
        Throwable wrongHandleError = catchThrowable(() -> restarted.recordOfficial(
            request, handle, wrongHandleOfficial, official.fetchedAt()).block());
        assertThat(wrongHandleError).isInstanceOf(SecurityException.class)
            .hasMessage("J5_EXECUTION_OFFICIAL_BINDING_INVALID");
        AuthoritativeSecurityExecution wrongBindingOfficial = authoritativeWith(
            official, handle, wrongBinding);
        Throwable wrongBindingError = catchThrowable(() -> restarted.recordOfficial(
            request, handle, wrongBindingOfficial, official.fetchedAt()).block());
        assertThat(wrongBindingError).isInstanceOf(SecurityException.class)
            .hasMessage("J5_EXECUTION_OFFICIAL_BINDING_INVALID");

        Attempt completed = restarted.recordOfficial(
            request, handle, official, official.fetchedAt()).block();
        assertThat(completed).isNotNull();
        assertThat(completed.state()).isEqualTo(State.OFFICIAL_RECORDED);
        assertThat(completed.handle()).contains(handle);
        assertThat(completed.official()).contains(official);
        assertThat(restarted.recordOfficial(
            request, handle, official, official.fetchedAt()).block()).isEqualTo(completed);
        assertThat(executionRepository().findByHandle(handle).block()).isEqualTo(completed);

        String failedScenario = snapshot.plan().scenarios().getFirst().scenarioId();
        AuthoritativeSecurityExecution conflictingOfficial =
            SecurityJourneyTestFixtures.authoritative(
                snapshot, request, handle, failedScenario, false, List.of());
        assertR2dbcSqlState(() -> restarted.recordOfficial(
            request, handle, conflictingOfficial, conflictingOfficial.fetchedAt()).block(), "23505");

        try (Connection connection = connection()) {
            assertThat(count(connection, """
                SELECT COUNT(*) FROM agent_workspace_security_execution_attempts
                WHERE request_id = ? AND state = 'OFFICIAL_RECORDED'
                """, request.requestId())).isEqualTo(1);
            assertSqlState(() -> execute(connection, """
                UPDATE agent_workspace_security_execution_attempts
                SET updated_at = updated_at + interval '1 second'
                WHERE request_id = '%s'
                """.formatted(request.requestId())), "23514");
            assertSqlState(() -> execute(connection, """
                DELETE FROM agent_workspace_security_execution_attempts
                WHERE request_id = '%s'
                """.formatted(request.requestId())), "23514");
        }
    }

    private void verifyLaunchManifest(
        Scope scope,
        WorkspaceExecution execution,
        SecurityJourneySnapshot snapshot
    ) throws Exception {
        SecurityExecutionRequest request = SecurityJourneyTestFixtures.executionRequest(snapshot);
        J5SecurityLaunchManifestRepository.Registration registration =
            new J5SecurityLaunchManifestRepository.Registration(
            UUID.randomUUID(), scope.workspaceId(), execution.runId(), execution.sandboxStepId(),
            execution.parentArtifactId(), execution.parentArtifactHash(),
            execution.parentArtifactSetHash(), snapshot, request.binding(),
            request.orderedScenarioIds(), sha256("http://local-j5-runner"),
            "verified-sandbox", "orders", "orders-sandbox-v1",
            "orders-fixtures-v1", "orders-source-v1",
            SecurityJourneyTestFixtures.NOW.plusSeconds(12));
        PostgresJ5SecurityLaunchManifestRepository repository = manifestRepository();

        LaunchManifest stored = repository.register(registration).block();
        assertThat(stored).isNotNull();
        assertThat(stored.manifestId()).isEqualTo(registration.manifestId());
        assertThat(stored.workspaceId()).isEqualTo(scope.workspaceId());
        assertThat(stored.workspaceRunId()).isEqualTo(execution.runId());
        assertThat(stored.stepId()).isEqualTo(execution.sandboxStepId());
        assertThat(stored.parentArtifactId()).isEqualTo(execution.parentArtifactId());
        assertThat(stored.parentArtifactHash()).isEqualTo(execution.parentArtifactHash());
        assertThat(stored.parentArtifactSetHash()).isEqualTo(execution.parentArtifactSetHash());
        assertThat(stored.snapshot()).isEqualTo(snapshot);
        assertThat(stored.binding()).isEqualTo(request.binding());
        assertThat(stored.orderedScenarioIds()).isEqualTo(request.orderedScenarioIds());

        PostgresJ5SecurityLaunchManifestRepository restarted = manifestRepository();
        assertThat(restarted.register(registration).block()).isEqualTo(stored);
        assertThat(restarted.findByBindingHash(request.binding().bindingHash()).block())
            .isEqualTo(stored);

        J5SecurityLaunchManifestRepository.Registration conflicting =
            new J5SecurityLaunchManifestRepository.Registration(
            UUID.randomUUID(), registration.workspaceId(), registration.workspaceRunId(),
            registration.stepId(), registration.parentArtifactId(),
            registration.parentArtifactHash(), registration.parentArtifactSetHash(),
            registration.snapshot(), registration.binding(), registration.orderedScenarioIds(),
            registration.runnerOriginHash(), registration.runnerProvider(),
            registration.runnerProject(), registration.runnerEnvironmentProfileId(),
            registration.fixtureProfileId(), registration.sourceProfileId(), registration.createdAt());
        assertR2dbcSqlState(() -> restarted.register(conflicting).block(), "23505");

        try (Connection connection = connection()) {
            assertThat(count(connection, """
                SELECT COUNT(*)
                FROM agent_workspace_j5_security_launch_manifests
                WHERE binding_hash = ? AND manifest_id = ?
                  AND workspace_run_id = ? AND step_id = ?
                  AND parent_artifact_id = ? AND parent_artifact_hash = ?
                  AND parent_artifact_set_hash = ?
                  AND manifest_json::jsonb #>> '{binding,bindingHash}' = ?
                  AND jsonb_array_length(
                      manifest_json::jsonb -> 'orderedScenarioIds') = ?
                """, request.binding().bindingHash(), registration.manifestId(),
                execution.runId(), execution.sandboxStepId(), execution.parentArtifactId(),
                execution.parentArtifactHash(), execution.parentArtifactSetHash(),
                request.binding().bindingHash(), request.orderedScenarioIds().size()))
                .isEqualTo(1);
            assertSqlState(() -> execute(connection, """
                UPDATE agent_workspace_j5_security_launch_manifests
                SET runner_project = 'changed'
                WHERE manifest_id = '%s'
                """.formatted(registration.manifestId())), "42501");
            assertSqlState(() -> execute(connection, """
                DELETE FROM agent_workspace_j5_security_launch_manifests
                WHERE manifest_id = '%s'
                """.formatted(registration.manifestId())), "42501");
        }
    }

    private void verifyDangerousApproval(
        Scope scope,
        WorkspaceExecution execution,
        SecurityJourneySnapshot planned
    ) throws Exception {
        UUID pauseId = UUID.randomUUID();
        UUID approvalId = UUID.randomUUID();
        String exactKey = dangerousApprovalKey(
            execution.runId(), execution.sandboxStepId(),
            planned.plan().dangerousScenarioSetHash());

        try (Connection connection = connection()) {
            assertSqlState(() -> registerPause(
                connection, UUID.randomUUID(), UUID.randomUUID(), scope, execution,
                planned, differentHash(planned.scope().scopeHash()),
                planned.plan().planHash(), exactKey), "23514");
            assertSqlState(() -> registerPause(
                connection, UUID.randomUUID(), UUID.randomUUID(), scope, execution,
                planned, planned.scope().scopeHash(),
                differentHash(planned.plan().planHash()), exactKey), "23514");
            assertSqlState(() -> registerPause(
                connection, UUID.randomUUID(), UUID.randomUUID(), scope, execution,
                planned, planned.scope().scopeHash(), planned.plan().planHash(),
                "j5-dangerous:non-exact-key"), "23514");
            assertSqlState(() -> execute(connection, """
                UPDATE agent_runtime_tasks SET status = 'WAITING_APPROVAL'
                WHERE id = '%s'
                """.formatted(execution.sandboxTaskId())), "42501");
        }

        J5DangerousApprovalCoordinator requesterCoordinator = approvalCoordinator(REQUESTER);
        RegisterCommand registerCommand = new RegisterCommand(
            pauseId, approvalId, scope.workspaceId(), execution.runId(),
            execution.sandboxStepId(), planned, exactKey);
        J5DangerousApprovalCoordinator.Registration registration =
            requesterCoordinator.register(registerCommand).block();
        assertThat(registration).isNotNull();
        assertThat(registration.createdNew()).isTrue();
        assertThat(registration.pauseId()).isEqualTo(pauseId);
        assertThat(registration.approvalId()).isEqualTo(approvalId);
        assertThat(registration.taskId()).isEqualTo(execution.sandboxTaskId());
        assertThat(registration.requestedBy()).isEqualTo(REQUESTER);
        assertThat(registration.targetHash()).hasSize(64);

        J5DangerousApprovalCoordinator.Registration replay =
            approvalCoordinator(REVIEWER).register(registerCommand).block();
        assertThat(replay).isNotNull();
        assertThat(replay.createdNew()).isFalse();
        assertThat(replay.targetHash()).isEqualTo(registration.targetHash());
        RegisterCommand conflictingRegistration = new RegisterCommand(
            UUID.randomUUID(), UUID.randomUUID(), scope.workspaceId(), execution.runId(),
            execution.sandboxStepId(), planned, exactKey);
        assertR2dbcSqlState(() -> approvalCoordinator(REVIEWER)
            .register(conflictingRegistration).block(), "23505");

        WaitResult wait = requesterCoordinator.waitForApproval(new WaitCommand(
            pauseId, execution.sandboxTaskId(), WORKER, FENCING_TOKEN)).block();
        assertThat(wait).isNotNull();
        assertThat(wait.taskStatus()).isEqualTo("WAITING_APPROVAL");
        assertThat(wait.state()).isEqualTo(ApprovalState.PENDING);
        assertThat(wait.targetHash()).isEqualTo(registration.targetHash());

        try (Connection connection = connection()) {
            assertThat(text(connection,
                "SELECT status FROM agent_runtime_tasks WHERE id = ?",
                execution.sandboxTaskId())).isEqualTo("WAITING_APPROVAL");
            assertThat(count(connection,
                "SELECT COUNT(*) FROM agent_runtime_task_leases WHERE task_id = ?",
                execution.sandboxTaskId())).isZero();
            assertSqlState(() -> execute(connection, """
                UPDATE agent_runtime_tasks SET status = 'QUEUED'
                WHERE id = '%s'
                """.formatted(execution.sandboxTaskId())), "42501");
        }

        DecisionCommand approve = new DecisionCommand(
            pauseId, approvalId, ApprovalDecision.APPROVED,
            "Проверена точная область и разрешённый набор сценариев",
            "j5-dangerous-decision-1");
        Throwable sameUserError = catchThrowable(() ->
            requesterCoordinator.decide(approve).block());
        assertThat(sameUserError).isInstanceOf(SecurityException.class)
            .hasMessage("J5_DANGEROUS_APPROVAL_REQUIRES_DIFFERENT_USER");

        DecisionCommand wrongApproval = new DecisionCommand(
            pauseId, UUID.randomUUID(), ApprovalDecision.APPROVED,
            "Несовпадающее подтверждение", "j5-wrong-approval");
        Throwable wrongApprovalError = catchThrowable(() ->
            approvalCoordinator(REVIEWER).decide(wrongApproval).block());
        assertThat(wrongApprovalError).isInstanceOf(SecurityException.class)
            .hasMessage("J5_DANGEROUS_APPROVAL_IS_NOT_CURRENT");

        J5DangerousApprovalCoordinator reviewerCoordinator = approvalCoordinator(REVIEWER);
        PauseView decided = reviewerCoordinator.decide(approve).block();
        assertThat(decided).isNotNull();
        assertThat(decided.approvalState()).isEqualTo(ApprovalState.APPROVED);
        assertThat(decided.taskStatus()).isEqualTo("QUEUED");
        assertThat(decided.decidedBy()).contains(REVIEWER);
        assertThat(decided.decisionHash()).isPresent();
        assertThat(reviewerCoordinator.decide(approve).block()).isEqualTo(decided);
        assertThat(reviewerCoordinator.findByAssistantRun(
            execution.assistantRunId(), scope.workspaceId(), scope.tenantId(),
            scope.projectId(), scope.sessionId()).block()).isEqualTo(decided);
        assertThat(reviewerCoordinator.belongsToScope(
            pauseId, scope.workspaceId(), scope.tenantId(),
            scope.projectId(), scope.sessionId()).block()).isTrue();
        assertThat(reviewerCoordinator.claim(pauseId).block()).isNotNull();

        WaitResult afterDecision = reviewerCoordinator.waitForApproval(new WaitCommand(
            pauseId, execution.sandboxTaskId(), WORKER, FENCING_TOKEN)).block();
        assertThat(afterDecision).isNotNull();
        assertThat(afterDecision.taskStatus()).isEqualTo("QUEUED");
        assertThat(afterDecision.state()).isEqualTo(ApprovalState.APPROVED);

        try (Connection connection = connection()) {
            UUID decisionId = value(connection, """
                SELECT decision_id FROM agent_workspace_j5_dangerous_approval_decisions
                WHERE pause_id = ?
                """, pauseId, UUID.class);
            String reasonHash = sha256(approve.reason());
            assertSqlState(() -> decidePause(
                connection, decisionId, pauseId, approvalId, "REJECTED",
                REVIEWER, reasonHash, approve.idempotencyKey()), "23505");
            assertThat(count(connection,
                "SELECT COUNT(*) FROM agent_workspace_j5_dangerous_approval_pauses WHERE pause_id = ?",
                pauseId)).isEqualTo(1);
            assertThat(count(connection, """
                SELECT COUNT(*) FROM agent_workspace_j5_dangerous_approval_decisions
                WHERE pause_id = ? AND decided_by = ?
                """, pauseId, REVIEWER)).isEqualTo(1);
            assertThat(count(connection,
                "SELECT COUNT(*) FROM agent_workspace_j5_dangerous_approval_resume_events WHERE pause_id = ?",
                pauseId)).isEqualTo(1);
            assertThat(text(connection, """
                SELECT workspace_j5_dangerous_approval_target_hash(
                    workspace_id, workspace_run_id, approval_step_id, journey_id,
                    snapshot_hash, scope_hash, plan_hash, environment_hash,
                    dangerous_scenario_set_hash)
                FROM agent_workspace_j5_dangerous_approval_pauses WHERE pause_id = ?
                """, pauseId).trim()).isEqualTo(registration.targetHash());
            assertApprovalRowsAppendOnly(connection, pauseId);
        }
    }

    private AuthoritativeSecurityExecution authoritativeWith(
        AuthoritativeSecurityExecution source,
        SecurityExecutionHandle handle,
        ExecutionBinding binding
    ) {
        return new AuthoritativeSecurityExecution(
            handle, binding, source.executedScenarioIds(), source.scenarioResults(),
            source.sastReport(), source.outcome(), source.resultDigest(), source.evidence(),
            source.startedAt(), source.finishedAt(), source.fetchedAt());
    }

    private WorkspaceExecution seedWorkspaceExecution(
        Connection connection,
        Scope scope,
        SecurityJourneySnapshot planned
    )
        throws Exception {
        UUID runId = UUID.randomUUID();
        UUID modelStepId = UUID.randomUUID();
        UUID sandboxStepId = UUID.randomUUID();
        UUID modelTaskId = UUID.randomUUID();
        UUID sandboxTaskId = UUID.randomUUID();
        UUID parentArtifactId = UUID.randomUUID();
        UUID parentReceiptId = UUID.randomUUID();
        UUID assistantRunId = UUID.randomUUID();
        String parentPayload = mapper.writeValueAsString(java.util.Map.of(
            "schemaVersion", "j5-security-test-model-v1",
            "model", "verified-server-generated-security-tests"));
        String parentHash = sha256(parentPayload);
        String emptyHash = sha256("{}");
        Instant startedAt = SecurityJourneyTestFixtures.NOW.plusSeconds(5);
        Instant parentVerifiedAt = startedAt.plusSeconds(2);

        try (PreparedStatement statement = connection.prepareStatement("""
                INSERT INTO agent_task_workspace_runs(
                    id, workspace_id, board_id, route_id, route_journey,
                    route_schema_version, route_definition_id, route_definition_version,
                    route_definition_hash, route_snapshot_hash, route_snapshot_json,
                    runtime_mode_id, runtime_mode_fingerprint, runtime_profile_hash,
                    runtime_profile_json, idempotency_key, plan_hash, plan_json,
                    tenant_id, project_id, session_id, created_by, started_at, execution_kind)
                VALUES (?, ?, ?, ?, 'J5_SECURITY_REVIEW', 1, 'j5-security-review', 1,
                        ?, ?, '{}', 'DETERMINISTIC', 'j5-postgres-test-v1', ?, '{}',
                        ?, ?, '{}', ?, ?, ?, ?, ?, 'ROUTE')
                """)) {
            int index = 1;
            statement.setObject(index++, runId);
            statement.setObject(index++, scope.workspaceId());
            statement.setObject(index++, scope.boardId());
            statement.setObject(index++, UUID.randomUUID());
            statement.setString(index++, sha256("j5-security-review"));
            statement.setString(index++, emptyHash);
            statement.setString(index++, emptyHash);
            statement.setString(index++, "j5-operational:" + runId);
            statement.setString(index++, emptyHash);
            statement.setString(index++, scope.tenantId());
            statement.setObject(index++, scope.projectId());
            statement.setObject(index++, scope.sessionId());
            statement.setString(index++, REQUESTER);
            statement.setTimestamp(index, Timestamp.from(startedAt));
            statement.executeUpdate();
        }

        insertTask(connection, modelTaskId, scope.boardId(), "SUCCEEDED", 1L,
            "j5-model-worker", "{}");
        insertTask(connection, sandboxTaskId, scope.boardId(), "RUNNING", FENCING_TOKEN,
            WORKER, "{}");
        insertStep(connection, modelStepId, runId, "generate-security-tests", modelTaskId,
            "qa.security.generate-tests", "{}");
        insertStep(connection, sandboxStepId, runId, "sandbox-verification", sandboxTaskId,
            "qa.security.sandbox-run", "{}");

        try (PreparedStatement statement = connection.prepareStatement("""
                INSERT INTO agent_task_workspace_run_step_dependencies(
                    run_id, step_id, depends_on_step_id)
                VALUES (?, ?, ?)
                """)) {
            statement.setObject(1, runId);
            statement.setObject(2, sandboxStepId);
            statement.setObject(3, modelStepId);
            statement.executeUpdate();
        }
        String verificationId = "postgres-j5-parent:" + parentArtifactId;
        String parentClaims = mapper.writeValueAsString(List.of(java.util.Map.of(
            "artifactId", parentArtifactId,
            "artifactType", "j5.security-test-model",
            "contentHash", parentHash,
            "size", parentPayload.getBytes(StandardCharsets.UTF_8).length,
            "verificationId", verificationId)));
        String parentReceiptJson = mapper.writeValueAsString(java.util.Map.ofEntries(
            java.util.Map.entry("schemaVersion", "1.0"),
            java.util.Map.entry("receiptId", parentReceiptId),
            java.util.Map.entry("workspaceId", scope.workspaceId()),
            java.util.Map.entry("boardId", scope.boardId()),
            java.util.Map.entry("runId", runId),
            java.util.Map.entry("stepId", modelStepId),
            java.util.Map.entry("taskId", modelTaskId),
            java.util.Map.entry("outcome", "SUCCEEDED"),
            java.util.Map.entry("exitCode", 0),
            java.util.Map.entry("artifacts", mapper.readTree(parentClaims))));
        String parentReceiptDigest = sha256(parentReceiptJson);
        try (PreparedStatement statement = connection.prepareStatement("""
                INSERT INTO agent_task_workspace_step_receipts(
                    receipt_id, run_id, step_id, task_id, board_id, worker_id,
                    fencing_token, capability_id, capability_version, input_hash,
                    output_hash, outcome, exit_code, artifacts_json, verifier_id,
                    verification_evidence_hash, verified_at, receipt_digest,
                    receipt_json, created_at)
                VALUES (?, ?, ?, ?, ?, 'j5-model-worker', 1,
                        'qa.security.generate-tests', '1', ?, ?, 'SUCCEEDED', 0,
                        ?, 'postgres-j5-parent-verifier-v1', ?, ?, ?, ?, ?)
                """)) {
            statement.setObject(1, parentReceiptId);
            statement.setObject(2, runId);
            statement.setObject(3, modelStepId);
            statement.setObject(4, modelTaskId);
            statement.setObject(5, scope.boardId());
            statement.setString(6, emptyHash);
            statement.setString(7, parentHash);
            statement.setString(8, parentClaims);
            statement.setString(9, parentHash);
            statement.setTimestamp(10, Timestamp.from(parentVerifiedAt));
            statement.setString(11, parentReceiptDigest);
            statement.setString(12, parentReceiptJson);
            statement.setTimestamp(13, Timestamp.from(parentVerifiedAt));
            statement.executeUpdate();
        }
        try (PreparedStatement statement = connection.prepareStatement("""
                INSERT INTO agent_task_workspace_step_events(
                    event_id, run_id, step_id, event_type, step_status,
                    receipt_id, details_json, created_at)
                VALUES (?, ?, ?, 'J5_SECURITY_TEST_MODEL_SUCCEEDED', 'SUCCEEDED',
                        ?, '{}', ?)
                """)) {
            statement.setObject(1, UUID.randomUUID());
            statement.setObject(2, runId);
            statement.setObject(3, modelStepId);
            statement.setObject(4, parentReceiptId);
            statement.setTimestamp(5, Timestamp.from(parentVerifiedAt));
            statement.executeUpdate();
        }
        ParentArtifactReference parentReference = new ParentArtifactReference(
            parentArtifactId, "j5.security-test-model", parentHash,
            parentPayload.getBytes(StandardCharsets.UTF_8).length,
            modelStepId, modelTaskId, parentReceiptId, parentReceiptDigest,
            "postgres-j5-parent-verifier-v1", verificationId, parentHash,
            parentVerifiedAt);
        String parentSetHash = ParentArtifactSet.exact(List.of(parentReference)).setHash();
        try (PreparedStatement statement = connection.prepareStatement("""
                INSERT INTO agent_task_workspace_execution_artifacts(
                    artifact_id, workspace_id, board_id, run_id, step_id, task_id,
                    tenant_id, project_id, session_id, artifact_type, content_hash,
                    content_size, payload_json, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, 'j5.security-test-model', ?, ?, ?, ?)
                """)) {
            statement.setObject(1, parentArtifactId);
            statement.setObject(2, scope.workspaceId());
            statement.setObject(3, scope.boardId());
            statement.setObject(4, runId);
            statement.setObject(5, modelStepId);
            statement.setObject(6, modelTaskId);
            statement.setString(7, scope.tenantId());
            statement.setObject(8, scope.projectId());
            statement.setObject(9, scope.sessionId());
            statement.setString(10, parentHash);
            statement.setLong(11, parentPayload.getBytes(StandardCharsets.UTF_8).length);
            statement.setString(12, parentPayload);
            statement.setTimestamp(13, Timestamp.from(startedAt.plusSeconds(1)));
            statement.executeUpdate();
        }
        try (PreparedStatement statement = connection.prepareStatement("""
                INSERT INTO agent_qa_assistant_run_bindings(
                    assistant_run_id, workspace_run_id, workspace_id, tenant_id,
                    project_id, session_id, idempotency_key, scope_hash, intent,
                    plan_hash, approval_hash, step_set_hash, binding_hash,
                    ordered_step_codes_json, acceptance_hash, requested_at, accepted_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, 'J5_API_ACCESS_SECURITY',
                        ?, ?, ?, ?, '["sandbox-verification"]', ?, ?, ?)
                """)) {
            int index = 1;
            statement.setObject(index++, assistantRunId);
            statement.setObject(index++, runId);
            statement.setObject(index++, scope.workspaceId());
            statement.setString(index++, scope.tenantId());
            statement.setObject(index++, scope.projectId());
            statement.setObject(index++, scope.sessionId());
            statement.setString(index++, "j5-assistant:" + assistantRunId);
            statement.setString(index++, planned.scope().scopeHash());
            statement.setString(index++, planned.plan().planHash());
            statement.setString(index++, NO_HASH);
            statement.setString(index++, sha256("sandbox-verification"));
            statement.setString(index++, sha256("assistant-binding"));
            statement.setString(index++, sha256("assistant-acceptance"));
            statement.setTimestamp(index++, Timestamp.from(startedAt));
            statement.setTimestamp(index, Timestamp.from(startedAt.plusSeconds(1)));
            statement.executeUpdate();
        }
        try (PreparedStatement statement = connection.prepareStatement("""
                INSERT INTO agent_runtime_task_leases(
                    task_id, worker_id, claimed_at, heartbeat_at, expires_at, fencing_token)
                VALUES (?, ?, clock_timestamp() - interval '2 minutes',
                        clock_timestamp() - interval '1 minute',
                        clock_timestamp() + interval '1 hour', ?)
                """)) {
            statement.setObject(1, sandboxTaskId);
            statement.setString(2, WORKER);
            statement.setLong(3, FENCING_TOKEN);
            statement.executeUpdate();
        }
        return new WorkspaceExecution(
            runId, modelStepId, sandboxStepId, modelTaskId, sandboxTaskId,
            parentArtifactId, parentHash, parentSetHash, assistantRunId);
    }

    private void insertTask(
        Connection connection,
        UUID taskId,
        UUID boardId,
        String status,
        long claimVersion,
        String worker,
        String input
    ) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                INSERT INTO agent_runtime_tasks(
                    id, board_id, status, assigned_agent, capability_profile,
                    input_payload, failure_count, claim_version, trace_id)
                VALUES (?, ?, ?, ?, 'TASK_WORKER', ?, 0, ?, ?)
                """)) {
            statement.setObject(1, taskId);
            statement.setObject(2, boardId);
            statement.setString(3, status);
            statement.setString(4, worker);
            statement.setString(5, input);
            statement.setLong(6, claimVersion);
            statement.setString(7, "j5-task:" + taskId);
            statement.executeUpdate();
        }
    }

    private void insertStep(
        Connection connection,
        UUID stepId,
        UUID runId,
        String stepKey,
        UUID taskId,
        String capability,
        String input
    ) throws Exception {
        try (PreparedStatement statement = connection.prepareStatement("""
                INSERT INTO agent_task_workspace_run_steps(
                    id, run_id, step_key, queue_task_id, capability_id,
                    capability_version, capability_type, assigned_agent,
                    capability_profile, input_payload_json, input_hash, trace_id)
                VALUES (?, ?, ?, ?, ?, '1', 'TOOL_AGENT', 'j5-postgres-test',
                        'TASK_WORKER', ?, ?, ?)
                """)) {
            statement.setObject(1, stepId);
            statement.setObject(2, runId);
            statement.setString(3, stepKey);
            statement.setObject(4, taskId);
            statement.setString(5, capability);
            statement.setString(6, input);
            statement.setString(7, sha256(input));
            statement.setString(8, "j5-step:" + stepId);
            statement.executeUpdate();
        }
    }

    private void seedWorkspace(Connection connection, Scope scope) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                INSERT INTO agent_runtime_task_boards(
                    id, tenant_id, project_id, workspace_id, session_id, name)
                VALUES (?, ?, ?, ?, ?, 'J5 operational PostgreSQL test')
                """)) {
            statement.setObject(1, scope.boardId());
            statement.setString(2, scope.tenantId());
            statement.setObject(3, scope.projectId());
            statement.setString(4, scope.workspaceId().toString());
            statement.setObject(5, scope.sessionId());
            statement.executeUpdate();
        }
        try (PreparedStatement statement = connection.prepareStatement("""
                INSERT INTO agent_task_workspaces(
                    id, task_board_id, task_title, status, repo_root, worktree_path,
                    base_ref, branch_name, runtime_mode_id, runtime_mode_fingerprint,
                    runtime_profile_status, runtime_profile_json, created_by)
                VALUES (?, ?, 'J5 operational', 'READY', '/repo', '/worktree',
                        'main', 'local-operator/j5-operational', 'DETERMINISTIC',
                        'j5-postgres-test-v1', 'FROZEN', '{}', ?)
                """)) {
            statement.setObject(1, scope.workspaceId());
            statement.setObject(2, scope.boardId());
            statement.setString(3, REQUESTER);
            statement.executeUpdate();
        }
    }

    private void appendSnapshot(Connection connection, SecurityJourneySnapshot snapshot)
        throws Exception {
        SecurityJourneyCodec.Encoded encoded = new SecurityJourneyCodec(
            SecurityJourneyTestFixtures.MAPPER).encode(snapshot);
        try (PreparedStatement statement = connection.prepareStatement("""
                SELECT stored_hash, stored_sequence, created_new
                FROM append_workspace_security_journey_state(
                    ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?,
                    ?, ?, ?, ?, ?, ?)
                """)) {
            statement.setObject(1, snapshot.journeyId());
            statement.setLong(2, snapshot.sequence());
            statement.setString(3, snapshot.scope().tenantId());
            statement.setString(4, snapshot.scope().projectId());
            statement.setObject(5, snapshot.scope().workspaceId());
            statement.setString(6, snapshot.scope().scopeHash());
            statement.setString(7, snapshot.stage().name());
            statement.setString(8, snapshot.previousSnapshotHash());
            statement.setString(9, snapshot.sources().bundleHash());
            statement.setString(10, snapshot.ruleModel().modelHash());
            statement.setString(11, snapshot.plan().status().name());
            statement.setString(12, snapshot.plan().planHash());
            setNullable(statement, 13, snapshot.generatedTests().map(GeneratedTestBundle::bundleHash));
            statement.setString(14, snapshot.environment().environmentClass().name());
            statement.setString(15, snapshot.environment().environmentHash());
            statement.setInt(16, snapshot.plan().dangerousScenarioIds().size());
            setNullable(statement, 17, snapshot.approval().map(DangerousActionApproval::approvalHash));
            setNullable(statement, 18,
                snapshot.executionReceipt().map(VerifiedSecurityExecutionReceipt::receiptHash));
            setNullable(statement, 19,
                snapshot.assessment().map(SecurityAssessment::assessmentHash));
            setNullable(statement, 20, snapshot.assessment().map(item -> item.status().name()));
            statement.setString(21, snapshot.lastIdempotencyKey());
            statement.setString(22, snapshot.lastCommandHash());
            statement.setString(23, snapshot.snapshotHash());
            statement.setString(24, encoded.hash());
            statement.setString(25, encoded.json());
            statement.setTimestamp(26, Timestamp.from(snapshot.createdAt()));
            try (ResultSet result = statement.executeQuery()) {
                assertThat(result.next()).isTrue();
                assertThat(result.getString(1).trim()).isEqualTo(snapshot.snapshotHash());
                assertThat(result.getLong(2)).isEqualTo(snapshot.sequence());
                assertThat(result.getBoolean(3)).isTrue();
            }
        }
    }

    private void setNullable(
        PreparedStatement statement,
        int index,
        Optional<String> value
    ) throws SQLException {
        if (value.isPresent()) {
            statement.setString(index, value.orElseThrow());
        } else {
            statement.setNull(index, Types.VARCHAR);
        }
    }

    private void registerPause(
        Connection connection,
        UUID pauseId,
        UUID approvalId,
        Scope scope,
        WorkspaceExecution execution,
        SecurityJourneySnapshot snapshot,
        String scopeHash,
        String planHash,
        String idempotencyKey
    ) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                SELECT * FROM register_workspace_j5_dangerous_approval(
                    ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """)) {
            statement.setObject(1, pauseId);
            statement.setObject(2, approvalId);
            statement.setObject(3, scope.workspaceId());
            statement.setObject(4, execution.runId());
            statement.setObject(5, execution.sandboxStepId());
            statement.setObject(6, snapshot.journeyId());
            statement.setString(7, snapshot.snapshotHash());
            statement.setString(8, scopeHash);
            statement.setString(9, planHash);
            statement.setString(10, snapshot.environment().environmentHash());
            statement.setString(11, snapshot.plan().dangerousScenarioSetHash());
            statement.setString(12, idempotencyKey);
            try (ResultSet ignored = statement.executeQuery()) {
                assertThat(ignored.next()).isTrue();
            }
        }
    }

    private void decidePause(
        Connection connection,
        UUID decisionId,
        UUID pauseId,
        UUID approvalId,
        String decision,
        String actor,
        String reasonHash,
        String idempotencyKey
    ) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                SELECT decision_id FROM decide_workspace_j5_dangerous_approval(
                    ?, ?, ?, ?, ?, ?, ?)
                """)) {
            statement.setObject(1, decisionId);
            statement.setObject(2, pauseId);
            statement.setObject(3, approvalId);
            statement.setString(4, decision);
            statement.setString(5, actor);
            statement.setString(6, reasonHash);
            statement.setString(7, idempotencyKey);
            statement.executeQuery();
        }
    }

    private void assertApprovalRowsAppendOnly(Connection connection, UUID pauseId) {
        assertSqlState(() -> execute(connection, """
            UPDATE agent_workspace_j5_dangerous_approval_pauses
            SET requested_by = 'changed' WHERE pause_id = '%s'
            """.formatted(pauseId)), "42501");
        assertSqlState(() -> execute(connection, """
            DELETE FROM agent_workspace_j5_dangerous_approval_pauses
            WHERE pause_id = '%s'
            """.formatted(pauseId)), "42501");
        assertSqlState(() -> execute(connection, """
            UPDATE agent_workspace_j5_dangerous_approval_decisions
            SET decided_by = 'changed' WHERE pause_id = '%s'
            """.formatted(pauseId)), "42501");
        assertSqlState(() -> execute(connection, """
            DELETE FROM agent_workspace_j5_dangerous_approval_decisions
            WHERE pause_id = '%s'
            """.formatted(pauseId)), "42501");
        assertSqlState(() -> execute(connection, """
            UPDATE agent_workspace_j5_dangerous_approval_resume_events
            SET resumed_at = resumed_at + interval '1 second'
            WHERE pause_id = '%s'
            """.formatted(pauseId)), "42501");
        assertSqlState(() -> execute(connection, """
            DELETE FROM agent_workspace_j5_dangerous_approval_resume_events
            WHERE pause_id = '%s'
            """.formatted(pauseId)), "42501");
    }

    private PostgresSecurityExecutionAttemptRepository executionRepository() {
        return new PostgresSecurityExecutionAttemptRepository(databaseClient(), mapper);
    }

    private PostgresJ5SecurityLaunchManifestRepository manifestRepository() {
        return new PostgresJ5SecurityLaunchManifestRepository(databaseClient(), mapper);
    }

    private J5DangerousApprovalCoordinator approvalCoordinator(String actor) {
        SecurityContextAccessor identities = mock(SecurityContextAccessor.class);
        when(identities.getCurrentTrustedIdentity()).thenReturn(Mono.just(identity(actor)));
        return new J5DangerousApprovalCoordinator(databaseClient(), identities);
    }

    private RequestIdentity identity(String actor) {
        return RequestIdentity.authenticated(
            actor, actor, List.of("QA_LEAD"), List.of("ORCHESTRATION_APPROVE"),
            List.of(), List.of());
    }

    private DatabaseClient databaseClient() {
        String url = "r2dbc:postgresql://" + postgres.getUsername() + ":"
            + postgres.getPassword() + "@" + postgres.getHost() + ":"
            + postgres.getMappedPort(PostgreSQLContainer.POSTGRESQL_PORT)
            + "/" + postgres.getDatabaseName();
        return DatabaseClient.create(ConnectionFactories.get(url));
    }

    private void migrate() {
        Flyway.configure()
            .dataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())
            .locations("classpath:db/migration")
            .load()
            .migrate();
    }

    private Connection connection() throws SQLException {
        return DriverManager.getConnection(
            postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
    }

    private long count(Connection connection, String sql, Object... parameters)
        throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            setParameters(statement, parameters);
            try (ResultSet result = statement.executeQuery()) {
                assertThat(result.next()).isTrue();
                return result.getLong(1);
            }
        }
    }

    private String text(Connection connection, String sql, Object... parameters)
        throws SQLException {
        return value(connection, sql, parameters, String.class);
    }

    private <T> T value(
        Connection connection,
        String sql,
        Object parameter,
        Class<T> type
    ) throws SQLException {
        return value(connection, sql, new Object[]{parameter}, type);
    }

    private <T> T value(
        Connection connection,
        String sql,
        Object[] parameters,
        Class<T> type
    ) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            setParameters(statement, parameters);
            try (ResultSet result = statement.executeQuery()) {
                assertThat(result.next()).isTrue();
                return result.getObject(1, type);
            }
        }
    }

    private void setParameters(PreparedStatement statement, Object... parameters)
        throws SQLException {
        for (int index = 0; index < parameters.length; index++) {
            statement.setObject(index + 1, parameters[index]);
        }
    }

    private void execute(Connection connection, String sql) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }

    private void assertSqlState(SqlCall call, String expected) {
        SQLException error = assertThrows(SQLException.class, call::run);
        assertThat(error.getSQLState()).isEqualTo(expected);
    }

    private void assertR2dbcSqlState(Runnable call, String expected) {
        Throwable error = catchThrowable(call::run);
        assertThat(error).isNotNull();
        Throwable current = error;
        while (current != null && !(current instanceof R2dbcException)) {
            current = current.getCause();
        }
        assertThat(current).isInstanceOf(R2dbcException.class);
        assertThat(((R2dbcException) current).getSqlState()).isEqualTo(expected);
    }

    private String dangerousApprovalKey(UUID runId, UUID stepId, String scenarioSetHash) {
        return "j5-dangerous:" + runId + ":" + stepId + ":" + scenarioSetHash.substring(0, 16);
    }

    private String differentHash(String value) {
        return value.equals("f".repeat(64)) ? "e".repeat(64) : "f".repeat(64);
    }

    private String sha256(String value) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
            .digest(value.getBytes(StandardCharsets.UTF_8)));
    }

    private record Scope(
        UUID workspaceId,
        UUID boardId,
        String tenantId,
        UUID projectId,
        UUID sessionId
    ) {
    }

    private record WorkspaceExecution(
        UUID runId,
        UUID modelStepId,
        UUID sandboxStepId,
        UUID modelTaskId,
        UUID sandboxTaskId,
        UUID parentArtifactId,
        String parentArtifactHash,
        String parentArtifactSetHash,
        UUID assistantRunId
    ) {
    }

    @FunctionalInterface
    private interface SqlCall {
        void run() throws Exception;
    }
}
