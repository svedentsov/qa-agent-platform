package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushEvaluatorReviewFeedbackContracts.CreateReviewFeedbackCommand;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorReviewFeedbackContracts.CreateReviewFeedbackResult;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorReviewFeedbackContracts.ReviewFeedback;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.UUID;

/** Persistence boundary for immutable evaluator reviewer feedback. */
public interface PushEvaluatorReviewFeedbackPort {

    Mono<CreateReviewFeedbackResult> create(
        CreateReviewFeedbackCommand command
    );

    Flux<ReviewFeedback> listActive(
        UUID projectId,
        String evaluatorCode,
        Instant beforeCreatedAt,
        UUID beforeId,
        int limit
    );

    Mono<ReviewFeedback> findActive(
        UUID projectId,
        String evaluatorCode,
        UUID feedbackId
    );
}
