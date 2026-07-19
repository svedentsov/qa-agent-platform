package com.svedentsov.qa.orchestration.runtime.api;

import com.svedentsov.qa.orchestration.runtime.postrun.PostRunReviewQuery;
import com.svedentsov.qa.orchestration.runtime.postrun.PostRunReviewAuditRepository;
import com.svedentsov.qa.orchestration.runtime.postrun.PostRunReviewDiagnosticsService;
import com.svedentsov.qa.orchestration.runtime.postrun.PostRunReviewReplayCommand;
import com.svedentsov.qa.orchestration.runtime.postrun.PostRunReviewService;
import com.svedentsov.qa.orchestration.runtime.postrun.PostRunReviewRecord;
import com.svedentsov.qa.orchestration.security.OrchestrationResourceScopeAuthorizer;
import com.svedentsov.qa.shared.exception.AccessDeniedException;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.util.context.ContextView;

import java.util.UUID;

/**
 * Описывает вложенный компонент Agent Post Run Review Controller, используемый в контуре HTTP API agent runtime.
 */
@RestController
@RequestMapping("/api/v1/orchestrator/agent-runtime/post-run-reviews")
@RequiredArgsConstructor
@Tag(name = "Post-run review", description = "Post-run self-improvement review records and retry operations")
public class AgentPostRunReviewController {

    private static final int MAX_CANCEL_REASON_LENGTH = 80;

    private final PostRunReviewService reviewService;
    private final PostRunReviewDiagnosticsService diagnosticsService;
    private final PostRunReviewAuditRepository auditRepository;
    private final OrchestrationResourceScopeAuthorizer scopeAuthorizer;

    @GetMapping
    @Operation(summary = "List post-run review records")
    public Flux<AgentPostRunReviewApiDtos.Review> listReviews(
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String outcome,
            @RequestParam(required = false) String source,
            @RequestParam(required = false) String runtimeModeId,
            @RequestParam(defaultValue = "100") int limit
    ) {
        return reviewService.list(new PostRunReviewQuery(status, outcome, source, runtimeModeId, limit))
                .concatMap(review -> requireAccess(review)
                        .thenReturn(review)
                        .onErrorResume(AccessDeniedException.class, ignored -> Mono.empty()))
                .map(AgentPostRunReviewApiDtos.Review::from);
    }

    @GetMapping("/diagnostics")
    @Operation(summary = "Get post-run review diagnostics")
    public Mono<AgentPostRunReviewApiDtos.Diagnostics> diagnostics() {
        return diagnosticsService.snapshot()
                .map(AgentPostRunReviewApiDtos.Diagnostics::from);
    }

    @GetMapping("/{reviewId}")
    @Operation(summary = "Get post-run review details")
    public Mono<AgentPostRunReviewApiDtos.Review> getReview(@PathVariable UUID reviewId) {
        return authorizedReview(reviewId)
                .map(AgentPostRunReviewApiDtos.Review::from);
    }

    @GetMapping("/{reviewId}/audit-events")
    @Operation(summary = "List post-run review audit events")
    public Flux<AgentPostRunReviewApiDtos.AuditEvent> auditEvents(
            @PathVariable UUID reviewId,
            @RequestParam(defaultValue = "50") int limit
    ) {
        int safeLimit = Math.min(Math.max(limit, 1), 200);
        return authorizedReview(reviewId)
                .thenMany(auditRepository.findByReviewIdOrderByCreatedAtDesc(reviewId))
                .take(safeLimit)
                .map(AgentPostRunReviewApiDtos.AuditEvent::from);
    }

    @PostMapping("/{reviewId}/retry")
    @Operation(summary = "Retry failed post-run review")
    public Mono<AgentPostRunReviewApiDtos.Review> retryReview(@PathVariable UUID reviewId) {
        return authorizedReview(reviewId)
                .then(Mono.defer(() -> reviewService.retry(reviewId)))
                .map(AgentPostRunReviewApiDtos.Review::from);
    }

    @PostMapping("/{reviewId}/cancel")
    @Operation(summary = "Cancel queued or running post-run review")
    public Mono<AgentPostRunReviewApiDtos.Review> cancelReview(
            @PathVariable UUID reviewId,
            @RequestBody(required = false) AgentPostRunReviewApiDtos.CancelRequest request
    ) {
        String reason = request == null || request.reason() == null || request.reason().isBlank()
                ? "USER_REQUESTED"
                : request.reason().trim();
        if (reason.length() > MAX_CANCEL_REASON_LENGTH) {
            return Mono.error(new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Cancel reason must not exceed " + MAX_CANCEL_REASON_LENGTH + " characters"
            ));
        }
        return Mono.deferContextual(contextView -> authorizedReview(reviewId)
                .then(Mono.defer(() -> reviewService.cancel(
                        reviewId,
                        AgentRuntimeApiSupport.authenticatedActor(contextView),
                        reason
                )))
                .map(AgentPostRunReviewApiDtos.Review::from)
                .onErrorMap(IllegalStateException.class, error -> new ResponseStatusException(
                        HttpStatus.CONFLICT,
                        "Post-run review cannot be cancelled in its current state",
                        error
                )));
    }

    @PostMapping("/replay")
    @Operation(summary = "Replay post-run review with explicit admin approval guard")
    public Mono<AgentPostRunReviewApiDtos.Review> replayReview(
            @RequestBody AgentPostRunReviewApiDtos.ReplayRequest request
    ) {
        if (request == null || request.reviewId() == null) {
            return Mono.error(new ResponseStatusException(HttpStatus.BAD_REQUEST, "Нужно указать reviewId для replay"));
        }
        return Mono.deferContextual(contextView -> replayAuthorized(request, contextView));
    }

    private Mono<AgentPostRunReviewApiDtos.Review> replayAuthorized(
            AgentPostRunReviewApiDtos.ReplayRequest request,
            ContextView contextView
    ) {
        PostRunReviewReplayCommand command = new PostRunReviewReplayCommand(
                request.reviewId(),
                request.force(),
                request.approved(),
                request.dryRun(),
                request.approvalScope(),
                AgentRuntimeApiSupport.authenticatedActor(contextView),
                request.reason()
        );
        return authorizedReview(request.reviewId())
                .then(Mono.defer(() -> reviewService.replay(command)))
                .map(AgentPostRunReviewApiDtos.Review::from)
                .onErrorMap(IllegalStateException.class, error -> new ResponseStatusException(
                        HttpStatus.FORBIDDEN,
                        "Replay требует force=true, approved=true, actor, reason и approvalScope ADMIN или POST_RUN_REVIEW_REPLAY",
                        error
                ));
    }

    private Mono<PostRunReviewRecord> authorizedReview(UUID reviewId) {
        return reviewService.get(reviewId)
                .flatMap(review -> requireAccess(review).thenReturn(review));
    }

    private Mono<Void> requireAccess(PostRunReviewRecord review) {
        return scopeAuthorizer.verifyStringScopes(
                review.getTenantId(),
                review.getProjectId(),
                review.getSessionId()
        );
    }
}
