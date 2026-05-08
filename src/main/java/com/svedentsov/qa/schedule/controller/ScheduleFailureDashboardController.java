package com.svedentsov.qa.schedule.controller;

import com.svedentsov.qa.schedule.dto.ScheduleFailureActionResponse;
import com.svedentsov.qa.schedule.dto.ScheduleFailureDashboardResponse;
import com.svedentsov.qa.schedule.dto.UpdateScheduleTimeoutRequest;
import com.svedentsov.qa.schedule.service.ScheduleFailureDashboardService;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

import java.time.Instant;

@RestController
@RequestMapping("/api/v1/schedule")
public class ScheduleFailureDashboardController {

    private final ScheduleFailureDashboardService failureDashboardService;

    public ScheduleFailureDashboardController(ScheduleFailureDashboardService failureDashboardService) {
        this.failureDashboardService = failureDashboardService;
    }

    @GetMapping("/failures")
    public Mono<ScheduleFailureDashboardResponse> getFailures(
            @RequestParam(defaultValue = "24h") String window,
            @RequestParam(required = false) Instant from,
            @RequestParam(required = false) Instant to,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String handler,
            @RequestParam(required = false) String owner,
            @RequestParam(required = false) String failureType,
            @RequestParam(required = false) String query,
            @RequestParam(defaultValue = "25") int limit,
            @RequestParam(defaultValue = "0") int offset) {
        return failureDashboardService.getDashboard(
                window,
                from,
                to,
                status,
                handler,
                owner,
                failureType,
                query,
                limit,
                offset
        );
    }

    @GetMapping("/failures/{executionId}")
    public Mono<ScheduleFailureDashboardResponse.ScheduledJobFailureDetail> getFailureDetail(
            @PathVariable Long executionId,
            @RequestParam(defaultValue = "24h") String window,
            @RequestParam(required = false) Instant from,
            @RequestParam(required = false) Instant to) {
        return failureDashboardService.getFailureDetail(executionId, window, from, to);
    }

    @PostMapping("/failures/{executionId}/retry-now")
    public Mono<ScheduleFailureActionResponse> retryNow(@PathVariable Long executionId) {
        return failureDashboardService.retryNow(executionId);
    }

    @PostMapping("/failures/{executionId}/cancel")
    public Mono<ScheduleFailureActionResponse> cancel(@PathVariable Long executionId) {
        return failureDashboardService.cancel(executionId);
    }

    @PostMapping("/failures/{executionId}/escalate")
    public Mono<ScheduleFailureActionResponse> escalate(@PathVariable Long executionId) {
        return failureDashboardService.escalate(executionId);
    }

    @PostMapping("/failures/{executionId}/issue")
    public Mono<ScheduleFailureActionResponse> createIssue(@PathVariable Long executionId) {
        return failureDashboardService.createIssue(executionId);
    }

    @PatchMapping("/jobs/{jobId}/timeout")
    public Mono<ScheduleFailureActionResponse> updateTimeout(@PathVariable Long jobId,
                                                             @RequestBody UpdateScheduleTimeoutRequest request) {
        return failureDashboardService.updateTimeout(jobId, request.timeoutMs());
    }

    @ExceptionHandler(IllegalArgumentException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public ScheduleFailureDashboardError handleIllegalArgumentException(IllegalArgumentException exception) {
        return new ScheduleFailureDashboardError("invalid_schedule_failure_request", exception.getMessage());
    }

    @ExceptionHandler(IllegalStateException.class)
    @ResponseStatus(HttpStatus.CONFLICT)
    public ScheduleFailureDashboardError handleIllegalStateException(IllegalStateException exception) {
        return new ScheduleFailureDashboardError("schedule_failure_action_conflict", exception.getMessage());
    }

    public record ScheduleFailureDashboardError(String code, String message) {}
}
