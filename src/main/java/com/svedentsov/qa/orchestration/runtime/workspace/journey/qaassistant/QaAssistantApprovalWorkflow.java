package com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant;

import com.svedentsov.qa.shared.security.RequestIdentity;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import io.r2dbc.spi.Row;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.QaAssistantContracts.*;

/** Серверный запрос и независимое решение для опасного запуска J8. */
@Component
public final class QaAssistantApprovalWorkflow implements QaAssistantApprovalVerifier {

    private final DatabaseClient databaseClient;
    private final SecurityContextAccessor securityContextAccessor;

    public QaAssistantApprovalWorkflow(
            DatabaseClient databaseClient,
            SecurityContextAccessor securityContextAccessor
    ) {
        this.databaseClient = Objects.requireNonNull(databaseClient, "databaseClient");
        this.securityContextAccessor = Objects.requireNonNull(
                securityContextAccessor, "securityContextAccessor");
    }

    public Mono<ApprovalView> request(ApprovalRequestCommand command) {
        ApprovalRequestCommand value = Objects.requireNonNull(command, "command");
        return trustedActor().flatMap(actor -> databaseClient.sql("""
                        SELECT * FROM append_qa_assistant_approval_request(
                            :approvalId, :workspaceId, :tenantId, :projectId,
                            :sessionId, :scopeHash, :planHash, :requestedBy,
                            :idempotencyKey
                        )
                        """)
                .bind("approvalId", value.approvalId())
                .bind("workspaceId", value.scope().workspaceId())
                .bind("tenantId", value.scope().tenantId())
                .bind("projectId", value.scope().projectId())
                .bind("sessionId", value.scope().sessionId())
                .bind("scopeHash", value.scope().scopeHash())
                .bind("planHash", value.planHash())
                .bind("requestedBy", actor)
                .bind("idempotencyKey", value.idempotencyKey())
                .map((row, metadata) -> requestRow(row))
                .one()
                .switchIfEmpty(Mono.error(new IllegalStateException(
                        "QA_ASSISTANT_APPROVAL_REQUEST_NOT_STORED")))
                .flatMap(stored -> requireRequest(value, actor, stored)
                        ? load(stored.approvalId())
                        : Mono.error(new IllegalStateException(
                                "QA_ASSISTANT_APPROVAL_REQUEST_REPLAY_MISMATCH"))));
    }

    public Mono<ApprovalView> decide(ApprovalDecisionCommand command) {
        ApprovalDecisionCommand value = Objects.requireNonNull(command, "command");
        return trustedActor().flatMap(actor -> load(value.approvalId())
                .flatMap(current -> {
                    if (!current.scope().equals(value.scope())
                            || !current.planHash().equals(value.planHash())) {
                        return Mono.error(new SecurityException(
                                "QA_ASSISTANT_APPROVAL_SCOPE_MISMATCH"));
                    }
                    String reasonHash = QaAssistantHashing.derivedHash(
                            "qa-assistant-approval-reason-v1", List.of(value.reason()));
                    return databaseClient.sql("""
                                    SELECT * FROM decide_qa_assistant_approval(
                                        :decisionId, :approvalId, :decision,
                                        :decidedBy, :reasonHash, :idempotencyKey
                                    )
                                    """)
                            .bind("decisionId", value.decisionId())
                            .bind("approvalId", value.approvalId())
                            .bind("decision", value.decision().name())
                            .bind("decidedBy", actor)
                            .bind("reasonHash", reasonHash)
                            .bind("idempotencyKey", value.idempotencyKey())
                            .map((row, metadata) -> required(
                                    row, "decision_hash", String.class))
                            .one()
                            .switchIfEmpty(Mono.error(new IllegalStateException(
                                    "QA_ASSISTANT_APPROVAL_DECISION_NOT_STORED")))
                            .then(load(value.approvalId()));
                }));
    }

    public Mono<ApprovalView> find(UUID approvalId) {
        return load(Objects.requireNonNull(approvalId, "approvalId"));
    }

