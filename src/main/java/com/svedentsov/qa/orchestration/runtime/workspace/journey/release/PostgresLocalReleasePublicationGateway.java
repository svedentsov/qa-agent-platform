package com.svedentsov.qa.orchestration.runtime.workspace.journey.release;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.release.ReleaseContracts.*;

/** A real local status ledger; PostgreSQL authorizes release only for acknowledged GO. */
@Component
public final class PostgresLocalReleasePublicationGateway implements ReleasePublicationGateway {

    public static final String DESTINATION = "local-release-ledger";

    private final DatabaseClient databaseClient;
    private final ObjectMapper mapper;
    private final ReleaseIntegrity integrity;

    public PostgresLocalReleasePublicationGateway(
        DatabaseClient databaseClient,
        ObjectMapper objectMapper
    ) {
        this.databaseClient = Objects.requireNonNull(databaseClient, "databaseClient");
        this.mapper = Objects.requireNonNull(objectMapper, "objectMapper");
        this.integrity = new ReleaseIntegrity(new ReleaseHashing(objectMapper));
    }

    @Override
    public Mono<PublicationReceipt> publish(
        ReleaseGateAssessment assessment,
        VerifiedDecisionReview review
    ) {
        ReleaseGateAssessment exactAssessment = Objects.requireNonNull(assessment, "assessment");
        VerifiedDecisionReview exactReview = Objects.requireNonNull(review, "review");
        integrity.requireAssessment(exactAssessment);
        integrity.requireReview(exactAssessment.decision(), exactReview.claim(), exactReview);
        if (exactReview.claim().reviewedOutcome() != exactAssessment.decision().outcome()
            || exactReview.claim().disposition() != ReviewDisposition.ACKNOWLEDGED) {
            return Mono.error(new ReleaseGateException(
                ReleaseFailureCode.REVIEW_MISMATCH,
                "J7_STATUS_PUBLICATION_REQUIRES_EXACT_ACKNOWLEDGEMENT"));
        }
        UUID publicationId = stableUuid(
            "publication", exactAssessment.decision().decisionId(), exactReview.claim().reviewId());
        String publicationKey = "j7-publication:"
            + exactAssessment.snapshot().scope().workspaceId() + ":"
            + exactAssessment.decision().decisionId() + ":"
            + exactReview.claim().reviewId();
        String requestHash = requestHash(
            publicationId, exactAssessment, exactReview, publicationKey);
        return databaseClient.sql("""
                SELECT publication_id, decision_id, review_id, workspace_id,
                       snapshot_hash, decision_hash, review_hash, destination,
                       outcome, release_authorized, publication_key, request_hash, receipt_hash,
                       receipt_json, published_at
                FROM publish_agent_release_gate_locally(
                    :publicationId, :decisionId, :reviewId,
                    :destination, :publicationKey, :requestHash)
                """)
            .bind("publicationId", publicationId)
            .bind("decisionId", exactAssessment.decision().decisionId())
            .bind("reviewId", exactReview.claim().reviewId())
            .bind("destination", DESTINATION)
            .bind("publicationKey", publicationKey)
            .bind("requestHash", requestHash)
            .map((row, metadata) -> new PublicationReceipt(
                required(row.get("publication_id", UUID.class), "publicationId"),
                required(row.get("decision_id", UUID.class), "decisionId"),
                required(row.get("review_id", UUID.class), "reviewId"),
                required(row.get("workspace_id", UUID.class), "workspaceId"),
                text(row.get("snapshot_hash", String.class), "snapshotHash"),
                text(row.get("decision_hash", String.class), "decisionHash"),
                text(row.get("review_hash", String.class), "reviewHash"),
                ReleaseOutcome.valueOf(text(row.get("outcome", String.class), "outcome")),
                Boolean.TRUE.equals(row.get("release_authorized", Boolean.class)),
                text(row.get("destination", String.class), "destination"),
                text(row.get("publication_key", String.class), "publicationKey"),
                text(row.get("request_hash", String.class), "requestHash"),
                text(row.get("receipt_hash", String.class), "receiptHash"),
                text(row.get("receipt_json", String.class), "receiptJson"),
                required(row.get("published_at", Instant.class), "publishedAt")))
            .one()
            .switchIfEmpty(Mono.error(new ReleaseGateException(
                ReleaseFailureCode.STORAGE_REJECTED,
                "J7_LOCAL_PUBLICATION_RECEIPT_MISSING")))
            .flatMap(receipt -> verifyReceipt(
                receipt, publicationId, exactAssessment, exactReview, publicationKey, requestHash)
                ? Mono.just(receipt)
                : Mono.error(new ReleaseGateException(
                ReleaseFailureCode.STORAGE_REJECTED,
                "J7_LOCAL_PUBLICATION_RECEIPT_INVALID")));
    }

