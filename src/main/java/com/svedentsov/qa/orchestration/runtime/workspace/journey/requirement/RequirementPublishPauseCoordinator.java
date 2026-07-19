package com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement;

import com.svedentsov.qa.shared.security.RequestIdentity;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import io.r2dbc.spi.Row;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement.RequirementJourneyContracts.Scope;
import static com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement.RequirementJourneyContracts.ServerApprovalClaim;

/** Durable review-to-publication pause and independently authorized resume boundary. */
@Component
public final class RequirementPublishPauseCoordinator {

    public static final String FLOW_ID = "j1.requirement-publish";

    private final DatabaseClient databaseClient;
    private final RequirementChangeSetApprovalWorkflow approvalWorkflow;
    private final SecurityContextAccessor securityContextAccessor;

    public RequirementPublishPauseCoordinator(
            DatabaseClient databaseClient,
            RequirementChangeSetApprovalWorkflow approvalWorkflow,
            SecurityContextAccessor securityContextAccessor
    ) {
        this.databaseClient = Objects.requireNonNull(databaseClient, "databaseClient");
        this.approvalWorkflow = Objects.requireNonNull(approvalWorkflow, "approvalWorkflow");
        this.securityContextAccessor = Objects.requireNonNull(
                securityContextAccessor, "securityContextAccessor");
    }

    public Mono<Registration> register(RegistrationCommand command) {
        RegistrationCommand value = Objects.requireNonNull(command, "command");
        return databaseClient.sql("""
                        SELECT * FROM register_requirement_publish_pause(
                            :workspaceId, :runId, :reviewStepId, :journeyId,
                            :changeSetId, :changeSetHash, :tenantId, :projectId, :sessionId
                        )
                        """)
                .bind("workspaceId", value.workspaceId())
                .bind("runId", value.runId())
                .bind("reviewStepId", value.reviewStepId())
                .bind("journeyId", value.journeyId())
                .bind("changeSetId", value.changeSetId())
                .bind("changeSetHash", value.changeSetHash())
                .bind("tenantId", value.scope().tenantId())
                .bind("projectId", value.scope().projectId())
                .bind("sessionId", value.scope().sessionId())
                .map((row, metadata) -> new Registration(
                        required(row, "pause_id", UUID.class),
                        required(row, "publication_id", UUID.class),
                        required(row, "publish_step_id", UUID.class),
                        required(row, "publish_task_id", UUID.class),
                        required(row, "approval_id", UUID.class),
                        required(row, "approval_expires_at", Instant.class)))
                .one()
                .switchIfEmpty(Mono.error(new IllegalStateException(
                        "J1_PUBLISH_PAUSE_NOT_REGISTERED")));
    }

