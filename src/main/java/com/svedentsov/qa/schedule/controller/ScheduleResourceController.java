package com.svedentsov.qa.schedule.controller;

import com.svedentsov.qa.schedule.dto.ScheduleResourcePoolResponse;
import com.svedentsov.qa.schedule.dto.ScheduleResourceRequirementRequest;
import com.svedentsov.qa.schedule.dto.ScheduleResourceRequirementResponse;
import com.svedentsov.qa.schedule.service.ScheduleResourceService;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

import java.util.List;

@RestController
@RequestMapping("/api/v1/schedule")
public class ScheduleResourceController {

    private final ScheduleResourceService resourceService;

    public ScheduleResourceController(ScheduleResourceService resourceService) {
        this.resourceService = resourceService;
    }

    @GetMapping("/resources")
    public Mono<List<ScheduleResourcePoolResponse>> getResourcePools() {
        return resourceService.listPools();
    }

    @GetMapping("/{jobId}/resources")
    public Mono<List<ScheduleResourceRequirementResponse>> getJobResources(@PathVariable Long jobId) {
        return resourceService.requirementsForJob(jobId);
    }

    @PutMapping("/{jobId}/resources")
    public Mono<List<ScheduleResourceRequirementResponse>> replaceJobResources(
            @PathVariable Long jobId,
            @RequestBody List<ScheduleResourceRequirementRequest> requests) {
        return resourceService.replaceRequirements(jobId, requests);
    }

    @ExceptionHandler(IllegalArgumentException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public ScheduleResourceError handleIllegalArgument(IllegalArgumentException exception) {
        return new ScheduleResourceError("invalid_schedule_resource", exception.getMessage());
    }

    public record ScheduleResourceError(String code, String message) {
    }
}
