package com.svedentsov.qa.orchestration.runtime.workspace.journey.release;

import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.release.ReleaseContracts.*;

/** Trusted status-publication boundary. Only a GO receipt may authorize a release. */
public interface ReleasePublicationGateway {

    Mono<PublicationReceipt> publish(
        ReleaseGateAssessment assessment,
        VerifiedDecisionReview review
    );

    record PublicationReceipt(
        UUID publicationId,
        UUID decisionId,
        UUID reviewId,
        UUID workspaceId,
        String snapshotHash,
        String decisionHash,
        String reviewHash,
        ReleaseOutcome outcome,
        boolean releaseAuthorized,
        String destination,
        String publicationKey,
        String requestHash,
        String receiptHash,
        String receiptJson,
        Instant publishedAt
    ) {
        public PublicationReceipt {
            Objects.requireNonNull(publicationId, "publicationId");
            Objects.requireNonNull(decisionId, "decisionId");
            Objects.requireNonNull(reviewId, "reviewId");
            Objects.requireNonNull(workspaceId, "workspaceId");
            snapshotHash = hash(snapshotHash, "snapshotHash");
            decisionHash = hash(decisionHash, "decisionHash");
            reviewHash = hash(reviewHash, "reviewHash");
            Objects.requireNonNull(outcome, "outcome");
            if (releaseAuthorized != (outcome == ReleaseOutcome.GO)) {
                throw new IllegalArgumentException("releaseAuthorized does not match outcome");
            }
            destination = text(destination, "destination", 160);
            publicationKey = text(publicationKey, "publicationKey", 220);
            requestHash = hash(requestHash, "requestHash");
            receiptHash = hash(receiptHash, "receiptHash");
            receiptJson = text(receiptJson, "receiptJson", 65_536);
            Objects.requireNonNull(publishedAt, "publishedAt");
        }

        private static String hash(String value, String field) {
            String result = text(value, field, 64).toLowerCase(java.util.Locale.ROOT);
            if (!result.matches("[0-9a-f]{64}")) {
                throw new IllegalArgumentException(field + " is not SHA-256");
            }
            return result;
        }

        private static String text(String value, String field, int maximum) {
            String result = Objects.requireNonNull(value, field).trim();
            if (result.isEmpty() || result.length() > maximum) {
                throw new IllegalArgumentException(field + " is empty or too long");
            }
            return result;
        }
    }
}
