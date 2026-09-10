package com.svedentsov.qa.pushquality.evaluatorquality.api;

import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenIsolationEvidenceBackfillService;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenIsolationEvidencePort;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/projects/{projectId}/push-quality/golden-datasets/{goldenDatasetId}/isolation-evidence")
public final class PushGoldenIsolationEvidenceController {
    private final PushGoldenIsolationEvidenceBackfillService service;
    private final PushEvaluatorQualityCapabilitiesService capabilities;

    public PushGoldenIsolationEvidenceController(PushGoldenIsolationEvidenceBackfillService service,
        PushEvaluatorQualityCapabilitiesService capabilities) {
        this.service = service;
        this.capabilities = capabilities;
    }

    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE, produces = MediaType.APPLICATION_JSON_VALUE)
    public Mono<ResponseEntity<PushGoldenIsolationEvidencePort.BackfillReceipt>> backfill(@PathVariable UUID projectId,
        @PathVariable UUID goldenDatasetId, @RequestHeader("Idempotency-Key") String idempotencyKey,
        @RequestHeader(value = "X-Correlation-Id", required = false) UUID correlationId,
        @RequestBody PushGoldenIsolationEvidenceBackfillService.Request request) {
        return capabilities.requireCommandsEnabled(projectId).then(Mono.defer(() ->
            service.backfill(projectId, goldenDatasetId, idempotencyKey, correlationId, request)))
            .map(receipt -> ResponseEntity.status(receipt.idempotentReplay() ? 200 : 201)
                .cacheControl(CacheControl.noStore()).body(receipt));
    }

    @GetMapping(produces = MediaType.APPLICATION_JSON_VALUE)
    public Mono<ResponseEntity<PushGoldenIsolationEvidenceBackfillService.CoveragePage>> coverage(@PathVariable UUID projectId,
        @PathVariable UUID goldenDatasetId, @RequestParam(required = false) String afterHash,
        @RequestParam(defaultValue = "50") int limit) {
        return service.coverage(projectId, goldenDatasetId, afterHash, limit)
            .map(page -> ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(page));
    }
}