    public Mono<PauseView> find(UUID pauseId) {
        if (pauseId == null) {
            return Mono.empty();
        }
        return databaseClient.sql("""
                        SELECT pause.pause_id, pause.workspace_id, pause.run_id,
                               pause.review_step_id, pause.publish_step_id,
                               pause.publish_task_id, pause.journey_id,
                               pause.change_set_id, pause.change_set_hash,
                               pause.tenant_id, pause.project_id, pause.session_id,
                               pause.publication_id,
                               request.approval_id, request.requested_by,
                               request.requested_at, request.expires_at,
                               decision.decision, decision.decided_by,
                               decision.decided_at, decision.decision_hash,
                               resume.resume_id,
                               CASE
                                 WHEN request.approval_id IS NULL THEN 'MISSING'
                                 WHEN decision.decision = 'APPROVED'
                                      AND request.expires_at > clock_timestamp() THEN 'APPROVED'
                                 WHEN decision.decision = 'REJECTED' THEN 'REJECTED'
                                 WHEN request.expires_at <= clock_timestamp() THEN 'EXPIRED'
                                 ELSE 'PENDING'
                               END AS approval_state,
                               clock_timestamp() AS database_now
                        FROM agent_requirement_publish_pauses pause
                        JOIN LATERAL (
                            SELECT approval.*
                            FROM agent_requirement_publish_pause_approvals link
                            JOIN agent_requirement_change_set_approval_requests approval
                              ON approval.approval_id = link.approval_id
                            WHERE link.pause_id = pause.pause_id
                            ORDER BY link.sequence_no DESC LIMIT 1
                        ) request ON TRUE
                        LEFT JOIN agent_requirement_change_set_approval_decisions decision
                          ON decision.approval_id = request.approval_id
                        LEFT JOIN agent_requirement_publish_resume_events resume
                          ON resume.pause_id = pause.pause_id
                        WHERE pause.pause_id = :pauseId
                          AND (request.approval_id IS NULL OR request.request_hash =
                              requirement_change_set_approval_request_hash(
                                request.approval_id, request.workspace_id, request.journey_id,
                                request.change_set_id, request.change_set_hash,
                                request.tenant_id, request.project_id, request.session_id,
                                request.requested_by, request.idempotency_key,
                                request.requested_at, request.expires_at
                              ))
                          AND (decision.decision_id IS NULL OR decision.decision_hash =
                              requirement_change_set_approval_decision_hash(
                                decision.decision_id, decision.approval_id,
                                request.request_hash, decision.decision,
                                decision.decided_by, decision.reason_hash,
                                decision.idempotency_key, decision.decided_at
                              ))
                        """)
                .bind("pauseId", pauseId)
                .map((row, metadata) -> view(row))
                .one();
    }

    /**
     * Resolves the J1 publication pause attached to one exact QA-assistant run.
     * The lookup deliberately joins the immutable J8 binding and every scope
     * coordinate before the full, hash-checked pause read is returned.
     */
    public Mono<PauseView> findByAssistantRun(
            UUID assistantRunId,
            UUID workspaceId,
            Scope scope
    ) {
        if (assistantRunId == null || workspaceId == null || scope == null) {
            return Mono.empty();
        }
        return databaseClient.sql("""
                        SELECT pause.pause_id
                        FROM agent_requirement_publish_pauses pause
                        JOIN agent_qa_assistant_run_bindings binding
                          ON binding.workspace_run_id = pause.run_id
                        WHERE binding.assistant_run_id = :assistantRunId
                          AND binding.workspace_id = :workspaceId
                          AND binding.tenant_id = :tenantId
                          AND binding.project_id = :projectId
                          AND binding.session_id = :sessionId
                          AND pause.workspace_id = :workspaceId
                          AND pause.tenant_id = :tenantId
                          AND pause.project_id = :projectId
                          AND pause.session_id = :sessionId
                        """)
                .bind("assistantRunId", assistantRunId)
                .bind("workspaceId", workspaceId)
                .bind("tenantId", scope.tenantId())
                .bind("projectId", scope.projectId())
                .bind("sessionId", scope.sessionId())
                .map((row, metadata) -> required(row, "pause_id", UUID.class))
                .one()
                .flatMap(this::find);
    }

    public Mono<WaitResult> waitForApproval(WaitCommand command) {
        WaitCommand value = Objects.requireNonNull(command, "command");
        return databaseClient.sql("""
                        SELECT * FROM wait_requirement_publish_approval(
                            :pauseId, :taskId, :workerId, :fencingToken,
                            :failureCode, :disposition
                        )
                        """)
                .bind("pauseId", value.pauseId())
                .bind("taskId", value.taskId())
                .bind("workerId", value.workerId())
                .bind("fencingToken", value.fencingToken())
                .bind("failureCode", value.failureCode())
                .bind("disposition", value.disposition())
                .map((row, metadata) -> new WaitResult(
                        required(row, "task_status", String.class),
                        optional(row, "approval_id", UUID.class),
                        required(row, "approval_state", String.class)))
                .one()
                .switchIfEmpty(Mono.error(new IllegalStateException(
                        "J1_PUBLISH_WAIT_TRANSITION_MISSING")));
    }

