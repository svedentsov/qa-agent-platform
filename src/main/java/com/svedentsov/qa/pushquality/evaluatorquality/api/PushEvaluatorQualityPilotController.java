package com.svedentsov.qa.pushquality.evaluatorquality.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushEvaluatorQualityPilotPort.Pilot;
import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushEvaluatorQualityPilotService;
import com.svedentsov.qa.pushquality.evaluatorquality.domain
    .PushEvaluatorQualityContracts.ComparisonType;
import org.springframework.http.CacheControl;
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

import java.net.URI;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/projects/{projectId}/push-quality/annotation-pilots")
public final class PushEvaluatorQualityPilotController {

    private final PushEvaluatorQualityPilotService pilots;
    private final PushEvaluatorQualityCapabilitiesService capabilities;

    public PushEvaluatorQualityPilotController(
        PushEvaluatorQualityPilotService pilots,
        PushEvaluatorQualityCapabilitiesService capabilities
    ) {
        this.pilots = pilots;
        this.capabilities = capabilities;
    }

    @GetMapping
    public Mono<ResponseEntity<PilotPageV1>> list(
        @PathVariable UUID projectId,
        @RequestParam(required = false) String evaluatorCode
    ) {
        return pilots.list(projectId, evaluatorCode).map(
                PushEvaluatorQualityPilotController::response
            ).collectList()
            .map(items -> ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(new PilotPageV1(items, null, false)));
    }

    @GetMapping("/{pilotSnapshotId}")
    public Mono<ResponseEntity<PilotV1>> find(
        @PathVariable UUID projectId,
        @PathVariable UUID pilotSnapshotId
    ) {
        return pilots.find(projectId, pilotSnapshotId)
            .map(value -> ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .eTag(Long.toString(value.aggregateRevision()))
                .body(response(value)));
    }

    @PostMapping
    public Mono<ResponseEntity<PilotV1>> create(
        @PathVariable UUID projectId,
        @RequestHeader("Idempotency-Key") String idempotencyKey,
        @RequestHeader(value = "X-Correlation-Id", required = false)
        UUID correlationId,
        @RequestBody CreatePilotRequestV1 request
    ) {
        return capabilities.requireCommandsEnabled(projectId)
            .then(pilots.create(
                projectId, request.evaluatorCode(), mode(request.mode()),
                request.policyVersionId(), request.datasetId(),
                request.datasetRevisionId(), request.profilePublicationId(),
                request.baselineVersionId(), request.candidateVersionId(),
                request.designEffect(), request.expectedUsableFraction(),
                request.simulationReplications(), request.deterministicSeed(),
                idempotencyKey, correlationId
            ))
            .map(value -> ResponseEntity.accepted()
                .location(URI.create(
                    "/api/v1/projects/" + projectId
                        + "/push-quality/annotation-pilots/" + value.id()
                ))
                .cacheControl(CacheControl.noStore())
                .eTag(Long.toString(value.aggregateRevision()))
                .body(response(value)));
    }

    private static ComparisonType mode(String value) {
        try {
            return ComparisonType.valueOf(value == null ? ""
                : value.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException invalid) {
            throw new PushQualityFailure(
                PushQualityFailure.FailureKind.BAD_REQUEST,
                "ANNOTATION_PILOT_MODE_INVALID", invalid
            );
        }
    }

    private static PilotV1 response(Pilot value) {
        return new PilotV1(
            value.id(), value.evaluatorCode(), value.mode().name(),
            value.status().name(), value.policyVersionId(),
            value.policyContentHash(), value.revision().datasetId(),
            value.revision().revisionId(), value.revision().contentHash(),
            value.revision().itemLineageDigest(),
            value.profilePublicationId(),
            value.baseline() == null ? null : value.baseline().versionId(),
            value.candidate().versionId(), value.designEffect(),
            value.expectedUsableFraction(), value.simulationReplications(),
            value.deterministicSeed(), value.readySnapshot(),
            value.snapshotHash(), value.sampleSizeMethod(), value.targetSize(),
            value.observedSize(), value.remainingSize(),
            value.aggregateRevision(), value.failureCode(), value.createdAt(),
            value.updatedAt(), value.readyAt()
        );
    }

    public record CreatePilotRequestV1(
        String evaluatorCode,
        String mode,
        UUID policyVersionId,
        UUID datasetId,
        UUID datasetRevisionId,
        UUID profilePublicationId,
        UUID baselineVersionId,
        UUID candidateVersionId,
        double designEffect,
        double expectedUsableFraction,
        int simulationReplications,
        long deterministicSeed
    ) {
    }

    public record PilotPageV1(
        List<PilotV1> items,
        String nextCursor,
        boolean hasMore
    ) {
    }

    public record PilotV1(
        UUID pilotSnapshotId,
        String evaluatorCode,
        String mode,
        String status,
        UUID policyVersionId,
        String policyContentHash,
        UUID datasetId,
        UUID datasetRevisionId,
        String datasetContentHash,
        String itemLineageDigest,
        UUID profilePublicationId,
        UUID baselineVersionId,
        UUID candidateVersionId,
        double designEffect,
        double expectedUsableFraction,
        int simulationReplications,
        long deterministicSeed,
        JsonNode readySnapshot,
        String snapshotHash,
        String sampleSizeMethod,
        Integer targetSize,
        Integer observedSize,
        Integer remainingSize,
        long aggregateRevision,
        String failureCode,
        Instant createdAt,
        Instant updatedAt,
        Instant readyAt
    ) {
    }
}
