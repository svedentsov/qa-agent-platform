package com.svedentsov.qa.orchestration.runtime.workspace.journey.release;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.r2dbc.spi.R2dbcException;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Objects;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.release.ReleaseContracts.*;

/** PostgreSQL-адаптер атомарного снимка/решения и отдельных обзоров/разрешений. */
@Component
public final class PostgresReleaseGateRepository implements ReleaseGateRepository {

    private final DatabaseClient databaseClient;
    private final ReleaseHashing hashing;
    private final ReleaseIntegrity integrity;

    public PostgresReleaseGateRepository(DatabaseClient databaseClient, ObjectMapper mapper) {
        this.databaseClient = Objects.requireNonNull(databaseClient, "databaseClient");
        this.hashing = new ReleaseHashing(Objects.requireNonNull(mapper, "mapper"));
        this.integrity = new ReleaseIntegrity(hashing);
    }

    @Override
    public Mono<ReleaseGateAssessment> appendAssessment(ReleaseGateAssessment assessment) {
        ReleaseGateAssessment value = Objects.requireNonNull(assessment, "assessment");
        try {
            integrity.requireAssessment(value);
        } catch (RuntimeException error) {
            return Mono.error(error);
        }
        ReleaseEvidenceSnapshot snapshot = value.snapshot();
        ReleaseGateDecision decision = value.decision();
        ReleaseScope scope = snapshot.scope();
        ReleaseHashing.EncodedDocument snapshotDocument = hashing.encode(snapshot);
        ReleaseHashing.EncodedDocument decisionDocument = hashing.encode(decision);
        return databaseClient.sql("""
                SELECT stored_snapshot_hash, stored_decision_hash, created_new
                FROM append_agent_release_gate_assessment(
                    :snapshotId, :decisionId, :workspaceId, :taskBoardId, :taskId,
                    :tenantId, :projectId, :releaseId, :releaseVersion, :candidateId,
                    :environment, :sourceRevision, :policyVersion, :asOf,
                    :issueCount, :contradictionCount,
                    :snapshotKey, :snapshotHash, :snapshotDocumentHash, :snapshotJson,
                    :decisionKey, :outcome, :blockingCount, :waivableCount,
                    :decisionHash, :decisionDocumentHash, :decisionJson, :decidedAt
                )
                """)
            .bind("snapshotId", snapshot.snapshotId())
            .bind("decisionId", decision.decisionId())
            .bind("workspaceId", scope.workspaceId())
            .bind("taskBoardId", scope.taskBoardId())
            .bind("taskId", scope.taskId())
            .bind("tenantId", scope.tenantId())
            .bind("projectId", scope.projectId())
            .bind("releaseId", scope.releaseId())
            .bind("releaseVersion", scope.releaseVersion())
            .bind("candidateId", scope.candidateId())
            .bind("environment", scope.environment())
            .bind("sourceRevision", scope.sourceRevision())
            .bind("policyVersion", snapshot.policyVersion())
            .bind("asOf", snapshot.asOf())
            .bind("issueCount", snapshot.issues().size())
            .bind("contradictionCount", snapshot.contradictions().size())
            .bind("snapshotKey", snapshot.idempotencyKey())
            .bind("snapshotHash", snapshot.snapshotHash())
            .bind("snapshotDocumentHash", snapshotDocument.documentHash())
            .bind("snapshotJson", snapshotDocument.json())
            .bind("decisionKey", decision.idempotencyKey())
            .bind("outcome", decision.outcome().name())
            .bind("blockingCount", decision.blockingSignalIds().size())
            .bind("waivableCount", decision.waivableBlockingSignalIds().size())
            .bind("decisionHash", decision.decisionHash())
            .bind("decisionDocumentHash", decisionDocument.documentHash())
            .bind("decisionJson", decisionDocument.json())
            .bind("decidedAt", decision.decidedAt())
            .map((row, metadata) -> new StoredAssessment(
                trim(row.get("stored_snapshot_hash", String.class)),
                trim(row.get("stored_decision_hash", String.class))))
            .one()
            .switchIfEmpty(notStored("RELEASE_ASSESSMENT_NOT_STORED"))
            .flatMap(stored -> stored.snapshotHash().equals(snapshot.snapshotHash())
                && stored.decisionHash().equals(decision.decisionHash())
                ? Mono.just(value)
                : Mono.error(new ReleaseGateException(
                    ReleaseFailureCode.STORAGE_REJECTED, "RELEASE_ASSESSMENT_REPLAY_MISMATCH")))
            .onErrorMap(this::mapFailure);
    }

