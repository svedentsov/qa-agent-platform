package com.svedentsov.qa.schedule.controller;

import com.svedentsov.qa.schedule.dto.ExecutionAttemptTimelineItem;
import com.svedentsov.qa.schedule.dto.JobExecutionArtifactResponse;
import com.svedentsov.qa.schedule.dto.JobExecutionDetailResponse;
import com.svedentsov.qa.schedule.dto.JobExecutionHistoryResponse;
import com.svedentsov.qa.schedule.dto.JobExecutionLogResponse;
import com.svedentsov.qa.schedule.dto.ScheduleAuditResponse;
import com.svedentsov.qa.schedule.dto.ScheduleParameterCopyResponse;
import com.svedentsov.qa.schedule.dto.ScheduledJobSummaryResponse;
import com.svedentsov.qa.schedule.service.ScheduleSummaryService;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Instant;

@RestController
@RequestMapping("/api/v1/schedule")
public class ScheduleSummaryController {

    private final ScheduleSummaryService summaryService;

    public ScheduleSummaryController(ScheduleSummaryService summaryService) {
        this.summaryService = summaryService;
    }

    @GetMapping("/{id}/summary")
    public Mono<ScheduledJobSummaryResponse> getSummary(@PathVariable Long id) {
        return summaryService.getSummary(id);
    }

    @GetMapping("/{id}/executions/history")
    public Mono<JobExecutionHistoryResponse> getExecutionHistory(@PathVariable Long id,
                                                                 @RequestParam(required = false) Instant from,
                                                                 @RequestParam(required = false) Instant to,
                                                                 @RequestParam(required = false) String status,
                                                                 @RequestParam(defaultValue = "0") int page,
                                                                 @RequestParam(defaultValue = "20") int size,
                                                                 @RequestParam(defaultValue = "startedAt,desc") String sort) {
        return summaryService.getHistory(id, from, to, status, page, size, sort);
    }

    @GetMapping("/executions/{executionId}")
    public Mono<JobExecutionDetailResponse> getExecutionDetail(@PathVariable Long executionId) {
        return summaryService.getExecutionDetail(executionId);
    }

    @GetMapping("/executions/{executionId}/attempts")
    public Flux<ExecutionAttemptTimelineItem> getExecutionAttempts(@PathVariable Long executionId) {
        return summaryService.getAttempts(executionId);
    }

    @GetMapping("/executions/{executionId}/artifacts")
    public Flux<JobExecutionArtifactResponse> getExecutionArtifacts(@PathVariable Long executionId) {
        return summaryService.getArtifacts(executionId);
    }

    @GetMapping("/executions/{executionId}/logs")
    public Mono<JobExecutionLogResponse> getExecutionLogs(@PathVariable Long executionId,
                                                          @RequestParam(defaultValue = "0") int page,
                                                          @RequestParam(defaultValue = "100") int size) {
        return summaryService.getLogs(executionId, page, size);
    }

    @GetMapping("/{id}/audit")
    public Mono<ScheduleAuditResponse> getAudit(@PathVariable Long id,
                                                @RequestParam(defaultValue = "0") int page,
                                                @RequestParam(defaultValue = "50") int size) {
        return summaryService.getAudit(id, page, size);
    }

    @PostMapping("/{id}/parameters/copy")
    public Mono<ScheduleParameterCopyResponse> copyParameters(@PathVariable Long id) {
        return summaryService.copyParameters(id);
    }

    @ExceptionHandler(ScheduleSummaryService.SummaryNotFoundException.class)
    @ResponseStatus(HttpStatus.NOT_FOUND)
    public ScheduleSummaryError handleNotFound(ScheduleSummaryService.SummaryNotFoundException exception) {
        return new ScheduleSummaryError("schedule_summary_not_found", exception.getMessage());
    }

    @ExceptionHandler({
            ScheduleSummaryService.SummaryRequestException.class,
            IllegalArgumentException.class
    })
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public ScheduleSummaryError handleBadRequest(IllegalArgumentException exception) {
        return new ScheduleSummaryError("invalid_schedule_summary_request", exception.getMessage());
    }

    public record ScheduleSummaryError(String code, String message) {}
}
