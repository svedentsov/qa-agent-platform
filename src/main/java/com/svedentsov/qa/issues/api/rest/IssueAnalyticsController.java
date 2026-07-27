package com.svedentsov.qa.issues.api.rest;

import com.svedentsov.qa.issues.api.dto.IssueAnalyticsDto;
import com.svedentsov.qa.issues.application.service.IssueAnalyticsService;
import com.svedentsov.qa.issues.application.service.IssueProjectScopeAuthorizer;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Mono;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * REST контроллер аналитики задач.
 */
@RestController
@RequestMapping("/api/v1/issues/analytics")
@RequiredArgsConstructor
public class IssueAnalyticsController {

    private final IssueAnalyticsService analyticsService;
    private final IssueProjectScopeAuthorizer scopeAuthorizer;

    @GetMapping("/project/{projectId}")
    public Mono<IssueAnalyticsDto> getProjectAnalytics(
            @PathVariable UUID projectId,
            @RequestParam(required = false) LocalDateTime from,
            @RequestParam(required = false) LocalDateTime to) {
        LocalDateTime start = from != null ? from : LocalDateTime.now().minusMonths(1);
        LocalDateTime end = to != null ? to : LocalDateTime.now();
        return scopeAuthorizer.requireProjectAccess(projectId)
                .then(Mono.defer(() -> analyticsService.getProjectAnalytics(projectId, start, end)
                .zipWith(analyticsService.calculateAverageResolutionTime(projectId, start, end))
                .zipWith(analyticsService.calculateCycleTime(projectId, start, end))
                .zipWith(analyticsService.calculateThroughput(projectId, start, end))
                .map(tuple -> {
                    IssueAnalyticsDto dto = tuple.getT1().getT1().getT1();
                    dto.setAverageResolutionTimeHours(tuple.getT1().getT1().getT2());
                    dto.setAverageCycleTimeHours(tuple.getT1().getT2());
                    dto.setThroughput(tuple.getT2());
                    return dto;
                })));
    }

    @GetMapping("/project/{projectId}/mttr")
    public Mono<Double> getAverageResolutionTime(
            @PathVariable UUID projectId,
            @RequestParam(required = false) LocalDateTime from,
            @RequestParam(required = false) LocalDateTime to) {
        LocalDateTime start = from != null ? from : LocalDateTime.now().minusMonths(1);
        LocalDateTime end = to != null ? to : LocalDateTime.now();
        return scopeAuthorizer.requireProjectAccess(projectId)
                .then(Mono.defer(() -> analyticsService.calculateAverageResolutionTime(projectId, start, end)));
    }

    @GetMapping("/project/{projectId}/cycle-time")
    public Mono<Double> getCycleTime(
            @PathVariable UUID projectId,
            @RequestParam(required = false) LocalDateTime from,
            @RequestParam(required = false) LocalDateTime to) {
        LocalDateTime start = from != null ? from : LocalDateTime.now().minusMonths(1);
        LocalDateTime end = to != null ? to : LocalDateTime.now();
        return scopeAuthorizer.requireProjectAccess(projectId)
                .then(Mono.defer(() -> analyticsService.calculateCycleTime(projectId, start, end)));
    }

    @GetMapping("/project/{projectId}/throughput")
    public Mono<Long> getThroughput(
            @PathVariable UUID projectId,
            @RequestParam(required = false) LocalDateTime from,
            @RequestParam(required = false) LocalDateTime to) {
        LocalDateTime start = from != null ? from : LocalDateTime.now().minusMonths(1);
        LocalDateTime end = to != null ? to : LocalDateTime.now();
        return scopeAuthorizer.requireProjectAccess(projectId)
                .then(Mono.defer(() -> analyticsService.calculateThroughput(projectId, start, end)));
    }
}
