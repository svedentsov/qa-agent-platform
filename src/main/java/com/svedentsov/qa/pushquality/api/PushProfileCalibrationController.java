package com.svedentsov.qa.pushquality.api;

import com.svedentsov.qa.pushquality.application.PushProfileCalibrationService;
import com.svedentsov.qa.pushquality.domain.PushProfileCalibrationContracts
        .CalibrationJobView;
import com.svedentsov.qa.pushquality.domain.StrictJsonInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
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
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.net.URI;
import java.util.UUID;

/** Durable development and one-shot acceptance checks for profile prompts. */
@RestController
@RequestMapping("/api/v1/projects/{projectId}/push-evaluation-profile-drafts/{draftId}")
@Tag(name = "Push Quality Profile Calibration")
public final class PushProfileCalibrationController {

    private final PushProfileCalibrationService service;

    public PushProfileCalibrationController(
            PushProfileCalibrationService service
    ) {
        this.service = service;
    }

    @Operation(operationId = "startPushProfileDevelopmentCheck")
    @PostMapping(
            value = "/development-checks",
            consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<ResponseEntity<CalibrationJobView>> development(
            @PathVariable UUID projectId,
            @PathVariable UUID draftId,
            @RequestHeader(
                    value = "Idempotency-Key",
                    required = false
            ) String idempotencyKey,
            @Valid @RequestBody StartCheckRequest request
    ) {
        return service.startDevelopment(
                        projectId,
                        draftId,
                        request.taskType(),
                        idempotencyKey
                )
                .map(job -> accepted(projectId, draftId, job));
    }

    @Operation(operationId = "startPushProfileCalibration")
    @PostMapping(
            value = "/calibrations",
            consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<ResponseEntity<CalibrationJobView>> calibration(
            @PathVariable UUID projectId,
            @PathVariable UUID draftId,
            @RequestHeader(
                    value = "Idempotency-Key",
                    required = false
            ) String idempotencyKey,
            @Valid @RequestBody StartCheckRequest request
    ) {
        return service.startAcceptance(
                        projectId,
                        draftId,
                        request.taskType(),
                        idempotencyKey
                )
                .map(job -> accepted(projectId, draftId, job));
    }

    @Operation(operationId = "listPushProfileCalibrationJobs")
    @GetMapping(
            value = "/calibrations",
            produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Flux<CalibrationJobView> list(
            @PathVariable UUID projectId,
            @PathVariable UUID draftId,
            @RequestParam SemanticTaskType taskType
    ) {
        return service.list(projectId, draftId, taskType);
    }

    @Operation(operationId = "getPushProfileCalibrationJob")
    @GetMapping(
            value = "/calibrations/{calibrationRunId}",
            produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<ResponseEntity<CalibrationJobView>> get(
            @PathVariable UUID projectId,
            @PathVariable UUID draftId,
            @PathVariable UUID calibrationRunId
    ) {
        return service.get(projectId, draftId, calibrationRunId)
                .map(job -> ResponseEntity.ok()
                        .cacheControl(CacheControl.noStore())
                        .body(job));
    }

    private static ResponseEntity<CalibrationJobView> accepted(
            UUID projectId,
            UUID draftId,
            CalibrationJobView job
    ) {
        return ResponseEntity.status(HttpStatus.ACCEPTED)
                .location(URI.create(
                        "/api/v1/projects/" + projectId
                                + "/push-evaluation-profile-drafts/"
                                + draftId
                                + "/calibrations/" + job.id()
                ))
                .cacheControl(CacheControl.noStore())
                .body(job);
    }

    public record StartCheckRequest(
            @NotNull SemanticTaskType taskType
    ) implements StrictJsonInput {
    }
}