    private boolean verifyReceipt(
        PublicationReceipt receipt,
        UUID publicationId,
        ReleaseGateAssessment assessment,
        VerifiedDecisionReview review,
        String publicationKey,
        String requestHash
    ) {
        try {
            JsonNode json = mapper.readTree(receipt.receiptJson());
            return receipt.publicationId().equals(publicationId)
                && receipt.decisionId().equals(assessment.decision().decisionId())
                && receipt.reviewId().equals(review.claim().reviewId())
                && receipt.workspaceId().equals(assessment.snapshot().scope().workspaceId())
                && receipt.snapshotHash().equals(assessment.snapshot().snapshotHash())
                && receipt.decisionHash().equals(assessment.decision().decisionHash())
                && receipt.reviewHash().equals(review.reviewHash())
                && receipt.outcome() == assessment.decision().outcome()
                && receipt.releaseAuthorized() == (
                    assessment.decision().outcome() == ReleaseOutcome.GO)
                && DESTINATION.equals(receipt.destination())
                && publicationKey.equals(receipt.publicationKey())
                && requestHash.equals(receipt.requestHash())
                && sha256(receipt.receiptJson()).equals(receipt.receiptHash())
                && json != null && json.isObject()
                && "j7-local-release-publication-receipt-v1".equals(
                json.path("schemaVersion").asText())
                && assessment.decision().outcome().name().equals(json.path("outcome").asText())
                && json.path("releaseAuthorized").isBoolean()
                && json.path("releaseAuthorized").asBoolean(false)
                    == (assessment.decision().outcome() == ReleaseOutcome.GO);
        } catch (Exception error) {
            return false;
        }
    }

    private String requestHash(
        UUID publicationId,
        ReleaseGateAssessment assessment,
        VerifiedDecisionReview review,
        String publicationKey
    ) {
        return requestHash(
            publicationId,
            assessment.decision().decisionId(),
            review.claim().reviewId(),
            assessment.snapshot().snapshotHash(),
            assessment.decision().decisionHash(),
            review.reviewHash(),
            assessment.decision().outcome(),
            DESTINATION,
            publicationKey);
    }

    static String requestHash(
        UUID publicationId,
        UUID decisionId,
        UUID reviewId,
        String snapshotHash,
        String decisionHash,
        String reviewHash,
        ReleaseOutcome outcome,
        String destination,
        String publicationKey
    ) {
        ReleaseOutcome exactOutcome = Objects.requireNonNull(outcome, "outcome");
        return sha256(hashFrameV1(
            "j7-local-release-publication-v1",
            Objects.requireNonNull(publicationId, "publicationId").toString(),
            Objects.requireNonNull(decisionId, "decisionId").toString(),
            Objects.requireNonNull(reviewId, "reviewId").toString(),
            Objects.requireNonNull(snapshotHash, "snapshotHash").toLowerCase(Locale.ROOT),
            Objects.requireNonNull(decisionHash, "decisionHash").toLowerCase(Locale.ROOT),
            Objects.requireNonNull(reviewHash, "reviewHash").toLowerCase(Locale.ROOT),
            exactOutcome.name(),
            Boolean.toString(exactOutcome == ReleaseOutcome.GO),
            trimSqlSpaces(Objects.requireNonNull(destination, "destination")),
            trimSqlSpaces(Objects.requireNonNull(publicationKey, "publicationKey"))));
    }

    private static String hashFrameV1(String domain, String... values) {
        StringBuilder framed = new StringBuilder();
        appendHashField(framed, Objects.requireNonNull(domain, "domain"));
        for (String value : values) {
            appendHashField(framed, Objects.requireNonNull(value, "hash field"));
        }
        return framed.toString();
    }

    private static void appendHashField(StringBuilder framed, String value) {
        framed.append(value.getBytes(StandardCharsets.UTF_8).length)
            .append(':')
            .append(value)
            .append(';');
    }

    private static String trimSqlSpaces(String value) {
        int start = 0;
        int end = value.length();
        while (start < end && value.charAt(start) == ' ') start++;
        while (end > start && value.charAt(end - 1) == ' ') end--;
        return value.substring(start, end);
    }

    private static UUID stableUuid(Object... values) {
        StringBuilder canonical = new StringBuilder("j7-publication-id-v1\n");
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

    private static <T> T required(T value, String field) {
        return Objects.requireNonNull(value, field);
    }
}
