package com.svedentsov.qa.pushquality.dataset.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.dataset.application
    .PushDatasetIndependentControlIsolationPort.Receipt;
import com.svedentsov.qa.pushquality.dataset.application
    .PushDatasetIndependentControlIsolationService;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.application.PushQualityFailure
    .FailureKind.BAD_REQUEST;

/** API adapter for a server-derived, exact-scope independent-control receipt. */
@RestController
@RequestMapping("/api/v1/projects/{projectId}/push-quality/datasets")
public final class PushDatasetIndependentControlIsolationController {

    private static final Set<String> REQUEST_KEYS =
        Set.of("profilePublicationId");

    private final PushDatasetIndependentControlIsolationService service;

    public PushDatasetIndependentControlIsolationController(
        PushDatasetIndependentControlIsolationService service
    ) {
        this.service = service;
    }

    @PostMapping(
        "/{datasetId}/revisions/{revisionId}/independent-control-isolation"
    )
    public Mono<ResponseEntity<ReceiptResponse>> attest(
        @PathVariable UUID projectId,
        @PathVariable UUID datasetId,
        @PathVariable UUID revisionId,
        @RequestHeader("Idempotency-Key") String idempotencyKey,
        @RequestBody JsonNode request
    ) {
        UUID publicationId = publicationId(request);
        return service.attest(projectId, datasetId, revisionId,
                publicationId, idempotencyKey)
            .map(receipt -> ResponseEntity.status(receipt.idempotentReplay()
                    ? HttpStatus.OK : HttpStatus.CREATED)
                .cacheControl(CacheControl.noStore().mustRevalidate())
                .body(ReceiptResponse.from(receipt)));
    }

    private static UUID publicationId(JsonNode request) {
        if (request == null || !request.isObject()) {
            throw invalidRequest();
        }
        Set<String> keys = new HashSet<>();
        request.fieldNames().forEachRemaining(keys::add);
        JsonNode value = request.path("profilePublicationId");
        if (!REQUEST_KEYS.equals(keys) || !value.isTextual()) {
            throw invalidRequest();
        }
        try {
            return UUID.fromString(value.textValue());
        } catch (IllegalArgumentException malformed) {
            throw invalidRequest();
        }
    }

    private static PushQualityFailure invalidRequest() {
        return new PushQualityFailure(BAD_REQUEST,
            "PUSH_DATASET_CONTROL_ISOLATION_REQUEST_INVALID");
    }

    /** Response deliberately excludes all inputs, oracle values and audit tree. */
    public record ReceiptResponse(
        UUID id,
        UUID projectId,
        UUID datasetId,
        UUID revisionId,
        String contentSha256,
        UUID sourceReadyManifestId,
        String sourceReadyManifestSha256,
        UUID profilePublicationId,
        String evaluatorCode,
        UUID evaluatorVersionId,
        int evaluatorVersionNumber,
        String bindingSha256,
        Instant sourceCutoffAt,
        String referenceScopeSha256,
        int referenceCount,
        int comparableReferenceCount,
        int reviewedItemCount,
        String actorSeparationSha256,
        String evidenceSha256,
        String status,
        Instant issuedAt,
        boolean idempotentReplay
    ) {
        static ReceiptResponse from(Receipt value) {
            return new ReceiptResponse(
                value.id(), value.projectId(), value.datasetId(),
                value.revisionId(), value.contentSha256(),
                value.sourceReadyManifestId(),
                value.sourceReadyManifestSha256(),
                value.profilePublicationId(), value.evaluatorCode(),
                value.evaluatorVersionId(), value.evaluatorVersionNumber(),
                value.bindingSha256(), value.sourceCutoffAt(),
                value.referenceScopeSha256(), value.referenceCount(),
                value.comparableReferenceCount(), value.reviewedItemCount(),
                value.actorSeparationSha256(), value.evidenceSha256(),
                value.status(), value.issuedAt(), value.idempotentReplay()
            );
        }
    }
}
