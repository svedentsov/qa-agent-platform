package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushEvaluatorReviewFeedbackContracts.ReviewerSentiment;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.UUID;

/** Canonical audit boundary for reviewer-feedback mutations. */
public interface PushEvaluatorReviewFeedbackAuditPort {

    Mono<Void> created(FeedbackMutation event);

    Mono<Void> superseded(FeedbackMutation event);

    record FeedbackMutation(
        UUID projectId,
        UUID feedbackId,
        String evaluatorCode,
        ReviewerSentiment sentiment,
        int linkedEvaluatorCount,
        UUID supersedesFeedbackId,
        Instant occurredAt
    ) {
    }
}
