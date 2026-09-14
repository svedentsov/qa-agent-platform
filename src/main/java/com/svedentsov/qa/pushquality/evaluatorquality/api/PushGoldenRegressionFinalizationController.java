package com.svedentsov.qa.pushquality.evaluatorquality.api;

import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenRegressionFinalizationService;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenDatasetAnnotationPort;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Mono;
import java.util.UUID;

@RestController
public final class PushGoldenRegressionFinalizationController {
    private final PushGoldenRegressionFinalizationService finalization;
    private final PushEvaluatorQualityCapabilitiesService capabilities;

    public PushGoldenRegressionFinalizationController(PushGoldenRegressionFinalizationService finalization,
        PushEvaluatorQualityCapabilitiesService capabilities) {
        this.finalization=finalization; this.capabilities=capabilities;
    }

    @PostMapping("/api/v1/projects/{projectId}/push-quality/golden-datasets/{goldenDatasetId}/regression-waves/{waveId}:finalize")
    public Mono<ResponseEntity<PushGoldenDatasetAnnotationPort.RegressionRevision>> finalizeWave(
        @PathVariable UUID projectId, @PathVariable UUID goldenDatasetId, @PathVariable UUID waveId,
        @RequestHeader("If-Match") String ifMatch, @RequestHeader("Idempotency-Key") String key,
        @RequestBody FinalizeRegressionV1 request) {
        final long revision;
        try {
            String value=ifMatch.trim();
            if (!value.matches("(?:[1-9][0-9]*|\"[1-9][0-9]*\")")) throw new NumberFormatException();
            revision=Long.parseLong(value.replace("\"",""));
        } catch (RuntimeException invalid) {
            return Mono.error(new PushQualityFailure(PushQualityFailure.FailureKind.PRECONDITION_REQUIRED,"IF_MATCH_REVISION_INVALID"));
        }
        return capabilities.requireCommandsEnabled(projectId).then(finalization.finalizeWave(projectId,goldenDatasetId,waveId,
                revision,key,request.aiExecution()==null?null:request.aiExecution().toCommand()))
            .map(value->ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(value));
    }

    public record FinalizeRegressionV1(PushGoldenAiExecutionV1 aiExecution) {}

    @GetMapping("/api/v1/projects/{projectId}/push-quality/golden-datasets/{goldenDatasetId}/regression-waves/{waveId}/revision")
    public Mono<ResponseEntity<PushGoldenDatasetAnnotationPort.RegressionRevision>> findRevision(
        @PathVariable UUID projectId, @PathVariable UUID goldenDatasetId, @PathVariable UUID waveId) {
        return finalization.findRevision(projectId, goldenDatasetId, waveId)
            .map(value -> ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(value));
    }
}
