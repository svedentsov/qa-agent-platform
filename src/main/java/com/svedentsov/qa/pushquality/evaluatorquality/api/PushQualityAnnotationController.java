package com.svedentsov.qa.pushquality.evaluatorquality.api;

import com.svedentsov.qa.pushquality.evaluatorquality.application.PushQualityAnnotationPort.Batch;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushQualityAnnotationPort.VoteResult;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushQualityAnnotationService;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushQualityAnnotationService.BlindAssignment;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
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
@RequestMapping("/api/v1/projects/{projectId}/push-quality")
public final class PushQualityAnnotationController {

    private final PushQualityAnnotationService annotations;
    private final PushEvaluatorQualityCapabilitiesService capabilities;

    public PushQualityAnnotationController(
        PushQualityAnnotationService annotations,
        PushEvaluatorQualityCapabilitiesService capabilities
    ) {
        this.annotations = annotations;
        this.capabilities = capabilities;
    }

    @GetMapping("/annotation-batches")
    public Mono<ResponseEntity<BatchPageV1>> list(@PathVariable UUID projectId) {
        return annotations.list(projectId).map(PushQualityAnnotationController::batch)
            .collectList()
            .map(items -> ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(new BatchPageV1(items, null, false)));
    }

    @PostMapping("/annotation-batches")
    public Mono<ResponseEntity<BatchV1>> create(
        @PathVariable UUID projectId,
        @RequestHeader("Idempotency-Key") String idempotencyKey,
        @RequestHeader(value = "X-Correlation-Id", required = false)
        UUID correlationId,
        @RequestBody CreateBatchRequestV1 request
    ) {
        return capabilities.requireCommandsEnabled(projectId)
            .then(Mono.defer(() -> {
                if (!"PRODUCTION".equalsIgnoreCase(request.source())) {
                    return Mono.error(new PushQualityFailure(
                        PushQualityFailure.FailureKind.BAD_REQUEST,
                        "ONLY_PRODUCTION_ANNOTATION_BATCHES_SUPPORTED"
                    ));
                }
                return annotations.create(
                    projectId, request.evaluatorCode(), request.pilotSnapshotId(),
                    idempotencyKey, correlationId
                );
            })
            )
            .map(value -> ResponseEntity.created(URI.create(
                    "/api/v1/projects/" + projectId
                        + "/push-quality/annotation-batches/" + value.id()
                ))
                .cacheControl(CacheControl.noStore()).body(batch(value)));
    }

    @PostMapping("/annotation-batches/{batchId}/corrections")
    public Mono<ResponseEntity<BatchV1>> correct(
        @PathVariable UUID projectId,
        @PathVariable UUID batchId,
        @RequestHeader("Idempotency-Key") String idempotencyKey,
        @RequestHeader(value = "X-Correlation-Id", required = false)
        UUID correlationId,
        @RequestBody CorrectionRequestV1 request
    ) {
        return capabilities.requireCommandsEnabled(projectId).then(
            annotations.correct(
                projectId, batchId, request.pilotSnapshotId(), request.reason(),
                idempotencyKey, correlationId
            )
        )
            .map(value -> ResponseEntity.created(URI.create(
                    "/api/v1/projects/" + projectId
                        + "/push-quality/annotation-batches/" + value.id()
                ))
                .cacheControl(CacheControl.noStore()).body(batch(value)));
    }

    @PostMapping("/annotation-batches/{batchId}/freeze")
    public Mono<ResponseEntity<BatchV1>> freeze(
        @PathVariable UUID projectId,
        @PathVariable UUID batchId,
        @RequestHeader("Idempotency-Key") String idempotencyKey,
        @RequestHeader(value = "X-Correlation-Id", required = false)
        UUID correlationId,
        @RequestBody FreezeBatchRequestV1 request
    ) {
        return capabilities.requireCommandsEnabled(projectId).then(
            annotations.freeze(
                projectId, batchId, request.sourceRunId(),
                request.profilePublicationId(), request.baselineVersionId(),
                request.candidateVersionId(),
                request.deterministicSeed(), idempotencyKey, correlationId
            )
        )
            .map(value -> ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .eTag(Long.toString(value.aggregateRevision()))
                .body(batch(value)));
    }