    @Override
    public Mono<VerifiedRunApproval> verify(
            AssistantScope scope,
            AssistantPlan plan,
            DangerousRunApprovalClaim claim
    ) {
        AssistantScope exactScope = Objects.requireNonNull(scope, "scope");
        AssistantPlan exactPlan = Objects.requireNonNull(plan, "plan");
        DangerousRunApprovalClaim exactClaim = Objects.requireNonNull(claim, "claim");
        return load(exactClaim.approvalId())
                .filter(view -> view.status() == ApprovalStatus.APPROVED
                        && exactPlan.risk() == ActionRisk.DANGEROUS
                        && exactPlan.status() == PlanStatus.READY
                        && exactPlan.scopeHash().equals(exactScope.scopeHash())
                        && view.scope().equals(exactScope)
                        && view.planHash().equals(exactPlan.planHash())
                        && view.serverReceiptRef().equals(exactClaim.serverReceiptRef())
                        && view.decisionId().isPresent()
                        && view.decidedBy().isPresent()
                        && view.decidedAt().isPresent()
                        && view.databaseNow().isBefore(view.expiresAt()))
                .map(view -> {
                    Instant approvedAt = view.decidedAt().orElseThrow();
                    EvidenceRef evidence = new EvidenceRef(
                            view.decisionId().orElseThrow(), exactScope.scopeHash(),
                            EvidenceKind.APPROVAL, exactPlan.planHash(),
                            EvidenceIntegrity.VERIFIED, "qa-assistant-approval",
                            view.approvalId().toString(), approvedAt
                    );
                    VerifiedRunApproval draft = new VerifiedRunApproval(
                            view.approvalId(), exactScope.scopeHash(), exactPlan.planHash(),
                            view.decidedBy().orElseThrow(), evidence, approvedAt, NO_HASH
                    );
                    return new VerifiedRunApproval(
                            draft.approvalId(), draft.scopeHash(), draft.planHash(),
                            draft.actorId(), draft.evidence(), draft.approvedAt(),
                            QaAssistantHashing.approvalHash(draft)
                    );
                });
    }

    private Mono<ApprovalView> load(UUID approvalId) {
        return databaseClient.sql("""
                SELECT request.approval_id, request.workspace_id, request.tenant_id,
                       request.project_id, request.session_id, request.scope_hash,
                       request.plan_hash, request.requested_by, request.idempotency_key,
                       request.requested_at, request.expires_at, request.request_hash,
                       decision.decision_id, decision.decision, decision.decided_by,
                       decision.decided_at, decision.decision_hash,
                       clock_timestamp() AS database_now
                FROM agent_qa_assistant_approval_requests request
                LEFT JOIN agent_qa_assistant_approval_decisions decision
                  ON decision.approval_id = request.approval_id
                WHERE request.approval_id = :approvalId
                  AND request.request_hash = qa_assistant_approval_request_hash(
                      request.approval_id, request.workspace_id, request.tenant_id,
                      request.project_id, request.session_id, request.scope_hash,
                      request.plan_hash, request.requested_by,
                      request.idempotency_key, request.requested_at,
                      request.expires_at
                  )
                  AND (decision.decision_id IS NULL OR (
                      decision.decided_by <> request.requested_by
                      AND decision.decided_at >= request.requested_at
                      AND decision.decided_at < request.expires_at
                      AND decision.decision_hash = qa_assistant_approval_decision_hash(
                          decision.decision_id, decision.approval_id,
                          request.request_hash, decision.decision,
                          decision.decided_by, decision.reason_hash,
                          decision.idempotency_key, decision.decided_at
                      )))
                """)
                .bind("approvalId", approvalId)
                .map((row, metadata) -> view(row))
                .one()
                .switchIfEmpty(Mono.error(new IllegalStateException(
                        "QA_ASSISTANT_APPROVAL_NOT_FOUND")));
    }

    private ApprovalRequestRow requestRow(Row row) {
        return new ApprovalRequestRow(
                required(row, "approval_id", UUID.class),
                required(row, "workspace_id", UUID.class),
                required(row, "tenant_id", String.class),
                required(row, "project_id", UUID.class),
                required(row, "session_id", UUID.class),
                required(row, "scope_hash", String.class),
                required(row, "plan_hash", String.class),
                required(row, "requested_by", String.class),
                required(row, "idempotency_key", String.class)
        );
    }

    private ApprovalView view(Row row) {
        AssistantScope scope = new AssistantScope(
                required(row, "tenant_id", String.class),
                required(row, "project_id", UUID.class),
                required(row, "session_id", UUID.class),
                required(row, "workspace_id", UUID.class)
        );
        String storedScopeHash = required(row, "scope_hash", String.class);
        if (!storedScopeHash.equals(scope.scopeHash())) {
            throw new IllegalStateException("QA_ASSISTANT_APPROVAL_SCOPE_HASH_INVALID");
        }
        String rawDecision = row.get("decision", String.class);
        ApprovalStatus status = rawDecision == null
                ? ApprovalStatus.PENDING
                : ApprovalStatus.valueOf(rawDecision);
        return new ApprovalView(
                required(row, "approval_id", UUID.class), scope,
                required(row, "plan_hash", String.class),
                required(row, "requested_by", String.class),
                required(row, "requested_at", Instant.class),
                required(row, "expires_at", Instant.class), status,
                Optional.ofNullable(row.get("decision_id", UUID.class)),
                Optional.ofNullable(row.get("decided_by", String.class)),
                Optional.ofNullable(row.get("decided_at", Instant.class)),
                Objects.requireNonNullElse(row.get("decision_hash", String.class), ""),
                required(row, "database_now", Instant.class)
        );
    }

