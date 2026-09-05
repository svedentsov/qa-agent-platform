package com.svedentsov.qa.orchestration.runtime.workspace.execution;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityType;
import com.svedentsov.qa.orchestration.runtime.workspace.route.WorkspaceJourney;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Testcontainers
class WorkspaceExecutionPostgresTest {

    private static final String RUNTIME_MODE_ID = "AGENT_DEFAULT";
    private static final String RUNTIME_MODE_FINGERPRINT = "mode_402000000001";
    private static final String ROUTE_DEFINITION_ID = "workspace.j1.orch-402-postgres";
    private static final String ROUTE_DEFINITION_HASH = "1".repeat(64);

    @Container
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("qa_agent_platform")
            .withUsername("qa")
            .withPassword("qa");

    private final WorkspaceExecutionCodec codec = new WorkspaceExecutionCodec(
            new ObjectMapper().findAndRegisterModules());
    private final WorkspaceExecutionContracts.Scope scope = new WorkspaceExecutionContracts.Scope(
            "tenant-a",
            UUID.fromString("10000000-0000-0000-0000-000000000001"),
            UUID.fromString("20000000-0000-0000-0000-000000000001"));

    @Test
    void concurrentStartDependenciesFencingIdempotencyAndRestartRecoveryAreDurable() throws Exception {
        UUID boardId = UUID.randomUUID();
        UUID workspaceId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        UUID routeId = UUID.randomUUID();
        UUID rootAId = UUID.randomUUID();
        UUID rootBId = UUID.randomUUID();
        UUID childId = UUID.randomUUID();
        UUID rootATask = UUID.randomUUID();
        UUID rootBTask = UUID.randomUUID();
        UUID childTask = UUID.randomUUID();
        List<WorkspaceExecutionContracts.StepPlan> steps = List.of(
                step(rootAId, rootATask, "root-a", List.of()),
                step(rootBId, rootBTask, "root-b", List.of()),
                step(childId, childTask, "child", List.of(rootAId, rootBId))
        );
        String runtimeProfileJson = runtimeProfileJson();
        String routeSnapshotJson = routeSnapshotJson(workspaceId, routeId, steps);
        WorkspaceExecutionContracts.RunPlan plan = plan(routeId, routeSnapshotJson, runtimeProfileJson, steps);
        WorkspaceExecutionCodec.EncodedPayload encodedPlan = codec.encodePlan(plan);
        Instant deadline = Instant.now().plusSeconds(3_600);

        try (Connection connection = connection()) {
            execute(connection, "CREATE EXTENSION IF NOT EXISTS pgcrypto");
            apply(connection, "V300__Create_agent_runtime_task_board.sql");
            apply(connection, "V315__Create_agent_task_workspaces.sql");
            apply(connection, "V316__Add_agent_task_workspace_routes.sql");
            apply(connection, "V341__Fence_agent_runtime_task_leases.sql");
            apply(connection, "V358__Version_workspace_route_definitions.sql");
            apply(connection, "V359__Create_durable_workspace_execution.sql");
            apply(connection, "V386__Correct_durable_workspace_terminal_outcome_priority.sql");
            seedBoardAndWorkspace(
                    connection, boardId, workspaceId, routeId, routeSnapshotJson, runtimeProfileJson);
            assertRouteAndProfileGates(connection);
        }

        int contenders = 20;
        ExecutorService executor = Executors.newFixedThreadPool(contenders);
        CountDownLatch ready = new CountDownLatch(contenders);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<StartRow>> starts = new ArrayList<>();
            for (int index = 0; index < contenders; index++) {
                starts.add(executor.submit(() -> {
                    ready.countDown();
                    start.await();
                    try (Connection connection = connection()) {
                        return start(
                                connection, runId, workspaceId, plan, "run-request-1", encodedPlan, deadline);
                    }
                }));
            }
            ready.await();
            start.countDown();
            List<StartRow> results = new ArrayList<>();
            for (Future<StartRow> item : starts) {
                results.add(item.get());
            }
            assertThat(results).extracting(StartRow::runId).containsOnly(runId);
            assertThat(results.stream().filter(StartRow::createdNew).count()).isEqualTo(1);
            assertThat(results).allSatisfy(result -> assertThat(result.queuedTaskIds())
                    .containsExactlyInAnyOrder(rootATask, rootBTask));
        } finally {
            executor.shutdownNow();
        }

