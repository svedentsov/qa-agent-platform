package com.svedentsov.qa.pushquality.api;

import com.svedentsov.qa.pushquality.application.PushProfileBuilderService;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts.BuilderCatalog;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts.PresetCode;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts.ProfileDraft;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts.ProfileFamilySummary;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts.ProfileForm;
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
import org.springframework.web.bind.annotation.PatchMapping;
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

import static com.svedentsov.qa.pushquality.application.PushProfilePageWindow
        .FAMILY_DEFAULT_LIMIT;

/** Project-scoped typed API used by the visual profile builder. */
@RestController
@RequestMapping("/api/v1/projects/{projectId}")
@Tag(name = "Push Quality Profile Builder")
public final class PushProfileBuilderController {

    private final PushProfileBuilderService service;

    public PushProfileBuilderController(PushProfileBuilderService service) {
        this.service = service;
    }

    @Operation(operationId = "getPushEvaluationProfileBuilderCatalog")
    @GetMapping(
            value = "/push-evaluation-profile-catalog",
            produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<ResponseEntity<BuilderCatalog>> catalog(
            @PathVariable UUID projectId
    ) {
        return service.catalog(projectId)
                .map(catalog -> ResponseEntity.ok()
                        .cacheControl(CacheControl.noStore())
                        .body(catalog));
    }

    @Operation(operationId = "listPushEvaluationProfileFamilies")
    @GetMapping(
            value = "/push-evaluation-profile-families",
            produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Flux<ProfileFamilySummary> families(
            @PathVariable UUID projectId,
            @RequestParam(defaultValue = FAMILY_DEFAULT_LIMIT) int limit,
            @RequestParam(defaultValue = "0") int offset
    ) {
        return service.families(projectId, limit, offset);
    }

    @Operation(operationId = "createPushEvaluationProfileDraft")
    @PostMapping(
            value = "/push-evaluation-profile-drafts",
            consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<ResponseEntity<ProfileDraft>> createDraft(
            @PathVariable UUID projectId,
            @RequestHeader(
                    value = "Idempotency-Key",
                    required = false
            ) String idempotencyKey,
            @Valid @RequestBody CreateDraftRequest request
    ) {
        return service.createDraft(
                        projectId,
                        request.presetCode(),
                        request.baseProfileId(),
                        idempotencyKey
                )
                .map(draft -> ResponseEntity
                        .status(HttpStatus.CREATED)
                        .location(URI.create(
                                "/api/v1/projects/" + projectId
                                        + "/push-evaluation-profile-drafts/"
                                        + draft.id()
                        ))
                        .cacheControl(CacheControl.noStore())
                        .eTag(draft.etag())
                        .body(draft));
    }

    @Operation(operationId = "getPushEvaluationProfileDraft")
    @GetMapping(
            value = "/push-evaluation-profile-drafts/{draftId}",
            produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<ResponseEntity<ProfileDraft>> getDraft(
            @PathVariable UUID projectId,
            @PathVariable UUID draftId
    ) {
        return service.getDraft(projectId, draftId)
                .map(draft -> ResponseEntity.ok()
                        .cacheControl(CacheControl.noStore())
                        .eTag(draft.etag())
                        .body(draft));
    }

    @Operation(operationId = "updatePushEvaluationProfileDraft")
    @PatchMapping(
            value = "/push-evaluation-profile-drafts/{draftId}",
            consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<ResponseEntity<ProfileDraft>> updateDraft(
            @PathVariable UUID projectId,
            @PathVariable UUID draftId,
            @RequestHeader(
                    value = HttpHeaders.IF_MATCH,
                    required = false
            ) String ifMatch,
            @Valid @RequestBody UpdateDraftRequest request
    ) {
        return service.updateDraft(
                        projectId,
                        draftId,
                        ifMatch,
                        request.form()
                )
                .map(draft -> ResponseEntity.ok()
                        .cacheControl(CacheControl.noStore())
                        .eTag(draft.etag())
                        .body(draft));
    }

    @Operation(operationId = "validatePushEvaluationProfileDraft")
    @PostMapping(
            value = "/push-evaluation-profile-drafts/{draftId}/validate",
            produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<ResponseEntity<ProfileDraft>> validateDraft(
            @PathVariable UUID projectId,
            @PathVariable UUID draftId,
            @RequestHeader(
                    value = HttpHeaders.IF_MATCH,
                    required = false
            ) String ifMatch,
            @RequestHeader(
                    value = "Idempotency-Key",
                    required = false
            ) String idempotencyKey
    ) {
        return service.validateDraft(
                        projectId,
                        draftId,
                        ifMatch,
                        idempotencyKey
                )
                .map(draft -> ResponseEntity.ok()
                        .cacheControl(CacheControl.noStore())
                        .eTag(draft.etag())
                        .body(draft));
    }

    @Operation(operationId = "abandonPushEvaluationProfileDraft")
    @PostMapping(
            value = "/push-evaluation-profile-drafts/{draftId}/abandon",
            produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<ResponseEntity<ProfileDraft>> abandonDraft(
            @PathVariable UUID projectId,
            @PathVariable UUID draftId,
            @RequestHeader(
                    value = HttpHeaders.IF_MATCH,
                    required = false
            ) String ifMatch,
            @RequestHeader(
                    value = "Idempotency-Key",
                    required = false
            ) String idempotencyKey
    ) {
        return service.abandonDraft(
                        projectId,
                        draftId,
                        ifMatch,
                        idempotencyKey
                )
                .map(draft -> ResponseEntity.ok()
                        .cacheControl(CacheControl.noStore())
                        .eTag(draft.etag())
                        .body(draft));
    }

    public record CreateDraftRequest(
            @NotNull PresetCode presetCode,
            UUID baseProfileId
    ) implements StrictJsonInput {
    }

    public record UpdateDraftRequest(
            @NotNull ProfileForm form
    ) implements StrictJsonInput {
    }
}
