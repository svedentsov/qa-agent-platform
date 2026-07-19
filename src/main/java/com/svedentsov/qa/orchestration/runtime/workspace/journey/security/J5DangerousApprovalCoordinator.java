package com.svedentsov.qa.orchestration.runtime.workspace.journey.security;

import com.svedentsov.qa.shared.security.RequestIdentity;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.security.SecurityJourneyContracts.*;

/** Durable independent-user approval boundary for one exact dangerous J5 scenario set. */
@Component
public final class J5DangerousApprovalCoordinator {

    public static final String FLOW_ID = "j5.dangerous-security";

    private final DatabaseClient database;
    private final SecurityContextAccessor identities;

    public J5DangerousApprovalCoordinator(
        DatabaseClient database,
        SecurityContextAccessor identities
    ) {
        this.database = Objects.requireNonNull(database, "database");
        this.identities = Objects.requireNonNull(identities, "identities");
    }

    public Mono<Registration> register(RegisterCommand command) {
        RegisterCommand value = Objects.requireNonNull(command, "command");
        return database.sql("""
                SELECT * FROM register_workspace_j5_dangerous_approval(
                    :pauseId, :approvalId, :workspaceId, :runId, :stepId,
                    :journeyId, :snapshotHash, :scopeHash, :planHash,
                    :environmentHash, :dangerousScenarioSetHash, :idempotencyKey
                )
                """)
            .bind("pauseId", value.pauseId())
            .bind("approvalId", value.approvalId())
            .bind("workspaceId", value.workspaceId())
            .bind("runId", value.workspaceRunId())
            .bind("stepId", value.stepId())
            .bind("journeyId", value.snapshot().journeyId())
            .bind("snapshotHash", value.snapshot().snapshotHash())
            .bind("scopeHash", value.snapshot().scope().scopeHash())
            .bind("planHash", value.snapshot().plan().planHash())
            .bind("environmentHash", value.snapshot().environment().environmentHash())
            .bind("dangerousScenarioSetHash",
                value.snapshot().plan().dangerousScenarioSetHash())
            .bind("idempotencyKey", value.idempotencyKey())
            .map((row, metadata) -> new Registration(
                required(row, "pause_id", UUID.class),
                required(row, "approval_id", UUID.class),
                required(row, "assistant_run_id", UUID.class),
                required(row, "approval_task_id", UUID.class),
                hash(required(row, "target_hash", String.class), "targetHash"),
                text(required(row, "requested_by", String.class), "requestedBy", 160),
                required(row, "requested_at", Instant.class),
                required(row, "expires_at", Instant.class),
                Boolean.TRUE.equals(row.get("created_new", Boolean.class))))
            .one()
            .switchIfEmpty(Mono.error(new IllegalStateException(
                "J5_DANGEROUS_APPROVAL_NOT_REGISTERED")));
    }

    public Mono<PauseView> find(UUID pauseId) {
        if (pauseId == null) return Mono.empty();
        return database.sql("""
                SELECT pause.pause_id, pause.approval_id, pause.workspace_id,
                       pause.workspace_run_id, pause.assistant_run_id, pause.approval_step_id,
                       pause.approval_task_id, pause.journey_id, pause.snapshot_hash,
                       pause.scope_hash, pause.plan_hash, pause.environment_hash,
                       pause.dangerous_scenario_set_hash, pause.target_hash,
                       pause.requested_by, pause.requested_at, pause.expires_at,
                       task.status AS task_status, decision.decision,
                       decision.decided_by, decision.decided_at, decision.decision_hash,
                       CASE WHEN decision.decision = 'APPROVED'
                                  AND pause.expires_at > clock_timestamp() THEN 'APPROVED'
                            WHEN decision.decision = 'REJECTED' THEN 'REJECTED'
                            WHEN pause.expires_at <= clock_timestamp() THEN 'EXPIRED'
                            ELSE 'PENDING' END AS approval_state
                FROM agent_workspace_j5_dangerous_approval_pauses pause
                JOIN agent_runtime_tasks task ON task.id = pause.approval_task_id
                LEFT JOIN agent_workspace_j5_dangerous_approval_decisions decision
                  ON decision.approval_id = pause.approval_id
                 AND decision.pause_id = pause.pause_id
                 AND decision.target_hash = pause.target_hash
                 AND decision.decision_hash = workspace_j5_dangerous_approval_decision_hash(
                     decision.decision_id, decision.pause_id, decision.approval_id,
                     decision.target_hash, decision.decision, decision.decided_by,
                     decision.reason_hash, decision.idempotency_key, decision.decided_at)
                WHERE pause.pause_id = :pauseId
                  AND pause.target_hash = workspace_j5_dangerous_approval_target_hash(
                      pause.workspace_id, pause.workspace_run_id, pause.approval_step_id,
                      pause.journey_id, pause.snapshot_hash, pause.scope_hash,
                      pause.plan_hash, pause.environment_hash,
                      pause.dangerous_scenario_set_hash)
                """)
            .bind("pauseId", pauseId)
            .map((row, metadata) -> view(row))
            .one();
    }

