package com.svedentsov.qa.schedule.controller;

import com.svedentsov.qa.schedule.dto.ScheduleMappingDetail;
import com.svedentsov.qa.schedule.dto.ScheduleMappingFilter;
import com.svedentsov.qa.schedule.dto.ScheduleMappingRow;
import com.svedentsov.qa.schedule.dto.ScheduleMappingValidationResponse;
import com.svedentsov.qa.schedule.model.JobStatus;
import com.svedentsov.qa.schedule.model.ScheduleMappingLevel;
import com.svedentsov.qa.schedule.model.ScheduleTargetType;
import com.svedentsov.qa.schedule.model.ScheduleValidationStatus;
import com.svedentsov.qa.schedule.service.ScheduleMappingService;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

@RestController
@RequestMapping("/api/v1/schedule/mappings")
public class ScheduleMappingController {

    private final ScheduleMappingService mappingService;

    public ScheduleMappingController(ScheduleMappingService mappingService) {
        this.mappingService = mappingService;
    }

    @GetMapping
    public Flux<ScheduleMappingRow> listMappings(@RequestParam(required = false) String query,
                                                 @RequestParam(required = false) ScheduleTargetType targetType,
                                                 @RequestParam(required = false) ScheduleMappingLevel level,
                                                 @RequestParam(required = false) Boolean enabled,
                                                 @RequestParam(required = false) JobStatus status,
                                                 @RequestParam(required = false) ScheduleValidationStatus validationStatus,
                                                 @RequestParam(required = false) String owner,
                                                 @RequestParam(defaultValue = "0") int page,
                                                 @RequestParam(defaultValue = "50") int size,
                                                 @RequestParam(defaultValue = "jobName,asc") String sort) {
        return mappingService.listMappings(new ScheduleMappingFilter(
                query,
                targetType,
                level,
                enabled,
                status,
                validationStatus,
                owner,
                page,
                size,
                sort
        ));
    }

    @GetMapping("/{jobId}")
    public Mono<ScheduleMappingDetail> getMapping(@PathVariable Long jobId) {
        return mappingService.getMapping(jobId);
    }

    @PatchMapping("/{jobId}/enable")
    public Mono<ScheduleMappingDetail> enableMapping(@PathVariable Long jobId) {
        return mappingService.enableMapping(jobId);
    }

    @PatchMapping("/{jobId}/disable")
    public Mono<ScheduleMappingDetail> disableMapping(@PathVariable Long jobId) {
        return mappingService.disableMapping(jobId);
    }

    @PostMapping("/{jobId}/validate")
    public Mono<ScheduleMappingValidationResponse> validateMapping(@PathVariable Long jobId) {
        return mappingService.validateMapping(jobId);
    }

    @ExceptionHandler(ScheduleMappingService.MappingNotFoundException.class)
    @ResponseStatus(HttpStatus.NOT_FOUND)
    public ScheduleMappingError handleNotFound(ScheduleMappingService.MappingNotFoundException exception) {
        return new ScheduleMappingError("schedule_mapping_not_found", exception.getMessage());
    }

    public record ScheduleMappingError(String code, String message) {
    }
}
