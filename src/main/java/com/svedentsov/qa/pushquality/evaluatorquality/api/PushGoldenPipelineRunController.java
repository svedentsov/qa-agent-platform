package com.svedentsov.qa.pushquality.evaluatorquality.api;

import com.svedentsov.qa.pushquality.domain.StrictJsonInput;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenPipelineRunPort;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenPipelineRunService;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenNativeAdmissionService;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Mono;
import java.net.URI;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Browser intent and token-free read views. No external progress mutation or ownership credentials. */
@RestController
@RequestMapping("/api/v1/projects/{projectId}/push-quality/golden-pipeline-runs")
public final class PushGoldenPipelineRunController {
    public record StartGoldenPipelineRunRequestV1(UUID programId) implements StrictJsonInput { }
    public record GoldenPipelineDatasetProgressV1(
        UUID goldenDatasetId,
        String evaluatorCode,
        String stage,
        String status,
        int completedCount,
        int requiredCount,
        String failureCode,
        long revision,
        Instant updatedAt
    ) {
        static GoldenPipelineDatasetProgressV1 from(
            PushGoldenPipelineRunPort.DatasetProgress value
        ) {
            return new GoldenPipelineDatasetProgressV1(
                value.goldenDatasetId(), value.evaluatorCode(),
                value.stage(), value.status(), value.completedCount(),
                value.requiredCount(), value.failureCode(), value.revision(),
                value.updatedAt()
            );
        }
    }

    public record GoldenPipelineRunV1(
        UUID id,
        UUID projectId,
        UUID programId,
        String configurationFingerprint,
        String stage,
        String status,
        int completedCount,
        int requiredCount,
        int sourceItemCount,
        int packetCount,
        String currentEvaluatorCode,
        String failureCode,
        String workerId,
        long fenceGeneration,
        Instant leaseUntil,
        Instant heartbeatAt,
        long revision,
        Instant startedAt,
        Instant updatedAt,
        Instant completedAt,
        List<GoldenPipelineDatasetProgressV1> datasets
    ) {
        static GoldenPipelineRunV1 from(
            PushGoldenPipelineRunPort.Run value
        ) {
            return new GoldenPipelineRunV1(
                value.id(), value.projectId(), value.programId(),
                value.configurationFingerprint(), value.stage(),
                value.status(), value.stageCompleted(), value.stageRequired(),
                value.sourceItemCount(), value.packetCount(),
                value.currentEvaluatorCode(), value.failureCode(),
                value.workerId(), value.fenceGeneration(), value.leaseUntil(),
                value.heartbeatAt(), value.revision(), value.startedAt(),
                value.updatedAt(), value.completedAt(),
                value.datasets().stream()
                    .map(GoldenPipelineDatasetProgressV1::from)
                    .toList()
            );
        }
    }


    public record GoldenPipelineRunHistoryV1(List<GoldenPipelineRunV1> runs) {
        public GoldenPipelineRunHistoryV1 { runs=List.copyOf(runs); }
    }
    private final PushGoldenPipelineRunService reads;
    private final PushGoldenNativeAdmissionService admission;
    public PushGoldenPipelineRunController(PushGoldenPipelineRunService reads,PushGoldenNativeAdmissionService admission) {
        this.reads=reads; this.admission=admission;
    }

    @PostMapping
    public Mono<ResponseEntity<GoldenPipelineRunV1>> start(@PathVariable UUID projectId,
        @RequestHeader("Idempotency-Key") String key,@RequestBody StartGoldenPipelineRunRequestV1 request) {
        return admission.start(projectId,request.programId(),key).map(run ->
            ResponseEntity.status(run.idempotentReplay() ? HttpStatus.OK:HttpStatus.ACCEPTED)
                .location(URI.create("/api/v1/projects/"+projectId+"/push-quality/golden-pipeline-runs/"+run.id()))
                .cacheControl(CacheControl.noStore()).eTag(Long.toString(run.revision())).body(GoldenPipelineRunV1.from(run)));
    }
    @GetMapping("/current")
    public Mono<ResponseEntity<GoldenPipelineRunV1>> current(@PathVariable UUID projectId,@RequestParam UUID programId) {
        return reads.findLatest(projectId,programId).map(PushGoldenPipelineRunController::response);
    }
    @GetMapping("/{runId}")
    public Mono<ResponseEntity<GoldenPipelineRunV1>> find(@PathVariable UUID projectId,@PathVariable UUID runId) {
        return reads.find(projectId,runId).map(PushGoldenPipelineRunController::response);
    }
    @GetMapping("/history")
    public Mono<ResponseEntity<GoldenPipelineRunHistoryV1>> history(@PathVariable UUID projectId,@RequestParam UUID programId,
        @RequestParam(defaultValue="25") int limit) {
        return reads.history(projectId,programId,limit).map(GoldenPipelineRunV1::from).collectList()
            .map(runs -> ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new GoldenPipelineRunHistoryV1(runs)));
    }
    private static ResponseEntity<GoldenPipelineRunV1> response(PushGoldenPipelineRunPort.Run run) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).eTag(Long.toString(run.revision())).body(GoldenPipelineRunV1.from(run));
    }
}
