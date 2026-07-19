package com.svedentsov.qa.orchestration.runtime.workspace.journey.release;

import com.svedentsov.qa.shared.exception.AccessDeniedException;
import com.svedentsov.qa.shared.security.RequestIdentity;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.release.ReleaseContracts.*;

/** Durable server authority boundary for QA-lead reviews and two-role exceptions. */
@Component
public final class ReleaseGateApprovalCoordinator
    implements ReleaseGateReviewVerifier, ReleaseExceptionVerifier {

    public static final String FLOW_ID = "j7.release-gate.review";
    private static final String REVIEW_VERIFIER = "j7-postgres-qa-lead-review-v1";
    private static final String EXCEPTION_VERIFIER = "j7-postgres-two-role-exception-v1";

    private final DatabaseClient databaseClient;
    private final SecurityContextAccessor securityContext;
    private final ReleaseHashing hashing;

    public ReleaseGateApprovalCoordinator(
        DatabaseClient databaseClient,
        SecurityContextAccessor securityContext,
        com.fasterxml.jackson.databind.ObjectMapper objectMapper
    ) {
        this.databaseClient = Objects.requireNonNull(databaseClient, "databaseClient");
        this.securityContext = Objects.requireNonNull(securityContext, "securityContext");
        this.hashing = new ReleaseHashing(Objects.requireNonNull(objectMapper, "objectMapper"));
    }

    public Mono<ReviewRequest> register(ReviewRegistration command) {
        ReviewRegistration value = Objects.requireNonNull(command, "command");
        return databaseClient.sql("""
                SELECT request_id, review_id, decision_id, snapshot_id, workspace_id,
                       release_run_id, decision_step_id, publication_step_id,
                       publication_task_id, decision_hash, snapshot_hash,
                       reviewed_outcome, requested_by, requested_at, expires_at, request_hash
                FROM register_agent_release_gate_review_request(
                    :requestId, :reviewId, :decisionId, :releaseRunId, :decisionStepId)
                """)
            .bind("requestId", value.requestId())
            .bind("reviewId", value.reviewId())
            .bind("decisionId", value.assessment().decision().decisionId())
            .bind("releaseRunId", value.releaseRunId())
            .bind("decisionStepId", value.decisionStepId())
            .map((row, metadata) -> reviewRequest(row))
            .one()
            .switchIfEmpty(Mono.error(new ReleaseGateException(
                ReleaseFailureCode.REVIEW_MISSING, "J7_REVIEW_REQUEST_NOT_STORED")))
            .flatMap(request -> matches(value.assessment(), request)
                ? Mono.just(request)
                : Mono.error(new ReleaseGateException(
                ReleaseFailureCode.REVIEW_MISMATCH, "J7_REVIEW_REQUEST_BINDING_MISMATCH")));
    }

    public Mono<ReviewView> find(UUID requestId) {
        if (requestId == null) return Mono.empty();
        return databaseClient.sql("""
                SELECT request.request_id, request.review_id, request.decision_id,
                       request.snapshot_id, request.workspace_id, request.release_run_id,
                       request.decision_step_id, request.publication_step_id,
                       request.publication_task_id, request.decision_hash,
                       request.snapshot_hash, request.reviewed_outcome,
                       request.requested_by, request.requested_at, request.expires_at,
                       request.request_hash,
                       authority.authority_decision_id, authority.disposition,
                       authority.reviewer_subject, authority.authority_role,
                       authority.reviewed_at, authority.server_receipt_id,
                       authority.server_receipt_hash, clock_timestamp() AS database_now,
                       run.tenant_id, run.project_id, run.session_id
                FROM agent_release_gate_review_requests request
                JOIN agent_task_workspace_runs run
                  ON run.id = request.release_run_id
                LEFT JOIN agent_release_gate_review_authority_decisions authority
                  ON authority.request_id = request.request_id
                WHERE request.request_id = :requestId
                """)
            .bind("requestId", requestId)
            .map((row, metadata) -> reviewView(row))
            .one();
    }

    /** Finds the exact review bound to a real assistant run; no client scope is trusted. */
    public Mono<ReviewView> findByAssistantRun(UUID assistantRunId) {
        if (assistantRunId == null) return Mono.empty();
        return databaseClient.sql("""
                SELECT request.request_id, request.review_id, request.decision_id,
                       request.snapshot_id, request.workspace_id, request.release_run_id,
                       request.decision_step_id, request.publication_step_id,
                       request.publication_task_id, request.decision_hash,
                       request.snapshot_hash, request.reviewed_outcome,
                       request.requested_by, request.requested_at, request.expires_at,
                       request.request_hash,
                       authority.authority_decision_id, authority.disposition,
                       authority.reviewer_subject, authority.authority_role,
                       authority.reviewed_at, authority.server_receipt_id,
                       authority.server_receipt_hash, clock_timestamp() AS database_now,
                       run.tenant_id, run.project_id, run.session_id
                FROM agent_qa_assistant_run_bindings assistant
                JOIN agent_release_gate_review_requests request
                  ON request.release_run_id = assistant.workspace_run_id
                 AND request.workspace_id = assistant.workspace_id
                JOIN agent_task_workspace_runs run
                  ON run.id = request.release_run_id
                 AND run.workspace_id = assistant.workspace_id
                 AND run.tenant_id = assistant.tenant_id
                 AND run.project_id = assistant.project_id
                 AND run.session_id = assistant.session_id
                LEFT JOIN agent_release_gate_review_authority_decisions authority
                  ON authority.request_id = request.request_id
                WHERE assistant.assistant_run_id = :assistantRunId
                """)
            .bind("assistantRunId", assistantRunId)
            .map((row, metadata) -> reviewView(row))
            .one();
    }

    public Mono<PauseWaitResult> waitForApproval(PauseWaitCommand command) {
        PauseWaitCommand value = Objects.requireNonNull(command, "command");
        return databaseClient.sql("""
                SELECT task_status, review_state, request_hash, resumed_new
                FROM wait_agent_release_gate_review(
                    :requestId, :publicationTaskId, :workerId, :fencingToken)
                """)
            .bind("requestId", value.requestId())
            .bind("publicationTaskId", value.publicationTaskId())
            .bind("workerId", value.workerId())
            .bind("fencingToken", value.fencingToken())
            .map((row, metadata) -> new PauseWaitResult(
                text(row.get("task_status", String.class), "taskStatus"),
                text(row.get("review_state", String.class), "reviewState"),
                hash(row.get("request_hash", String.class), "requestHash"),
                Boolean.TRUE.equals(row.get("resumed_new", Boolean.class))))
            .one()
            .switchIfEmpty(Mono.error(new ReleaseGateException(
                ReleaseFailureCode.REVIEW_MISSING, "J7_REVIEW_WAIT_TRANSITION_MISSING")));
    }

    public Mono<ReviewView> decide(ReviewDecisionCommand command) {
        ReviewDecisionCommand value = Objects.requireNonNull(command, "command");
        return requireAuthority(AuthorityRole.QA_LEAD)
            .flatMap(identity -> {
                String actor = actor(identity);
                UUID authorityDecisionId = stableUuid(
                    "review-authority", value.requestId(), actor, value.idempotencyKey());
                return databaseClient.sql("""
                        SELECT authority_decision_id
                        FROM decide_agent_release_gate_review(
                            :authorityDecisionId, :requestId, :disposition,
                            :reviewerSubject, 'QA_LEAD', :reasonHash, :idempotencyKey)
                        """)
                    .bind("authorityDecisionId", authorityDecisionId)
                    .bind("requestId", value.requestId())
                    .bind("disposition", value.disposition().name())
                    .bind("reviewerSubject", actor)
                    .bind("reasonHash", sha256(value.reason()))
                    .bind("idempotencyKey", value.idempotencyKey())
                    .fetch().one()
                    .switchIfEmpty(Mono.error(new ReleaseGateException(
                        ReleaseFailureCode.REVIEW_MISSING,
                        "J7_REVIEW_AUTHORITY_DECISION_NOT_STORED")));
            })
            .then(Mono.defer(() -> find(value.requestId())))
            .switchIfEmpty(Mono.error(new ReleaseGateException(
                ReleaseFailureCode.REVIEW_MISSING, "J7_REVIEW_REQUEST_NOT_FOUND")));
    }

    public Mono<DecisionReviewClaim> approvedClaim(ReleaseGateAssessment assessment) {
        ReleaseGateAssessment value = Objects.requireNonNull(assessment, "assessment");
        ReleaseGateDecision decision = value.decision();
        return databaseClient.sql("""
                SELECT request.review_id, request.decision_id, request.snapshot_id,
                       request.workspace_id, request.decision_hash,
                       request.snapshot_hash, request.reviewed_outcome,
                       authority.disposition, authority.reviewer_subject,
                       authority.authority_role, authority.reviewed_at,
                       authority.server_receipt_id, authority.server_receipt_hash
                FROM agent_release_gate_review_requests request
                JOIN agent_release_gate_review_authority_decisions authority
                  ON authority.request_id = request.request_id
                WHERE request.decision_id = :decisionId
                  AND authority.disposition = 'ACKNOWLEDGED'
                """)
            .bind("decisionId", decision.decisionId())
            .map((row, metadata) -> new DecisionReviewClaim(
                required(row.get("review_id", UUID.class), "reviewId"),
                required(row.get("decision_id", UUID.class), "decisionId"),
                hash(row.get("decision_hash", String.class), "decisionHash"),
                hash(row.get("snapshot_hash", String.class), "snapshotHash"),
                decision.scope(),
                ReleaseOutcome.valueOf(text(row.get("reviewed_outcome", String.class), "reviewedOutcome")),
                ReviewDisposition.valueOf(text(row.get("disposition", String.class), "disposition")),
                text(row.get("reviewer_subject", String.class), "reviewerSubject"),
                AuthorityRole.valueOf(text(row.get("authority_role", String.class), "authorityRole")),
                required(row.get("reviewed_at", Instant.class), "reviewedAt"),
                text(row.get("server_receipt_id", String.class), "serverReceiptId"),
                hash(row.get("server_receipt_hash", String.class), "serverReceiptHash")))
            .one()
            .switchIfEmpty(Mono.error(new ReleaseGateException(
                ReleaseFailureCode.REVIEW_MISSING, "J7_QA_LEAD_ACKNOWLEDGEMENT_MISSING")))
            .flatMap(claim -> claim.decisionId().equals(decision.decisionId())
                && claim.decisionHash().equals(decision.decisionHash())
                && claim.snapshotHash().equals(decision.snapshotHash())
                && claim.reviewedOutcome() == decision.outcome()
                ? Mono.just(claim)
                : Mono.error(new ReleaseGateException(
                ReleaseFailureCode.REVIEW_MISMATCH, "J7_QA_LEAD_ACKNOWLEDGEMENT_MISMATCH")));
    }

    @Override
    public Mono<VerifiedDecisionReview> verify(
        ReleaseGateDecision decision,
        DecisionReviewClaim claim
    ) {
        ReleaseGateDecision expectedDecision = Objects.requireNonNull(decision, "decision");
        DecisionReviewClaim expectedClaim = Objects.requireNonNull(claim, "claim");
        return databaseClient.sql("""
                SELECT request.request_id, request.review_id, request.decision_id,
                       request.snapshot_id, request.workspace_id, request.decision_hash,
                       request.snapshot_hash, request.reviewed_outcome,
                       authority.disposition, authority.reviewer_subject,
                       authority.authority_role, authority.reviewed_at,
                       authority.server_receipt_id, authority.server_receipt_hash
                FROM agent_release_gate_review_requests request
                JOIN agent_release_gate_review_authority_decisions authority
                  ON authority.request_id = request.request_id
                WHERE authority.server_receipt_id = :serverReceiptId
                  AND authority.server_receipt_hash = :serverReceiptHash
                """)
            .bind("serverReceiptId", expectedClaim.serverReceiptId())
            .bind("serverReceiptHash", expectedClaim.serverReceiptHash())
            .map((row, metadata) -> new DecisionReviewClaim(
                required(row.get("review_id", UUID.class), "reviewId"),
                required(row.get("decision_id", UUID.class), "decisionId"),
                hash(row.get("decision_hash", String.class), "decisionHash"),
                hash(row.get("snapshot_hash", String.class), "snapshotHash"),
                expectedDecision.scope(),
                ReleaseOutcome.valueOf(text(row.get("reviewed_outcome", String.class), "reviewedOutcome")),
                ReviewDisposition.valueOf(text(row.get("disposition", String.class), "disposition")),
                text(row.get("reviewer_subject", String.class), "reviewerSubject"),
                AuthorityRole.valueOf(text(row.get("authority_role", String.class), "authorityRole")),
                required(row.get("reviewed_at", Instant.class), "reviewedAt"),
                text(row.get("server_receipt_id", String.class), "serverReceiptId"),
                hash(row.get("server_receipt_hash", String.class), "serverReceiptHash")))
            .one()
            .filter(expectedClaim::equals)
            .map(verifiedClaim -> {
                VerifiedDecisionReview draft = new VerifiedDecisionReview(
                    verifiedClaim, REVIEW_VERIFIER, verifiedClaim.reviewedAt(),
                    ZERO_SHA256, ReleaseHashing.reviewKey(verifiedClaim));
                return new VerifiedDecisionReview(
                    draft.claim(), draft.verifierId(), draft.verifiedAt(),
                    hashing.reviewHash(draft), draft.idempotencyKey());
            });
    }

    /**
     * Stores a server-created signature. It is not enough on its own: the verifier
     * still requires the independent second role and the exact payload hash.
     */
    public Mono<ApprovalSignature> signException(ExceptionSignatureCommand command) {
        ExceptionSignatureCommand value = Objects.requireNonNull(command, "command");
        return requireAuthority(value.role()).flatMap(identity -> {
            String actor = actor(identity);
            UUID signatureId = stableUuid(
                "exception-signature", value.request().exceptionId(), value.role(), actor);
            String receiptId = "j7-exception-authority:" + signatureId;
            return databaseClient.sql("""
                    INSERT INTO agent_release_gate_exception_authority_signatures(
                        signature_id, exception_id, decision_id, workspace_id,
                        payload_hash, authority_role, signer_subject, signed_at,
                        server_receipt_id, server_receipt_hash
                    )
                    SELECT :signatureId, :exceptionId, decision.decision_id,
                           decision.workspace_id, :payloadHash, :authorityRole,
                           :signerSubject, :signedAt, :serverReceiptId, :serverReceiptHash
                    FROM agent_release_gate_decisions decision
                    WHERE decision.decision_id = :decisionId
                      AND decision.snapshot_id = :snapshotId
                      AND decision.workspace_id = :workspaceId
                      AND decision.decision_hash = :decisionHash
                      AND decision.snapshot_hash = :snapshotHash
                      AND decision.outcome = 'NO_GO'
                    ON CONFLICT (signature_id) DO NOTHING
                    """)
                .bind("signatureId", signatureId)
                .bind("exceptionId", value.request().exceptionId())
                .bind("payloadHash", value.request().payloadHash())
                .bind("authorityRole", value.role().name())
                .bind("signerSubject", actor)
                .bind("signedAt", value.signedAt())
                .bind("serverReceiptId", receiptId)
                .bind("serverReceiptHash", exceptionReceiptHash(
                    signatureId, value.request(), value.role(), actor, value.signedAt()))
                .bind("decisionId", value.request().decisionId())
                .bind("snapshotId", value.request().snapshotId())
                .bind("workspaceId", value.request().scope().workspaceId())
                .bind("decisionHash", value.request().decisionHash())
                .bind("snapshotHash", value.request().snapshotHash())
                .fetch().rowsUpdated()
                .then(readSignature(value.request().exceptionId(), value.role()));
        });
    }

    @Override
    public Mono<VerifiedReleaseException> verify(
        ReleaseEvidenceSnapshot snapshot,
        ReleaseGateDecision originalDecision,
        ReleaseExceptionClaim claim
    ) {
        ReleaseExceptionClaim expected = Objects.requireNonNull(claim, "claim");
        ReleaseExceptionRequest request = expected.request();
        return Flux.fromIterable(expected.signatures())
            .concatMap(signature -> readSignature(request.exceptionId(), signature.role())
                .filter(signature::equals))
            .collectList()
            .filter(signatures -> signatures.size() == 2
                && signatures.stream().map(ApprovalSignature::role).collect(
                java.util.stream.Collectors.toSet())
                .equals(Set.of(AuthorityRole.QA_LEAD, AuthorityRole.RISK_OWNER)))
            .map(signatures -> {
                ReleaseExceptionClaim verifiedClaim = new ReleaseExceptionClaim(request, signatures);
                Instant verifiedAt = request.validFrom();
                VerifiedReleaseException draft = new VerifiedReleaseException(
                    verifiedClaim, ExceptionDisposition.CONDITIONALLY_AUTHORIZED,
                    EXCEPTION_VERIFIER, verifiedAt, ZERO_SHA256,
                    ReleaseHashing.exceptionKey(request));
                return new VerifiedReleaseException(
                    draft.claim(), draft.disposition(), draft.verifierId(), draft.verifiedAt(),
                    hashing.exceptionVerificationHash(draft), draft.idempotencyKey());
            });
    }

    private Mono<ApprovalSignature> readSignature(UUID exceptionId, AuthorityRole role) {
        return databaseClient.sql("""
                SELECT authority_role, signer_subject, payload_hash, signed_at,
                       server_receipt_id, server_receipt_hash
                FROM agent_release_gate_exception_authority_signatures
                WHERE exception_id = :exceptionId AND authority_role = :authorityRole
                """)
            .bind("exceptionId", exceptionId)
            .bind("authorityRole", role.name())
            .map((row, metadata) -> new ApprovalSignature(
                AuthorityRole.valueOf(text(row.get("authority_role", String.class), "authorityRole")),
                text(row.get("signer_subject", String.class), "signerSubject"),
                hash(row.get("payload_hash", String.class), "payloadHash"),
                required(row.get("signed_at", Instant.class), "signedAt"),
                text(row.get("server_receipt_id", String.class), "serverReceiptId"),
                hash(row.get("server_receipt_hash", String.class), "serverReceiptHash")))
            .one();
    }

    private Mono<RequestIdentity> requireAuthority(AuthorityRole role) {
        String requiredRole = "ROLE_" + role.name();
        return securityContext.getCurrentTrustedIdentity()
            .filter(identity -> identity.roles().stream()
                .map(value -> value.toUpperCase(Locale.ROOT))
                .anyMatch(requiredRole::equals))
            .switchIfEmpty(Mono.error(new AccessDeniedException(
                "J7_" + role.name() + "_AUTHORITY_REQUIRED")));
    }

    private ReviewRequest reviewRequest(io.r2dbc.spi.Row row) {
        return new ReviewRequest(
            required(row.get("request_id", UUID.class), "requestId"),
            required(row.get("review_id", UUID.class), "reviewId"),
            required(row.get("decision_id", UUID.class), "decisionId"),
            required(row.get("snapshot_id", UUID.class), "snapshotId"),
            required(row.get("workspace_id", UUID.class), "workspaceId"),
            required(row.get("release_run_id", UUID.class), "releaseRunId"),
            required(row.get("decision_step_id", UUID.class), "decisionStepId"),
            required(row.get("publication_step_id", UUID.class), "publicationStepId"),
            required(row.get("publication_task_id", UUID.class), "publicationTaskId"),
            hash(row.get("decision_hash", String.class), "decisionHash"),
            hash(row.get("snapshot_hash", String.class), "snapshotHash"),
            ReleaseOutcome.valueOf(text(row.get("reviewed_outcome", String.class), "reviewedOutcome")),
            text(row.get("requested_by", String.class), "requestedBy"),
            required(row.get("requested_at", Instant.class), "requestedAt"),
            required(row.get("expires_at", Instant.class), "expiresAt"),
            hash(row.get("request_hash", String.class), "requestHash"));
    }

    private ReviewView reviewView(io.r2dbc.spi.Row row) {
        ReviewRequest request = reviewRequest(row);
        String disposition = row.get("disposition", String.class);
        ReviewState state;
        if (disposition != null) {
            state = "ACKNOWLEDGED".equals(disposition)
                ? ReviewState.ACKNOWLEDGED : ReviewState.REJECTED;
        } else {
            Instant now = required(row.get("database_now", Instant.class), "databaseNow");
            state = !now.isBefore(request.expiresAt())
                ? ReviewState.EXPIRED : ReviewState.PENDING;
        }
        return new ReviewView(
            request, state,
            row.get("authority_decision_id", UUID.class),
            row.get("reviewer_subject", String.class),
            row.get("reviewed_at", Instant.class),
            row.get("server_receipt_id", String.class),
            row.get("server_receipt_hash", String.class),
            text(row.get("tenant_id", String.class), "tenantId"),
            required(row.get("project_id", UUID.class), "projectId"),
            required(row.get("session_id", UUID.class), "sessionId"),
            required(row.get("database_now", Instant.class), "databaseNow"));
    }

    private boolean matches(ReleaseGateAssessment assessment, ReviewRequest request) {
        return request.decisionId().equals(assessment.decision().decisionId())
            && request.snapshotId().equals(assessment.snapshot().snapshotId())
            && request.workspaceId().equals(assessment.snapshot().scope().workspaceId())
            && request.decisionHash().equals(assessment.decision().decisionHash())
            && request.snapshotHash().equals(assessment.snapshot().snapshotHash())
            && request.reviewedOutcome() == assessment.decision().outcome();
    }

    private String actor(RequestIdentity identity) {
        String actor = identity.username() != null && !identity.username().isBlank()
            ? identity.username().trim() : identity.userId();
        if (actor == null || actor.isBlank()) {
            throw new AccessDeniedException("J7_TRUSTED_REVIEWER_IDENTITY_REQUIRED");
        }
        return actor;
    }

    private String exceptionReceiptHash(
        UUID signatureId,
        ReleaseExceptionRequest request,
        AuthorityRole role,
        String actor,
        Instant signedAt
    ) {
        return sha256("j7-exception-authority-receipt-v1\n"
            + signatureId + '\0' + request.exceptionId() + '\0' + request.decisionId() + '\0'
            + request.scope().workspaceId() + '\0' + request.payloadHash() + '\0'
            + role.name() + '\0' + actor + '\0' + signedAt);
    }

    private static UUID stableUuid(Object... values) {
        StringBuilder canonical = new StringBuilder("j7-authority-id-v1\n");
        for (Object value : values) canonical.append(value).append('\0');
        return UUID.nameUUIDFromBytes(canonical.toString().getBytes(StandardCharsets.UTF_8));
    }

    private static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception error) {
            throw new IllegalStateException("SHA-256 is unavailable", error);
        }
    }

    private static String text(String value, String field) {
        String result = Objects.requireNonNull(value, field).trim();
        if (result.isEmpty()) throw new IllegalArgumentException(field + " is empty");
        return result;
    }

    private static String hash(String value, String field) {
        String result = text(value, field).toLowerCase(Locale.ROOT);
        if (!result.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException(field + " is not SHA-256");
        }
        return result;
    }

    private static <T> T required(T value, String field) {
        return Objects.requireNonNull(value, field);
    }

    public enum ReviewState {
        PENDING,
        ACKNOWLEDGED,
        REJECTED,
        EXPIRED
    }

    public record ReviewRegistration(
        UUID requestId,
        UUID reviewId,
        UUID releaseRunId,
        UUID decisionStepId,
        ReleaseGateAssessment assessment
    ) {
        public ReviewRegistration {
            Objects.requireNonNull(requestId, "requestId");
            Objects.requireNonNull(reviewId, "reviewId");
            Objects.requireNonNull(releaseRunId, "releaseRunId");
            Objects.requireNonNull(decisionStepId, "decisionStepId");
            Objects.requireNonNull(assessment, "assessment");
        }
    }

    public record ReviewRequest(
        UUID requestId,
        UUID reviewId,
        UUID decisionId,
        UUID snapshotId,
        UUID workspaceId,
        UUID releaseRunId,
        UUID decisionStepId,
        UUID publicationStepId,
        UUID publicationTaskId,
        String decisionHash,
        String snapshotHash,
        ReleaseOutcome reviewedOutcome,
        String requestedBy,
        Instant requestedAt,
        Instant expiresAt,
        String requestHash
    ) {
    }

    public record ReviewView(
        ReviewRequest request,
        ReviewState state,
        UUID authorityDecisionId,
        String reviewerSubject,
        Instant reviewedAt,
        String serverReceiptId,
        String serverReceiptHash,
        String tenantId,
        UUID projectId,
        UUID sessionId,
        Instant databaseNow
    ) {
    }

    public record PauseWaitCommand(
        UUID requestId,
        UUID publicationTaskId,
        String workerId,
        long fencingToken
    ) {
        public PauseWaitCommand {
            Objects.requireNonNull(requestId, "requestId");
            Objects.requireNonNull(publicationTaskId, "publicationTaskId");
            workerId = text(workerId, "workerId");
            if (fencingToken < 1) throw new IllegalArgumentException("fencingToken is invalid");
        }
    }

    public record PauseWaitResult(
        String taskStatus,
        String reviewState,
        String requestHash,
        boolean resumedNew
    ) {
    }

    public record ReviewDecisionCommand(
        UUID requestId,
        ReviewDisposition disposition,
        String reason,
        String idempotencyKey
    ) {
        public ReviewDecisionCommand {
            Objects.requireNonNull(requestId, "requestId");
            Objects.requireNonNull(disposition, "disposition");
            reason = text(reason, "reason");
            idempotencyKey = text(idempotencyKey, "idempotencyKey");
        }
    }

    public record ExceptionSignatureCommand(
        ReleaseExceptionRequest request,
        AuthorityRole role,
        Instant signedAt
    ) {
        public ExceptionSignatureCommand {
            Objects.requireNonNull(request, "request");
            Objects.requireNonNull(role, "role");
            Objects.requireNonNull(signedAt, "signedAt");
            if (signedAt.isBefore(request.issuedAt()) || signedAt.isAfter(request.validFrom())) {
                throw new IllegalArgumentException("J7_EXCEPTION_SIGNATURE_TIME_INVALID");
            }
        }
    }
}
