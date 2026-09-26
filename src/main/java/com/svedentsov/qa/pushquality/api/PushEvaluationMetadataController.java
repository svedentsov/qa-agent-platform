package com.svedentsov.qa.pushquality.api;

import com.svedentsov.qa.pushquality.api.PushRunApiContracts.EvaluationResponse;
import com.svedentsov.qa.pushquality.api.PushRunApiContracts.UpdateEvaluationMetadataRequest;
import com.svedentsov.qa.pushquality.application.PushAuditTransportVersionService;
import com.svedentsov.qa.pushquality.application.PushEvaluationMetadataService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

import java.util.Objects;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.application.PushAuditTransportVersionService.ApiVersion.V1;

/** Draft-only metadata command for an uploaded evaluation run. */
@RestController
@RequestMapping("/api/v1/push-evaluations")
@Tag(name = "Push Quality Runs")
public final class PushEvaluationMetadataController {

    private final PushEvaluationMetadataService service;
    private final PushAuditTransportVersionService versions;

    public PushEvaluationMetadataController(
        PushEvaluationMetadataService service,
        PushAuditTransportVersionService versions
    ) {
        this.service = Objects.requireNonNull(service, "service");
        this.versions = Objects.requireNonNull(versions, "versions");
    }

    @Operation(operationId = "updatePushEvaluationMetadata")
    @PatchMapping(
        value = "/{runId}/metadata",
        consumes = MediaType.APPLICATION_JSON_VALUE,
        produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<ResponseEntity<EvaluationResponse>> updateMetadata(
        @PathVariable UUID runId,
        @RequestHeader(value = "If-Match", required = false) String ifMatch,
        @Valid @RequestBody UpdateEvaluationMetadataRequest request
    ) {
        return versions.requireRun(runId, V1)
            .then(service.update(
                runId,
                ifMatch,
                request.auditName(),
                request.auditDescription()
            ))
            .map(status -> {
                EvaluationResponse response = EvaluationResponse.from(status);
                return ResponseEntity.ok()
                    .eTag(response.etag())
                    .body(response);
            });
    }
}