    @Override
    public Mono<VerifiedDecisionReview> appendReview(VerifiedDecisionReview review) {
        VerifiedDecisionReview value = Objects.requireNonNull(review, "review");
        DecisionReviewClaim claim = value.claim();
        if (!hashing.reviewHash(value).equals(value.reviewHash())
            || !ReleaseHashing.reviewKey(claim).equals(value.idempotencyKey())) {
            return Mono.error(new ReleaseGateException(
                ReleaseFailureCode.REVIEW_MISMATCH, "RELEASE_REVIEW_HASH_INVALID"));
        }
        ReleaseHashing.EncodedDocument document = hashing.encode(value);
        return databaseClient.sql("""
                SELECT stored_hash, created_new FROM append_agent_release_gate_review(
                    :reviewId, :decisionId, :workspaceId, :idempotencyKey,
                    :reviewedOutcome, :disposition, :reviewerSubject, :authorityRole,
                    :serverReceiptId, :decisionHash, :snapshotHash, :reviewHash,
                    :documentHash, :documentJson, :reviewedAt, :verifiedAt
                )
                """)
            .bind("reviewId", claim.reviewId())
            .bind("decisionId", claim.decisionId())
            .bind("workspaceId", claim.scope().workspaceId())
            .bind("idempotencyKey", value.idempotencyKey())
            .bind("reviewedOutcome", claim.reviewedOutcome().name())
            .bind("disposition", claim.disposition().name())
            .bind("reviewerSubject", claim.reviewerSubject())
            .bind("authorityRole", claim.authorityRole().name())
            .bind("serverReceiptId", claim.serverReceiptId())
            .bind("decisionHash", claim.decisionHash())
            .bind("snapshotHash", claim.snapshotHash())
            .bind("reviewHash", value.reviewHash())
            .bind("documentHash", document.documentHash())
            .bind("documentJson", document.json())
            .bind("reviewedAt", claim.reviewedAt())
            .bind("verifiedAt", value.verifiedAt())
            .map((row, metadata) -> trim(row.get("stored_hash", String.class)))
            .one()
            .switchIfEmpty(notStored("RELEASE_REVIEW_NOT_STORED"))
            .flatMap(hash -> sameHash(value.reviewHash(), hash, value, "RELEASE_REVIEW_REPLAY_MISMATCH"))
            .onErrorMap(this::mapFailure);
    }

    @Override
    public Mono<VerifiedReleaseException> appendException(VerifiedReleaseException exception) {
        VerifiedReleaseException value = Objects.requireNonNull(exception, "exception");
        ReleaseExceptionRequest request = value.claim().request();
        if (!hashing.exceptionPayloadHash(request).equals(request.payloadHash())
            || !hashing.exceptionVerificationHash(value).equals(value.verificationHash())
            || !ReleaseHashing.exceptionKey(request).equals(value.idempotencyKey())) {
            return Mono.error(new ReleaseGateException(
                ReleaseFailureCode.EXCEPTION_MISMATCH, "RELEASE_EXCEPTION_HASH_INVALID"));
        }
        ReleaseHashing.EncodedDocument document = hashing.encode(value);
        return databaseClient.sql("""
                SELECT stored_hash, created_new FROM append_agent_release_gate_exception(
                    :exceptionId, :decisionId, :snapshotId, :workspaceId, :idempotencyKey,
                    :originalOutcome, :disposition, :exceptionType,
                    :blockingCount, :signatureCount, :decisionHash, :snapshotHash,
                    :payloadHash, :verificationHash, :documentHash, :documentJson,
                    :validFrom, :expiresAt, :verifiedAt
                )
                """)
            .bind("exceptionId", request.exceptionId())
            .bind("decisionId", request.decisionId())
            .bind("snapshotId", request.snapshotId())
            .bind("workspaceId", request.scope().workspaceId())
            .bind("idempotencyKey", value.idempotencyKey())
            .bind("originalOutcome", request.originalOutcome().name())
            .bind("disposition", value.disposition().name())
            .bind("exceptionType", request.type().name())
            .bind("blockingCount", request.targetedSignalIds().size())
            .bind("signatureCount", value.claim().signatures().size())
            .bind("decisionHash", request.decisionHash())
            .bind("snapshotHash", request.snapshotHash())
            .bind("payloadHash", request.payloadHash())
            .bind("verificationHash", value.verificationHash())
            .bind("documentHash", document.documentHash())
            .bind("documentJson", document.json())
            .bind("validFrom", request.validFrom())
            .bind("expiresAt", request.expiresAt())
            .bind("verifiedAt", value.verifiedAt())
            .map((row, metadata) -> trim(row.get("stored_hash", String.class)))
            .one()
            .switchIfEmpty(notStored("RELEASE_EXCEPTION_NOT_STORED"))
            .flatMap(hash -> sameHash(
                value.verificationHash(), hash, value, "RELEASE_EXCEPTION_REPLAY_MISMATCH"))
            .onErrorMap(this::mapFailure);
    }

    private <T> Mono<T> sameHash(String expected, String stored, T value, String message) {
        return expected.equals(stored)
            ? Mono.just(value)
            : Mono.error(new ReleaseGateException(ReleaseFailureCode.STORAGE_REJECTED, message));
    }

    private <T> Mono<T> notStored(String message) {
        return Mono.error(new ReleaseGateException(ReleaseFailureCode.STORAGE_REJECTED, message));
    }

    private Throwable mapFailure(Throwable error) {
        if (error instanceof ReleaseGateException) {
            return error;
        }
        R2dbcException database = findR2dbc(error);
        if (database != null && "23505".equals(database.getSqlState())) {
            return new ReleaseGateException(
                ReleaseFailureCode.IDEMPOTENCY_CONFLICT,
                "Ключ повтора J7 использован с другим содержимым", error);
        }
        return new ReleaseGateException(
            ReleaseFailureCode.STORAGE_REJECTED, "PostgreSQL отклонил документ J7", error);
    }

    private R2dbcException findR2dbc(Throwable error) {
        Throwable current = error;
        while (current != null) {
            if (current instanceof R2dbcException database) {
                return database;
            }
            current = current.getCause();
        }
        return null;
    }

    private String trim(String value) {
        return value == null ? "" : value.trim();
    }

    private record StoredAssessment(String snapshotHash, String decisionHash) {
    }
}