    public Mono<PauseView> renew(UUID pauseId, String idempotencyKey) {
        UUID exactPauseId = Objects.requireNonNull(pauseId, "pauseId");
        String key = token(idempotencyKey, "idempotencyKey", 160);
        return trustedActor().flatMap(actor -> databaseClient.sql("""
                        SELECT approval_id FROM renew_requirement_publish_pause(
                            :pauseId, :requestedBy, :idempotencyKey
                        )
                        """)
                .bind("pauseId", exactPauseId)
                .bind("requestedBy", actor)
                .bind("idempotencyKey", key)
                .map((row, metadata) -> required(row, "approval_id", UUID.class))
                .one()
                .switchIfEmpty(Mono.error(new IllegalStateException(
                        "J1_PUBLISH_APPROVAL_NOT_RENEWED"))))
                .then(find(exactPauseId))
                .switchIfEmpty(Mono.error(new IllegalStateException(
                        "J1_PUBLISH_PAUSE_NOT_FOUND_AFTER_RENEWAL")));
    }

    public Mono<PauseView> decide(DecisionCommand command) {
        DecisionCommand value = Objects.requireNonNull(command, "command");
        return find(value.pauseId())
                .switchIfEmpty(Mono.error(new IllegalArgumentException(
                        "J1_PUBLISH_PAUSE_NOT_FOUND")))
                .flatMap(view -> {
                    if (!view.approvalId().equals(value.approvalId())) {
                        return Mono.error(new SecurityException(
                                "J1_PUBLISH_APPROVAL_IS_NOT_CURRENT"));
                    }
                    UUID decisionId = stableDecisionId(value);
                    return approvalWorkflow.decide(
                                    new RequirementChangeSetApprovalWorkflow.DecisionCommand(
                                            decisionId,
                                            value.approvalId(),
                                            RequirementChangeSetApprovalWorkflow.Decision.valueOf(
                                                    value.decision().name()),
                                            value.reason(),
                                            value.idempotencyKey()))
                            .then(value.decision() == ApprovalDecision.APPROVED
                                    ? resume(value.pauseId(), value.approvalId()).then()
                                    : Mono.empty())
                            .then(find(value.pauseId()))
                            .switchIfEmpty(Mono.error(new IllegalStateException(
                                    "J1_PUBLISH_PAUSE_NOT_FOUND_AFTER_DECISION")));
                });
    }

    public Mono<ServerApprovalClaim> approvedClaim(UUID pauseId) {
        return find(Objects.requireNonNull(pauseId, "pauseId"))
                .filter(view -> view.approvalState() == ApprovalState.APPROVED)
                .flatMap(view -> approvalWorkflow.approvedClaim(view.approvalId()));
    }

    private Mono<ResumeResult> resume(UUID pauseId, UUID approvalId) {
        return databaseClient.sql("""
                        SELECT * FROM resume_requirement_publish_after_approval(
                            :pauseId, :approvalId
                        )
                        """)
                .bind("pauseId", pauseId)
                .bind("approvalId", approvalId)
                .map((row, metadata) -> new ResumeResult(
                        required(row, "task_status", String.class),
                        Boolean.TRUE.equals(row.get("resumed_new", Boolean.class))))
                .one()
                .switchIfEmpty(Mono.error(new IllegalStateException(
                        "J1_PUBLISH_RESUME_TRANSITION_MISSING")));
    }

