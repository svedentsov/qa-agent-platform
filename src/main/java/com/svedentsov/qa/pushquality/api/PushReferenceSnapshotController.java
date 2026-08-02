package com.svedentsov.qa.pushquality.api;

import com.svedentsov.qa.pushquality.application.PushReferenceSnapshotService;
import com.svedentsov.qa.pushquality.domain
        .PushReferenceContracts.ReferenceSnapshot;
import com.svedentsov.qa.pushquality.domain
        .PushReferenceContracts.ReferenceSnapshotPayload;
import com.svedentsov.qa.pushquality.domain
        .PushReferenceContracts.ReferenceSnapshotSummary;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.UUID;

/**
 * Project-scoped publication and read API for immutable reference snapshots.
 */
@RestController
@RequestMapping(
        "/api/v1/projects/{projectId}/push-quality/reference-snapshots"
)
public final class PushReferenceSnapshotController {

    private final PushReferenceSnapshotService service;

    public PushReferenceSnapshotController(
            PushReferenceSnapshotService service
    ) {
        this.service = service;
    }

    @PostMapping
    public Mono<ResponseEntity<ReferenceSnapshot>> publish(
            @PathVariable UUID projectId,
            @Valid @RequestBody PublishReferenceSnapshotRequest request
    ) {
        return service.publish(
                        projectId,
                        request.name(),
                        request.effectiveFrom(),
                        request.effectiveTo(),
                        request.payload()
                )
                .map(snapshot -> ResponseEntity
                        .status(HttpStatus.CREATED)
                        .cacheControl(CacheControl.noStore())
                        .body(snapshot));
    }

    @GetMapping
    public Flux<ReferenceSnapshotSummary> list(
            @PathVariable UUID projectId
    ) {
        return service.list(projectId);
    }

    @GetMapping("/{snapshotId}")
    public Mono<ResponseEntity<ReferenceSnapshot>> get(
            @PathVariable UUID projectId,
            @PathVariable UUID snapshotId
    ) {
        return service.get(projectId, snapshotId)
                .map(snapshot -> ResponseEntity.ok()
                        .cacheControl(CacheControl.noStore())
                        .eTag(snapshot.payloadHash())
                        .body(snapshot));
    }

    public record PublishReferenceSnapshotRequest(
            @NotBlank String name,
            @NotNull Instant effectiveFrom,
            @NotNull Instant effectiveTo,
            @Valid @NotNull ReferenceSnapshotPayload payload
    ) {
    }
}
