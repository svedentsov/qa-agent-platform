package com.svedentsov.qa.schedule.controller;

import com.svedentsov.qa.schedule.dto.ScheduleTimelineResponse;
import com.svedentsov.qa.schedule.model.JobStatus;
import com.svedentsov.qa.schedule.model.JobTriggerType;
import com.svedentsov.qa.schedule.model.ScheduleTargetType;
import com.svedentsov.qa.schedule.service.ScheduleTimelineService;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/schedule")
public class ScheduleTimelineController {

    private final ScheduleTimelineService timelineService;

    public ScheduleTimelineController(ScheduleTimelineService timelineService) {
        this.timelineService = timelineService;
    }

    @GetMapping("/timeline")
    public Mono<ScheduleTimelineResponse> getTimeline(@RequestParam Instant from,
                                                      @RequestParam Instant to,
                                                      @RequestParam(required = false) String timeZone,
                                                      @RequestParam(required = false) Integer bucketMinutes,
                                                      @RequestParam(required = false) List<JobStatus> status,
                                                      @RequestParam(required = false) String handler,
                                                      @RequestParam(required = false) List<JobTriggerType> triggerType,
                                                      @RequestParam(required = false) Boolean enabled,
                                                      @RequestParam(required = false) UUID projectId,
                                                      @RequestParam(required = false) List<ScheduleTargetType> targetType,
                                                      @RequestParam(required = false) String query) {
        return timelineService.getTimeline(
                from,
                to,
                timeZone,
                bucketMinutes,
                status,
                handler,
                triggerType,
                enabled,
                projectId,
                targetType,
                query
        );
    }

    @ExceptionHandler(IllegalArgumentException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public ScheduleTimelineError handleIllegalArgumentException(IllegalArgumentException exception) {
        return new ScheduleTimelineError("invalid_schedule_timeline_request", exception.getMessage());
    }

    public record ScheduleTimelineError(String code, String message) {
    }
}
