package com.svedentsov.qa.pushquality.evaluatorquality.api;

import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenInferencePort;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenInferenceReadService;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenInferenceHistoryEntry;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Read API for platform-owned inference. Lease and dispatch capabilities never leave the server. */
@RestController
@RequestMapping("/api/v1/projects/{projectId}/push-quality/golden-inferences")
public final class PushGoldenInferenceController {
    public record InferenceV1(UUID id, UUID goldenDatasetId, String evaluatorCode, UUID evaluatorVersionId,
                              String stage, String role, int attempt, PushGoldenInferencePort.Settings settings,
                              String state, String failureCode, String fingerprint, long revision,
                              Instant createdAt, Instant updatedAt, PushGoldenInferenceHistoryEntry.Origin origin,
                              boolean requestAvailable, Boolean responseAvailable, String requestMissingReason) {
        static InferenceV1 from(PushGoldenInferenceHistoryEntry op) {
            return new InferenceV1(op.id(), op.goldenDatasetId(), op.evaluatorCode(),
                op.evaluatorVersionId(), op.stage(), op.role(), op.attempt(),
                op.settings(), op.state(), op.failureCode(), op.fingerprint(), op.revision(),
                op.createdAt(), op.updatedAt(), op.origin(), op.requestAvailable(), op.responseAvailable(), op.requestMissingReason());
        }
    }

    private final PushGoldenInferenceReadService reads;

    public PushGoldenInferenceController(PushGoldenInferenceReadService reads) { this.reads = reads; }

    @GetMapping
    public Mono<ResponseEntity<List<InferenceV1>>> history(@PathVariable UUID projectId,
            @RequestParam UUID goldenDatasetId, @RequestParam(defaultValue = "50") int limit,
            @RequestParam(required = false) UUID before) {
        return reads.history(projectId, goldenDatasetId, limit, before).map(InferenceV1::from).collectList()
            .map(values -> ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(values));
    }

    @GetMapping("/{operationId}")
    public Mono<ResponseEntity<InferenceV1>> find(@PathVariable UUID projectId, @PathVariable UUID operationId) {
        return reads.find(projectId, operationId).map(value -> ResponseEntity.ok()
            .cacheControl(CacheControl.noStore()).eTag(Long.toString(value.revision())).body(InferenceV1.from(value)));
    }

    @GetMapping("/{operationId}/request")
    public Mono<ResponseEntity<byte[]>> request(@PathVariable UUID projectId, @PathVariable UUID operationId) {
        return reads.request(projectId, operationId).map(PushGoldenInferenceController::payload);
    }

    @GetMapping("/{operationId}/response")
    public Mono<ResponseEntity<byte[]>> response(@PathVariable UUID projectId, @PathVariable UUID operationId) {
        return reads.response(projectId, operationId).map(PushGoldenInferenceController::payload);
    }

    private static ResponseEntity<byte[]> payload(PushGoldenInferenceReadService.Payload value) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
            .contentType(MediaType.parseMediaType(value.contentType())).body(value.body());
    }
}
