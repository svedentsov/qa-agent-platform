package com.svedentsov.qa.pushquality.evaluatorquality.api;

import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushGoldenDatasetAnnotationPort;
import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushGoldenDatasetAnnotationService;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

import java.net.URI;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.application.PushQualityFailure
    .FailureKind.BAD_REQUEST;
import static com.svedentsov.qa.pushquality.application.PushQualityFailure
    .FailureKind.PRECONDITION_REQUIRED;

@RestController
@RequestMapping(
    "/api/v1/projects/{projectId}/push-quality/golden-datasets/"
        + "{goldenDatasetId}"
)
public final class PushGoldenDatasetAnnotationController {

    private final PushGoldenDatasetAnnotationService annotations;
    private final PushEvaluatorQualityCapabilitiesService capabilities;

    public PushGoldenDatasetAnnotationController(
        PushGoldenDatasetAnnotationService annotations,
        PushEvaluatorQualityCapabilitiesService capabilities
    ) {
        this.annotations = annotations;
        this.capabilities = capabilities;
    }

    @GetMapping("/labeling-waves/current")
    public Mono<ResponseEntity<GoldenDatasetWaveV1>> currentWave(
        @PathVariable UUID projectId,
        @PathVariable UUID goldenDatasetId
    ) {
        return annotations.currentWave(projectId, goldenDatasetId)
            .map(value -> ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .eTag(Long.toString(value.datasetRevision()))
                .body(GoldenDatasetWaveV1.from(value)));
    }

    @PostMapping("/labeling-waves")
    public Mono<ResponseEntity<GoldenDatasetWaveV1>> startWave(
        @PathVariable UUID projectId,
        @PathVariable UUID goldenDatasetId,
        @RequestHeader("If-Match") String ifMatch,
        @RequestHeader("Idempotency-Key") String idempotencyKey,
        @RequestHeader(value = "X-Correlation-Id", required = false)
        UUID correlationId,
        @RequestBody StartGoldenDatasetWaveRequestV1 request
    ) {
        long revision = revision(ifMatch);
        return capabilities.requireCommandsEnabled(projectId)
            .then(request.aiExecution() == null
                ? annotations.startWave(
                    projectId, goldenDatasetId, revision,
                    request.targetSize(), idempotencyKey, correlationId
                )
                : annotations.startWave(
                    projectId, goldenDatasetId, revision,
                    request.targetSize(), idempotencyKey, correlationId,
                    request.aiExecution().toCommand()
                ))
            .map(value -> ResponseEntity.created(URI.create(
                    "/api/v1/projects/" + projectId
                        + "/push-quality/golden-datasets/"
                        + goldenDatasetId + "/labeling-waves/" + value.id()
                ))
                .cacheControl(CacheControl.noStore())
                .eTag(Long.toString(value.datasetRevision()))
                .body(GoldenDatasetWaveV1.from(value)));
    }

    @PostMapping("/annotation-assignments:claim")
    public Mono<ResponseEntity<GoldenDatasetAssignmentV1>> claim(
        @PathVariable UUID projectId,
        @PathVariable UUID goldenDatasetId,
        @RequestBody ClaimGoldenDatasetAssignmentRequestV1 request
    ) {
        String stage = request.stage() == null ? ""
            : request.stage().trim().toUpperCase(Locale.ROOT);
        if (!List.of("REVIEW", "ADJUDICATION").contains(stage)) {
            return Mono.error(new PushQualityFailure(
                BAD_REQUEST, "GOLDEN_DATASET_ASSIGNMENT_STAGE_INVALID"
            ));
        }
        return capabilities.requireCommandsEnabled(projectId)
            .then(request.aiPrincipalGrantId() == null
                ? annotations.claim(
                    projectId, goldenDatasetId,
                    "ADJUDICATION".equals(stage)
                )
                : annotations.claim(
                    projectId, goldenDatasetId,
                    "ADJUDICATION".equals(stage),
                    request.aiPrincipalGrantId()
                ))
            .map(value -> ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .eTag(Long.toString(value.assignmentRevision()))
                .body(GoldenDatasetAssignmentV1.from(value)));
    }

    @PostMapping("/annotation-units/{unitId}/votes")
    public Mono<ResponseEntity<GoldenDatasetVoteV1>> vote(
        @PathVariable UUID projectId,
        @PathVariable UUID goldenDatasetId,
        @PathVariable UUID unitId,
        @RequestHeader("If-Match") String ifMatch,
        @RequestHeader("X-Assignment-Lease") String leaseToken,
        @RequestHeader("Idempotency-Key") String idempotencyKey,
        @RequestHeader(value = "X-Correlation-Id", required = false)
        UUID correlationId,
        @RequestBody GoldenDatasetVoteRequestV1 request
    ) {
        return submit(
            projectId, goldenDatasetId, unitId, false, ifMatch,
            leaseToken, idempotencyKey, correlationId, request
        );
    }