        try (Connection connection = connection()) {
            assertThat(count(connection, "agent_task_workspace_runs")).isEqualTo(1);
            assertThat(count(connection, "agent_task_workspace_run_steps")).isEqualTo(3);
            assertThat(count(connection, "agent_runtime_tasks")).isEqualTo(2);
            assertThat(taskExists(connection, childTask)).isFalse();
            assertThat(stepStatus(connection, childId)).isEqualTo("BLOCKED");
            assertThat(textValue(connection,
                    "SELECT route_status FROM agent_task_workspaces WHERE id = ?", workspaceId))
                    .isEqualTo("RUNNING");
            assertThat(textValue(connection,
                    "SELECT route_snapshot_hash FROM agent_task_workspace_runs WHERE id = ?", runId))
                    .isEqualTo(plan.route().snapshotHash());
            assertThat(textValue(connection,
                    "SELECT runtime_profile_hash FROM agent_task_workspace_runs WHERE id = ?", runId))
                    .isEqualTo(plan.profile().profileHash());

            WorkspaceExecutionContracts.RunPlan changed = plan(
                    routeId,
                    routeSnapshotJson,
                    runtimeProfileJson,
                    List.of(step(UUID.randomUUID(), UUID.randomUUID(), "different", List.of())));
            assertSqlState(() -> start(
                    connection, UUID.randomUUID(), workspaceId, changed, "run-request-1",
                    codec.encodePlan(changed), deadline), "23505");
        }

        long rootAToken;
        long rootBToken;
        try (Connection connection = connection()) {
            rootAToken = claim(connection, rootATask, "worker-a", 300);
            rootBToken = claim(connection, rootBTask, "worker-b", 300);
        }
        WorkspaceExecutionCodec.EncodedPayload rootAReceipt = receipt(
                workspaceId, boardId, runId, rootAId, rootATask, "worker-a", rootAToken,
                WorkspaceExecutionContracts.StepOutcome.SUCCEEDED, "a".repeat(64));
        WorkspaceExecutionCodec.EncodedPayload rootBReceipt = receipt(
                workspaceId, boardId, runId, rootBId, rootBTask, "worker-b", rootBToken,
                WorkspaceExecutionContracts.StepOutcome.SUCCEEDED, "b".repeat(64));

        try (Connection connection = connection()) {
            CompletionRow first = complete(connection, rootAReceipt);
            assertThat(first.acceptedNew()).isTrue();
            assertThat(first.openedTaskIds()).isEmpty();
            assertThat(taskExists(connection, childTask)).isFalse();
            assertThat(stepStatus(connection, childId)).isEqualTo("BLOCKED");
        }

        try (Connection connection = connection()) {
            CompletionRow second = complete(connection, rootBReceipt);
            assertThat(second.acceptedNew()).isTrue();
            assertThat(second.openedTaskIds()).containsExactly(childTask);
            assertThat(taskExists(connection, childTask)).isTrue();
            assertThat(stepStatus(connection, childId)).isEqualTo("QUEUED");
            StartRow replay = start(
                    connection, runId, workspaceId, plan, "run-request-1", encodedPlan, deadline);
            assertThat(replay.createdNew()).isFalse();
            assertThat(replay.queuedTaskIds()).containsExactlyInAnyOrder(rootATask, rootBTask);
        }

        ExecutorService retryExecutor = Executors.newFixedThreadPool(12);
        CountDownLatch retryStart = new CountDownLatch(1);
        try {
            List<Future<CompletionRow>> retries = new ArrayList<>();
            for (int index = 0; index < 12; index++) {
                retries.add(retryExecutor.submit(() -> {
                    retryStart.await();
                    try (Connection connection = connection()) {
                        return complete(connection, rootAReceipt);
                    }
                }));
            }
            retryStart.countDown();
            for (Future<CompletionRow> retry : retries) {
                assertThat(retry.get().acceptedNew()).isFalse();
            }
        } finally {
            retryExecutor.shutdownNow();
        }

        WorkspaceExecutionCodec.EncodedPayload changedRootA = receipt(
                workspaceId, boardId, runId, rootAId, rootATask, "worker-a", rootAToken,
                WorkspaceExecutionContracts.StepOutcome.SUCCEEDED, "c".repeat(64));
        try (Connection connection = connection()) {
            assertSqlState(() -> complete(connection, changedRootA), "23505");
            assertThat(count(connection, "agent_task_workspace_step_receipts")).isEqualTo(2);
        }

        long childToken;
        try (Connection connection = connection()) {
            childToken = claim(connection, childTask, "worker-child", 300);
        }
        WorkspaceExecutionCodec.EncodedPayload staleFencing = receipt(
                workspaceId, boardId, runId, childId, childTask, "worker-child", childToken + 1,
                WorkspaceExecutionContracts.StepOutcome.SUCCEEDED, "d".repeat(64));
        WorkspaceExecutionCodec.EncodedPayload wrongWorker = receipt(
                workspaceId, boardId, runId, childId, childTask, "another-worker", childToken,
                WorkspaceExecutionContracts.StepOutcome.SUCCEEDED, "d".repeat(64));
        try (Connection connection = connection()) {
            assertSqlState(() -> complete(connection, staleFencing), "55000");
            assertSqlState(() -> complete(connection, wrongWorker), "55000");
            execute(connection, "UPDATE agent_runtime_task_leases SET expires_at = clock_timestamp() - interval '1 second' "
                    + "WHERE task_id = '" + childTask + "'");
            WorkspaceExecutionCodec.EncodedPayload expired = receipt(
                    workspaceId, boardId, runId, childId, childTask, "worker-child", childToken,
                    WorkspaceExecutionContracts.StepOutcome.SUCCEEDED, "d".repeat(64));
            assertSqlState(() -> complete(connection, expired), "55000");
            execute(connection, "UPDATE agent_runtime_task_leases SET expires_at = clock_timestamp() + interval '5 minutes' "
                    + "WHERE task_id = '" + childTask + "'");
        }

