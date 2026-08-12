package com.svedentsov.qa.pushquality.api;

import com.svedentsov.qa.pushquality.application.PushEvaluatorPromptVersionService;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.EvaluatorPromptVersionHistory;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.EvaluatorPromptVersionView;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ModelBinding;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ModelConfiguration;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.PromptVersionLabel;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.RuntimeConfiguration;
import com.svedentsov.qa.pushquality.domain.StrictJsonInput;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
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

/**
 * Versioned prompt boundary owned by a Push evaluator definition.
 */
@RestController
@RequestMapping(
    "/api/v1/projects/{projectId}/push-evaluators/{evaluatorCode}"
)
@Tag(name = "Push Evaluator Library")
public final class PushEvaluatorPromptVersionController {

    private final PushEvaluatorPromptVersionService service;

    public PushEvaluatorPromptVersionController(
        PushEvaluatorPromptVersionService service
    ) {
        this.service = Objects.requireNonNull(service, "service");
    }

    @Operation(operationId = "listPushEvaluatorPromptVersions")
    @GetMapping(
        value = "/versions",
        produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<ResponseEntity<EvaluatorPromptVersionHistory>> history(
        @PathVariable UUID projectId,
        @PathVariable String evaluatorCode
    ) {
        return service.history(projectId, evaluatorCode)
            .map(value -> ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .eTag(value.etag())
                .body(value));
    }

    @Operation(operationId = "getPushEvaluatorPromptVersion")
    @GetMapping(
        value = "/versions/{versionId}/prompt",
        produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<ResponseEntity<EvaluatorPromptVersionView>> prompt(
        @PathVariable UUID projectId,
        @PathVariable String evaluatorCode,
        @PathVariable UUID versionId
    ) {
        return service.prompt(projectId, evaluatorCode, versionId)
            .map(PushEvaluatorPromptVersionController::response);
    }

    @Operation(operationId = "createPushEvaluatorPromptVersion")
    @PutMapping(
        value = "/versions/{versionId}/prompt",
        consumes = MediaType.APPLICATION_JSON_VALUE,
        produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<ResponseEntity<EvaluatorPromptVersionView>> update(
        @PathVariable UUID projectId,
        @PathVariable String evaluatorCode,
        @PathVariable("versionId") UUID baseVersionId,
        @RequestHeader(
            value = HttpHeaders.IF_MATCH,
            required = false
        ) String ifMatch,
        @RequestHeader(
            value = "Idempotency-Key",
            required = false
        ) String idempotencyKey,
        @Valid @RequestBody UpdateEvaluatorPromptRequest request
    ) {
        return service.update(
                projectId,
                evaluatorCode,
                baseVersionId,
                ifMatch,
                idempotencyKey,
                request.promptTemplate(),
                request.modelBinding(),
                request.modelConfiguration(),
                request.runtimeConfiguration()
            )
            .map(value -> ResponseEntity
                .status(HttpStatus.CREATED)
                .cacheControl(CacheControl.noStore())
                .eTag(value.etag())
                .body(value));
    }

    @Operation(operationId = "createInitialPushEvaluatorPromptVersion")
    @PostMapping(
        value = "/prompt",
        consumes = MediaType.APPLICATION_JSON_VALUE,
        produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<ResponseEntity<EvaluatorPromptVersionView>> createInitial(
        @PathVariable UUID projectId,
        @PathVariable String evaluatorCode,
        @RequestHeader(
            value = HttpHeaders.IF_MATCH,
            required = false
        ) String ifMatch,
        @RequestHeader(
            value = "Idempotency-Key",
            required = false
        ) String idempotencyKey,
        @Valid @RequestBody UpdateEvaluatorPromptRequest request
    ) {
        return service.createInitial(
                projectId,
                evaluatorCode,
                ifMatch,
                idempotencyKey,
                request.promptTemplate(),
                request.modelBinding(),
                request.modelConfiguration(),
                request.runtimeConfiguration()
            )
            .map(value -> ResponseEntity
                .status(HttpStatus.CREATED)
                .cacheControl(CacheControl.noStore())
                .eTag(value.etag())
                .body(value));
    }

    @Operation(operationId = "importPushEvaluatorTemplateVersion")
    @PostMapping(
        value = "/template-imports",
        consumes = MediaType.APPLICATION_JSON_VALUE,
        produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<ResponseEntity<EvaluatorPromptVersionView>> importTemplate(
        @PathVariable UUID projectId,
        @PathVariable String evaluatorCode,
        @RequestHeader(
            value = HttpHeaders.IF_MATCH,
            required = false
        ) String ifMatch,
        @RequestHeader(
            value = "Idempotency-Key",
            required = false
        ) String idempotencyKey,
        @Valid @RequestBody ImportEvaluatorTemplateRequest request
    ) {
        return service.importTemplateVersion(
                projectId,
                evaluatorCode,
                request.templateVersionId(),
                request.baseEvaluatorVersionId(),
                ifMatch,
                idempotencyKey
            )
            .map(value -> ResponseEntity
                .status(HttpStatus.CREATED)
                .cacheControl(CacheControl.noStore())
                .eTag(value.etag())
                .body(value));
    }

    private static ResponseEntity<EvaluatorPromptVersionView> response(
        EvaluatorPromptVersionView value
    ) {
        return ResponseEntity.ok()
            .cacheControl(CacheControl.noStore())
            .eTag(value.etag())
            .body(value);
    }

    public record UpdateEvaluatorPromptRequest(
        @NotNull String promptTemplate,
        @NotNull @Valid ModelBinding modelBinding,
        @Valid ModelConfiguration modelConfiguration,
        @Valid RuntimeConfiguration runtimeConfiguration
    ) implements StrictJsonInput {
        public UpdateEvaluatorPromptRequest {
            modelConfiguration = modelConfiguration == null
                ? ModelConfiguration.DEFAULT
                : modelConfiguration;
            runtimeConfiguration = runtimeConfiguration == null
                ? RuntimeConfiguration.DEFAULT_LLM
                : runtimeConfiguration;
        }

        public UpdateEvaluatorPromptRequest(
            String promptTemplate,
            ModelBinding modelBinding
        ) {
            this(
                promptTemplate,
                modelBinding,
                ModelConfiguration.DEFAULT,
                RuntimeConfiguration.DEFAULT_LLM
            );
        }
    }

    public record ImportEvaluatorTemplateRequest(
        @NotNull UUID templateVersionId,
        UUID baseEvaluatorVersionId
    ) implements StrictJsonInput {
    }

    @Operation(operationId = "movePushEvaluatorPromptVersionLabel")
    @PutMapping(
        value = "/labels/{label}",
        consumes = MediaType.APPLICATION_JSON_VALUE,
        produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<ResponseEntity<EvaluatorPromptVersionHistory>> moveLabel(
        @PathVariable UUID projectId,
        @PathVariable String evaluatorCode,
        @PathVariable PromptVersionLabel label,
        @RequestHeader(
            value = HttpHeaders.IF_MATCH,
            required = false
        ) String ifMatch,
        @Valid @RequestBody MoveEvaluatorPromptLabelRequest request
    ) {
        return service.moveLabel(
                projectId,
                evaluatorCode,
                label,
                request.versionId(),
                ifMatch
            )
            .map(value -> ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .eTag(value.etag())
                .body(value));
    }

    public record MoveEvaluatorPromptLabelRequest(
        @NotNull UUID versionId
    ) implements StrictJsonInput {
    }
}
