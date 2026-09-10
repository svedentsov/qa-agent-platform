package com.svedentsov.qa.pushquality.evaluatorquality.api;

import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenControlIsolationPort.Receipt;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenControlIsolationService;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Mono;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/projects/{projectId}/push-quality/golden-datasets/{goldenDatasetId}/release-candidates/{candidateId}")
public final class PushGoldenControlIsolationController {
    private final PushGoldenControlIsolationService isolation;
    private final PushEvaluatorQualityCapabilitiesService capabilities;

    public PushGoldenControlIsolationController(PushGoldenControlIsolationService isolation,
        PushEvaluatorQualityCapabilitiesService capabilities) {
        this.isolation = isolation;
        this.capabilities = capabilities;
    }

    public record Request(UUID controlDatasetId, UUID controlRevisionId) { }

    @PostMapping("/control-isolation")
    public Mono<ResponseEntity<Receipt>> attest(@PathVariable UUID projectId,
        @PathVariable UUID goldenDatasetId, @PathVariable UUID candidateId,
        @RequestHeader("Idempotency-Key") String idempotencyKey,
        @RequestBody Request request) {
        return capabilities.requireCommandsEnabled(projectId)
            .then(Mono.defer(() -> isolation.attest(projectId, goldenDatasetId,
                candidateId, request.controlDatasetId(), request.controlRevisionId(), idempotencyKey)))
            .map(receipt -> ResponseEntity.status(receipt.idempotentReplay() ? 200 : 201)
                .cacheControl(CacheControl.noStore()).body(receipt));
    }
}
