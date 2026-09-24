package com.svedentsov.qa.pushquality.api;

import com.svedentsov.qa.pushquality.application.PushGlobalEvaluatorService;
import com.svedentsov.qa.pushquality.domain.PushGlobalEvaluatorContracts.LifecycleState;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ModelConfiguration;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.GlobalEvaluatorVersionLabel;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.RuntimeConfiguration;
import com.svedentsov.qa.pushquality.domain.PushGlobalEvaluatorContracts.GlobalEvaluatorCatalog;
import com.svedentsov.qa.pushquality.domain.PushGlobalEvaluatorContracts.GlobalEvaluatorContent;
import com.svedentsov.qa.pushquality.domain.PushGlobalEvaluatorContracts.GlobalEvaluatorDetail;
import com.svedentsov.qa.pushquality.domain.PushGlobalEvaluatorContracts.GlobalEvaluatorPreview;
import com.svedentsov.qa.pushquality.domain.PushGlobalEvaluatorContracts.GlobalEvaluatorVersionView;
import com.svedentsov.qa.pushquality.domain.StrictJsonInput;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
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
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

import java.util.Objects;
import java.util.UUID;

/**
 * Administrative API for the one global evaluator catalog.
 */
@RestController
@RequestMapping("/api/v1/push-evaluators")
@Tag(name = "Push Evaluator Global Catalog")
public final class PushGlobalEvaluatorController {

    private final PushGlobalEvaluatorService service;

    public PushGlobalEvaluatorController(
        PushGlobalEvaluatorService service
    ) {
        this.service = Objects.requireNonNull(service, "service");
    }

    @Operation(operationId = "listGlobalPushEvaluators")
    @GetMapping(produces = MediaType.APPLICATION_JSON_VALUE)
    public Mono<ResponseEntity<GlobalEvaluatorCatalog>> catalog() {
        return service.catalog().map(value -> ResponseEntity.ok()
            .cacheControl(CacheControl.noStore())
            .body(value));
    }

