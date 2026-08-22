package com.svedentsov.qa.pushquality.api;

import com.svedentsov.qa.pushquality.api.PushEvaluationApi.EvaluationHistoryResponse;
import com.svedentsov.qa.pushquality.api.PushEvaluationApi.EvaluationProfileOptionResponse;
import com.svedentsov.qa.pushquality.api.PushEvaluationApi.EvaluationProjectOptionResponse;
import com.svedentsov.qa.pushquality.api.PushEvaluationApi.EvaluationResponse;
import com.svedentsov.qa.pushquality.api.PushEvaluationApi.PreflightResponse;
import com.svedentsov.qa.pushquality.api.PushEvaluationApi.RunCommandResponse;
import com.svedentsov.qa.pushquality.api.PushEvaluationApi.StartEvaluationRequest;
import com.svedentsov.qa.pushquality.application.PushAuditTransportVersionService;
import com.svedentsov.qa.pushquality.application.PushEvaluationApplicationService;
import com.svedentsov.qa.pushquality.application.PushEvaluationLifecycleService;
import com.svedentsov.qa.pushquality.domain.PushEvaluationPageLimits;
import com.svedentsov.qa.pushquality.application.PushUploadSource;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.core.io.buffer.DefaultDataBufferFactory;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.codec.multipart.FilePart;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.net.URI;
import java.util.Objects;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.api.PushEvaluationHttpSupport.attachment;
import static com.svedentsov.qa.pushquality.api.PushEvaluationHttpSupport.csvMediaType;
import static com.svedentsov.qa.pushquality.application.PushAuditTransportVersionService.ApiVersion.V1;

/**
 * Run lifecycle, project/profile discovery and source-file HTTP resources.
 */
@RestController
@RequestMapping("/api/v1")
@Tag(name = "Push Quality Runs")
public final class PushRunController {

    private final PushEvaluationApplicationService service;
    private final PushEvaluationLifecycleService lifecycle;
    private final PushAuditTransportVersionService versions;

    public PushRunController(
        PushEvaluationApplicationService service,
        PushEvaluationLifecycleService lifecycle,
        PushAuditTransportVersionService versions
    ) {
        this.service = Objects.requireNonNull(service, "service");
        this.lifecycle = Objects.requireNonNull(lifecycle, "lifecycle");
        this.versions = Objects.requireNonNull(versions, "versions");
    }

