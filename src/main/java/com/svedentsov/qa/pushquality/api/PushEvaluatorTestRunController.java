package com.svedentsov.qa.pushquality.api;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.svedentsov.qa.pushquality.application.PushEvaluatorTestRunService;
import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts.ReferenceType;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Mono;

import java.net.URI;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.MAX_REFERENCE_ENTRY_SELECTION;
import static com.svedentsov.qa.pushquality.application.PushEvaluatorMappingSourceReader.MAX_TEST_ITEMS;

@RestController
@RequestMapping("/api/v1/projects/{projectId}/push-evaluators/{evaluatorCode}/versions/{versionId}/test-runs")
@Tag(name="Push Evaluator Library")
public final class PushEvaluatorTestRunController {
    public record LaunchRequest(@NotNull UUID datasetId,@NotNull UUID datasetRevisionId,
        @NotNull @Size(min=1,max=MAX_TEST_ITEMS) List<@NotNull UUID> itemIds,
        Map<ReferenceType,@NotNull UUID> referenceVersions,
        Map<ReferenceType,@NotNull @Size(max=MAX_REFERENCE_ENTRY_SELECTION) List<@NotNull UUID>> referenceEntries) {
        @JsonAnySetter public void rejectUnknownField(String name,Object value) { throw new IllegalArgumentException("Unknown diagnostic launch field"); }
        PushEvaluatorTestRunService.Selection selection() {
            return new PushEvaluatorTestRunService.Selection(datasetId,datasetRevisionId,itemIds,
                referenceVersions==null?Map.of():referenceVersions,referenceEntries==null?Map.of():referenceEntries);
        }
    }
    public record EmptyRequest() {
        @JsonAnySetter public void rejectUnknownField(String name,Object value) { throw new IllegalArgumentException("This diagnostic operation accepts no fields"); }
    }

    private final PushEvaluatorTestRunService service;
    public PushEvaluatorTestRunController(PushEvaluatorTestRunService service) { this.service=Objects.requireNonNull(service); }

    @PostMapping(consumes=MediaType.APPLICATION_JSON_VALUE,produces=MediaType.APPLICATION_JSON_VALUE)
    @Operation(operationId="launchPushEvaluatorDiagnosticTestRun")
    public Mono<ResponseEntity<PushEvaluatorTestRunResponse>> launch(@PathVariable UUID projectId,@PathVariable String evaluatorCode,
        @PathVariable UUID versionId,@RequestHeader("Idempotency-Key") @NotBlank @Size(max=255) String idempotencyKey,
        @Valid @RequestBody LaunchRequest request) {
        return service.launch(projectId,evaluatorCode,versionId,idempotencyKey,request.selection())
            .map(PushEvaluatorTestRunResponse::from).map(value->response(value,HttpStatus.ACCEPTED));
    }

    @GetMapping(value="/{runId}",produces=MediaType.APPLICATION_JSON_VALUE)
    @Operation(operationId="readPushEvaluatorDiagnosticTestRun")
    public Mono<ResponseEntity<PushEvaluatorTestRunResponse>> read(@PathVariable UUID projectId,@PathVariable String evaluatorCode,
        @PathVariable UUID versionId,@PathVariable UUID runId) {
        return service.read(projectId,evaluatorCode,versionId,runId)
            .map(PushEvaluatorTestRunResponse::from).map(value->response(value,HttpStatus.OK));
    }

    @PostMapping(value="/{runId}/cancel",produces=MediaType.APPLICATION_JSON_VALUE)
    @Operation(operationId="cancelPushEvaluatorDiagnosticTestRun")
    public Mono<ResponseEntity<PushEvaluatorTestRunResponse>> cancel(@PathVariable UUID projectId,@PathVariable String evaluatorCode,
        @PathVariable UUID versionId,@PathVariable UUID runId,@Valid @RequestBody(required=false) EmptyRequest request) {
        return service.cancel(projectId,evaluatorCode,versionId,runId)
            .map(PushEvaluatorTestRunResponse::from).map(value->response(value,HttpStatus.OK));
    }

    @PostMapping(value="/{runId}/retry",produces=MediaType.APPLICATION_JSON_VALUE)
    @Operation(operationId="retryPushEvaluatorDiagnosticTestRun")
    public Mono<ResponseEntity<PushEvaluatorTestRunResponse>> retry(@PathVariable UUID projectId,@PathVariable String evaluatorCode,
        @PathVariable UUID versionId,@PathVariable UUID runId,@RequestHeader("Idempotency-Key") @NotBlank @Size(max=255) String idempotencyKey,
        @Valid @RequestBody(required=false) EmptyRequest request) {
        return service.retryFailed(projectId,evaluatorCode,versionId,runId,idempotencyKey)
            .map(PushEvaluatorTestRunResponse::from).map(value->response(value,HttpStatus.ACCEPTED));
    }

    private static ResponseEntity<PushEvaluatorTestRunResponse> response(PushEvaluatorTestRunResponse value,HttpStatus status) {
        return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).eTag("diagnostic-"+value.id()+"-"+value.revision())
            .location(URI.create("/api/v1/projects/%s/push-evaluators/%s/versions/%s/test-runs/%s"
                .formatted(value.projectId(),value.evaluatorCode(),value.evaluatorVersionId(),value.id()))).body(value);
    }
}
