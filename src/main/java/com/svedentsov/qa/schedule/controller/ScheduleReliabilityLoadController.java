package com.svedentsov.qa.schedule.controller;

import com.svedentsov.qa.schedule.dto.ScheduleReliabilityLoadDashboardResponse;
import com.svedentsov.qa.schedule.service.ScheduleReliabilityLoadService;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

import java.time.Instant;

@RestController
@RequestMapping("/api/v1/schedule")
public class ScheduleReliabilityLoadController {

    private final ScheduleReliabilityLoadService reliabilityLoadService;

    public ScheduleReliabilityLoadController(ScheduleReliabilityLoadService reliabilityLoadService) {
        this.reliabilityLoadService = reliabilityLoadService;
    }

    @GetMapping("/reliability-load")
    public Mono<ScheduleReliabilityLoadDashboardResponse> getReliabilityLoadDashboard(
            @RequestParam(defaultValue = "24h") String window,
            @RequestParam(required = false) Instant from,
            @RequestParam(required = false) Instant to,
            @RequestParam(defaultValue = "5") int limit) {
        return reliabilityLoadService.getDashboard(window, from, to, limit);
    }

    @ExceptionHandler(IllegalArgumentException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public ScheduleReliabilityLoadError handleIllegalArgumentException(IllegalArgumentException exception) {
        return new ScheduleReliabilityLoadError("invalid_schedule_dashboard_request", exception.getMessage());
    }

    public record ScheduleReliabilityLoadError(String code, String message) {}
}
