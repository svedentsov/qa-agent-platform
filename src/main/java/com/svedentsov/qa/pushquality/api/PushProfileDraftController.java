package com.svedentsov.qa.pushquality.api;

import com.svedentsov.qa.pushquality.application.PushProfileDraftService;
import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts.ConfigurablePresetCode;
import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts.ConfigurableProfileForm;
import com.svedentsov.qa.pushquality.domain.PushProfileDraftContracts.ProfileDraft;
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
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

import java.net.URI;
import java.util.Objects;
import java.util.UUID;

/**
 * Mutable, project-scoped API for exact configurable profile forms.
 */
@RestController
@RequestMapping("/api/v1/projects/{projectId}")
@Tag(name = "Push Quality Profile Builder")
public final class PushProfileDraftController {

    private final PushProfileDraftService service;

    public PushProfileDraftController(
        PushProfileDraftService service
    ) {
        this.service = Objects.requireNonNull(service, "service");
    }

    @Operation(operationId = "createRecommendedPushProfileV1Draft")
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
        @Valid @RequestBody CreateRecommendedDraftRequest request
    ) {
        return service.createRecommendedDraft(
                projectId,
                request.presetCode(),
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

    @Operation(operationId = "createPushProfileV1VersionDraft")
    @PostMapping(
        value = "/push-evaluation-profile-families/"
            + "{familyId}/versions/{version}/drafts",
        produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<ResponseEntity<ProfileDraft>> createVersionDraft(
        @PathVariable UUID projectId,
        @PathVariable UUID familyId,
        @PathVariable int version,
        @RequestHeader(
            value = "Idempotency-Key",
            required = false
        ) String idempotencyKey
    ) {
        return service.createDraftFromVersion(
                projectId,
                familyId,
                version,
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

    @Operation(operationId = "reopenPushProfileV1AbandonedDraft")
    @PostMapping(
        value = "/push-evaluation-profile-families/{familyId}/drafts",
        produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<ResponseEntity<ProfileDraft>> reopenAbandonedDraft(
        @PathVariable UUID projectId,
        @PathVariable UUID familyId,
        @RequestHeader(
            value = "Idempotency-Key",
            required = false
        ) String idempotencyKey
    ) {
        return service.reopenAbandonedDraft(
                projectId,
                familyId,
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

    @Operation(operationId = "getPushProfileV1Draft")
    @GetMapping(
        value = "/push-evaluation-profile-drafts/{draftId}",
        produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<ResponseEntity<ProfileDraft>> getDraft(
        @PathVariable UUID projectId,
        @PathVariable UUID draftId
    ) {
        return service.getDraft(projectId, draftId)
            .map(PushProfileDraftController::response);
    }

    @Operation(operationId = "updatePushProfileV1Draft")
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
            .map(PushProfileDraftController::response);
    }

    @Operation(operationId = "validatePushProfileV1Draft")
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
            .map(PushProfileDraftController::response);
    }

    @Operation(operationId = "abandonPushProfileV1Draft")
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
            .map(PushProfileDraftController::response);
    }

    private static ResponseEntity<ProfileDraft> response(
        ProfileDraft draft
    ) {
        return ResponseEntity.ok()
            .cacheControl(CacheControl.noStore())
            .eTag(draft.etag())
            .body(draft);
    }

    public record CreateRecommendedDraftRequest(
        @NotNull ConfigurablePresetCode presetCode
    ) implements StrictJsonInput {
    }

    public record UpdateDraftRequest(
        @NotNull ConfigurableProfileForm form
    ) implements StrictJsonInput {
    }
}
