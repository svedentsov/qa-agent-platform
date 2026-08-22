package com.svedentsov.qa.pushquality.api;

import com.svedentsov.qa.pushquality.application.PushProjectDictionaryService;
import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts.ReferenceType;
import com.svedentsov.qa.pushquality.domain.StrictJsonInput;
import com.svedentsov.qa.pushquality.domain.PushProjectDictionaryContracts.ProjectDictionaryDraft;
import com.svedentsov.qa.pushquality.domain.PushProjectDictionaryContracts.PublishedProjectDictionaryVersion;
import com.svedentsov.qa.pushquality.domain.PushProjectDictionaryContracts.DictionaryEntry;
import com.svedentsov.qa.pushquality.domain.PushProjectDictionaryContracts.DictionaryTypeState;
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
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.net.URI;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Typed API for project-owned dictionaries.
 */
@RestController
@RequestMapping("/api/v1/projects/{projectId}")
@Tag(name = "Push Quality Project Dictionaries")
public final class PushProjectDictionaryController {

    private final PushProjectDictionaryService service;

    public PushProjectDictionaryController(
        PushProjectDictionaryService service
    ) {
        this.service = Objects.requireNonNull(service, "service");
    }

    @Operation(operationId = "listPushProjectDictionaries")
    @GetMapping(
        value = "/push-project-dictionaries",
        produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Flux<DictionaryTypeState> listState(
        @PathVariable UUID projectId
    ) {
        return service.listState(projectId);
    }

    @Operation(operationId = "createPushProjectDictionaryDraft")
    @PostMapping(
        value = "/push-project-dictionary-drafts",
        consumes = MediaType.APPLICATION_JSON_VALUE,
        produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<ResponseEntity<ProjectDictionaryDraft>> createDraft(
        @PathVariable UUID projectId,
        @RequestHeader(
            value = "Idempotency-Key",
            required = false
        ) String idempotencyKey,
        @Valid @RequestBody CreateProjectDictionaryDraftRequest request
    ) {
        return service.createDraft(
                projectId,
                request.type(),
                request.baseVersionId(),
                request.displayName(),
                request.description(),
                request.entries(),
                idempotencyKey
            )
            .map(draft -> ResponseEntity
                .status(HttpStatus.CREATED)
                .location(URI.create(
                    "/api/v1/projects/" + projectId
                        + "/push-project-dictionary-drafts/"
                        + draft.id()
                ))
                .cacheControl(CacheControl.noStore())
                .eTag(draft.etag())
                .body(draft));
    }

    @Operation(operationId = "getPushProjectDictionaryDraft")
    @GetMapping(
        value = "/push-project-dictionary-drafts/{draftId}",
        produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<ResponseEntity<ProjectDictionaryDraft>> getDraft(
        @PathVariable UUID projectId,
        @PathVariable UUID draftId
    ) {
        return service.getDraft(projectId, draftId)
            .map(PushProjectDictionaryController
                ::draftResponse);
    }

    @Operation(operationId = "updatePushProjectDictionaryDraft")
    @PatchMapping(
        value = "/push-project-dictionary-drafts/{draftId}",
        consumes = MediaType.APPLICATION_JSON_VALUE,
        produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<ResponseEntity<ProjectDictionaryDraft>> updateDraft(
        @PathVariable UUID projectId,
        @PathVariable UUID draftId,
        @RequestHeader(
            value = HttpHeaders.IF_MATCH,
            required = false
        ) String ifMatch,
        @Valid @RequestBody UpdateProjectDictionaryDraftRequest request
    ) {
        return service.updateDraft(
                projectId,
                draftId,
                ifMatch,
                request.displayName(),
                request.description(),
                request.entries()
            )
            .map(PushProjectDictionaryController
                ::draftResponse);
    }

    @Operation(operationId = "deletePushProjectDictionaryDraft")
    @DeleteMapping(
        value = "/push-project-dictionary-drafts/{draftId}"
    )
    public Mono<ResponseEntity<Void>> deleteDraft(
        @PathVariable UUID projectId,
        @PathVariable UUID draftId,
        @RequestHeader(
            value = HttpHeaders.IF_MATCH,
            required = false
        ) String ifMatch
    ) {
        return service.abandonDraft(projectId, draftId, ifMatch)
            .thenReturn(ResponseEntity.noContent()
                .cacheControl(CacheControl.noStore())
                .build());
    }

    @Operation(operationId = "publishPushProjectDictionaryDraft")
    @PostMapping(
        value = "/push-project-dictionary-drafts/{draftId}"
            + "/publish",
        produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<ResponseEntity<PublishedProjectDictionaryVersion>>
    publishDraft(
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
        return service.publishDraft(
                projectId,
                draftId,
                ifMatch,
                idempotencyKey
            )
            .map(version -> ResponseEntity
                .status(HttpStatus.CREATED)
                .location(URI.create(
                    "/api/v1/projects/" + projectId
                        + "/push-project-dictionary-versions/"
                        + version.type().name() + '/'
                        + version.id()
                ))
                .cacheControl(CacheControl.noStore())
                .body(version));
    }

    @Operation(operationId = "listPushProjectDictionaryVersions")
    @GetMapping(
        value = "/push-project-dictionary-versions/{type}",
        produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Flux<PublishedProjectDictionaryVersion> listPublished(
        @PathVariable UUID projectId,
        @PathVariable ReferenceType type
    ) {
        return service.listPublished(projectId, type);
    }

    @Operation(operationId = "getPushProjectDictionaryVersion")
    @GetMapping(
        value = "/push-project-dictionary-versions/{type}/"
            + "{versionId}",
        produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<ResponseEntity<PublishedProjectDictionaryVersion>>
    getPublished(
        @PathVariable UUID projectId,
        @PathVariable ReferenceType type,
        @PathVariable UUID versionId
    ) {
        return service.getPublished(projectId, type, versionId)
            .map(version -> ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(version));
    }

    private static ResponseEntity<ProjectDictionaryDraft> draftResponse(
        ProjectDictionaryDraft draft
    ) {
        return ResponseEntity.ok()
            .cacheControl(CacheControl.noStore())
            .eTag(draft.etag())
            .body(draft);
    }

    public record CreateProjectDictionaryDraftRequest(
        @NotNull ReferenceType type,
        UUID baseVersionId,
        @NotBlank @Size(max = 160) String displayName,
        @NotBlank @Size(max = 1000) String description,
        @NotNull List<DictionaryEntry> entries
    ) implements StrictJsonInput {
    }

    public record UpdateProjectDictionaryDraftRequest(
        @NotBlank @Size(max = 160) String displayName,
        @NotBlank @Size(max = 1000) String description,
        @NotNull List<DictionaryEntry> entries
    ) implements StrictJsonInput {
    }
}