    @Operation(operationId = "createGlobalPushEvaluator")
    @PostMapping(
        consumes = MediaType.APPLICATION_JSON_VALUE,
        produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<ResponseEntity<GlobalEvaluatorDetail>> create(
        @RequestHeader(
            value = "Idempotency-Key",
            required = false
        ) String idempotencyKey,
        @Valid @RequestBody CreateGlobalEvaluatorRequest request
    ) {
        return service.createDefinition(
                request.evaluatorCode(),
                request.familyCode(),
                request.label(),
                request.description(),
                LifecycleState.DRAFT,
                idempotencyKey
            )
            .map(value -> detailResponse(HttpStatus.CREATED, value));
    }

    @Operation(operationId = "getGlobalPushEvaluator")
    @GetMapping(
        value = "/{evaluatorCode}",
        produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<ResponseEntity<GlobalEvaluatorDetail>> detail(
        @PathVariable String evaluatorCode
    ) {
        return service.detail(evaluatorCode)
            .map(value -> detailResponse(HttpStatus.OK, value));
    }

    @Operation(operationId = "updateGlobalPushEvaluator")
    @PutMapping(
        value = "/{evaluatorCode}",
        consumes = MediaType.APPLICATION_JSON_VALUE,
        produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<ResponseEntity<GlobalEvaluatorDetail>> update(
        @PathVariable String evaluatorCode,
        @RequestHeader(
            value = HttpHeaders.IF_MATCH,
            required = false
        ) String ifMatch,
        @Valid @RequestBody UpdateGlobalEvaluatorRequest request
    ) {
        return service.updateDefinition(
                evaluatorCode,
                request.label(),
                request.description(),
                ifMatch
            )
            .map(value -> detailResponse(HttpStatus.OK, value));
    }

    @Operation(operationId = "deleteGlobalPushEvaluator")
    @DeleteMapping(
        value = "/{evaluatorCode}",
        produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<ResponseEntity<DeleteGlobalEvaluatorResponse>> delete(
        @PathVariable String evaluatorCode,
        @RequestHeader(
            value = HttpHeaders.IF_MATCH,
            required = false
        ) String ifMatch
    ) {
        return service.deleteDefinition(evaluatorCode, ifMatch)
            .map(code -> ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(new DeleteGlobalEvaluatorResponse(code, true)));
    }

    @Operation(operationId = "getGlobalPushEvaluatorVersion")
    @GetMapping(
        value = "/{evaluatorCode}/versions/{versionId}",
        produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<ResponseEntity<GlobalEvaluatorVersionView>> version(
        @PathVariable String evaluatorCode,
        @PathVariable UUID versionId
    ) {
        return service.version(evaluatorCode, versionId)
            .map(PushGlobalEvaluatorController::versionResponse);
    }

    @Operation(operationId = "previewGlobalPushEvaluator")
    @PostMapping(
        value = "/{evaluatorCode}/preview",
        consumes = MediaType.APPLICATION_JSON_VALUE,
        produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<ResponseEntity<GlobalEvaluatorPreview>> preview(
        @PathVariable String evaluatorCode,
        @Valid @RequestBody PreviewGlobalEvaluatorRequest request
    ) {
        return service.preview(
                evaluatorCode,
                request.content(),
                request.runtimeConfiguration()
            )
            .map(value -> ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(value));
    }

    @Operation(operationId = "createGlobalPushEvaluatorVersion")
    @PostMapping(
        value = "/{evaluatorCode}/versions",
        consumes = MediaType.APPLICATION_JSON_VALUE,
        produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<ResponseEntity<GlobalEvaluatorVersionView>> createVersion(
        @PathVariable String evaluatorCode,
        @RequestHeader(
            value = HttpHeaders.IF_MATCH,
            required = false
        ) String ifMatch,
        @RequestHeader(
            value = "Idempotency-Key",
            required = false
        ) String idempotencyKey,
        @Valid @RequestBody CreateGlobalEvaluatorVersionRequest request
    ) {
        return service.createVersion(
                evaluatorCode,
                request.baseVersionId(),
                ifMatch,
                idempotencyKey,
                request.content(),
                request.modelConfiguration(),
                request.runtimeConfiguration()
            )
            .map(value -> ResponseEntity.status(HttpStatus.CREATED)
                .cacheControl(CacheControl.noStore())
                .eTag(value.etag())
                .body(value));
    }

    @Operation(operationId = "moveGlobalPushEvaluatorLabel")
    @PutMapping(
        value = "/{evaluatorCode}/labels/{label}",
        consumes = MediaType.APPLICATION_JSON_VALUE,
        produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<ResponseEntity<GlobalEvaluatorDetail>> moveLabel(
        @PathVariable String evaluatorCode,
        @PathVariable GlobalEvaluatorVersionLabel label,
        @RequestHeader(
            value = HttpHeaders.IF_MATCH,
            required = false
        ) String ifMatch,
        @Valid @RequestBody MoveGlobalEvaluatorLabelRequest request
    ) {
        return service.moveLabel(
                evaluatorCode,
                label,
                request.versionId(),
                ifMatch
            )
            .map(value -> detailResponse(HttpStatus.OK, value));
    }

    @Operation(operationId = "activateGlobalPushEvaluator")
    @PostMapping(
        value = "/{evaluatorCode}/activate",
        consumes = MediaType.APPLICATION_JSON_VALUE,
        produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<ResponseEntity<GlobalEvaluatorDetail>> activate(
        @PathVariable String evaluatorCode,
        @RequestHeader(
            value = HttpHeaders.IF_MATCH,
            required = false
        ) String ifMatch,
        @Valid @RequestBody ActivateGlobalEvaluatorRequest request
    ) {
        return service.activate(
                evaluatorCode,
                request.versionId(),
                ifMatch
            )
            .map(value -> detailResponse(HttpStatus.OK, value));
    }

    @Operation(operationId = "archiveGlobalPushEvaluator")
    @PostMapping(
        value = "/{evaluatorCode}/archive",
        produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<ResponseEntity<GlobalEvaluatorDetail>> archive(
        @PathVariable String evaluatorCode,
        @RequestHeader(
            value = HttpHeaders.IF_MATCH,
            required = false
        ) String ifMatch
    ) {
        return service.archive(evaluatorCode, ifMatch)
            .map(value -> detailResponse(HttpStatus.OK, value));
    }

    private static ResponseEntity<GlobalEvaluatorDetail> detailResponse(
        HttpStatus status,
        GlobalEvaluatorDetail value
    ) {
        return ResponseEntity.status(status)
            .cacheControl(CacheControl.noStore())
            .eTag(value.etag())
            .body(value);
    }

    private static ResponseEntity<GlobalEvaluatorVersionView> versionResponse(
        GlobalEvaluatorVersionView value
    ) {
        return ResponseEntity.ok()
            .cacheControl(CacheControl.noStore())
            .eTag(value.etag())
            .body(value);
    }

    public record CreateGlobalEvaluatorRequest(
        @NotBlank @Size(max = 120) String evaluatorCode,
        @NotBlank @Size(max = 80) String familyCode,
        @NotBlank @Size(max = 200) String label,
        @NotBlank @Size(max = 2_000) String description
    ) implements StrictJsonInput {
    }

    public record UpdateGlobalEvaluatorRequest(
        @NotBlank @Size(max = 200) String label,
        @NotBlank @Size(max = 2_000) String description
    ) implements StrictJsonInput {
    }

    public record PreviewGlobalEvaluatorRequest(
        @NotNull @Valid GlobalEvaluatorContent content,
        @Valid RuntimeConfiguration runtimeConfiguration
    ) implements StrictJsonInput {
        public PreviewGlobalEvaluatorRequest {
            runtimeConfiguration = runtimeConfiguration == null
                ? RuntimeConfiguration.DEFAULT_LLM
                : runtimeConfiguration;
        }

        public PreviewGlobalEvaluatorRequest(GlobalEvaluatorContent content) {
            this(content, RuntimeConfiguration.DEFAULT_LLM);
        }
    }

    public record CreateGlobalEvaluatorVersionRequest(
        UUID baseVersionId,
        @NotNull @Valid GlobalEvaluatorContent content,
        @Valid ModelConfiguration modelConfiguration,
        @Valid RuntimeConfiguration runtimeConfiguration
    ) implements StrictJsonInput {
        public CreateGlobalEvaluatorVersionRequest {
            modelConfiguration = modelConfiguration == null
                ? ModelConfiguration.DEFAULT
                : modelConfiguration;
            runtimeConfiguration = runtimeConfiguration == null
                ? RuntimeConfiguration.DEFAULT_LLM
                : runtimeConfiguration;
        }
    }

    public record MoveGlobalEvaluatorLabelRequest(
        @NotNull UUID versionId
    ) implements StrictJsonInput {
    }

    public record ActivateGlobalEvaluatorRequest(
        @NotNull UUID versionId
    ) implements StrictJsonInput {
    }

    public record DeleteGlobalEvaluatorResponse(
        String evaluatorCode,
        boolean deleted
    ) {
    }
}
