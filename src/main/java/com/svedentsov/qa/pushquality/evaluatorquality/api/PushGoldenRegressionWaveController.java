package com.svedentsov.qa.pushquality.evaluatorquality.api;

import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenRegressionWaveService;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Mono;

import java.net.URI;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/projects/{projectId}/push-quality/golden-datasets/{goldenDatasetId}/regression-waves")
public final class PushGoldenRegressionWaveController {
    private final PushGoldenRegressionWaveService waves;
    private final PushEvaluatorQualityCapabilitiesService capabilities;

    public PushGoldenRegressionWaveController(PushGoldenRegressionWaveService waves,
        PushEvaluatorQualityCapabilitiesService capabilities) {
        this.waves = waves;
        this.capabilities = capabilities;
    }

    @PostMapping
    public Mono<ResponseEntity<PushGoldenDatasetAnnotationController.GoldenDatasetWaveV1>> start(
        @PathVariable UUID projectId, @PathVariable UUID goldenDatasetId,
        @RequestHeader("If-Match") String ifMatch,
        @RequestHeader("Idempotency-Key") String idempotencyKey,
        @RequestHeader(value = "X-Correlation-Id", required = false) UUID correlationId,
        @RequestBody StartRegressionWaveV1 request) {
        final long revision;
        try {
            String value = ifMatch.trim();
            if (!value.matches("(?:[1-9][0-9]*|\"[1-9][0-9]*\")")) throw new NumberFormatException();
            revision = Long.parseLong(value.replace("\"", ""));
        } catch (RuntimeException invalid) {
            return Mono.error(new PushQualityFailure(PushQualityFailure.FailureKind.PRECONDITION_REQUIRED,
                "IF_MATCH_REVISION_INVALID"));
        }
        return capabilities.requireCommandsEnabled(projectId)
            .then(waves.start(projectId, goldenDatasetId, revision, request.candidateIds(),
                idempotencyKey, correlationId, request.aiExecution() == null ? null : request.aiExecution().toCommand()))
            .map(value -> ResponseEntity.created(URI.create("/api/v1/projects/" + projectId
                    + "/push-quality/golden-datasets/" + goldenDatasetId + "/regression-waves/" + value.id()))
                .cacheControl(CacheControl.noStore()).eTag(Long.toString(value.datasetRevision()))
                .body(PushGoldenDatasetAnnotationController.GoldenDatasetWaveV1.from(value)));
    }

    public record StartRegressionWaveV1(List<UUID> candidateIds, PushGoldenAiExecutionV1 aiExecution) {}

    @GetMapping("/{waveId}")
    public Mono<ResponseEntity<PushGoldenDatasetAnnotationController.GoldenDatasetWaveV1>> find(
        @PathVariable UUID projectId, @PathVariable UUID goldenDatasetId, @PathVariable UUID waveId) {
        return waves.find(projectId, goldenDatasetId, waveId)
            .map(value -> ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .eTag(Long.toString(value.aggregateRevision()))
                .body(PushGoldenDatasetAnnotationController.GoldenDatasetWaveV1.from(value)));
    }
}
