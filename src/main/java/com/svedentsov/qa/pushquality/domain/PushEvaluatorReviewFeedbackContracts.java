package com.svedentsov.qa.pushquality.domain;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Durable reviewer feedback attached to one or more global evaluator
 * definitions.  The feedback is evidence for calibration, never implicit
 * prompt material.
 */
public final class PushEvaluatorReviewFeedbackContracts {

    private PushEvaluatorReviewFeedbackContracts() {
    }

    public enum ReviewerSentiment {
        LIKE,
        DISLIKE
    }

    public record EvaluatorLink(
        String evaluatorCode,
        UUID evaluatorVersionId
    ) {
        public EvaluatorLink {
            evaluatorCode = required(evaluatorCode, "evaluatorCode");
        }
    }

    public record ReviewFeedback(
        UUID id,
        UUID projectId,
        ReviewerSentiment sentiment,
        String pushTitle,
        String pushDescription,
        String reviewerComment,
        String proposedTitle,
        String proposedDescription,
        String reviewerId,
        String reviewerName,
        String sourceName,
        LocalDate sourceObservedOn,
        Integer sourceRowNumber,
        String sourceSha256,
        BigDecimal sourceOriginalScore,
        UUID supersedesFeedbackId,
        List<EvaluatorLink> evaluatorLinks,
        Instant createdAt
    ) {
        public ReviewFeedback {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(projectId, "projectId");
            Objects.requireNonNull(sentiment, "sentiment");
            pushTitle = required(pushTitle, "pushTitle");
            pushDescription = required(
                pushDescription,
                "pushDescription"
            );
            reviewerId = required(reviewerId, "reviewerId");
            reviewerName = required(reviewerName, "reviewerName");
            evaluatorLinks = List.copyOf(
                Objects.requireNonNull(evaluatorLinks, "evaluatorLinks")
            );
            if (evaluatorLinks.isEmpty()) {
                throw new IllegalArgumentException(
                    "evaluatorLinks must not be empty"
                );
            }
            Objects.requireNonNull(createdAt, "createdAt");
        }
    }

    public record ReviewFeedbackPage(
        List<ReviewFeedback> items,
        String nextCursor
    ) {
        public ReviewFeedbackPage {
            items = List.copyOf(Objects.requireNonNull(items, "items"));
        }
    }

    public record CreateReviewFeedbackCommand(
        UUID id,
        UUID projectId,
        ReviewerSentiment sentiment,
        String pushTitle,
        String pushDescription,
        String reviewerComment,
        String proposedTitle,
        String proposedDescription,
        String reviewerId,
        String reviewerName,
        String sourceName,
        LocalDate sourceObservedOn,
        Integer sourceRowNumber,
        String sourceSha256,
        BigDecimal sourceOriginalScore,
        UUID supersedesFeedbackId,
        List<EvaluatorLink> evaluatorLinks,
        String idempotencyKeyHash,
        String requestFingerprint,
        Instant occurredAt
    ) {
        public CreateReviewFeedbackCommand {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(projectId, "projectId");
            Objects.requireNonNull(sentiment, "sentiment");
            reviewerId = required(reviewerId, "reviewerId");
            reviewerName = required(reviewerName, "reviewerName");
            evaluatorLinks = List.copyOf(
                Objects.requireNonNull(evaluatorLinks, "evaluatorLinks")
            );
            idempotencyKeyHash = required(
                idempotencyKeyHash,
                "idempotencyKeyHash"
            );
            requestFingerprint = required(
                requestFingerprint,
                "requestFingerprint"
            );
            Objects.requireNonNull(occurredAt, "occurredAt");
        }
    }

    public record CreateReviewFeedbackResult(
        ReviewFeedback feedback,
        boolean created
    ) {
        public CreateReviewFeedbackResult {
            Objects.requireNonNull(feedback, "feedback");
        }
    }

    private static String required(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " is required");
        }
        return value.trim();
    }
}