    @PostMapping("/annotation-batches/{batchId}/screening/reconcile")
    public Mono<ResponseEntity<BatchV1>> reconcileScreening(
        @PathVariable UUID projectId,
        @PathVariable UUID batchId,
        @RequestHeader("Idempotency-Key") String idempotencyKey,
        @RequestHeader(value = "X-Correlation-Id", required = false)
        UUID correlationId
    ) {
        return capabilities.requireCommandsEnabled(projectId).then(
            annotations.reconcileScreening(
                projectId, batchId, idempotencyKey, correlationId
            )
        )
            .map(value -> ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .eTag(Long.toString(value.aggregateRevision()))
                .body(batch(value)));
    }

    @GetMapping("/annotation-batches/{batchId}/assignments/me")
    public Mono<ResponseEntity<AssignmentV1>> assignment(
        @PathVariable UUID projectId,
        @PathVariable UUID batchId,
        @RequestParam(defaultValue = "REVIEWER") String mode
    ) {
        boolean adjudicator = "ADJUDICATOR".equals(
            mode.trim().toUpperCase(Locale.ROOT)
        );
        return capabilities.requireCommandsEnabled(projectId).then(
                annotations.claim(projectId, batchId, adjudicator)
            )
            .map(value -> ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .eTag(Long.toString(value.assignmentRevision()))
                .body(assignment(value)));
    }

    @PostMapping("/annotation-units/{annotationUnitId}/votes")
    public Mono<ResponseEntity<VoteResult>> vote(
        @PathVariable UUID projectId,
        @PathVariable UUID annotationUnitId,
        @RequestHeader("Idempotency-Key") String idempotencyKey,
        @RequestHeader(HttpHeaders.IF_MATCH) String ifMatch,
        @RequestHeader("X-Assignment-Lease") String leaseToken,
        @RequestHeader(value = "X-Correlation-Id", required = false)
        UUID correlationId,
        @RequestBody VoteRequestV1 request
    ) {
        return submit(
            projectId, annotationUnitId, false, idempotencyKey, ifMatch,
            leaseToken, correlationId, request
        );
    }

    @PostMapping("/annotation-units/{annotationUnitId}/adjudication")
    public Mono<ResponseEntity<VoteResult>> adjudicate(
        @PathVariable UUID projectId,
        @PathVariable UUID annotationUnitId,
        @RequestHeader("Idempotency-Key") String idempotencyKey,
        @RequestHeader(HttpHeaders.IF_MATCH) String ifMatch,
        @RequestHeader("X-Assignment-Lease") String leaseToken,
        @RequestHeader(value = "X-Correlation-Id", required = false)
        UUID correlationId,
        @RequestBody VoteRequestV1 request
    ) {
        return submit(
            projectId, annotationUnitId, true, idempotencyKey, ifMatch,
            leaseToken, correlationId, request
        );
    }

    @PostMapping("/annotation-batches/{batchId}/publish-revision")
    public Mono<ResponseEntity<BatchV1>> publish(
        @PathVariable UUID projectId,
        @PathVariable UUID batchId,
        @RequestHeader("Idempotency-Key") String idempotencyKey,
        @RequestHeader(value = "X-Correlation-Id", required = false)
        UUID correlationId
    ) {
        return capabilities.requireCommandsEnabled(projectId).then(
            annotations.publish(
                projectId, batchId, idempotencyKey, correlationId
            )
        )
            .map(value -> ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .eTag(Long.toString(value.aggregateRevision()))
                .body(batch(value)));
    }

    private Mono<ResponseEntity<VoteResult>> submit(
        UUID projectId,
        UUID unitId,
        boolean adjudication,
        String idempotencyKey,
        String ifMatch,
        String leaseToken,
        UUID correlationId,
        VoteRequestV1 request
    ) {
        return capabilities.requireCommandsEnabled(projectId).then(
            annotations.submit(
                projectId, unitId, adjudication, revision(ifMatch), leaseToken,
                request.label(), request.rationale(), idempotencyKey, correlationId
            )
        )
            .map(value -> ResponseEntity.created(URI.create(
                    "/api/v1/projects/" + projectId
                        + "/push-quality/annotation-units/" + unitId
                ))
                .cacheControl(CacheControl.noStore()).body(value));
    }