    public Mono<PauseView> findByAssistantRun(
        UUID assistantRunId,
        UUID workspaceId,
        String tenantId,
        UUID projectId,
        UUID sessionId
    ) {
        if (assistantRunId == null || workspaceId == null || projectId == null
            || sessionId == null) return Mono.empty();
        return database.sql("""
                SELECT pause.pause_id
                FROM agent_workspace_j5_dangerous_approval_pauses pause
                JOIN agent_qa_assistant_run_bindings binding
                  ON binding.assistant_run_id = pause.assistant_run_id
                 AND binding.workspace_run_id = pause.workspace_run_id
                WHERE pause.assistant_run_id = :assistantRunId
                  AND pause.workspace_id = :workspaceId
                  AND binding.workspace_id = :workspaceId
                  AND binding.tenant_id = :tenantId
                  AND binding.project_id = :projectId
                  AND binding.session_id = :sessionId
                """)
            .bind("assistantRunId", assistantRunId)
            .bind("workspaceId", workspaceId)
            .bind("tenantId", text(tenantId, "tenantId", 120))
            .bind("projectId", projectId)
            .bind("sessionId", sessionId)
            .map((row, metadata) -> required(row, "pause_id", UUID.class))
            .one().flatMap(this::find);
    }

    public Mono<Boolean> belongsToScope(
        UUID pauseId,
        UUID workspaceId,
        String tenantId,
        UUID projectId,
        UUID sessionId
    ) {
        return database.sql("""
                SELECT EXISTS(
                    SELECT 1 FROM agent_workspace_j5_dangerous_approval_pauses pause
                    JOIN agent_qa_assistant_run_bindings binding
                      ON binding.assistant_run_id = pause.assistant_run_id
                     AND binding.workspace_run_id = pause.workspace_run_id
                    WHERE pause.pause_id = :pauseId
                      AND pause.workspace_id = :workspaceId
                      AND binding.workspace_id = :workspaceId
                      AND binding.tenant_id = :tenantId
                      AND binding.project_id = :projectId
                      AND binding.session_id = :sessionId
                ) AS exact_scope
                """)
            .bind("pauseId", Objects.requireNonNull(pauseId, "pauseId"))
            .bind("workspaceId", Objects.requireNonNull(workspaceId, "workspaceId"))
            .bind("tenantId", text(tenantId, "tenantId", 120))
            .bind("projectId", Objects.requireNonNull(projectId, "projectId"))
            .bind("sessionId", Objects.requireNonNull(sessionId, "sessionId"))
            .map((row, metadata) -> Boolean.TRUE.equals(row.get("exact_scope", Boolean.class)))
            .one().defaultIfEmpty(false);
    }

    public Mono<WaitResult> waitForApproval(WaitCommand command) {
        WaitCommand value = Objects.requireNonNull(command, "command");
        return database.sql("""
                SELECT * FROM wait_workspace_j5_dangerous_approval(
                    :pauseId, :taskId, :workerId, :fencingToken
                )
                """)
            .bind("pauseId", value.pauseId())
            .bind("taskId", value.taskId())
            .bind("workerId", value.workerId())
            .bind("fencingToken", value.fencingToken())
            .map((row, metadata) -> new WaitResult(
                text(required(row, "task_status", String.class), "taskStatus", 48),
                ApprovalState.valueOf(text(required(row, "approval_state", String.class),
                    "approvalState", 32)),
                hash(required(row, "target_hash", String.class), "targetHash")))
            .one()
            .switchIfEmpty(Mono.error(new IllegalStateException(
                "J5_DANGEROUS_APPROVAL_WAIT_TRANSITION_MISSING")));
    }

