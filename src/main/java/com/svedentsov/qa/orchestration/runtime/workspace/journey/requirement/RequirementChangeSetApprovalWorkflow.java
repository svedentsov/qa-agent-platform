package com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement;

import com.svedentsov.qa.shared.security.RequestIdentity;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import io.r2dbc.spi.Row;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement.RequirementJourneyContracts.*;

/** Independent post-generation approval bound to one exact J1 change set. */
@Component
final class RequirementChangeSetApprovalWorkflow
        implements RequirementPublicationApprovalVerifier {

    static final String AUTHORITY_ID = "j1-change-set-approval-v1";
    static final String VERIFIER_ID = "postgres-j1-change-set-approval-v1";

    private final DatabaseClient databaseClient;
    private final SecurityContextAccessor securityContextAccessor;

    RequirementChangeSetApprovalWorkflow(
            DatabaseClient databaseClient,
            SecurityContextAccessor securityContextAccessor
    ) {
        this.databaseClient = Objects.requireNonNull(databaseClient, "databaseClient");
        this.securityContextAccessor = Objects.requireNonNull(
                securityContextAccessor, "securityContextAccessor");
    }

    Mono<ApprovalView> request(RequestCommand command) {
        RequestCommand value = Objects.requireNonNull(command, "command");
        return trustedActor().flatMap(actor -> databaseClient.sql("""
                        SELECT * FROM append_requirement_change_set_approval_request(
                            :approvalId, :workspaceId, :journeyId, :changeSetId,
                            :changeSetHash, :tenantId, :projectId, :sessionId,
                            :requestedBy, :idempotencyKey
                        )
                        """)
                .bind("approvalId", value.approvalId())
                .bind("workspaceId", value.workspaceId())
                .bind("journeyId", value.journeyId())
                .bind("changeSetId", value.changeSetId())
                .bind("changeSetHash", value.changeSetHash())
                .bind("tenantId", value.scope().tenantId())
                .bind("projectId", value.scope().projectId())
                .bind("sessionId", value.scope().sessionId())
                .bind("requestedBy", actor)
                .bind("idempotencyKey", value.idempotencyKey())
                .map((row, metadata) -> required(row, "approval_id", UUID.class))
                .one()
                .switchIfEmpty(Mono.error(new IllegalStateException(
                        "J1_CHANGE_SET_APPROVAL_REQUEST_NOT_APPENDED")))
                .then(load(value.approvalId()))
                .flatMap(stored -> stored.matches(value, actor)
                        ? Mono.just(stored)
                        : Mono.error(new IllegalStateException(
                                "J1_CHANGE_SET_APPROVAL_REQUEST_REPLAY_MISMATCH"))));
    }

    Mono<ApprovalView> decide(DecisionCommand command) {
        DecisionCommand value = Objects.requireNonNull(command, "command");
        return trustedActor().flatMap(actor -> databaseClient.sql("""
                        SELECT * FROM decide_requirement_change_set_approval(
                            :decisionId, :approvalId, :decision, :decidedBy,
                            :reasonHash, :idempotencyKey
                        )
                        """)
                .bind("decisionId", value.decisionId())
                .bind("approvalId", value.approvalId())
                .bind("decision", value.decision().name())
                .bind("decidedBy", actor)
                .bind("reasonHash", reasonHash(value.reason()))
                .bind("idempotencyKey", value.idempotencyKey())
                .map((row, metadata) -> required(row, "decision_id", UUID.class))
                .one()
                .switchIfEmpty(Mono.error(new IllegalStateException(
                        "J1_CHANGE_SET_APPROVAL_DECISION_NOT_APPENDED")))
                .then(load(value.approvalId()))
                .flatMap(stored -> stored.decisionId().filter(value.decisionId()::equals).isPresent()
                        && stored.decision() == value.decision()
                        && stored.decidedBy().filter(actor::equals).isPresent()
                        ? Mono.just(stored)
                        : Mono.error(new IllegalStateException(
                                "J1_CHANGE_SET_APPROVAL_DECISION_REPLAY_MISMATCH"))));
    }

    Mono<ServerApprovalClaim> approvedClaim(UUID approvalId) {
        return load(Objects.requireNonNull(approvalId, "approvalId"))
                .filter(ApprovalView::approvedAndCurrent)
                .map(ApprovalView::claim);
    }

    @Override
    public Mono<VerifiedServerApproval> verify(ServerApprovalClaim claim) {
        ServerApprovalClaim value = Objects.requireNonNull(claim, "claim");
        return load(value.approvalId())
                .filter(ApprovalView::approvedAndCurrent)
                .filter(view -> view.claim().equals(value))
                .map(view -> new VerifiedServerApproval(
                        value, VERIFIER_ID, view.decisionHash(), view.databaseNow()));
    }

    private Mono<ApprovalView> load(UUID approvalId) {
        return databaseClient.sql("""
                SELECT request.approval_id, request.workspace_id, request.journey_id,
                       request.change_set_id, request.change_set_hash,
                       request.tenant_id, request.project_id, request.session_id,
                       request.requested_by, request.idempotency_key,
                       request.requested_at, request.expires_at, request.request_hash,
                       decision.decision_id, decision.decision, decision.decided_by,
                       decision.decided_at, decision.decision_hash,
                       clock_timestamp() AS database_now
                FROM agent_requirement_change_set_approval_requests request
                LEFT JOIN agent_requirement_change_set_approval_decisions decision
                  ON decision.approval_id = request.approval_id
                WHERE request.approval_id = :approvalId
                  AND request.request_hash = requirement_change_set_approval_request_hash(
                      request.approval_id, request.workspace_id, request.journey_id,
                      request.change_set_id, request.change_set_hash,
                      request.tenant_id, request.project_id, request.session_id,
                      request.requested_by, request.idempotency_key,
                      request.requested_at, request.expires_at
                  )
                  AND (decision.decision_id IS NULL OR
                      decision.decision_hash = requirement_change_set_approval_decision_hash(
                          decision.decision_id, decision.approval_id, request.request_hash,
                          decision.decision, decision.decided_by, decision.reason_hash,
                          decision.idempotency_key, decision.decided_at
                      ))
                """)
                .bind("approvalId", approvalId)
                .map((row, metadata) -> view(row))
                .one()
                .switchIfEmpty(Mono.error(new IllegalStateException(
                        "J1_CHANGE_SET_APPROVAL_NOT_FOUND")));
    }

    private ApprovalView view(Row row) {
        String rawDecision = row.get("decision", String.class);
        return new ApprovalView(
                required(row, "approval_id", UUID.class),
                required(row, "workspace_id", UUID.class),
                required(row, "journey_id", UUID.class),
                required(row, "change_set_id", UUID.class),
                required(row, "change_set_hash", String.class),
                new Scope(
                        required(row, "tenant_id", String.class),
                        required(row, "project_id", UUID.class),
                        required(row, "session_id", UUID.class)),
                required(row, "requested_by", String.class),
                required(row, "idempotency_key", String.class),
                required(row, "requested_at", Instant.class),
                required(row, "expires_at", Instant.class),
                Optional.ofNullable(row.get("decision_id", UUID.class)),
                rawDecision == null ? null : Decision.valueOf(rawDecision),
                Optional.ofNullable(row.get("decided_by", String.class)),
                Optional.ofNullable(row.get("decided_at", Instant.class)),
                Objects.requireNonNullElse(row.get("decision_hash", String.class), ""),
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

    private String reasonHash(String reason) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(("j1-change-set-approval-reason-v1\n" + reason)
                            .getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException("SHA-256 is unavailable", error);
        }
    }

    private static <T> T required(Row row, String column, Class<T> type) {
        T value = row.get(column, type);
        if (value == null) {
            throw new IllegalStateException("J1_APPROVAL_DATABASE_VALUE_MISSING:" + column);
        }
        return value;
    }

    enum Decision {
        APPROVED,
        REJECTED
    }

    record RequestCommand(
            UUID approvalId,
            UUID workspaceId,
            UUID journeyId,
            UUID changeSetId,
            String changeSetHash,
            Scope scope,
            String idempotencyKey
    ) {
        RequestCommand {
            Objects.requireNonNull(approvalId, "approvalId");
            Objects.requireNonNull(workspaceId, "workspaceId");
            Objects.requireNonNull(journeyId, "journeyId");
            Objects.requireNonNull(changeSetId, "changeSetId");
            Objects.requireNonNull(scope, "scope");
            if (changeSetHash == null || !changeSetHash.matches("[0-9a-f]{64}")) {
                throw new IllegalArgumentException("changeSetHash must be lowercase SHA-256");
            }
            if (idempotencyKey == null || idempotencyKey.isBlank()
                    || idempotencyKey.length() > 160) {
                throw new IllegalArgumentException("idempotencyKey is empty or too long");
            }
            idempotencyKey = idempotencyKey.trim();
        }
    }

    record DecisionCommand(
            UUID decisionId,
            UUID approvalId,
            Decision decision,
            String reason,
            String idempotencyKey
    ) {
        DecisionCommand {
            Objects.requireNonNull(decisionId, "decisionId");
            Objects.requireNonNull(approvalId, "approvalId");
            Objects.requireNonNull(decision, "decision");
            if (reason == null || reason.isBlank() || reason.length() > 4_000) {
                throw new IllegalArgumentException("reason is empty or too long");
            }
            if (idempotencyKey == null || idempotencyKey.isBlank()
                    || idempotencyKey.length() > 160) {
                throw new IllegalArgumentException("idempotencyKey is empty or too long");
            }
            reason = reason.trim();
            idempotencyKey = idempotencyKey.trim();
        }
    }

    record ApprovalView(
            UUID approvalId,
            UUID workspaceId,
            UUID journeyId,
            UUID changeSetId,
            String changeSetHash,
            Scope scope,
            String requestedBy,
            String idempotencyKey,
            Instant requestedAt,
            Instant expiresAt,
            Optional<UUID> decisionId,
            Decision decision,
            Optional<String> decidedBy,
            Optional<Instant> decidedAt,
            String decisionHash,
            Instant databaseNow
    ) {
        boolean matches(RequestCommand command, String actor) {
            return approvalId.equals(command.approvalId())
                    && workspaceId.equals(command.workspaceId())
                    && journeyId.equals(command.journeyId())
                    && changeSetId.equals(command.changeSetId())
                    && changeSetHash.equals(command.changeSetHash())
                    && scope.equals(command.scope())
                    && requestedBy.equals(actor)
                    && idempotencyKey.equals(command.idempotencyKey());
        }

        boolean approvedAndCurrent() {
            return decision == Decision.APPROVED && decisionId.isPresent()
                    && decidedBy.isPresent() && decidedAt.isPresent()
                    && !decisionHash.isBlank() && databaseNow.isBefore(expiresAt);
        }

        ServerApprovalClaim claim() {
            if (!approvedAndCurrent()) {
                throw new IllegalStateException("J1_CHANGE_SET_APPROVAL_NOT_APPROVED");
            }
            return new ServerApprovalClaim(
                    approvalId, workspaceId, journeyId, changeSetId, changeSetHash,
                    scope, AUTHORITY_ID, decidedBy.orElseThrow(), decisionHash,
                    decidedAt.orElseThrow(), expiresAt);
        }
    }
}