    @PostMapping("/annotation-units/{unitId}/adjudication")
    public Mono<ResponseEntity<GoldenDatasetVoteV1>> adjudicate(
        @PathVariable UUID projectId,
        @PathVariable UUID goldenDatasetId,
        @PathVariable UUID unitId,
        @RequestHeader("If-Match") String ifMatch,
        @RequestHeader("X-Assignment-Lease") String leaseToken,
        @RequestHeader("Idempotency-Key") String idempotencyKey,
        @RequestHeader(value = "X-Correlation-Id", required = false)
        UUID correlationId,
        @RequestBody GoldenDatasetVoteRequestV1 request
    ) {
        return submit(
            projectId, goldenDatasetId, unitId, true, ifMatch,
            leaseToken, idempotencyKey, correlationId, request
        );
    }

    @PostMapping("/labeling-waves/{waveId}/readiness-assessments")
    public Mono<ResponseEntity<GoldenDatasetReadinessV1>> assessReadiness(
        @PathVariable UUID projectId,
        @PathVariable UUID goldenDatasetId,
        @PathVariable UUID waveId,
        @RequestHeader("If-Match") String ifMatch,
        @RequestHeader("Idempotency-Key") String idempotencyKey,
        @RequestHeader(value = "X-Correlation-Id", required = false)
        UUID correlationId,
        @RequestBody AssessGoldenDatasetReadinessRequestV1 request
    ) {
        return capabilities.requireCommandsEnabled(projectId)
            .then(request.aiExecution() == null
                ? annotations.assessReadiness(
                    projectId, goldenDatasetId, waveId, revision(ifMatch),
                    request.waveRevision(), idempotencyKey, correlationId
                )
                : annotations.assessReadiness(
                    projectId, goldenDatasetId, waveId, revision(ifMatch),
                    request.waveRevision(), idempotencyKey, correlationId,
                    request.aiExecution().toCommand()
                ))
            .map(value -> ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .eTag(Long.toString(value.datasetRevision()))
                .body(GoldenDatasetReadinessV1.from(value)));
    }

    private Mono<ResponseEntity<GoldenDatasetVoteV1>> submit(
        UUID projectId,
        UUID goldenDatasetId,
        UUID unitId,
        boolean adjudication,
        String ifMatch,
        String leaseToken,
        String idempotencyKey,
        UUID correlationId,
        GoldenDatasetVoteRequestV1 request
    ) {
        return capabilities.requireCommandsEnabled(projectId)
            .then(request.aiExecution() == null
                ? annotations.submit(
                    projectId, goldenDatasetId, unitId, adjudication,
                    revision(ifMatch), leaseToken, request.label(),
                    request.rationale(), idempotencyKey, correlationId
                )
                : annotations.submit(
                    projectId, goldenDatasetId, unitId, adjudication,
                    revision(ifMatch), leaseToken, request.label(),
                    request.rationale(), idempotencyKey, correlationId,
                    request.aiExecution().toCommand()
                ))
            .map(value -> ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .eTag(Long.toString(value.waveRevision()))
                .body(GoldenDatasetVoteV1.from(value)));
    }

    private static long revision(String value) {
        if (value == null || value.isBlank()) {
            throw new PushQualityFailure(
                PRECONDITION_REQUIRED, "IF_MATCH_REQUIRED"
            );
        }
        String normalized = value.trim();
        if (normalized.startsWith("W/")) normalized = normalized.substring(2);
        normalized = normalized.replace("\"", "");
        try {
            long result = Long.parseLong(normalized);
            if (result < 1) throw new NumberFormatException();
            return result;
        } catch (NumberFormatException invalid) {
            throw new PushQualityFailure(
                PRECONDITION_REQUIRED, "IF_MATCH_REVISION_INVALID"
            );
        }
    }

    public record StartGoldenDatasetWaveRequestV1(
        int targetSize,
        PushGoldenAiExecutionV1 aiExecution
    ) {
        public StartGoldenDatasetWaveRequestV1(int targetSize) {
            this(targetSize, null);
        }
    }

    public record GoldenDatasetWaveV1(
        UUID id,
        UUID goldenDatasetId,
        String evaluatorCode,
        int waveNumber,
        String status,
        int targetSize,
        int selectedSize,
        int adjudicatedSize,
        String selectionHash,
        long waveRevision,
        long datasetRevision,
        Instant createdAt,
        Instant updatedAt,
        boolean idempotentReplay,
        String sourcePurpose
    ) {
        static GoldenDatasetWaveV1 from(
            PushGoldenDatasetAnnotationPort.Wave value
        ) {
            return new GoldenDatasetWaveV1(
                value.id(), value.goldenDatasetId(), value.evaluatorCode(),
                value.waveNumber(), value.status(), value.targetSize(),
                value.selectedSize(), value.adjudicatedSize(),
                value.selectionHash(), value.aggregateRevision(),
                value.datasetRevision(), value.createdAt(), value.updatedAt(),
                value.idempotentReplay(), value.sourcePurpose().name()
            );
        }
    }

