package com.svedentsov.qa.pushquality.api;

import com.svedentsov.qa.pushquality.application.PushEvaluatorTemplateService;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorDefinitionContracts.LifecycleState;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ModelConfiguration;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.PromptVersionLabel;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.RuntimeConfiguration;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorTemplateContracts.TemplateCatalog;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorTemplateContracts.TemplateContent;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorTemplateContracts.TemplateDetail;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorTemplateContracts.TemplatePreview;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorTemplateContracts.TemplateVersionView;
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

/** Administrative API for global evaluator prompt templates. */
@RestController
@RequestMapping("/api/v1/push-evaluator-templates")
@Tag(name = "Push Evaluator Templates")
public final class PushEvaluatorTemplateController {

    private final PushEvaluatorTemplateService service;

    public PushEvaluatorTemplateController(
            PushEvaluatorTemplateService service
    ) {
        this.service = Objects.requireNonNull(service, "service");
    }

    @Operation(operationId = "listPushEvaluatorTemplates")
    @GetMapping(produces = MediaType.APPLICATION_JSON_VALUE)
    public Mono<ResponseEntity<TemplateCatalog>> catalog() {
        return service.catalog().map(value -> ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(value));
    }

    @Operation(operationId = "createPushEvaluatorTemplate")
    @PostMapping(
            consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<ResponseEntity<TemplateDetail>> create(
            @RequestHeader(
                    value = "Idempotency-Key",
                    required = false
            ) String idempotencyKey,
            @Valid @RequestBody CreateTemplateRequest request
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

    @Operation(operationId = "getPushEvaluatorTemplate")
    @GetMapping(
            value = "/{evaluatorCode}",
            produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<ResponseEntity<TemplateDetail>> detail(
            @PathVariable String evaluatorCode
    ) {
        return service.detail(evaluatorCode)
                .map(value -> detailResponse(HttpStatus.OK, value));
    }

    @Operation(operationId = "getPushEvaluatorTemplateVersion")
    @GetMapping(
            value = "/{evaluatorCode}/versions/{versionId}",
            produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<ResponseEntity<TemplateVersionView>> version(
            @PathVariable String evaluatorCode,
            @PathVariable UUID versionId
    ) {
        return service.version(evaluatorCode, versionId)
                .map(PushEvaluatorTemplateController::versionResponse);
    }

    @Operation(operationId = "previewPushEvaluatorTemplate")
    @PostMapping(
            value = "/{evaluatorCode}/preview",
            consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<ResponseEntity<TemplatePreview>> preview(
            @PathVariable String evaluatorCode,
            @Valid @RequestBody PreviewTemplateRequest request
    ) {
        return service.preview(evaluatorCode, request.content())
                .map(value -> ResponseEntity.ok()
                        .cacheControl(CacheControl.noStore())
                        .body(value));
    }

    @Operation(operationId = "createPushEvaluatorTemplateVersion")
    @PostMapping(
            value = "/{evaluatorCode}/versions",
            consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<ResponseEntity<TemplateVersionView>> createVersion(
            @PathVariable String evaluatorCode,
            @RequestHeader(
                    value = HttpHeaders.IF_MATCH,
                    required = false
            ) String ifMatch,
            @RequestHeader(
                    value = "Idempotency-Key",
                    required = false
            ) String idempotencyKey,
            @Valid @RequestBody CreateTemplateVersionRequest request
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

    @Operation(operationId = "movePushEvaluatorTemplateLabel")
    @PutMapping(
            value = "/{evaluatorCode}/labels/{label}",
            consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<ResponseEntity<TemplateDetail>> moveLabel(
            @PathVariable String evaluatorCode,
            @PathVariable PromptVersionLabel label,
            @RequestHeader(
                    value = HttpHeaders.IF_MATCH,
                    required = false
            ) String ifMatch,
            @Valid @RequestBody MoveTemplateLabelRequest request
    ) {
        return service.moveLabel(
                        evaluatorCode,
                        label,
                        request.versionId(),
                        ifMatch
                )
                .map(value -> detailResponse(HttpStatus.OK, value));
    }

    @Operation(operationId = "activatePushEvaluatorTemplate")
    @PostMapping(
            value = "/{evaluatorCode}/activate",
            consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<ResponseEntity<TemplateDetail>> activate(
            @PathVariable String evaluatorCode,
            @RequestHeader(
                    value = HttpHeaders.IF_MATCH,
                    required = false
            ) String ifMatch,
            @Valid @RequestBody ActivateTemplateRequest request
    ) {
        return service.activate(
                        evaluatorCode,
                        request.versionId(),
                        ifMatch
                )
                .map(value -> detailResponse(HttpStatus.OK, value));
    }

    private static ResponseEntity<TemplateDetail> detailResponse(
            HttpStatus status,
            TemplateDetail value
    ) {
        return ResponseEntity.status(status)
                .cacheControl(CacheControl.noStore())
                .eTag(value.etag())
                .body(value);
    }

    private static ResponseEntity<TemplateVersionView> versionResponse(
            TemplateVersionView value
    ) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .eTag(value.etag())
                .body(value);
    }

    public record CreateTemplateRequest(
            @NotBlank @Size(max = 120) String evaluatorCode,
            @NotBlank @Size(max = 80) String familyCode,
            @NotBlank @Size(max = 200) String label,
            @NotBlank @Size(max = 2_000) String description
    ) implements StrictJsonInput {
    }

    public record PreviewTemplateRequest(
            @NotNull @Valid TemplateContent content
    ) implements StrictJsonInput {
    }

    public record CreateTemplateVersionRequest(
            UUID baseVersionId,
            @NotNull @Valid TemplateContent content,
            @Valid ModelConfiguration modelConfiguration,
            @Valid RuntimeConfiguration runtimeConfiguration
    ) implements StrictJsonInput {
        public CreateTemplateVersionRequest {
            modelConfiguration = modelConfiguration == null
                    ? ModelConfiguration.DEFAULT
                    : modelConfiguration;
            runtimeConfiguration = runtimeConfiguration == null
                    ? RuntimeConfiguration.DEFAULT_LLM
                    : runtimeConfiguration;
        }
    }

    public record MoveTemplateLabelRequest(
            @NotNull UUID versionId
    ) implements StrictJsonInput {
    }

    public record ActivateTemplateRequest(
            @NotNull UUID versionId
    ) implements StrictJsonInput {
    }
}
