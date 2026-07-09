package com.svedentsov.qa.orchestration.runtime.api;

import com.svedentsov.qa.orchestration.runtime.postrun.PostRunReviewQuery;
import com.svedentsov.qa.orchestration.runtime.postrun.PostRunReviewAuditRepository;
import com.svedentsov.qa.orchestration.runtime.postrun.PostRunReviewDiagnosticsService;
import com.svedentsov.qa.orchestration.runtime.postrun.PostRunReviewReplayCommand;
import com.svedentsov.qa.orchestration.runtime.postrun.PostRunReviewRunner;
import com.svedentsov.qa.orchestration.runtime.postrun.PostRunReviewService;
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

import java.util.UUID;

/**
 * Описывает вложенный компонент Agent Post Run Review Controller, используемый в контуре HTTP API agent runtime.
 */
@RestController
@RequestMapping("/api/v1/orchestrator/agent-runtime/post-run-reviews")
@RequiredArgsConstructor
@Tag(name = "Post-run review", description = "Post-run self-improvement review records and retry operations")
public class AgentPostRunReviewController {

    private final PostRunReviewService reviewService;
    private final PostRunReviewRunner runner;
    private final PostRunReviewDiagnosticsService diagnosticsService;
    private final PostRunReviewAuditRepository auditRepository;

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
        return reviewService.get(reviewId)
                .map(AgentPostRunReviewApiDtos.Review::from);
    }

    @GetMapping("/{reviewId}/audit-events")
    @Operation(summary = "List post-run review audit events")
    public Flux<AgentPostRunReviewApiDtos.AuditEvent> auditEvents(
            @PathVariable UUID reviewId,
            @RequestParam(defaultValue = "50") int limit
    ) {
        int safeLimit = Math.min(Math.max(limit, 1), 200);
        return auditRepository.findByReviewIdOrderByCreatedAtDesc(reviewId)
                .take(safeLimit)
                .map(AgentPostRunReviewApiDtos.AuditEvent::from);
    }

    @PostMapping("/{reviewId}/retry")
    @Operation(summary = "Retry failed post-run review")
    public Mono<AgentPostRunReviewApiDtos.Review> retryReview(@PathVariable UUID reviewId) {
        return reviewService.retry(reviewId)
                .flatMap(runner::run)
                .map(AgentPostRunReviewApiDtos.Review::from);
    }

    @PostMapping("/replay")
    @Operation(summary = "Replay post-run review with explicit admin approval guard")
    public Mono<AgentPostRunReviewApiDtos.Review> replayReview(
            @RequestBody AgentPostRunReviewApiDtos.ReplayRequest request
    ) {
        if (request == null || request.reviewId() == null) {
            return Mono.error(new ResponseStatusException(HttpStatus.BAD_REQUEST, "Нужно указать reviewId для replay"));
        }
        PostRunReviewReplayCommand command = new PostRunReviewReplayCommand(
                request.reviewId(),
                request.force(),
                request.approved(),
                request.dryRun(),
                request.approvalScope(),
                request.actor(),
                request.reason()
        );
        return reviewService.replay(command)
                .flatMap(record -> command.dryRun() ? Mono.just(record) : runner.run(record))
                .map(AgentPostRunReviewApiDtos.Review::from)
                .onErrorMap(IllegalStateException.class, error -> new ResponseStatusException(
                        HttpStatus.FORBIDDEN,
                        "Replay требует force=true, approved=true, actor, reason и approvalScope ADMIN или POST_RUN_REVIEW_REPLAY",
                        error
                ));
    }
}
