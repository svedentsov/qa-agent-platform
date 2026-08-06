package com.svedentsov.qa.pushquality.api;

import com.svedentsov.qa.pushquality.application.PushEvaluatorDefinitionService;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorDefinitionContracts
        .EvaluatorDefinitionDeletion;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorDefinitionContracts
        .EvaluatorDefinitionView;
import com.svedentsov.qa.pushquality.domain.StrictJsonInput;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

import java.util.Objects;
import java.util.UUID;

/** CRUD and archive boundary for project-scoped Push evaluator definitions. */
@RestController
@RequestMapping("/api/v1/projects/{projectId}/push-evaluators")
@Tag(name = "Push Evaluator Library")
public final class PushEvaluatorDefinitionController {

    private final PushEvaluatorDefinitionService service;

    public PushEvaluatorDefinitionController(
            PushEvaluatorDefinitionService service
    ) {
        this.service = Objects.requireNonNull(service, "service");
    }

    @Operation(operationId = "createPushEvaluatorDefinition")
    @PostMapping(
            value = "",
            consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<ResponseEntity<EvaluatorDefinitionView>> create(
            @PathVariable UUID projectId,
            @RequestHeader(
                    value = "Idempotency-Key",
                    required = false
            ) String idempotencyKey,
            @Valid @RequestBody CreateEvaluatorDefinitionRequest request
    ) {
        return service.create(
                        projectId,
                        request.evaluatorCode(),
                        request.familyCode(),
                        request.label(),
                        request.description(),
                        idempotencyKey
                )
                .map(value -> response(HttpStatus.CREATED, value));
    }

    @Operation(operationId = "getPushEvaluatorDefinition")
    @GetMapping(
            value = "/{evaluatorCode}/definition",
            produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<ResponseEntity<EvaluatorDefinitionView>> get(
            @PathVariable UUID projectId,
            @PathVariable String evaluatorCode
    ) {
        return service.get(projectId, evaluatorCode)
                .map(value -> response(HttpStatus.OK, value));
    }

    @Operation(operationId = "updatePushEvaluatorDefinition")
    @PatchMapping(
            value = "/{evaluatorCode}",
            consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<ResponseEntity<EvaluatorDefinitionView>> update(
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
            @Valid @RequestBody UpdateEvaluatorDefinitionRequest request
    ) {
        return service.update(
                        projectId,
                        evaluatorCode,
                        ifMatch,
                        idempotencyKey,
                        request.label(),
                        request.description()
                )
                .map(value -> response(HttpStatus.OK, value));
    }

    @Operation(operationId = "archivePushEvaluatorDefinition")
    @PostMapping(
            value = "/{evaluatorCode}/archive",
            consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<ResponseEntity<EvaluatorDefinitionView>> archive(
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
            @Valid @RequestBody EvaluatorDefinitionReasonRequest request
    ) {
        return service.archive(
                        projectId,
                        evaluatorCode,
                        ifMatch,
                        idempotencyKey,
                        request.reason()
                )
                .map(value -> response(HttpStatus.OK, value));
    }

    @Operation(operationId = "activatePushEvaluatorDefinition")
    @PostMapping(
            value = "/{evaluatorCode}/activate",
            produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<ResponseEntity<EvaluatorDefinitionView>> activate(
            @PathVariable UUID projectId,
            @PathVariable String evaluatorCode,
            @RequestHeader(
                    value = HttpHeaders.IF_MATCH,
                    required = false
            ) String ifMatch,
            @RequestHeader(
                    value = "Idempotency-Key",
                    required = false
            ) String idempotencyKey
    ) {
        return service.activate(
                        projectId,
                        evaluatorCode,
                        ifMatch,
                        idempotencyKey
                )
                .map(value -> response(HttpStatus.OK, value));
    }

    @Operation(operationId = "restorePushEvaluatorDefinition")
    @PostMapping(
            value = "/{evaluatorCode}/restore",
            produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<ResponseEntity<EvaluatorDefinitionView>> restore(
            @PathVariable UUID projectId,
            @PathVariable String evaluatorCode,
            @RequestHeader(
                    value = HttpHeaders.IF_MATCH,
                    required = false
            ) String ifMatch,
            @RequestHeader(
                    value = "Idempotency-Key",
                    required = false
            ) String idempotencyKey
    ) {
        return service.restore(
                        projectId,
                        evaluatorCode,
                        ifMatch,
                        idempotencyKey
                )
                .map(value -> response(HttpStatus.OK, value));
    }

    @Operation(operationId = "deletePushEvaluatorDefinition")
    @DeleteMapping(
            value = "/{evaluatorCode}",
            produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<ResponseEntity<EvaluatorDefinitionDeletion>> delete(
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
            @RequestParam String reason
    ) {
        return service.delete(
                        projectId,
                        evaluatorCode,
                        ifMatch,
                        idempotencyKey,
                        reason
                )
                .map(value -> ResponseEntity.ok()
                        .cacheControl(CacheControl.noStore())
                        .body(value));
    }

    private static ResponseEntity<EvaluatorDefinitionView> response(
            HttpStatus status,
            EvaluatorDefinitionView value
    ) {
        return ResponseEntity.status(status)
                .cacheControl(CacheControl.noStore())
                .eTag(value.etag())
                .body(value);
    }

    public record CreateEvaluatorDefinitionRequest(
            @NotBlank @Size(max = 120) String evaluatorCode,
            @NotBlank @Size(max = 80) String familyCode,
            @NotBlank @Size(max = 200) String label,
            @NotBlank @Size(max = 2000) String description
    ) implements StrictJsonInput {
    }

    public record UpdateEvaluatorDefinitionRequest(
            @NotBlank @Size(max = 200) String label,
            @NotBlank @Size(max = 2000) String description
    ) implements StrictJsonInput {
    }

    public record EvaluatorDefinitionReasonRequest(
            @NotBlank @Size(max = 500) String reason
    ) implements StrictJsonInput {
    }
}