    private PauseView view(Row row) {
        return new PauseView(
                required(row, "pause_id", UUID.class),
                required(row, "workspace_id", UUID.class),
                required(row, "run_id", UUID.class),
                required(row, "review_step_id", UUID.class),
                required(row, "publish_step_id", UUID.class),
                required(row, "publish_task_id", UUID.class),
                required(row, "journey_id", UUID.class),
                required(row, "change_set_id", UUID.class),
                required(row, "change_set_hash", String.class),
                new Scope(
                        required(row, "tenant_id", String.class),
                        required(row, "project_id", UUID.class),
                        required(row, "session_id", UUID.class)),
                required(row, "publication_id", UUID.class),
                required(row, "approval_id", UUID.class),
                required(row, "requested_by", String.class),
                required(row, "requested_at", Instant.class),
                required(row, "expires_at", Instant.class),
                ApprovalState.valueOf(required(row, "approval_state", String.class)),
                optional(row, "decided_by", String.class),
                optional(row, "decided_at", Instant.class),
                optional(row, "decision_hash", String.class),
                optional(row, "resume_id", UUID.class),
                required(row, "database_now", Instant.class));
    }

    private Mono<String> trustedActor() {
        return securityContextAccessor.getCurrentTrustedIdentity()
                .map(this::actor)
                .filter(value -> !value.isBlank())
                .switchIfEmpty(Mono.error(new SecurityException(
                        "J1_CHANGE_SET_APPROVAL_TRUSTED_ACTOR_REQUIRED")));
    }

    private String actor(RequestIdentity identity) {
        if (identity.userId() != null && !identity.userId().isBlank()) {
            return identity.userId().trim();
        }
        return identity.username() == null ? "" : identity.username().trim();
    }

    private UUID stableDecisionId(DecisionCommand command) {
        String canonical = "j1-publish-decision-v1\n"
                + command.pauseId() + '\n' + command.approvalId() + '\n'
                + command.decision() + '\n' + command.idempotencyKey();
        return UUID.nameUUIDFromBytes(canonical.getBytes(StandardCharsets.UTF_8));
    }

    private static <T> T required(Row row, String column, Class<T> type) {
        T value = row.get(column, type);
        if (value == null) {
            throw new IllegalStateException("J1_PUBLISH_PAUSE_VALUE_MISSING:" + column);
        }
        return value;
    }

    private static <T> Optional<T> optional(Row row, String column, Class<T> type) {
        return Optional.ofNullable(row.get(column, type));
    }

    private static String hash(String value, String field) {
        String result = token(value, field, 64).toLowerCase(java.util.Locale.ROOT);
        if (!result.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException(field + " must be a SHA-256 hash");
        }
        return result;
    }

    private static String token(String value, String field, int maxLength) {
        String result = Objects.requireNonNull(value, field).trim();
        if (result.isEmpty() || result.length() > maxLength) {
            throw new IllegalArgumentException(field + " is empty or too long");
        }
        return result;
    }

    public enum ApprovalState {
        MISSING,
        PENDING,
        APPROVED,
        REJECTED,
        EXPIRED
    }

    public enum ApprovalDecision {
        APPROVED,
        REJECTED
    }

    public record RegistrationCommand(
            UUID workspaceId,
            UUID runId,
            UUID reviewStepId,
            UUID journeyId,
            UUID changeSetId,
            String changeSetHash,
            Scope scope
    ) {
        public RegistrationCommand {
            Objects.requireNonNull(workspaceId, "workspaceId");
            Objects.requireNonNull(runId, "runId");
            Objects.requireNonNull(reviewStepId, "reviewStepId");
            Objects.requireNonNull(journeyId, "journeyId");
            Objects.requireNonNull(changeSetId, "changeSetId");
            changeSetHash = hash(changeSetHash, "changeSetHash");
            Objects.requireNonNull(scope, "scope");
        }
    }

    public record Registration(
            UUID pauseId,
            UUID publicationId,
            UUID publishStepId,
            UUID publishTaskId,
            UUID approvalId,
            Instant approvalExpiresAt
    ) {
        public Registration {
            Objects.requireNonNull(pauseId, "pauseId");
            Objects.requireNonNull(publicationId, "publicationId");
            Objects.requireNonNull(publishStepId, "publishStepId");
            Objects.requireNonNull(publishTaskId, "publishTaskId");
            Objects.requireNonNull(approvalId, "approvalId");
            Objects.requireNonNull(approvalExpiresAt, "approvalExpiresAt");
        }
    }