        WorkspaceExecutionCodec.EncodedPayload childReceipt = receipt(
                workspaceId, boardId, runId, childId, childTask, "worker-child", childToken,
                WorkspaceExecutionContracts.StepOutcome.SUCCEEDED, "d".repeat(64));
        UUID outboxEvent;
        try (Connection connection = connection()) {
            CompletionRow terminal = complete(connection, childReceipt);
            assertThat(terminal.acceptedNew()).isTrue();
            assertThat(terminal.runStatus()).isEqualTo("SUCCEEDED");
            assertThat(terminal.outboxEventId()).isNotNull();
            outboxEvent = terminal.outboxEventId();
            assertThat(count(connection, "agent_task_workspace_completion_outbox")).isEqualTo(1);
            assertThat(count(connection, "agent_task_workspace_step_receipts")).isEqualTo(3);

            assertSqlState(() -> execute(connection,
                    "UPDATE agent_task_workspace_runs SET created_by = 'tampered' WHERE id = '" + runId + "'"),
                    "23514");
            assertSqlState(() -> execute(connection,
                    "DELETE FROM agent_task_workspace_step_receipts WHERE step_id = '" + childId + "'"),
                    "23514");
            assertSqlState(() -> execute(connection,
                    "UPDATE agent_task_workspace_execution_artifacts SET payload_json = '{}' "
                            + "WHERE task_id = '" + childTask + "'"), "23514");
            assertSqlState(() -> execute(connection,
                    "UPDATE agent_task_workspace_completion_outbox SET payload_json = '{}' WHERE event_id = '"
                            + outboxEvent + "'"), "23514");
        }

        try (Connection connection = connection()) {
            assertThat(promote(connection, 10)).isEqualTo(1);
            assertThat(promote(connection, 10)).isZero();
            InboxClaim firstClaim = claimInbox(connection, "node-before-restart", 10, 30);
            assertThat(firstClaim.eventId()).isEqualTo(outboxEvent);
            assertThat(failInbox(connection, firstClaim, "node-before-restart", 1)).isTrue();
            execute(connection, "UPDATE agent_task_workspace_completion_inbox "
                    + "SET available_at = clock_timestamp() WHERE event_id = '" + outboxEvent + "'");
            InboxClaim recovered = claimInbox(connection, "node-after-restart", 10, 30);
            assertThat(recovered.eventId()).isEqualTo(outboxEvent);
            assertThat(recovered.claimToken()).isNotEqualTo(firstClaim.claimToken());
            assertThat(ackInbox(connection, recovered, "node-after-restart")).isTrue();
            assertThat(inboxProcessed(connection, outboxEvent)).isTrue();
        }

