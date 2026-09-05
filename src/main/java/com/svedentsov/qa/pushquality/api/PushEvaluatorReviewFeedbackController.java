package com.svedentsov.qa.pushquality.api;

import com.svedentsov.qa.pushquality.application.PushEvaluatorReviewFeedbackService;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorReviewFeedbackContracts.ReviewFeedback;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorReviewFeedbackContracts.ReviewFeedbackPage;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorReviewFeedbackContracts.ReviewerSentiment;
import com.svedentsov.qa.pushquality.domain.StrictJsonInput;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.net.URI;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/** Project-scoped API for evaluator calibration feedback. */
@RestController
@RequestMapping(
    "/api/v1/projects/{projectId}/push-evaluators/{evaluatorCode}"
        + "/review-feedback"
)
@Tag(name = "Push Evaluator Review Feedback")
public final class PushEvaluatorReviewFeedbackController {

    private final PushEvaluatorReviewFeedbackService service;

    public PushEvaluatorReviewFeedbackController(
        PushEvaluatorReviewFeedbackService service
    ) {
        this.service = Objects.requireNonNull(service, "service");
    }

    @Operation(operationId = "listPushEvaluatorReviewFeedback")
    @GetMapping(produces = MediaType.APPLICATION_JSON_VALUE)
    public Mono<ResponseEntity<ReviewFeedbackPage>> list(
        @PathVariable UUID projectId,
        @PathVariable String evaluatorCode,
        @RequestParam(required = false) String cursor,
        @RequestParam(required = false) Integer limit
    ) {
        return service.list(projectId, evaluatorCode, cursor, limit)
            .map(value -> ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(value));
    }

    @Operation(operationId = "createPushEvaluatorReviewFeedback")
    @PostMapping(
        consumes = MediaType.APPLICATION_JSON_VALUE,
        produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<ResponseEntity<ReviewFeedback>> create(
        @PathVariable UUID projectId,
        @PathVariable String evaluatorCode,
        @RequestHeader("Idempotency-Key") String idempotencyKey,
        @Valid @RequestBody ReviewFeedbackRequest request
    ) {
        return createResponse(
            projectId,
            evaluatorCode,
            null,
            idempotencyKey,
            request
        );
    }

    @Operation(operationId = "supersedePushEvaluatorReviewFeedback")
    @PostMapping(
        value = "/{feedbackId}/supersede",
        consumes = MediaType.APPLICATION_JSON_VALUE,
        produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<ResponseEntity<ReviewFeedback>> supersede(
        @PathVariable UUID projectId,
        @PathVariable String evaluatorCode,
        @PathVariable UUID feedbackId,
        @RequestHeader("Idempotency-Key") String idempotencyKey,
        @Valid @RequestBody ReviewFeedbackRequest request
    ) {
        return createResponse(
            projectId,
            evaluatorCode,
            feedbackId,
            idempotencyKey,
            request
        );
    }

    private Mono<ResponseEntity<ReviewFeedback>> createResponse(
        UUID projectId,
        String evaluatorCode,
        UUID supersedesFeedbackId,
        String idempotencyKey,
        ReviewFeedbackRequest request
    ) {
        Mono<ReviewFeedback> operation = supersedesFeedbackId == null
            ? service.create(
                projectId,
                evaluatorCode,
                request.sentiment(),
                request.pushTitle(),
                request.pushDescription(),
                request.reviewerComment(),
                request.proposedTitle(),
                request.proposedDescription(),
                request.observedEvaluatorVersionId(),
                request.additionalEvaluatorCodes(),
                request.sourceName(),
                request.sourceObservedOn(),
                request.sourceRowNumber(),
                request.sourceSha256(),
                request.sourceOriginalScore(),
                idempotencyKey
            )
            : service.supersede(
                projectId,
                evaluatorCode,
                supersedesFeedbackId,
                request.sentiment(),
                request.pushTitle(),
                request.pushDescription(),
                request.reviewerComment(),
                request.proposedTitle(),
                request.proposedDescription(),
                request.observedEvaluatorVersionId(),
                request.additionalEvaluatorCodes(),
                request.sourceName(),
                request.sourceObservedOn(),
                request.sourceRowNumber(),
                request.sourceSha256(),
                request.sourceOriginalScore(),
                idempotencyKey
            );
        return operation.map(value -> ResponseEntity
            .status(HttpStatus.CREATED)
            .location(URI.create(
                "/api/v1/projects/" + projectId
                    + "/push-evaluators/" + evaluatorCode
                    + "/review-feedback/" + value.id()
            ))
            .cacheControl(CacheControl.noStore())
            .body(value));
    }

    public record ReviewFeedbackRequest(
        @NotNull ReviewerSentiment sentiment,
        @NotBlank @Size(max = 5000) String pushTitle,
        @NotBlank @Size(max = 10000) String pushDescription,
        @Size(max = 20000) String reviewerComment,
        @Size(max = 5000) String proposedTitle,
        @Size(max = 10000) String proposedDescription,
        UUID observedEvaluatorVersionId,
        @Size(max = 19) List<@NotBlank @Size(max = 120) String>
            additionalEvaluatorCodes,
        @Size(max = 512) String sourceName,
        LocalDate sourceObservedOn,
        Integer sourceRowNumber,
        @Size(min = 64, max = 64) String sourceSha256,
        @DecimalMin("0") @DecimalMax("1") BigDecimal sourceOriginalScore
    ) implements StrictJsonInput {
    }
}