    public record WaitCommand(
            UUID pauseId,
            UUID taskId,
            String workerId,
            long fencingToken,
            String failureCode,
            String disposition
    ) {
        public WaitCommand {
            Objects.requireNonNull(pauseId, "pauseId");
            Objects.requireNonNull(taskId, "taskId");
            workerId = token(workerId, "workerId", 160);
            failureCode = token(failureCode, "failureCode", 160);
            if (!failureCode.matches("[A-Z0-9][A-Z0-9_:-]{0,159}")) {
                throw new IllegalArgumentException("failureCode is invalid");
            }
            if (!"BLOCKED".equals(disposition) && !"NOT_EVALUATED".equals(disposition)) {
                throw new IllegalArgumentException("disposition is not approval-wait compatible");
            }
        }
    }

    public record WaitResult(
            String taskStatus,
            Optional<UUID> approvalId,
            String approvalState
    ) {
        public WaitResult {
            taskStatus = token(taskStatus, "taskStatus", 40);
            approvalId = approvalId == null ? Optional.empty() : approvalId;
            approvalState = token(approvalState, "approvalState", 40);
        }
    }

    public record DecisionCommand(
            UUID pauseId,
            UUID approvalId,
            ApprovalDecision decision,
            String reason,
            String idempotencyKey
    ) {
        public DecisionCommand {
            Objects.requireNonNull(pauseId, "pauseId");
            Objects.requireNonNull(approvalId, "approvalId");
            Objects.requireNonNull(decision, "decision");
            reason = token(reason, "reason", 4_000);
            idempotencyKey = token(idempotencyKey, "idempotencyKey", 160);
        }
    }

    public record PauseView(
            UUID pauseId,
            UUID workspaceId,
            UUID runId,
            UUID reviewStepId,
            UUID publishStepId,
            UUID publishTaskId,
            UUID journeyId,
            UUID changeSetId,
            String changeSetHash,
            Scope scope,
            UUID publicationId,
            UUID approvalId,
            String requestedBy,
            Instant requestedAt,
            Instant expiresAt,
            ApprovalState approvalState,
            Optional<String> decidedBy,
            Optional<Instant> decidedAt,
            Optional<String> decisionHash,
            Optional<UUID> resumeId,
            Instant databaseNow
    ) {
        public PauseView {
            Objects.requireNonNull(pauseId, "pauseId");
            Objects.requireNonNull(workspaceId, "workspaceId");
            Objects.requireNonNull(runId, "runId");
            Objects.requireNonNull(reviewStepId, "reviewStepId");
            Objects.requireNonNull(publishStepId, "publishStepId");
            Objects.requireNonNull(publishTaskId, "publishTaskId");
            Objects.requireNonNull(journeyId, "journeyId");
            Objects.requireNonNull(changeSetId, "changeSetId");
            changeSetHash = hash(changeSetHash, "changeSetHash");
            Objects.requireNonNull(scope, "scope");
            Objects.requireNonNull(publicationId, "publicationId");
            Objects.requireNonNull(approvalId, "approvalId");
            requestedBy = token(requestedBy, "requestedBy", 160);
            Objects.requireNonNull(requestedAt, "requestedAt");
            Objects.requireNonNull(expiresAt, "expiresAt");
            Objects.requireNonNull(approvalState, "approvalState");
            decidedBy = decidedBy == null ? Optional.empty() : decidedBy;
            decidedAt = decidedAt == null ? Optional.empty() : decidedAt;
            decisionHash = decisionHash == null ? Optional.empty() : decisionHash;
            resumeId = resumeId == null ? Optional.empty() : resumeId;
            Objects.requireNonNull(databaseNow, "databaseNow");
        }
    }

    private record ResumeResult(String taskStatus, boolean resumedNew) {
    }
}
