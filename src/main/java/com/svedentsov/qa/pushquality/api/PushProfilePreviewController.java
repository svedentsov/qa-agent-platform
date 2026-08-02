package com.svedentsov.qa.pushquality.api;

import com.svedentsov.qa.pushquality.application.PushProfilePreviewService;
import com.svedentsov.qa.pushquality.domain.PushProfilePreviewContracts
        .PreviewRequest;
import com.svedentsov.qa.pushquality.domain.PushProfilePreviewContracts
        .ProfilePreview;
import com.svedentsov.qa.pushquality.domain.PushProfilePreviewContracts
        .SyntheticPreviewCatalog;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

import java.util.UUID;

/** Safe preview API; it never creates a Push evaluation run or verdict. */
@RestController
@RequestMapping(
        "/api/v1/projects/{projectId}/"
                + "push-evaluation-profile-drafts/{draftId}"
)
@Tag(name = "Push Quality Profile Preview")
public final class PushProfilePreviewController {

    private final PushProfilePreviewService service;

    public PushProfilePreviewController(
            PushProfilePreviewService service
    ) {
        this.service = service;
    }

    @Operation(operationId = "getPushProfileSyntheticPreviewCatalog")
    @GetMapping(
            value = "/preview-examples",
            produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<ResponseEntity<SyntheticPreviewCatalog>> catalog(
            @PathVariable UUID projectId,
            @PathVariable UUID draftId
    ) {
        return service.catalog(projectId, draftId)
                .map(result -> ResponseEntity.ok()
                        .cacheControl(CacheControl.noStore())
                        .body(result));
    }

    @Operation(operationId = "previewPushEvaluationProfileDraft")
    @PostMapping(
            value = "/preview",
            consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<ResponseEntity<ProfilePreview>> preview(
            @PathVariable UUID projectId,
            @PathVariable UUID draftId,
            @RequestHeader(
                    value = "If-Match",
                    required = false
            ) String ifMatch,
            @RequestHeader(
                    value = "Idempotency-Key",
                    required = false
            ) String idempotencyKey,
            @Valid @RequestBody PreviewRequest request
    ) {
        return service.preview(
                        projectId,
                        draftId,
                        ifMatch,
                        idempotencyKey,
                        request
                )
                .map(result -> ResponseEntity.ok()
                        .cacheControl(CacheControl.noStore())
                        .body(result));
    }
}
