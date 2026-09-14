package com.svedentsov.qa.pushquality.evaluatorquality.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushGoldenDatasetPort.DatasetSummary;
import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushGoldenDatasetPort.Progress;
import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushGoldenDatasetService;
import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushGoldenDatasetCorpusService;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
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

import java.net.URI;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.application.PushQualityFailure
    .FailureKind.PRECONDITION_REQUIRED;

@RestController
@RequestMapping(
    "/api/v1/projects/{projectId}/push-quality/golden-datasets"
)
public final class PushGoldenDatasetController {

    private final PushGoldenDatasetService datasets;
    private final PushGoldenDatasetCorpusService corpus;
    private final PushEvaluatorQualityCapabilitiesService capabilities;

    @Autowired
    public PushGoldenDatasetController(
        PushGoldenDatasetService datasets,
        PushGoldenDatasetCorpusService corpus,
        PushEvaluatorQualityCapabilitiesService capabilities
    ) {
        this.datasets = datasets;
        this.corpus = corpus;
        this.capabilities = capabilities;
    }

    @GetMapping
    public Mono<ResponseEntity<GoldenDatasetRegistryV1>> registry(
        @PathVariable UUID projectId,
        @RequestParam(required = false) UUID programId
    ) {
        return datasets.registry(projectId, programId)
            .map(value -> ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .eTag(registryTag(value.progress(), value.datasets()))
                .body(new GoldenDatasetRegistryV1(
                    GoldenDatasetProgressV1.from(value.progress()),
                    value.datasets().stream()
                        .map(GoldenDatasetV1::from)
                        .toList()
                )));
    }

    @GetMapping("/{goldenDatasetId}")
    public Mono<ResponseEntity<GoldenDatasetV1>> find(
        @PathVariable UUID projectId,
        @PathVariable UUID goldenDatasetId
    ) {
        return datasets.find(projectId, goldenDatasetId)
            .map(value -> ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .eTag(Long.toString(value.aggregateRevision())).body(GoldenDatasetV1.from(value)));
    }

    public record EvaluatorDatasetPageV1(java.util.List<GoldenDatasetV1> datasets, UUID nextAfterId) {}

    @GetMapping("/by-evaluator/{evaluatorCode}")
    public Mono<ResponseEntity<EvaluatorDatasetPageV1>> forEvaluator(@PathVariable UUID projectId,
        @PathVariable String evaluatorCode, @RequestParam(required = false) UUID afterId,
        @RequestParam(defaultValue = "25") int limit) {
        return datasets.forEvaluator(projectId, evaluatorCode, afterId, limit)
            .map(page -> ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(new EvaluatorDatasetPageV1(page.datasets().stream().map(GoldenDatasetV1::from).toList(), page.nextAfterId())));
    }

    @PostMapping("/{goldenDatasetId}/registry:freeze")
    public Mono<ResponseEntity<GoldenDatasetFrozenRegistryV1>> freezeRegistry(
        @PathVariable UUID projectId,
        @PathVariable UUID goldenDatasetId,
        @RequestHeader("If-Match") String ifMatch,
        @RequestHeader("Idempotency-Key") String idempotencyKey,
        @RequestHeader(value = "X-Correlation-Id", required = false)
        UUID correlationId,
        @RequestBody GoldenDatasetFreezeRegistryRequestV1 request
    ) {
        long revision = revision(ifMatch);
        List<PushGoldenDatasetService.ParticipantAssignment> participants =
            request.participants() == null ? List.of()
                : request.participants().stream()
                    .map(value -> new PushGoldenDatasetService
                        .ParticipantAssignment(
                            value.membershipId(), value.userId(), value.role(),
                            value.assignmentReason()
                        ))
                    .toList();
        return capabilities.requireCommandsEnabled(projectId)
            .then(Mono.defer(() -> datasets.freezeRegistry(
                projectId, goldenDatasetId, revision, participants,
                idempotencyKey, correlationId
            )))
            .map(value -> ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .eTag(Long.toString(value.aggregateRevision()))
                .body(GoldenDatasetFrozenRegistryV1.from(value)));
    }