        assertMixedSuccessfulAndSkippedRunIsSkipped();
    }

    private void assertMixedSuccessfulAndSkippedRunIsSkipped() throws SQLException {
        UUID boardId = UUID.randomUUID();
        UUID workspaceId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        UUID routeId = UUID.randomUUID();
        UUID succeededStepId = UUID.randomUUID();
        UUID skippedStepId = UUID.randomUUID();
        UUID succeededTaskId = UUID.randomUUID();
        UUID skippedTaskId = UUID.randomUUID();
        List<WorkspaceExecutionContracts.StepPlan> steps = List.of(
                step(succeededStepId, succeededTaskId, "mixed-succeeded", List.of()),
                step(skippedStepId, skippedTaskId, "mixed-skipped", List.of(succeededStepId))
        );
        String runtimeProfileJson = runtimeProfileJson();
        String routeSnapshotJson = routeSnapshotJson(workspaceId, routeId, steps);
        WorkspaceExecutionContracts.RunPlan runPlan = plan(
                routeId, routeSnapshotJson, runtimeProfileJson, steps);

        try (Connection connection = connection()) {
            seedBoardAndWorkspace(
                    connection, boardId, workspaceId, routeId, routeSnapshotJson, runtimeProfileJson);
            StartRow started = start(
                    connection, runId, workspaceId, runPlan, "mixed-terminal-priority",
                    codec.encodePlan(runPlan), Instant.now().plusSeconds(3_600));
            assertThat(started.createdNew()).isTrue();
            assertThat(started.queuedTaskIds()).containsExactly(succeededTaskId);
        }

        long succeededToken;
        try (Connection connection = connection()) {
            succeededToken = claim(connection, succeededTaskId, "worker-mixed-success", 300);
        }
        WorkspaceExecutionCodec.EncodedPayload succeededReceipt = receipt(
                workspaceId, boardId, runId, succeededStepId, succeededTaskId,
                "worker-mixed-success", succeededToken,
                WorkspaceExecutionContracts.StepOutcome.SUCCEEDED, "mixed-success");
        try (Connection connection = connection()) {
            CompletionRow intermediate = complete(connection, succeededReceipt);
            assertThat(intermediate.stepStatus()).isEqualTo("SUCCEEDED");
            assertThat(intermediate.runStatus()).isNull();
            assertThat(intermediate.openedTaskIds()).containsExactly(skippedTaskId);
        }

        long skippedToken;
        try (Connection connection = connection()) {
            skippedToken = claim(connection, skippedTaskId, "worker-mixed-skipped", 300);
        }
        WorkspaceExecutionCodec.EncodedPayload skippedReceipt = receipt(
                workspaceId, boardId, runId, skippedStepId, skippedTaskId,
                "worker-mixed-skipped", skippedToken,
                WorkspaceExecutionContracts.StepOutcome.SKIPPED, "mixed-skipped");
        try (Connection connection = connection()) {
            CompletionRow terminal = complete(connection, skippedReceipt);
            assertThat(terminal.stepStatus()).isEqualTo("SKIPPED");
            assertThat(terminal.runStatus()).isEqualTo("SKIPPED");
            assertThat(terminal.outboxEventId()).isNotNull();
            assertThat(textValue(connection, """
                    SELECT event_type || ':' || run_status
                    FROM agent_task_workspace_step_events
                    WHERE run_id = ? AND step_id IS NULL
                    ORDER BY sequence_no DESC LIMIT 1
                    """, runId)).isEqualTo("RUN_SKIPPED:SKIPPED");
            assertThat(textValue(connection, """
                    SELECT (payload_json::jsonb->>'status') || ':' ||
                           CASE WHEN payload_hash = encode(
                               digest(convert_to(payload_json, 'UTF8'), 'sha256'), 'hex')
                           THEN 'HASH_VALID' ELSE 'HASH_INVALID' END
                    FROM agent_task_workspace_completion_outbox
                    WHERE event_id = ?
                    """, terminal.outboxEventId())).isEqualTo("SKIPPED:HASH_VALID");
        }
    }

    private WorkspaceExecutionContracts.StepPlan step(
            UUID stepId,
            UUID taskId,
            String key,
            List<UUID> dependencies
    ) {
        return new WorkspaceExecutionContracts.StepPlan(
                stepId, taskId, key, dependencies,
                "junit-runner", "1", AgentCapabilityType.TOOL_AGENT,
                "worker-agent", "TASK_WORKER",
                Map.of("command", "./gradlew test", "step", key), "trace-" + key);
    }

    private WorkspaceExecutionContracts.RunPlan plan(
            UUID routeId,
            String routeSnapshotJson,
            String runtimeProfileJson,
            List<WorkspaceExecutionContracts.StepPlan> steps
    ) {
        return new WorkspaceExecutionContracts.RunPlan(
                new WorkspaceExecutionContracts.RouteBinding(
                        routeId,
                        WorkspaceJourney.J1_REQUIREMENTS_TO_TESTS,
                        1,
                        ROUTE_DEFINITION_ID,
                        1,
                        ROUTE_DEFINITION_HASH,
                        WorkspaceExecutionSnapshotHasher.sha256(routeSnapshotJson)),
                new WorkspaceExecutionContracts.FrozenProfileBinding(
                        RUNTIME_MODE_ID,
                        RUNTIME_MODE_FINGERPRINT,
                        WorkspaceExecutionSnapshotHasher.sha256(runtimeProfileJson)),
                steps);
    }

    private String runtimeProfileJson() {
        return json(Map.of(
                "runtimeModeId", RUNTIME_MODE_ID,
                "fingerprint", RUNTIME_MODE_FINGERPRINT,
                "allowedAgentIds", List.of("worker-agent"),
                "allowedCapabilityTypes", List.of(AgentCapabilityType.TOOL_AGENT.name())));
    }

    private String routeSnapshotJson(
            UUID workspaceId,
            UUID routeId,
            List<WorkspaceExecutionContracts.StepPlan> steps
    ) {
        Map<UUID, String> keyById = new java.util.HashMap<>();
        steps.forEach(step -> keyById.put(step.stepId(), step.stepKey()));
        List<Map<String, Object>> routeSteps = steps.stream().map(step -> {
            Map<String, Object> routeStep = new LinkedHashMap<>();
            routeStep.put("stepId", step.stepKey());
            routeStep.put("parentStepId", step.dependsOnStepIds().isEmpty()
                    ? null
                    : keyById.get(step.dependsOnStepIds().getFirst()));
            routeStep.put("agentId", step.assignedAgent());
            routeStep.put("status", "PENDING");
            routeStep.put("runtimeModeId", RUNTIME_MODE_ID);
            routeStep.put("runtimeModeFingerprint", RUNTIME_MODE_FINGERPRINT);
            routeStep.put("capabilitySnapshot", Map.of(
                    "allowedByProfile", true,
                    "requiredCapabilities", List.of(Map.of(
                            "id", step.capabilityId(),
                            "version", Integer.parseInt(step.capabilityVersion()),
                            "type", step.capabilityType().name()))));
            routeStep.put("workerScope", Map.of(
                    "workspaceId", workspaceId.toString(),
                    "routeId", routeId.toString(),
                    "routeStepId", step.stepKey(),
                    "assignedAgentId", step.assignedAgent()));
            return routeStep;
        }).toList();
        Map<String, Object> route = new LinkedHashMap<>();
        route.put("routeId", routeId.toString());
        route.put("workspaceId", workspaceId.toString());
        route.put("status", "RECOMMENDED");
        route.put("definition", Map.of(
                "journey", WorkspaceJourney.J1_REQUIREMENTS_TO_TESTS.name(),
                "schemaVersion", 1,
                "definitionId", ROUTE_DEFINITION_ID,
                "definitionVersion", 1,
                "definitionHash", ROUTE_DEFINITION_HASH,
                "integrity", "VERIFIED"));
        route.put("environment", Map.of("profileCompatible", true));
        route.put("completionGate", Map.of("profileCompatible", true));
        route.put("steps", routeSteps);
        return json(route);
    }

    private String json(Object value) {
        try {
            return new ObjectMapper().writeValueAsString(value);
        } catch (IOException error) {
            throw new IllegalStateException("Cannot encode PostgreSQL fixture", error);
        }
    }

    private WorkspaceExecutionCodec.EncodedPayload receipt(
            UUID workspaceId,
            UUID boardId,
            UUID runId,
            UUID stepId,
            UUID taskId,
            String workerId,
            long fencingToken,
            WorkspaceExecutionContracts.StepOutcome outcome,
            String outputMarker
    ) {
        String actualInputHash;
        String artifactPayload = json(Map.of("marker", outputMarker));
        String outputHash = WorkspaceExecutionSnapshotHasher.sha256(artifactPayload);
        UUID artifactId = UUID.nameUUIDFromBytes(
                (stepId + ":artifact:" + outputMarker).getBytes(StandardCharsets.UTF_8));
        try (Connection connection = connection(); PreparedStatement statement = connection.prepareStatement(
                "SELECT input_hash FROM agent_task_workspace_run_steps WHERE id = ?")) {
            statement.setObject(1, stepId);
            try (ResultSet result = statement.executeQuery()) {
                assertThat(result.next()).isTrue();
                actualInputHash = result.getString(1);
            }
            try (PreparedStatement artifact = connection.prepareStatement("""
                    INSERT INTO agent_task_workspace_execution_artifacts(
                        artifact_id, workspace_id, board_id, run_id, step_id, task_id,
                        tenant_id, project_id, session_id, artifact_type,
                        content_hash, content_size, payload_json
                    ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, 'WORKSPACE_STEP_RESULT', ?, ?, ?)
                    ON CONFLICT (artifact_id) DO NOTHING
                    """)) {
                artifact.setObject(1, artifactId);
                artifact.setObject(2, workspaceId);
                artifact.setObject(3, boardId);
                artifact.setObject(4, runId);
                artifact.setObject(5, stepId);
                artifact.setObject(6, taskId);
                artifact.setString(7, scope.tenantId());
                artifact.setObject(8, scope.projectId());
                artifact.setObject(9, scope.sessionId());
                artifact.setString(10, outputHash);
                artifact.setLong(11, artifactPayload.getBytes(StandardCharsets.UTF_8).length);
                artifact.setString(12, artifactPayload);
                artifact.executeUpdate();
            }
        } catch (SQLException error) {
            throw new IllegalStateException(error);
        }
        WorkspaceExecutionContracts.WorkerReceipt workerReceipt = new WorkspaceExecutionContracts.WorkerReceipt(
                UUID.nameUUIDFromBytes((stepId + ":" + outputHash).getBytes(StandardCharsets.UTF_8)),
                workspaceId, boardId, runId, stepId, taskId, workerId, fencingToken,
                "junit-runner", "1", actualInputHash, outputHash, outcome,
                outcome == WorkspaceExecutionContracts.StepOutcome.SUCCEEDED ? 0 : 1,
                List.of(new WorkspaceExecutionContracts.ArtifactClaim(
                        artifactId, "WORKSPACE_STEP_RESULT", outputHash,
                        artifactPayload.getBytes(StandardCharsets.UTF_8).length)));
        WorkspaceExecutionContracts.ArtifactClaim claim = workerReceipt.artifacts().getFirst();
        WorkspaceExecutionContracts.VerifiedReceipt verified = new WorkspaceExecutionContracts.VerifiedReceipt(
                workerReceipt, scope, List.of(new WorkspaceExecutionContracts.VerifiedArtifactReference(
                        claim.artifactId(), claim.artifactType(), claim.contentHash(), claim.size(),
                        "postgres-artifact:" + claim.artifactId())), "postgres-test-verifier",
                "e".repeat(64), Instant.now());
        return codec.encodeReceipt(verified);
    }

    private StartRow start(
            Connection connection,
            UUID runId,
            UUID workspaceId,
            WorkspaceExecutionContracts.RunPlan runPlan,
            String idempotencyKey,
            WorkspaceExecutionCodec.EncodedPayload plan,
            Instant deadline
    ) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                SELECT run_id, created_new, queued_task_ids::text
                FROM start_agent_task_workspace_run(
                    ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?
                )
                """)) {
            statement.setObject(1, runId);
            statement.setObject(2, workspaceId);
            statement.setObject(3, runPlan.route().routeId());
            statement.setString(4, runPlan.route().journey().name());
            statement.setInt(5, runPlan.route().schemaVersion());
            statement.setString(6, runPlan.route().definitionId());
            statement.setInt(7, runPlan.route().definitionVersion());
            statement.setString(8, runPlan.route().definitionHash());
            statement.setString(9, runPlan.route().snapshotHash());
            statement.setString(10, runPlan.profile().runtimeModeId());
            statement.setString(11, runPlan.profile().runtimeModeFingerprint());
            statement.setString(12, runPlan.profile().profileHash());
            statement.setString(13, idempotencyKey);
            statement.setString(14, plan.digest());
            statement.setString(15, plan.json());
            statement.setString(16, scope.tenantId());
            statement.setObject(17, scope.projectId());
            statement.setObject(18, scope.sessionId());
            statement.setString(19, "qa-user");
            statement.setObject(20, OffsetDateTime.ofInstant(deadline, ZoneOffset.UTC));
            try (ResultSet result = statement.executeQuery()) {
                assertThat(result.next()).isTrue();
                return new StartRow(
                        result.getObject(1, UUID.class),
                        result.getBoolean(2),
                        uuidList(result.getString(3)));
            }
        }
    }

    private CompletionRow complete(
            Connection connection,
            WorkspaceExecutionCodec.EncodedPayload receipt
    ) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                SELECT receipt_id, accepted_new, step_status, opened_task_ids::text,
                       run_status, outbox_event_id
                FROM complete_agent_task_workspace_step(?, ?)
                """)) {
            statement.setString(1, receipt.digest());
            statement.setString(2, receipt.json());
            try (ResultSet result = statement.executeQuery()) {
                assertThat(result.next()).isTrue();
                return new CompletionRow(
                        result.getObject(1, UUID.class),
                        result.getBoolean(2),
                        result.getString(3),
                        uuidList(result.getString(4)),
                        result.getString(5),
                        result.getObject(6, UUID.class));
            }
        }
    }

    private long claim(Connection connection, UUID taskId, String workerId, int ttlSeconds) throws SQLException {
        try (PreparedStatement update = connection.prepareStatement("""
                UPDATE agent_runtime_tasks
                SET status = 'RUNNING', claim_version = claim_version + 1, updated_at = clock_timestamp()
                WHERE id = ? AND status = 'QUEUED'
                RETURNING claim_version
                """)) {
            update.setObject(1, taskId);
            long token;
            try (ResultSet result = update.executeQuery()) {
                assertThat(result.next()).isTrue();
                token = result.getLong(1);
            }
            try (PreparedStatement lease = connection.prepareStatement("""
                    INSERT INTO agent_runtime_task_leases(
                        task_id, worker_id, claimed_at, heartbeat_at, expires_at, fencing_token
                    ) VALUES (?, ?, clock_timestamp(), clock_timestamp(),
                              clock_timestamp() + make_interval(secs => ?), ?)
                    """)) {
                lease.setObject(1, taskId);
                lease.setString(2, workerId);
                lease.setInt(3, ttlSeconds);
                lease.setLong(4, token);
                lease.executeUpdate();
            }
            return token;
        }
    }

    private void seedBoardAndWorkspace(
            Connection connection,
            UUID boardId,
            UUID workspaceId,
            UUID routeId,
            String routeSnapshotJson,
            String runtimeProfileJson
    ) throws SQLException {
        try (PreparedStatement board = connection.prepareStatement("""
                INSERT INTO agent_runtime_task_boards(
                    id, tenant_id, project_id, workspace_id, session_id, name
                ) VALUES (?, ?, ?, ?, ?, 'workspace board')
                """)) {
            board.setObject(1, boardId);
            board.setString(2, scope.tenantId());
            board.setObject(3, scope.projectId());
            board.setString(4, workspaceId.toString());
            board.setObject(5, scope.sessionId());
            board.executeUpdate();
        }
        try (PreparedStatement workspace = connection.prepareStatement("""
                INSERT INTO agent_task_workspaces(
                    id, task_board_id, task_title, status, repo_root, worktree_path,
                    base_ref, branch_name, runtime_mode_id, runtime_mode_fingerprint,
                    runtime_profile_status, runtime_profile_json, created_by,
                    agent_route_id, route_status, agent_route_json,
                    cleanup_required, warnings_json
                ) VALUES (?, ?, 'ORCH-402', 'READY', '/repo', '/repo/worktree',
                          'main', 'local-operator/orch-402', ?, ?,
                          'FROZEN', ?, 'qa-user', ?, 'RECOMMENDED', ?, FALSE, '[]')
                """)) {
            workspace.setObject(1, workspaceId);
            workspace.setObject(2, boardId);
            workspace.setString(3, RUNTIME_MODE_ID);
            workspace.setString(4, RUNTIME_MODE_FINGERPRINT);
            workspace.setString(5, runtimeProfileJson);
            workspace.setObject(6, routeId);
            workspace.setString(7, routeSnapshotJson);
            workspace.executeUpdate();
        }
    }

    private void assertRouteAndProfileGates(Connection connection) throws SQLException {
        Instant deadline = Instant.now().plusSeconds(3_600);

        UUID legacyWorkspace = UUID.randomUUID();
        UUID legacyRoute = UUID.randomUUID();
        List<WorkspaceExecutionContracts.StepPlan> legacySteps = List.of(
                step(UUID.randomUUID(), UUID.randomUUID(), "legacy-root", List.of()));
        String profile = runtimeProfileJson();
        String legacySnapshot = routeSnapshotJson(legacyWorkspace, legacyRoute, legacySteps)
                .replace("\"integrity\":\"VERIFIED\"", "\"integrity\":\"LEGACY_UNVERIFIED\"");
        WorkspaceExecutionContracts.RunPlan legacyPlan = plan(legacyRoute, legacySnapshot, profile, legacySteps);
        seedBoardAndWorkspace(
                connection, UUID.randomUUID(), legacyWorkspace, legacyRoute, legacySnapshot, profile);
        assertSqlState(() -> start(
                connection, UUID.randomUUID(), legacyWorkspace, legacyPlan, "legacy-start",
                codec.encodePlan(legacyPlan), deadline), "P4201");

        UUID changedWorkspace = UUID.randomUUID();
        UUID changedRoute = UUID.randomUUID();
        List<WorkspaceExecutionContracts.StepPlan> changedSteps = List.of(
                step(UUID.randomUUID(), UUID.randomUUID(), "changed-root", List.of()));
        String changedSnapshot = routeSnapshotJson(changedWorkspace, changedRoute, changedSteps);
        WorkspaceExecutionContracts.RunPlan validChangedPlan = plan(
                changedRoute, changedSnapshot, profile, changedSteps);
        WorkspaceExecutionContracts.RunPlan wrongSnapshotPlan = new WorkspaceExecutionContracts.RunPlan(
                new WorkspaceExecutionContracts.RouteBinding(
                        changedRoute, WorkspaceJourney.J1_REQUIREMENTS_TO_TESTS, 1,
                        ROUTE_DEFINITION_ID, 1, ROUTE_DEFINITION_HASH, "f".repeat(64)),
                validChangedPlan.profile(),
                changedSteps);
        seedBoardAndWorkspace(
                connection, UUID.randomUUID(), changedWorkspace, changedRoute, changedSnapshot, profile);
        assertSqlState(() -> start(
                connection, UUID.randomUUID(), changedWorkspace, wrongSnapshotPlan, "changed-start",
                codec.encodePlan(wrongSnapshotPlan), deadline), "P4201");

        UUID forbiddenWorkspace = UUID.randomUUID();
        UUID forbiddenRoute = UUID.randomUUID();
        List<WorkspaceExecutionContracts.StepPlan> forbiddenSteps = List.of(
                step(UUID.randomUUID(), UUID.randomUUID(), "forbidden-root", List.of()));
        String forbiddenProfile = json(Map.of(
                "runtimeModeId", RUNTIME_MODE_ID,
                "fingerprint", RUNTIME_MODE_FINGERPRINT,
                "allowedAgentIds", List.of(),
                "allowedCapabilityTypes", List.of()));
        String forbiddenSnapshot = routeSnapshotJson(forbiddenWorkspace, forbiddenRoute, forbiddenSteps);
        WorkspaceExecutionContracts.RunPlan forbiddenPlan = plan(
                forbiddenRoute, forbiddenSnapshot, forbiddenProfile, forbiddenSteps);
        seedBoardAndWorkspace(
                connection, UUID.randomUUID(), forbiddenWorkspace, forbiddenRoute,
                forbiddenSnapshot, forbiddenProfile);
        assertSqlState(() -> start(
                connection, UUID.randomUUID(), forbiddenWorkspace, forbiddenPlan, "forbidden-start",
                codec.encodePlan(forbiddenPlan), deadline), "P4202");
    }

    private int promote(Connection connection, int limit) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT promote_agent_task_workspace_completion_outbox(?)")) {
            statement.setInt(1, limit);
            try (ResultSet result = statement.executeQuery()) {
                assertThat(result.next()).isTrue();
                return result.getInt(1);
            }
        }
    }

    private InboxClaim claimInbox(Connection connection, String owner, int limit, int ttl) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                SELECT event_id, claim_token
                FROM claim_agent_task_workspace_completion_inbox(?, ?, ?)
                """)) {
            statement.setString(1, owner);
            statement.setInt(2, limit);
            statement.setInt(3, ttl);
            try (ResultSet result = statement.executeQuery()) {
                assertThat(result.next()).isTrue();
                return new InboxClaim(result.getObject(1, UUID.class), result.getObject(2, UUID.class));
            }
        }
    }

    private boolean failInbox(Connection connection, InboxClaim claim, String owner, int retry) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT fail_agent_task_workspace_completion_inbox(?, ?, ?, 'restart', ?)")) {
            statement.setObject(1, claim.eventId());
            statement.setString(2, owner);
            statement.setObject(3, claim.claimToken());
            statement.setInt(4, retry);
            try (ResultSet result = statement.executeQuery()) {
                assertThat(result.next()).isTrue();
                return result.getBoolean(1);
            }
        }
    }

    private boolean ackInbox(Connection connection, InboxClaim claim, String owner) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT acknowledge_agent_task_workspace_completion_inbox(?, ?, ?)")) {
            statement.setObject(1, claim.eventId());
            statement.setString(2, owner);
            statement.setObject(3, claim.claimToken());
            try (ResultSet result = statement.executeQuery()) {
                assertThat(result.next()).isTrue();
                return result.getBoolean(1);
            }
        }
    }

    private boolean inboxProcessed(Connection connection, UUID eventId) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT processed_at IS NOT NULL FROM agent_task_workspace_completion_inbox WHERE event_id = ?")) {
            statement.setObject(1, eventId);
            try (ResultSet result = statement.executeQuery()) {
                assertThat(result.next()).isTrue();
                return result.getBoolean(1);
            }
        }
    }

    private String stepStatus(Connection connection, UUID stepId) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                SELECT step_status FROM agent_task_workspace_step_events
                WHERE step_id = ? ORDER BY sequence_no DESC LIMIT 1
                """)) {
            statement.setObject(1, stepId);
            try (ResultSet result = statement.executeQuery()) {
                assertThat(result.next()).isTrue();
                return result.getString(1);
            }
        }
    }

    private boolean taskExists(Connection connection, UUID taskId) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT EXISTS(SELECT 1 FROM agent_runtime_tasks WHERE id = ?)")) {
            statement.setObject(1, taskId);
            try (ResultSet result = statement.executeQuery()) {
                assertThat(result.next()).isTrue();
                return result.getBoolean(1);
            }
        }
    }

    private int count(Connection connection, String table) throws SQLException {
        try (Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery("SELECT COUNT(*) FROM " + table)) {
            assertThat(result.next()).isTrue();
            return result.getInt(1);
        }
    }

    private String textValue(Connection connection, String sql, UUID id) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setObject(1, id);
            try (ResultSet result = statement.executeQuery()) {
                assertThat(result.next()).isTrue();
                return result.getString(1);
            }
        }
    }

    private List<UUID> uuidList(String json) {
        if (json == null) {
            return List.of();
        }
        try {
            List<UUID> values = new ArrayList<>();
            for (var item : new ObjectMapper().readTree(json)) {
                values.add(UUID.fromString(item.asText()));
            }
            return List.copyOf(values);
        } catch (IOException error) {
            throw new IllegalStateException("Database returned invalid UUID JSON", error);
        }
    }

    private void assertSqlState(SqlOperation operation, String state) {
        assertThatThrownBy(operation::run)
                .isInstanceOf(SQLException.class)
                .extracting(error -> ((SQLException) error).getSQLState())
                .isEqualTo(state);
    }

    private Connection connection() throws SQLException {
        return DriverManager.getConnection(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
    }

    private void apply(Connection connection, String migration) throws SQLException {
        for (String statement : splitStatements(resource(migration))) {
            execute(connection, statement);
        }
    }

    private String resource(String migration) {
        String path = "/db/migration/" + migration;
        try (InputStream stream = getClass().getResourceAsStream(path)) {
            assertThat(stream).as(path).isNotNull();
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException error) {
            throw new IllegalStateException("Cannot read migration " + path, error);
        }
    }

    private void execute(Connection connection, String sql) throws SQLException {
        if (sql == null || sql.isBlank()) {
            return;
        }
        try (Statement statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }

    private List<String> splitStatements(String sql) {
        List<String> statements = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        boolean dollarQuoted = false;
        boolean singleQuoted = false;
        for (int index = 0; index < sql.length(); index++) {
            if (!singleQuoted && index + 1 < sql.length()
                    && sql.charAt(index) == '$' && sql.charAt(index + 1) == '$') {
                dollarQuoted = !dollarQuoted;
                current.append("$$");
                index++;
                continue;
            }
            char character = sql.charAt(index);
            if (!dollarQuoted && character == '\'') {
                current.append(character);
                if (singleQuoted && index + 1 < sql.length() && sql.charAt(index + 1) == '\'') {
                    current.append('\'');
                    index++;
                    continue;
                }
                singleQuoted = !singleQuoted;
                continue;
            }
            if (character == ';' && !dollarQuoted && !singleQuoted) {
                statements.add(current.toString());
                current.setLength(0);
                continue;
            }
            current.append(character);
        }
        if (!current.isEmpty()) {
            statements.add(current.toString());
        }
        return statements;
    }

    @FunctionalInterface
    private interface SqlOperation {
        void run() throws SQLException;
    }

    private record StartRow(UUID runId, boolean createdNew, List<UUID> queuedTaskIds) {
    }

    private record CompletionRow(
            UUID receiptId,
            boolean acceptedNew,
            String stepStatus,
            List<UUID> openedTaskIds,
            String runStatus,
            UUID outboxEventId
    ) {
    }

    private record InboxClaim(UUID eventId, UUID claimToken) {
    }
}