    public record ClaimGoldenDatasetAssignmentRequestV1(
        String stage,
        UUID aiPrincipalGrantId
    ) {
        public ClaimGoldenDatasetAssignmentRequestV1(String stage) {
            this(stage, null);
        }
    }

    public record GoldenDatasetPrimaryVoteV1(
        String role,
        String label,
        String rationale,
        Instant submittedAt
    ) {
    }

    public record GoldenDatasetAssignmentV1(
        UUID assignmentId,
        UUID unitId,
        UUID waveId,
        UUID goldenDatasetId,
        String evaluatorCode,
        String role,
        long assignmentRevision,
        String leaseToken,
        Instant leaseExpiresAt,
        String inputPreview,
        String rubric,
        String stage,
        List<GoldenDatasetPrimaryVoteV1> primaryVotes,
        int completedByActor,
        int totalInDataset,
        boolean blind
    ) {
        public GoldenDatasetAssignmentV1 {
            primaryVotes = List.copyOf(primaryVotes);
        }

        static GoldenDatasetAssignmentV1 from(
            PushGoldenDatasetAnnotationService.BlindAssignment value
        ) {
            return new GoldenDatasetAssignmentV1(
                value.assignmentId(), value.unitId(), value.waveId(),
                value.goldenDatasetId(), value.evaluatorCode(), value.role(),
                value.assignmentRevision(), value.leaseToken(),
                value.leaseExpiresAt(), value.inputPreview(), value.rubric(),
                value.stage(), value.primaryVotes().stream()
                    .map(vote -> new GoldenDatasetPrimaryVoteV1(
                        vote.role(), vote.label(), vote.rationale(),
                        vote.submittedAt()
                    )).toList(),
                value.completedByActor(), value.totalInDataset(),
                value.blind()
            );
        }
    }

    public record GoldenDatasetVoteRequestV1(
        String label,
        String rationale,
        PushGoldenAiExecutionV1 aiExecution
    ) {
        public GoldenDatasetVoteRequestV1(
            String label,
            String rationale
        ) {
            this(label, rationale, null);
        }
    }

    public record GoldenDatasetVoteV1(
        UUID voteId,
        UUID unitId,
        UUID waveId,
        UUID goldenDatasetId,
        String evaluatorCode,
        String role,
        String label,
        String unitState,
        String waveStatus,
        long waveRevision,
        Instant submittedAt,
        boolean idempotentReplay
    ) {
        static GoldenDatasetVoteV1 from(
            PushGoldenDatasetAnnotationPort.VoteResult value
        ) {
            return new GoldenDatasetVoteV1(
                value.voteId(), value.unitId(), value.waveId(),
                value.goldenDatasetId(), value.evaluatorCode(), value.role(),
                value.label(), value.unitState(), value.waveStatus(),
                value.waveRevision(), value.submittedAt(),
                value.idempotentReplay()
            );
        }
    }

    public record AssessGoldenDatasetReadinessRequestV1(
        long waveRevision,
        PushGoldenAiExecutionV1 aiExecution
    ) {
        public AssessGoldenDatasetReadinessRequestV1(long waveRevision) {
            this(waveRevision, null);
        }
    }

    public record GoldenDatasetReadinessV1(
        UUID assessmentId,
        UUID goldenDatasetId,
        UUID waveId,
        String evaluatorCode,
        int assessmentSequence,
        String status,
        int labeledCount,
        int oraclePositiveCount,
        int oracleNegativeCount,
        int minimumSliceCount,
        Double agreementAlpha,
        Double agreementAlphaLower,
        Double agreementCiHalfWidth,
        List<String> reasonCodes,
        String readinessHash,
        String datasetStatus,
        long datasetRevision,
        long waveRevision,
        Instant assessedAt,
        boolean idempotentReplay
    ) {
        public GoldenDatasetReadinessV1 {
            reasonCodes = List.copyOf(reasonCodes);
        }

        static GoldenDatasetReadinessV1 from(
            PushGoldenDatasetAnnotationPort.ReadinessResult value
        ) {
            return new GoldenDatasetReadinessV1(
                value.id(), value.goldenDatasetId(), value.waveId(),
                value.evaluatorCode(), value.assessmentSequence(),
                value.status(), value.labeledCount(),
                value.oraclePositiveCount(), value.oracleNegativeCount(),
                value.minimumSliceCount(), value.agreementAlpha(),
                value.agreementAlphaLower(),
                value.agreementCiHalfWidth(), value.reasonCodes(),
                value.readinessHash(), value.datasetStatus(),
                value.datasetRevision(), value.waveRevision(),
                value.assessedAt(), value.idempotentReplay()
            );
        }
    }
}
