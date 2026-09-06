package com.svedentsov.qa.pushquality.api;

import com.svedentsov.qa.pushquality.api.PushRunApiContracts.EvaluationHistoryResponse;
import com.svedentsov.qa.pushquality.api.PushRunApiContracts.EvaluationProfileOptionResponse;
import com.svedentsov.qa.pushquality.api.PushRunApiContracts.EvaluationProjectOptionResponse;
import com.svedentsov.qa.pushquality.api.PushRunApiContracts.EvaluationResponse;
import com.svedentsov.qa.pushquality.api.PushRunApiContracts.PreflightResponse;
import com.svedentsov.qa.pushquality.api.PushRunApiContracts.RunCommandResponse;
import com.svedentsov.qa.pushquality.api.PushRunApiContracts.RescoreEvaluationRequest;
import com.svedentsov.qa.pushquality.api.PushRunApiContracts.StartEvaluationRequest;
import com.svedentsov.qa.pushquality.application.PushAuditTransportVersionService;
import com.svedentsov.qa.pushquality.application.PushEvaluationLifecycleService;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.application.run.PushEvaluationRescoreService;
import com.svedentsov.qa.pushquality.application.run.PushEvaluationStartService;
import com.svedentsov.qa.pushquality.application.run.PushEvaluationUploadService;
import com.svedentsov.qa.pushquality.domain.PushEvaluationPageLimits;
import com.svedentsov.qa.pushquality.application.PushUploadSource;
import com.svedentsov.qa.shared.exception.PayloadTooLargeException;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.core.io.buffer.DataBufferLimitException;
import org.springframework.core.io.buffer.DataBufferUtils;
import org.springframework.core.io.buffer.DefaultDataBufferFactory;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.UriUtils;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.net.URI;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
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

    /** UTF-8 percent-encoded filename (the same encoding as encodeURIComponent). */
    public static final String FILENAME_HEADER = "X-Push-Filename";
    public static final int MAX_UPLOAD_BYTES = 10_485_760;

    private final PushEvaluationUploadService uploads;
    private final PushEvaluationStartService starts;
    private final PushEvaluationRescoreService rescores;
    private final PushEvaluationLifecycleService lifecycle;
    private final PushAuditTransportVersionService versions;

    public PushRunController(
        PushEvaluationUploadService uploads,
        PushEvaluationStartService starts,
        PushEvaluationRescoreService rescores,
        PushEvaluationLifecycleService lifecycle,
        PushAuditTransportVersionService versions
    ) {
        this.uploads = Objects.requireNonNull(uploads, "uploads");
        this.starts = Objects.requireNonNull(starts, "starts");
        this.rescores = Objects.requireNonNull(rescores, "rescores");
        this.lifecycle = Objects.requireNonNull(lifecycle, "lifecycle");
        this.versions = Objects.requireNonNull(versions, "versions");
    }

    @Operation(operationId = "listPushQualityProjects")
    @GetMapping(
        value = "/push-quality/projects",
        produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Flux<EvaluationProjectOptionResponse> projects() {
        return uploads.listAccessibleProjects()
            .map(EvaluationProjectOptionResponse::from);
    }

    @Operation(operationId = "uploadPushEvaluation")
    @PostMapping(
        value = "/projects/{projectId}/push-evaluations",
        consumes = {
            MediaType.TEXT_PLAIN_VALUE,
            "text/csv",
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
            MediaType.APPLICATION_OCTET_STREAM_VALUE
        },
        produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<ResponseEntity<EvaluationResponse>> upload(
        @PathVariable UUID projectId,
        @RequestHeader(FILENAME_HEADER) String filename,
        @RequestBody Flux<DataBuffer> content
    ) {
        return uploadSource(filename, content)
            .flatMap(source -> uploads.upload(projectId, source))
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

    @Operation(operationId = "replacePushEvaluationSource")
    @PutMapping(
        value = "/push-evaluations/{runId}/source",
        consumes = {
            MediaType.TEXT_PLAIN_VALUE,
            "text/csv",
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
            MediaType.APPLICATION_OCTET_STREAM_VALUE
        },
        produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<ResponseEntity<EvaluationResponse>> replaceSource(
        @PathVariable UUID runId,
        @RequestHeader(value = HttpHeaders.IF_MATCH, required = false)
        String ifMatch,
        @RequestHeader(FILENAME_HEADER) String filename,
        @RequestBody Flux<DataBuffer> content
    ) {
        return versions.requireRun(runId, V1)
            .then(uploadSource(filename, content))
            .flatMap(source -> uploads.replaceSource(
                runId,
                ifMatch,
                source
            ))
            .flatMap(run -> lifecycle.status(run.id())
                .map(status -> {
                    EvaluationResponse response =
                        EvaluationResponse.fromUpload(
                            status,
                            run.preflight()
                        );
                    return ResponseEntity.ok()
                        .eTag(response.etag())
                        .body(response);
                }));
    }

    private static Mono<PushUploadSource> uploadSource(
        String filename,
        Flux<DataBuffer> content
    ) {
        String requestedFilename = requiredFilename(filename);
        return DataBufferUtils.join(content, MAX_UPLOAD_BYTES)
            .switchIfEmpty(Mono.error(new PushQualityFailure(
                PushQualityFailure.FailureKind.UNPROCESSABLE_ENTITY,
                "CSV_FILE_REQUIRED"
            )))
            .map(buffer -> {
                try {
                    byte[] bytes = new byte[buffer.readableByteCount()];
                    buffer.read(bytes);
                    if (bytes.length == 0) {
                        throw new PushQualityFailure(
                            PushQualityFailure.FailureKind.UNPROCESSABLE_ENTITY,
                            "CSV_FILE_REQUIRED"
                        );
                    }
                    return new PushUploadSource(
                        requestedFilename,
                        Mono.just(
                            DefaultDataBufferFactory.sharedInstance
                                .wrap(bytes)
                        )
                    );
                } finally {
                    DataBufferUtils.release(buffer);
                }
            })
            .onErrorMap(
                DataBufferLimitException.class,
                ignored -> new PayloadTooLargeException(MAX_UPLOAD_BYTES)
            );
    }

    private static String requiredFilename(String filename) {
        String value;
        try {
            if (filename == null || filename.length() > 3060
                || filename.chars().anyMatch(character -> character > 127)) {
                throw new IllegalArgumentException();
            }
            // Decode exactly once, preserve literal '+', and reject malformed UTF-8.
            byte[] bytes = UriUtils.decode(filename, StandardCharsets.ISO_8859_1)
                .getBytes(StandardCharsets.ISO_8859_1);
            value = StandardCharsets.UTF_8.newDecoder()
                .decode(ByteBuffer.wrap(bytes)).toString();
        } catch (IllegalArgumentException | CharacterCodingException ignored) {
            throw new PushQualityFailure(
                PushQualityFailure.FailureKind.UNPROCESSABLE_ENTITY,
                "CSV_FILE_REQUIRED"
            );
        }
        if (value.codePoints().anyMatch(Character::isISOControl)) {
            throw new PushQualityFailure(
                PushQualityFailure.FailureKind.UNPROCESSABLE_ENTITY,
                "CSV_FILE_REQUIRED"
            );
        }
        value = value.trim();
        String lower = value.toLowerCase(java.util.Locale.ROOT);
        if (value.isBlank() || value.length() > 255
            || value.contains("/") || value.contains("\\")
            || !(lower.endsWith(".csv") || lower.endsWith(".xlsx"))) {
            throw new PushQualityFailure(
                PushQualityFailure.FailureKind.UNPROCESSABLE_ENTITY,
                "CSV_FILE_REQUIRED"
            );
        }
        return value;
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
        return starts.listConfigurableProfiles(projectId)
            .map(EvaluationProfileOptionResponse::from);
    }

    @Operation(operationId = "listPushEvaluationRescoreProfiles")
    @GetMapping(
        value = "/projects/{projectId}/push-evaluation-rescore-profiles",
        produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Flux<EvaluationProfileOptionResponse> rescoreProfiles(
        @PathVariable UUID projectId
    ) {
        return starts.listPublishedProfiles(projectId)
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
            .then(Mono.defer(() -> starts.startWithConfigurableProfile(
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
            .then(uploads.loadDraftPreview(runId))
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
            .then(uploads.downloadSource(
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
        consumes = MediaType.APPLICATION_JSON_VALUE,
        produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<ResponseEntity<EvaluationResponse>> rescore(
        @PathVariable UUID runId,
        @RequestHeader(
            value = "Idempotency-Key",
            required = false
        )
        String idempotencyKey,
        @Valid @RequestBody RescoreEvaluationRequest request
    ) {
        return versions.requireRun(runId, V1)
            .then(rescores.rescore(
                runId,
                request.evaluationProfileId(),
                request.evaluationProfileVersion(),
                idempotencyKey
            ))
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