    public Mono<PauseView> decide(DecisionCommand command) {
        DecisionCommand value = Objects.requireNonNull(command, "command");
        return find(value.pauseId())
            .switchIfEmpty(Mono.error(new IllegalArgumentException(
                "J5_DANGEROUS_APPROVAL_NOT_FOUND")))
            .flatMap(view -> {
                if (!view.approvalId().equals(value.approvalId())) {
                    return Mono.error(new SecurityException(
                        "J5_DANGEROUS_APPROVAL_IS_NOT_CURRENT"));
                }
                boolean replay = view.approvalState().name().equals(value.decision().name());
                if (!"WAITING_APPROVAL".equals(view.taskStatus()) && !replay) {
                    return Mono.error(new IllegalStateException(
                        "J5_DANGEROUS_APPROVAL_TASK_NOT_WAITING"));
                }
                return trustedActor().flatMap(actor -> {
                    if (actor.equals(view.requestedBy())) {
                        return Mono.error(new SecurityException(
                            "J5_DANGEROUS_APPROVAL_REQUIRES_DIFFERENT_USER"));
                    }
                    UUID decisionId = stableId("j5-dangerous-decision", value.approvalId(),
                        actor, value.idempotencyKey());
                    return database.sql("""
                            SELECT decision_id FROM decide_workspace_j5_dangerous_approval(
                                :decisionId, :pauseId, :approvalId, :decision,
                                :decidedBy, :reasonHash, :idempotencyKey
                            )
                            """)
                        .bind("decisionId", decisionId)
                        .bind("pauseId", value.pauseId())
                        .bind("approvalId", value.approvalId())
                        .bind("decision", value.decision().name())
                        .bind("decidedBy", actor)
                        .bind("reasonHash", sha256(value.reason()))
                        .bind("idempotencyKey", value.idempotencyKey())
                        .map((row, metadata) -> required(row, "decision_id", UUID.class))
                        .one()
                        .switchIfEmpty(Mono.error(new IllegalStateException(
                            "J5_DANGEROUS_APPROVAL_DECISION_NOT_STORED")));
                });
            })
            .then(find(value.pauseId()))
            .switchIfEmpty(Mono.error(new IllegalStateException(
                "J5_DANGEROUS_APPROVAL_NOT_FOUND_AFTER_DECISION")));
    }

    public Mono<StoredClaim> claim(UUID pauseId) {
        return find(Objects.requireNonNull(pauseId, "pauseId"))
            .filter(view -> view.approvalState() == ApprovalState.APPROVED
                || view.approvalState() == ApprovalState.REJECTED)
            .map(view -> new StoredClaim(view.approvalId(), view.snapshotHash(),
                view.scopeHash(), view.planHash(), view.environmentHash(),
                view.dangerousScenarioSetHash(), view.decidedBy().orElseThrow(),
                ApprovalDecision.valueOf(view.approvalState().name()),
                view.decidedAt().orElseThrow(), view.decisionHash().orElseThrow()));
    }

    private PauseView view(io.r2dbc.spi.Row row) {
        String decision = row.get("decision", String.class);
        return new PauseView(
            required(row, "pause_id", UUID.class), required(row, "approval_id", UUID.class),
            required(row, "workspace_id", UUID.class),
            required(row, "workspace_run_id", UUID.class),
            required(row, "assistant_run_id", UUID.class),
            required(row, "approval_step_id", UUID.class),
            required(row, "approval_task_id", UUID.class),
            required(row, "journey_id", UUID.class),
            hash(required(row, "snapshot_hash", String.class), "snapshotHash"),
            hash(required(row, "scope_hash", String.class), "scopeHash"),
            hash(required(row, "plan_hash", String.class), "planHash"),
            hash(required(row, "environment_hash", String.class), "environmentHash"),
            hash(required(row, "dangerous_scenario_set_hash", String.class),
                "dangerousScenarioSetHash"),
            hash(required(row, "target_hash", String.class), "targetHash"),
            text(required(row, "requested_by", String.class), "requestedBy", 160),
            required(row, "requested_at", Instant.class),
            required(row, "expires_at", Instant.class),
            text(required(row, "task_status", String.class), "taskStatus", 48),
            ApprovalState.valueOf(text(required(row, "approval_state", String.class),
                "approvalState", 32)),
            optional(decision), optional(row.get("decided_by", String.class)),
            Optional.ofNullable(row.get("decided_at", Instant.class)),
            optional(row.get("decision_hash", String.class)).map(value -> hash(value,
                "decisionHash")));
    }

    private Mono<String> trustedActor() {
        return identities.getCurrentTrustedIdentity()
            .map(this::actor).filter(value -> !value.isBlank())
            .switchIfEmpty(Mono.error(new SecurityException(
                "J5_DANGEROUS_APPROVAL_TRUSTED_ACTOR_REQUIRED")));
    }

    private String actor(RequestIdentity identity) {
        return text(identity.userId() != null && !identity.userId().isBlank()
            ? identity.userId() : identity.username(), "actor", 160);
    }