    private boolean requireRequest(
            ApprovalRequestCommand command,
            String actor,
            ApprovalRequestRow stored
    ) {
        return stored.approvalId().equals(command.approvalId())
                && stored.workspaceId().equals(command.scope().workspaceId())
                && stored.tenantId().equals(command.scope().tenantId())
                && stored.projectId().equals(command.scope().projectId())
                && stored.sessionId().equals(command.scope().sessionId())
                && stored.scopeHash().equals(command.scope().scopeHash())
                && stored.planHash().equals(command.planHash())
                && stored.requestedBy().equals(actor)
                && stored.idempotencyKey().equals(command.idempotencyKey());
    }

    private Mono<String> trustedActor() {
        return securityContextAccessor.getCurrentTrustedIdentity()
                .map(this::actor)
                .filter(value -> !value.isBlank())
                .switchIfEmpty(Mono.error(new SecurityException(
                        "QA_ASSISTANT_TRUSTED_ACTOR_REQUIRED")));
    }

    private String actor(RequestIdentity identity) {
        if (identity.userId() != null && !identity.userId().isBlank()) {
            return identity.userId().trim();
        }
        return identity.username() == null ? "" : identity.username().trim();
    }

    private static <T> T required(Row row, String column, Class<T> type) {
        T value = row.get(column, type);
        if (value == null) {
            throw new IllegalStateException("QA_ASSISTANT_DATABASE_VALUE_MISSING:" + column);
        }
        return value;
    }

    public enum ApprovalStatus {
        PENDING,
        APPROVED,
        REJECTED
    }

    public enum ApprovalDecision {
        APPROVED,
        REJECTED
    }

    public record ApprovalRequestCommand(
            UUID approvalId,
            AssistantScope scope,
            String planHash,
            String idempotencyKey
    ) {
        public ApprovalRequestCommand {
            Objects.requireNonNull(approvalId, "approvalId");
            Objects.requireNonNull(scope, "scope");
            planHash = requireHash(planHash, "planHash");
            idempotencyKey = requireText(idempotencyKey, "idempotencyKey", 160);
        }
    }

    public record ApprovalDecisionCommand(
            UUID decisionId,
            UUID approvalId,
            AssistantScope scope,
            String planHash,
            ApprovalDecision decision,
            String reason,
            String idempotencyKey
    ) {
        public ApprovalDecisionCommand {
            Objects.requireNonNull(decisionId, "decisionId");
            Objects.requireNonNull(approvalId, "approvalId");
            Objects.requireNonNull(scope, "scope");
            planHash = requireHash(planHash, "planHash");
            Objects.requireNonNull(decision, "decision");
            reason = requireText(reason, "reason", 2_000);
            idempotencyKey = requireText(idempotencyKey, "idempotencyKey", 160);
        }
    }

    public record ApprovalView(
            UUID approvalId,
            AssistantScope scope,
            String planHash,
            String requestedBy,
            Instant requestedAt,
            Instant expiresAt,
            ApprovalStatus status,
            Optional<UUID> decisionId,
            Optional<String> decidedBy,
            Optional<Instant> decidedAt,
            String serverReceiptRef,
            Instant databaseNow
    ) { }

    private record ApprovalRequestRow(
            UUID approvalId,
            UUID workspaceId,
            String tenantId,
            UUID projectId,
            UUID sessionId,
            String scopeHash,
            String planHash,
            String requestedBy,
            String idempotencyKey
    ) { }

    private static String requireHash(String value, String name) {
        String text = value == null ? "" : value.trim();
        if (!text.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException(name + " должен быть SHA-256");
        }
        return text;
    }

    private static String requireText(String value, String name, int max) {
        String text = value == null ? "" : value.trim();
        if (text.isEmpty() || text.length() > max) {
            throw new IllegalArgumentException(name + " обязателен и должен быть короче " + max);
        }
        return text;
    }
}