    private static long revision(String etag) {
        String value = etag == null ? "" : etag.trim();
        if (value.startsWith("W/")) value = value.substring(2).trim();
        if (value.startsWith("\"") && value.endsWith("\"")
            && value.length() > 1) {
            value = value.substring(1, value.length() - 1);
        }
        try {
            return Long.parseLong(value);
        } catch (NumberFormatException invalid) {
            return -1;
        }
    }

    private static BatchV1 batch(Batch value) {
        return new BatchV1(
            value.id(), value.evaluatorCode(),
            value.goldenProgramId() == null ? "PRODUCTION" : "GOLDEN",
            value.goldenProgramId(),
            value.status().name(),
            value.targetSize() == null ? value.selectedSize() : value.targetSize(),
            value.adjudicatedSize(), value.disagreementCount(),
            value.remainingLabels(), value.aggregateRevision(),
            value.publishedDatasetId(), value.publishedRevisionId(),
            value.correctionOfBatchId(), value.correctionOfRevisionId(),
            value.pilotSnapshotId(),
            value.pilotHash(), value.sampleSizeMethod(),
            value.retentionPolicyVersion(), value.rawContentRetentionUntil(),
            value.retentionHoldActive(),
            value.createdAt()
        );
    }

    private static AssignmentV1 assignment(BlindAssignment value) {
        return new AssignmentV1(
            value.batchId(), value.mode(), value.progress(), value.total(),
            List.of(new UnitV1(
                value.annotationUnitId(), value.inputPreview(), value.rubric(),
                value.state(), value.primaryVotes().stream()
                    .map(vote -> new PrimaryVoteV1(
                        vote.role().name(), vote.label(), vote.rationale(),
                        vote.submittedAt()
                    ))
                    .toList()
            )), value.blind(), value.leaseToken(),
            value.assignmentRevision(), value.leaseExpiresAt()
        );
    }

    public record CreateBatchRequestV1(
        String evaluatorCode,
        String source,
        UUID pilotSnapshotId
    ) {
    }

    public record FreezeBatchRequestV1(
        UUID sourceRunId,
        UUID profilePublicationId,
        UUID baselineVersionId,
        UUID candidateVersionId,
        long deterministicSeed
    ) {
    }

    public record VoteRequestV1(String label, String rationale) {
    }

    public record CorrectionRequestV1(UUID pilotSnapshotId, String reason) {
    }

    public record BatchPageV1(
        List<BatchV1> items,
        String nextCursor,
        boolean hasMore
    ) {
    }

    public record BatchV1(
        UUID batchId,
        String evaluatorCode,
        String source,
        UUID goldenProgramId,
        String status,
        int targetCount,
        int completedCount,
        int disagreementCount,
        Integer remainingCount,
        long aggregateRevision,
        UUID publishedDatasetId,
        UUID publishedRevisionId,
        UUID correctionOfBatchId,
        UUID correctionOfRevisionId,
        UUID pilotSnapshotId,
        String pilotHash,
        String sampleSizeMethod,
        String retentionPolicyVersion,
        Instant rawContentRetentionUntil,
        boolean retentionHoldActive,
        Instant createdAt
    ) {
    }

    public record AssignmentV1(
        UUID batchId,
        String mode,
        int progress,
        int total,
        List<UnitV1> units,
        boolean blind,
        String leaseToken,
        long assignmentRevision,
        Instant leaseExpiresAt
    ) {
    }

    public record UnitV1(
        UUID annotationUnitId,
        String inputPreview,
        String rubric,
        String state,
        List<PrimaryVoteV1> primaryVotes
    ) {
        public UnitV1 {
            primaryVotes = List.copyOf(primaryVotes);
        }
    }

    public record PrimaryVoteV1(
        String role,
        String label,
        String rationale,
        Instant submittedAt
    ) {
    }
}