    private static UUID stableId(String namespace, Object... values) {
        StringBuilder canonical = new StringBuilder(namespace);
        for (Object value : values) canonical.append('\0').append(value);
        return UUID.nameUUIDFromBytes(canonical.toString().getBytes(StandardCharsets.UTF_8));
    }

    private static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception error) {
            throw new IllegalStateException("J5_APPROVAL_HASHING_FAILED", error);
        }
    }

    private static <T> T required(io.r2dbc.spi.Row row, String name, Class<T> type) {
        return Objects.requireNonNull(row.get(name, type), name);
    }

    private static Optional<String> optional(String value) {
        return value == null || value.isBlank() ? Optional.empty() : Optional.of(value.strip());
    }

    private static String hash(String value, String field) {
        String result = value == null ? "" : value.strip();
        if (!result.matches("[0-9a-f]{64}")) {
            throw new SecurityException("J5_APPROVAL_" + field.toUpperCase() + "_INVALID");
        }
        return result;
    }

    private static String text(String value, String field, int maximum) {
        String result = Objects.requireNonNull(value, field).strip();
        if (result.isEmpty() || result.length() > maximum || result.indexOf('\0') >= 0) {
            throw new IllegalArgumentException("J5_APPROVAL_" + field.toUpperCase() + "_INVALID");
        }
        return result;
    }

    public enum ApprovalState { PENDING, APPROVED, REJECTED, EXPIRED }

    public record RegisterCommand(
        UUID pauseId,
        UUID approvalId,
        UUID workspaceId,
        UUID workspaceRunId,
        UUID stepId,
        SecurityJourneySnapshot snapshot,
        String idempotencyKey
    ) {
        public RegisterCommand {
            Objects.requireNonNull(pauseId, "pauseId");
            Objects.requireNonNull(approvalId, "approvalId");
            Objects.requireNonNull(workspaceId, "workspaceId");
            Objects.requireNonNull(workspaceRunId, "workspaceRunId");
            Objects.requireNonNull(stepId, "stepId");
            snapshot = Objects.requireNonNull(snapshot, "snapshot");
            idempotencyKey = text(idempotencyKey, "idempotencyKey", 200);
            if (snapshot.stage() != JourneyStage.PLANNED
                || snapshot.plan().dangerousScenarioIds().isEmpty()) {
                throw new IllegalArgumentException("J5_DANGEROUS_APPROVAL_NOT_APPLICABLE");
            }
        }
    }

    public record Registration(
        UUID pauseId, UUID approvalId, UUID assistantRunId, UUID taskId,
        String targetHash, String requestedBy, Instant requestedAt,
        Instant expiresAt, boolean createdNew
    ) { }

    public record WaitCommand(UUID pauseId, UUID taskId, String workerId, long fencingToken) {
        public WaitCommand {
            Objects.requireNonNull(pauseId, "pauseId");
            Objects.requireNonNull(taskId, "taskId");
            workerId = text(workerId, "workerId", 160);
            if (fencingToken < 1) throw new IllegalArgumentException("J5_FENCING_TOKEN_INVALID");
        }
    }

    public record WaitResult(String taskStatus, ApprovalState state, String targetHash) { }

    public record DecisionCommand(
        UUID pauseId, UUID approvalId, ApprovalDecision decision,
        String reason, String idempotencyKey
    ) {
        public DecisionCommand {
            Objects.requireNonNull(pauseId, "pauseId");
            Objects.requireNonNull(approvalId, "approvalId");
            Objects.requireNonNull(decision, "decision");
            reason = text(reason, "reason", 4_000);
            idempotencyKey = text(idempotencyKey, "idempotencyKey", 200);
        }
    }

    public record StoredClaim(
        UUID approvalId, String snapshotHash, String scopeHash, String planHash,
        String environmentHash, String dangerousScenarioSetHash, String actorId,
        ApprovalDecision decision, Instant decidedAt, String decisionHash
    ) { }

    public record PauseView(
        UUID pauseId, UUID approvalId, UUID workspaceId, UUID workspaceRunId,
        UUID assistantRunId, UUID stepId, UUID taskId, UUID journeyId,
        String snapshotHash, String scopeHash, String planHash, String environmentHash,
        String dangerousScenarioSetHash, String targetHash, String requestedBy,
        Instant requestedAt, Instant expiresAt, String taskStatus,
        ApprovalState approvalState, Optional<String> decision,
        Optional<String> decidedBy, Optional<Instant> decidedAt,
        Optional<String> decisionHash
    ) { }
}