    @PostMapping(
        value = "/{goldenDatasetId}/corpus-imports",
        consumes = MediaType.APPLICATION_JSON_VALUE,
        produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<ResponseEntity<GoldenDatasetCorpusImportV1>> importCorpus(
        @PathVariable UUID projectId,
        @PathVariable UUID goldenDatasetId,
        @RequestHeader("If-Match") String ifMatch,
        @RequestHeader("Idempotency-Key") String idempotencyKey,
        @RequestHeader("X-Golden-Source-Created-At") String sourceCreatedAt,
        @RequestHeader(value = "X-Correlation-Id", required = false)
        UUID correlationId,
        @RequestBody CorpusImportRequestV1 request
    ) {
        long revision = revision(ifMatch);
        Instant sourceTime = instant(sourceCreatedAt);
        if (request == null || request.content() == null) {
            return Mono.error(new PushQualityFailure(
                com.svedentsov.qa.pushquality.application.PushQualityFailure
                    .FailureKind.BAD_REQUEST,
                "GOLDEN_DATASET_CORPUS_FILE_REQUIRED"
            ));
        }
        return capabilities.requireCommandsEnabled(projectId)
            .then(Mono.defer(() -> {
                var input = new PushGoldenDatasetCorpusService.ImportArtifact(
                    request.filename(), request.content()
                );
                return request.aiExecution() == null
                    ? corpus.importCorpus(
                        projectId, goldenDatasetId, revision, sourceTime,
                        input, idempotencyKey, correlationId
                    )
                    : corpus.importCorpus(
                        projectId, goldenDatasetId, revision, sourceTime,
                        input, idempotencyKey, correlationId,
                        request.aiExecution().toCommand()
                    );
            }))
            .map(value -> {
                String location = "/api/v1/projects/" + projectId
                    + "/push-quality/golden-datasets/" + goldenDatasetId
                    + "/corpus-imports/" + value.id();
                return ResponseEntity
                    .status(value.idempotentReplay()
                        ? HttpStatus.OK : HttpStatus.CREATED)
                    .location(URI.create(location))
                    .cacheControl(CacheControl.noStore())
                    .eTag(Long.toString(value.aggregateRevision()))
                    .body(GoldenDatasetCorpusImportV1.from(value, location));
            });
    }

    /** JSON-only in-memory corpus intake; payload is persisted by the service and never echoed. */
    public record CorpusImportRequestV1(
        String filename,
        byte[] content,
        PushGoldenAiExecutionV1 aiExecution
    ) {
        public CorpusImportRequestV1 {
            content = content == null ? null : content.clone();
        }

        @Override
        public byte[] content() {
            return content == null ? null : content.clone();
        }
    }

    @GetMapping(
        value = "/{goldenDatasetId}/overlap-candidates",
        produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<ResponseEntity<List<GoldenDatasetOverlapCandidateV1>>>
    overlapCandidates(
        @PathVariable UUID projectId,
        @PathVariable UUID goldenDatasetId,
        @RequestParam(defaultValue = "true") boolean pendingOnly
    ) {
        return corpus.overlapCandidates(
                projectId, goldenDatasetId, pendingOnly
            )
            .map(GoldenDatasetOverlapCandidateV1::from)
            .collectList()
            .map(values -> ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(values));
    }

    @PostMapping(
        value = "/{goldenDatasetId}/overlap-candidates/"
            + "{candidateId}/decision",
        consumes = MediaType.APPLICATION_JSON_VALUE,
        produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<ResponseEntity<GoldenDatasetOverlapDecisionV1>>
    reviewOverlap(
        @PathVariable UUID projectId,
        @PathVariable UUID goldenDatasetId,
        @PathVariable UUID candidateId,
        @RequestHeader("If-Match") String ifMatch,
        @RequestHeader("Idempotency-Key") String idempotencyKey,
        @RequestHeader(value = "X-Correlation-Id", required = false)
        UUID correlationId,
        @RequestBody GoldenDatasetOverlapDecisionRequestV1 request
    ) {
        long revision = revision(ifMatch);
        return capabilities.requireCommandsEnabled(projectId)
            .then(Mono.defer(() -> request.aiExecution() == null
                ? corpus.reviewOverlap(
                    projectId, goldenDatasetId, candidateId, revision,
                    request.decision(), request.rationale(), idempotencyKey,
                    correlationId
                )
                : corpus.reviewOverlap(
                    projectId, goldenDatasetId, candidateId, revision,
                    request.decision(), request.rationale(), idempotencyKey,
                    correlationId, request.aiExecution().toCommand()
                )))
            .map(value -> ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .eTag(Long.toString(value.candidateRevision()))
                .body(GoldenDatasetOverlapDecisionV1.from(value)));
    }

    @PostMapping(
        value = "/{goldenDatasetId}/corpus-attestations",
        consumes = MediaType.APPLICATION_JSON_VALUE,
        produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<ResponseEntity<GoldenDatasetCorpusAttestationV1>>
    attestCorpus(
        @PathVariable UUID projectId,
        @PathVariable UUID goldenDatasetId,
        @RequestHeader("If-Match") String ifMatch,
        @RequestHeader("Idempotency-Key") String idempotencyKey,
        @RequestHeader(value = "X-Correlation-Id", required = false)
        UUID correlationId,
        @RequestBody GoldenDatasetCorpusAttestationRequestV1 request
    ) {
        long revision = revision(ifMatch);
        return capabilities.requireCommandsEnabled(projectId)
            .then(Mono.defer(() -> request.aiExecution() == null
                ? corpus.attestCorpus(
                    projectId, goldenDatasetId, revision,
                    request.targetStatus(), request.reasonCode(),
                    request.rationale(), request.evidence(), idempotencyKey,
                    correlationId
                )
                : corpus.attestCorpus(
                    projectId, goldenDatasetId, revision,
                    request.targetStatus(), request.reasonCode(),
                    request.rationale(), request.evidence(), idempotencyKey,
                    correlationId, request.aiExecution().toCommand()
                )))
            .map(value -> ResponseEntity
                .status(value.idempotentReplay()
                    ? HttpStatus.OK : HttpStatus.CREATED)
                .cacheControl(CacheControl.noStore())
                .eTag(Long.toString(value.aggregateRevision()))
                .body(GoldenDatasetCorpusAttestationV1.from(value)));
    }

    @PostMapping(
        value = "/{goldenDatasetId}/corpus/freeze",
        produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<ResponseEntity<GoldenDatasetFrozenCorpusV1>> freezeCorpus(
        @PathVariable UUID projectId,
        @PathVariable UUID goldenDatasetId,
        @RequestHeader("If-Match") String ifMatch,
        @RequestHeader("Idempotency-Key") String idempotencyKey,
        @RequestHeader(value = "X-Correlation-Id", required = false)
        UUID correlationId,
        @RequestBody(required = false) PushGoldenAiExecutionV1 aiExecution
    ) {
        long revision = revision(ifMatch);
        return capabilities.requireCommandsEnabled(projectId)
            .then(Mono.defer(() -> aiExecution == null
                ? corpus.freezeCorpus(
                    projectId, goldenDatasetId, revision, idempotencyKey,
                    correlationId
                )
                : corpus.freezeCorpus(
                    projectId, goldenDatasetId, revision, idempotencyKey,
                    correlationId, aiExecution.toCommand()
                )))
            .map(value -> ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .eTag(Long.toString(value.aggregateRevision()))
                .body(GoldenDatasetFrozenCorpusV1.from(value)));
    }

    Mono<ResponseEntity<GoldenDatasetFrozenCorpusV1>> freezeCorpus(
        UUID projectId,
        UUID goldenDatasetId,
        String ifMatch,
        String idempotencyKey,
        UUID correlationId
    ) {
        return freezeCorpus(
            projectId, goldenDatasetId, ifMatch, idempotencyKey,
            correlationId, null
        );
    }

    private static String registryTag(
        Progress progress,
        List<DatasetSummary> values
    ) {
        long revisions = values.stream()
            .mapToLong(DatasetSummary::aggregateRevision)
            .sum();
        return progress.programId() + "-" + revisions + "-"
            + progress.published() + "-" + progress.ready() + "-"
            + progress.blocked() + "-" + progress.reviewVoteCount() + "-"
            + progress.oracleCount() + "-" + progress.updatedAt().toEpochMilli();
    }

    public record GoldenDatasetRegistryV1(
        GoldenDatasetProgressV1 progress,
        List<GoldenDatasetV1> datasets
    ) {
        public GoldenDatasetRegistryV1 {
            datasets = List.copyOf(datasets);
        }
    }

    public record GoldenDatasetProgressV1(
        UUID projectId,
        UUID programId,
        int published,
        int ready,
        int blocked,
        int inProgress,
        int total,
        boolean allPublished,
        String stage,
        String runStatus,
        int stageCompleted,
        int stageRequired,
        int sourceItemCount,
        int requiredSourceItemCount,
        int annotationUnitCount,
        int reviewVoteCount,
        int oracleCount,
        int readinessDatasetCount,
        int releaseCandidateCount,
        int completedControlCount,
        int failedControlCount,
        int publishedRevisionCount,
        String currentEvaluatorCode,
        java.time.Instant startedAt,
        java.time.Instant updatedAt,
        boolean activityFresh,
        int staleAfterSeconds,
        String failureCode
    ) {
        static GoldenDatasetProgressV1 from(Progress value) {
            return new GoldenDatasetProgressV1(
                value.projectId(), value.programId(), value.published(),
                value.ready(), value.blocked(), value.inProgress(),
                value.total(), value.allPublished(), value.stage(),
                value.runStatus(), value.stageCompleted(),
                value.stageRequired(), value.sourceItemCount(),
                value.requiredSourceItemCount(), value.annotationUnitCount(),
                value.reviewVoteCount(), value.oracleCount(),
                value.readinessDatasetCount(), value.releaseCandidateCount(),
                value.completedControlCount(), value.failedControlCount(),
                value.publishedRevisionCount(), value.currentEvaluatorCode(),
                value.startedAt(), value.updatedAt(), value.activityFresh(),
                value.staleAfterSeconds(), value.failureCode()
            );
        }
    }

    public record GoldenDatasetV1(
        UUID id,
        UUID programId,
        UUID evaluatorPlanId,
        UUID projectId,
        String evaluatorCode,
        UUID anchorEvaluatorVersionId,
        int anchorEvaluatorVersionNumber,
        String oracleContractHash,
        String compatibilityPolicyHash,
        String authorityModel,
        String authorityManifestHash,
        String status,
        java.time.Instant sourceCutoffAt,
        int participantCount,
        int sourceItemCount,
        int currentWaveNumber,
        int requiredTarget,
        int maximumTarget,
        int labeledCount,
        String overlapStatus,
        int pendingOverlapCount,
        String readinessHash,
        String contaminationStatus,
        UUID materializedDatasetId,
        UUID materializedRevisionId,
        UUID publishedDatasetId,
        UUID publishedRevisionId,
        String publishedReleaseHash,
        long aggregateRevision,
        java.time.Instant updatedAt
    ) {
        static GoldenDatasetV1 from(DatasetSummary value) {
            return new GoldenDatasetV1(
                value.id(), value.programId(), value.evaluatorPlanId(),
                value.projectId(), value.evaluatorCode(),
                value.anchorEvaluatorVersionId(),
                value.anchorEvaluatorVersionNumber(),
                value.oracleContractHash(), value.compatibilityPolicyHash(),
                value.authorityModel(), value.authorityManifestHash(),
                value.status(), value.sourceCutoffAt(),
                value.participantCount(),
                value.sourceItemCount(), value.currentWaveNumber(),
                value.requiredTarget(), value.maximumTarget(),
                value.labeledCount(), value.overlapStatus(),
                value.pendingOverlapCount(), value.readinessHash(),
                value.contaminationStatus(), value.materializedDatasetId(),
                value.materializedRevisionId(), value.publishedDatasetId(),
                value.publishedRevisionId(), value.publishedReleaseHash(),
                value.aggregateRevision(), value.updatedAt()
            );
        }
    }

    public record GoldenDatasetParticipantAssignmentV1(
        UUID membershipId,
        UUID userId,
        String role,
        String assignmentReason
    ) {
    }

    public record GoldenDatasetFreezeRegistryRequestV1(
        List<GoldenDatasetParticipantAssignmentV1> participants
    ) {
        public GoldenDatasetFreezeRegistryRequestV1 {
            participants = List.copyOf(
                participants == null ? List.of() : participants
            );
        }
    }

    public record GoldenDatasetFrozenRegistryV1(
        UUID goldenDatasetId,
        UUID projectId,
        String evaluatorCode,
        String status,
        int participantCount,
        String registryHash,
        String authorityModel,
        String authorityManifestHash,
        java.time.Instant sourceCutoffAt,
        long aggregateRevision,
        java.time.Instant updatedAt,
        boolean idempotentReplay
    ) {
        static GoldenDatasetFrozenRegistryV1 from(
            com.svedentsov.qa.pushquality.evaluatorquality.application
                .PushGoldenDatasetPort.FrozenRegistry value
        ) {
            return new GoldenDatasetFrozenRegistryV1(
                value.goldenDatasetId(), value.projectId(),
                value.evaluatorCode(), value.status(),
                value.participantCount(), value.registryHash(),
                value.authorityModel(), value.authorityManifestHash(),
                value.sourceCutoffAt(), value.aggregateRevision(),
                value.updatedAt(), value.idempotentReplay()
            );
        }
    }

    public record GoldenDatasetCorpusImportV1(
        UUID id,
        UUID goldenDatasetId,
        UUID projectId,
        String evaluatorCode,
        String status,
        String artifactSha256,
        int rowCount,
        int eligibleCount,
        int pendingNearSourceCount,
        int nearCandidateCount,
        String importManifestHash,
        long aggregateRevision,
        Instant importedAt,
        boolean idempotentReplay,
        String location
    ) {
        static GoldenDatasetCorpusImportV1 from(
            com.svedentsov.qa.pushquality.evaluatorquality.application
                .PushGoldenDatasetPort.CorpusImportReceipt value,
            String location
        ) {
            return new GoldenDatasetCorpusImportV1(
                value.id(), value.goldenDatasetId(), value.projectId(),
                value.evaluatorCode(), value.status(),
                value.artifactSha256(), value.rowCount(),
                value.eligibleCount(), value.pendingNearSourceCount(),
                value.nearCandidateCount(), value.importManifestHash(),
                value.aggregateRevision(), value.importedAt(),
                value.idempotentReplay(), location
            );
        }
    }

    public record GoldenDatasetOverlapCandidateV1(
        UUID id,
        UUID goldenDatasetId,
        UUID projectId,
        String evaluatorCode,
        UUID sourceItemId,
        int sourceOrdinal,
        String sourceKey,
        String matchKind,
        String candidateScope,
        String candidateKey,
        String candidateHash,
        double similarity,
        String status,
        long revision,
        Instant createdAt
    ) {
        static GoldenDatasetOverlapCandidateV1 from(
            com.svedentsov.qa.pushquality.evaluatorquality.application
                .PushGoldenDatasetPort.DatasetOverlapCandidate value
        ) {
            return new GoldenDatasetOverlapCandidateV1(
                value.id(), value.goldenDatasetId(), value.projectId(),
                value.evaluatorCode(), value.sourceItemId(),
                value.sourceOrdinal(), value.sourceKey(), value.matchKind(),
                value.candidateScope(), value.candidateKey(),
                value.candidateHash(), value.similarity(), value.status(),
                value.aggregateRevision(), value.createdAt()
            );
        }
    }

    public record GoldenDatasetOverlapDecisionRequestV1(
        String decision,
        String rationale,
        PushGoldenAiExecutionV1 aiExecution
    ) {
        public GoldenDatasetOverlapDecisionRequestV1(
            String decision,
            String rationale
        ) {
            this(decision, rationale, null);
        }
    }

    public record GoldenDatasetOverlapDecisionV1(
        UUID candidateId,
        UUID goldenDatasetId,
        UUID sourceItemId,
        String evaluatorCode,
        String decision,
        String sourceEligibilityStatus,
        int remainingCandidatesForSource,
        int remainingCandidatesForDataset,
        long candidateRevision,
        long datasetRevision,
        Instant reviewedAt,
        boolean idempotentReplay
    ) {
        static GoldenDatasetOverlapDecisionV1 from(
            com.svedentsov.qa.pushquality.evaluatorquality.application
                .PushGoldenDatasetPort.DatasetOverlapDecision value
        ) {
            return new GoldenDatasetOverlapDecisionV1(
                value.candidateId(), value.goldenDatasetId(),
                value.sourceItemId(), value.evaluatorCode(),
                value.decision(), value.sourceEligibilityStatus(),
                value.remainingCandidatesForSource(),
                value.remainingCandidatesForDataset(),
                value.candidateRevision(), value.datasetRevision(),
                value.reviewedAt(), value.idempotentReplay()
            );
        }
    }

    public record GoldenDatasetCorpusAttestationRequestV1(
        String targetStatus,
        String reasonCode,
        String rationale,
        JsonNode evidence,
        PushGoldenAiExecutionV1 aiExecution
    ) {
        public GoldenDatasetCorpusAttestationRequestV1(
            String targetStatus,
            String reasonCode,
            String rationale,
            JsonNode evidence
        ) {
            this(targetStatus, reasonCode, rationale, evidence, null);
        }
    }

    public record GoldenDatasetCorpusAttestationV1(
        UUID id,
        UUID goldenDatasetId,
        UUID projectId,
        String evaluatorCode,
        int eventSequence,
        String targetStatus,
        String reasonCode,
        String evidenceHash,
        long aggregateRevision,
        Instant occurredAt,
        boolean idempotentReplay
    ) {
        static GoldenDatasetCorpusAttestationV1 from(
            com.svedentsov.qa.pushquality.evaluatorquality.application
                .PushGoldenDatasetPort.DatasetCorpusAttestation value
        ) {
            return new GoldenDatasetCorpusAttestationV1(
                value.id(), value.goldenDatasetId(), value.projectId(),
                value.evaluatorCode(), value.eventSequence(),
                value.targetStatus(), value.reasonCode(),
                value.evidenceHash(), value.aggregateRevision(),
                value.occurredAt(), value.idempotentReplay()
            );
        }
    }

    public record GoldenDatasetFrozenCorpusV1(
        UUID goldenDatasetId,
        UUID projectId,
        String evaluatorCode,
        String status,
        String sourceManifestHash,
        int sourceItemCount,
        String contaminationStatus,
        UUID contaminationAttestationId,
        long aggregateRevision,
        Instant frozenAt,
        boolean idempotentReplay
    ) {
        static GoldenDatasetFrozenCorpusV1 from(
            com.svedentsov.qa.pushquality.evaluatorquality.application
                .PushGoldenDatasetPort.FrozenCorpus value
        ) {
            return new GoldenDatasetFrozenCorpusV1(
                value.goldenDatasetId(), value.projectId(),
                value.evaluatorCode(), value.status(),
                value.sourceManifestHash(), value.sourceItemCount(),
                value.contaminationStatus(),
                value.contaminationAttestationId(),
                value.aggregateRevision(), value.frozenAt(),
                value.idempotentReplay()
            );
        }
    }

    static long revision(String value) {
        if (value == null || value.isBlank()) {
            throw new PushQualityFailure(
                PRECONDITION_REQUIRED, "IF_MATCH_REQUIRED"
            );
        }
        String normalized = value.trim();
        if (normalized.startsWith("W/")) {
            normalized = normalized.substring(2).trim();
        }
        if (normalized.length() >= 2 && normalized.startsWith("\"")
            && normalized.endsWith("\"")) {
            normalized = normalized.substring(1, normalized.length() - 1);
        }
        try {
            return Long.parseLong(normalized);
        } catch (NumberFormatException invalid) {
            throw new PushQualityFailure(
                PRECONDITION_REQUIRED, "IF_MATCH_REVISION_INVALID"
            );
        }
    }

    private static Instant instant(String value) {
        if (value == null || value.isBlank()) {
            throw new PushQualityFailure(
                PRECONDITION_REQUIRED,
                "GOLDEN_SOURCE_CREATED_AT_HEADER_REQUIRED"
            );
        }
        try {
            return Instant.parse(value.trim());
        } catch (DateTimeParseException invalid) {
            throw new PushQualityFailure(
                PRECONDITION_REQUIRED,
                "GOLDEN_SOURCE_CREATED_AT_HEADER_INVALID"
            );
        }
    }
}