    @Operation(operationId = "listPushQualityProjects")
    @GetMapping(
        value = "/push-quality/projects",
        produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Flux<EvaluationProjectOptionResponse> projects() {
        return service.listAccessibleProjects()
            .map(EvaluationProjectOptionResponse::from);
    }

    @Operation(operationId = "uploadPushEvaluation")
    @PostMapping(
        value = "/projects/{projectId}/push-evaluations",
        consumes = MediaType.MULTIPART_FORM_DATA_VALUE,
        produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<ResponseEntity<EvaluationResponse>> upload(
        @PathVariable UUID projectId,
        @RequestPart("file") Mono<FilePart> file
    ) {
        return file.switchIfEmpty(Mono.error(
                new IllegalArgumentException("CSV or XLSX file is required")
            ))
            .flatMap(part -> service.upload(
                projectId,
                new PushUploadSource(
                    part.filename(),
                    part.content()
                )
            ))
            .flatMap(run -> lifecycle.status(run.id())
                .map(status -> {
                    EvaluationResponse response =
                        EvaluationResponse.fromUpload(
                            status,
                            run.preflight()
                        );
                    return ResponseEntity.created(
                            URI.create(response.statusUrl())
                        )
                        .eTag(response.etag())
                        .body(response);
                }));
    }

    @Operation(operationId = "listPushEvaluationHistory")
    @GetMapping(
        value = "/projects/{projectId}/push-evaluations",
        produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<EvaluationHistoryResponse> history(
        @PathVariable UUID projectId,
        @RequestParam(
            name = "page",
            defaultValue = "0"
        )
        int page,
        @RequestParam(
            name = "size",
            defaultValue = PushEvaluationPageLimits
                .HISTORY_DEFAULT_PAGE_SIZE_TEXT
        )
        int size
    ) {
        return lifecycle.history(projectId, page, size)
            .map(EvaluationHistoryResponse::from);
    }

    @Operation(operationId = "listPushEvaluationProfiles")
    @GetMapping(
        value = "/projects/{projectId}/push-evaluation-profiles",
        produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Flux<EvaluationProfileOptionResponse> profiles(
        @PathVariable UUID projectId
    ) {
        return service.listConfigurableProfiles(projectId)
            .map(EvaluationProfileOptionResponse::from);
    }

    @Operation(operationId = "startPushEvaluation")
    @PostMapping(
        value = "/push-evaluations/{runId}/start",
        consumes = MediaType.APPLICATION_JSON_VALUE,
        produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<ResponseEntity<EvaluationResponse>> start(
        @PathVariable UUID runId,
        @RequestHeader(
            value = HttpHeaders.IF_MATCH,
            required = false
        )
        String ifMatch,
        @RequestHeader(
            value = "Idempotency-Key",
            required = false
        )
        String idempotencyKey,
        @Valid @RequestBody StartEvaluationRequest request
    ) {
        return versions.requireRun(runId, V1)
            .then(Mono.defer(() -> service.startWithConfigurableProfile(
                runId,
                ifMatch,
                idempotencyKey,
                request.toDomain()
            )))
            .flatMap(run -> lifecycle.status(run.id()))
            .map(status -> {
                EvaluationResponse response =
                    EvaluationResponse.from(status);
                return ResponseEntity.status(HttpStatus.ACCEPTED)
                    .location(URI.create(response.statusUrl()))
                    .eTag(response.etag())
                    .body(response);
            });
    }

    @Operation(operationId = "getPushEvaluation")
    @GetMapping(
        value = "/push-evaluations/{runId}",
        produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<ResponseEntity<EvaluationResponse>> status(
        @PathVariable UUID runId
    ) {
        return versions.requireRun(runId, V1)
            .then(lifecycle.status(runId))
            .map(status -> {
                EvaluationResponse response =
                    EvaluationResponse.from(status);
                return ResponseEntity.ok()
                    .eTag(response.etag())
                    .body(response);
            });
    }

    @Operation(operationId = "getPushEvaluationDraftPreview")
    @GetMapping(
        value = "/push-evaluations/{runId}/preview",
        produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<ResponseEntity<PreflightResponse>> draftPreview(
        @PathVariable UUID runId
    ) {
        return versions.requireRun(runId, V1)
            .then(service.loadDraftPreview(runId))
            .map(preflight -> ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(PreflightResponse.from(preflight)));
    }

    @Operation(operationId = "downloadPushEvaluationSource")
    @GetMapping(
        value = "/push-evaluations/{runId}/source",
        produces = "text/csv"
    )
    public Mono<ResponseEntity<Flux<DataBuffer>>> downloadSource(
        @PathVariable UUID runId
    ) {
        return versions.requireRun(runId, V1)
            .then(service.downloadSource(
                runId,
                DefaultDataBufferFactory.sharedInstance
            ))
            .map(download -> ResponseEntity.ok()
                .contentType(csvMediaType())
                .cacheControl(CacheControl.noStore())
                .header(
                    HttpHeaders.CONTENT_DISPOSITION,
                    attachment(download.filename())
                )
                .body(download.content()));
    }

    @Operation(operationId = "cancelPushEvaluation")
    @PostMapping(
        value = "/push-evaluations/{runId}/cancel",
        produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<ResponseEntity<EvaluationResponse>> cancel(
        @PathVariable UUID runId
    ) {
        return versions.requireRun(runId, V1)
            .then(lifecycle.cancel(runId))
            .map(status -> {
                EvaluationResponse response =
                    EvaluationResponse.from(status);
                return ResponseEntity.ok()
                    .eTag(response.etag())
                    .body(response);
            });
    }

    @Operation(operationId = "pausePushEvaluation")
    @PostMapping(
        value = "/push-evaluations/{runId}/pause",
        produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<ResponseEntity<EvaluationResponse>> pause(
        @PathVariable UUID runId
    ) {
        return versions.requireRun(runId, V1)
            .then(lifecycle.pause(runId))
            .map(status -> {
                EvaluationResponse response = EvaluationResponse.from(status);
                return ResponseEntity.ok()
                    .eTag(response.etag())
                    .body(response);
            });
    }

    @Operation(operationId = "resumePushEvaluation")
    @PostMapping(
        value = "/push-evaluations/{runId}/resume",
        produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<ResponseEntity<EvaluationResponse>> resume(
        @PathVariable UUID runId
    ) {
        return versions.requireRun(runId, V1)
            .then(lifecycle.resume(runId))
            .map(status -> {
                EvaluationResponse response = EvaluationResponse.from(status);
                return ResponseEntity.ok()
                    .eTag(response.etag())
                    .body(response);
            });
    }

    @Operation(operationId = "deletePushEvaluation")
    @DeleteMapping("/push-evaluations/{runId}")
    public Mono<ResponseEntity<Void>> delete(@PathVariable UUID runId) {
        return versions.requireRun(runId, V1)
            .then(lifecycle.delete(runId))
            .thenReturn(ResponseEntity.noContent().build());
    }

    @Operation(operationId = "rescorePushEvaluation")
    @PostMapping(
        value = "/push-evaluations/{runId}/rescore",
        produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<ResponseEntity<EvaluationResponse>> rescore(
        @PathVariable UUID runId,
        @RequestHeader(
            value = "Idempotency-Key",
            required = false
        )
        String idempotencyKey
    ) {
        return versions.requireRun(runId, V1)
            .then(service.rescore(runId, idempotencyKey))
            .flatMap(rescored -> lifecycle.status(rescored.id()))
            .map(status -> {
                EvaluationResponse response =
                    EvaluationResponse.from(status);
                return ResponseEntity.status(HttpStatus.ACCEPTED)
                    .location(URI.create(response.statusUrl()))
                    .eTag(response.etag())
                    .body(response);
            });
    }

    @Operation(operationId = "retryPushEvaluation")
    @PostMapping(
        value = "/push-evaluations/{runId}/retry",
        produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<ResponseEntity<RunCommandResponse>> retry(
        @PathVariable UUID runId,
        @RequestHeader(
            value = "Idempotency-Key",
            required = false
        )
        String idempotencyKey
    ) {
        return versions.requireRun(runId, V1)
            .then(lifecycle.retry(runId, idempotencyKey))
            .map(result -> ResponseEntity.status(HttpStatus.ACCEPTED)
                .location(URI.create(
                    "/api/v1/push-evaluations/"
                        + result.runId()
                ))
                .body(RunCommandResponse.from(result)));
    }
}
