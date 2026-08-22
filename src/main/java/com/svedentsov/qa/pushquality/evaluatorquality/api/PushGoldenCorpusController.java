package com.svedentsov.qa.pushquality.evaluatorquality.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenCorpusPort;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenCorpusService;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.codec.multipart.FilePart;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

import java.net.URI;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.BAD_REQUEST;
import static com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.PRECONDITION_REQUIRED;

@RestController
@RequestMapping(
    "/api/v1/projects/{projectId}/push-quality/golden-programs/{programId}"
)
public final class PushGoldenCorpusController {

    private final PushGoldenCorpusService corpus;
    private final PushEvaluatorQualityCapabilitiesService capabilities;

    public PushGoldenCorpusController(
        PushGoldenCorpusService corpus,
        PushEvaluatorQualityCapabilitiesService capabilities
    ) {
        this.corpus = corpus;
        this.capabilities = capabilities;
    }

    @PostMapping(
        value = "/corpus-imports",
        consumes = MediaType.MULTIPART_FORM_DATA_VALUE,
        produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<ResponseEntity<GoldenCorpusImportV1>> importCorpus(
        @PathVariable UUID projectId,
        @PathVariable UUID programId,
        @RequestHeader("If-Match") String ifMatch,
        @RequestHeader("Idempotency-Key") String idempotencyKey,
        @RequestHeader("X-Golden-Source-Created-At") String sourceCreatedAt,
        @RequestHeader(value = "X-Correlation-Id", required = false)
        UUID correlationId,
        @RequestPart("file") Mono<FilePart> file
    ) {
        long revision = revision(ifMatch);
        Instant sourceTime = instant(sourceCreatedAt);
        return capabilities.requireCommandsEnabled(projectId)
            .then(file.switchIfEmpty(Mono.error(new PushQualityFailure(
                BAD_REQUEST, "GOLDEN_CORPUS_FILE_REQUIRED"
            ))))
            .flatMap(part -> corpus.importCorpus(
                projectId, programId, revision, sourceTime,
                new PushGoldenCorpusService.ImportArtifact(
                    part.filename(), part.content()
                ),
                idempotencyKey, correlationId
            ))
            .map(value -> {
                String location = "/api/v1/projects/" + projectId
                    + "/push-quality/golden-programs/" + programId
                    + "/corpus-imports/" + value.id();
                return ResponseEntity
                    .status(value.idempotentReplay()
                        ? HttpStatus.OK : HttpStatus.CREATED)
                    .location(URI.create(location))
                    .cacheControl(CacheControl.noStore())
                    .eTag(Long.toString(value.programRevision()))
                    .body(GoldenCorpusImportV1.from(value, location));
            });
    }

    @GetMapping(
        value = "/overlap-candidates",
        produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<ResponseEntity<List<GoldenOverlapCandidateV1>>> candidates(
        @PathVariable UUID projectId,
        @PathVariable UUID programId,
        @RequestParam(defaultValue = "true") boolean pendingOnly
    ) {
        return corpus.overlapCandidates(projectId, programId, pendingOnly)
            .map(GoldenOverlapCandidateV1::from)
            .collectList()
            .map(values -> ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(values));
    }

    @PostMapping(
        value = "/overlap-candidates/{candidateId}/decision",
        consumes = MediaType.APPLICATION_JSON_VALUE,
        produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<ResponseEntity<GoldenOverlapDecisionV1>> decide(
        @PathVariable UUID projectId,
        @PathVariable UUID programId,
        @PathVariable UUID candidateId,
        @RequestHeader("If-Match") String ifMatch,
        @RequestHeader("Idempotency-Key") String idempotencyKey,
        @RequestHeader(value = "X-Correlation-Id", required = false)
        UUID correlationId,
        @RequestBody GoldenOverlapDecisionRequestV1 request
    ) {
        long revision = revision(ifMatch);
        return capabilities.requireCommandsEnabled(projectId)
            .then(Mono.defer(() -> corpus.reviewNearMatch(
                projectId, programId, candidateId, revision,
                request.decision(), request.rationale(), idempotencyKey,
                correlationId
            )))
            .map(value -> ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .eTag(Long.toString(value.candidateRevision()))
                .body(GoldenOverlapDecisionV1.from(value)));
    }

    @PostMapping(
        value = "/corpus-attestations",
        consumes = MediaType.APPLICATION_JSON_VALUE,
        produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<ResponseEntity<GoldenCorpusAttestationV1>> attest(
        @PathVariable UUID projectId,
        @PathVariable UUID programId,
        @RequestHeader("If-Match") String ifMatch,
        @RequestHeader("Idempotency-Key") String idempotencyKey,
        @RequestHeader(value = "X-Correlation-Id", required = false)
        UUID correlationId,
        @RequestBody GoldenCorpusAttestationRequestV1 request
    ) {
        long revision = revision(ifMatch);
        return capabilities.requireCommandsEnabled(projectId)
            .then(Mono.defer(() -> corpus.attestCorpus(
                projectId, programId, revision, request.targetStatus(),
                request.reasonCode(), request.rationale(), request.evidence(),
                idempotencyKey, correlationId
            )))
            .map(value -> ResponseEntity
                .status(value.idempotentReplay()
                    ? HttpStatus.OK : HttpStatus.CREATED)
                .cacheControl(CacheControl.noStore())
                .eTag(Long.toString(value.programRevision()))
                .body(GoldenCorpusAttestationV1.from(value)));
    }

    @PostMapping(
        value = "/corpus/freeze",
        produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<ResponseEntity<GoldenFrozenCorpusV1>> freeze(
        @PathVariable UUID projectId,
        @PathVariable UUID programId,
        @RequestHeader("If-Match") String ifMatch,
        @RequestHeader("Idempotency-Key") String idempotencyKey,
        @RequestHeader(value = "X-Correlation-Id", required = false)
        UUID correlationId
    ) {
        long revision = revision(ifMatch);
        return capabilities.requireCommandsEnabled(projectId)
            .then(Mono.defer(() -> corpus.freezeCorpus(
                projectId, programId, revision, idempotencyKey, correlationId
            )))
            .map(value -> ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .eTag(Long.toString(value.programRevision()))
                .body(GoldenFrozenCorpusV1.from(value)));
    }

    public record GoldenCorpusImportV1(
        UUID id,
        UUID programId,
        UUID projectId,
        String status,
        String artifactSha256,
        int rowCount,
        int eligibleCount,
        int pendingNearSourceCount,
        int nearCandidateCount,
        String importManifestHash,
        long programRevision,
        Instant importedAt,
        boolean idempotentReplay,
        String location
    ) {
        static GoldenCorpusImportV1 from(
            PushGoldenCorpusPort.CorpusImportReceipt value,
            String location
        ) {
            return new GoldenCorpusImportV1(
                value.id(), value.programId(), value.projectId(),
                value.status(), value.artifactSha256(), value.rowCount(),
                value.eligibleCount(), value.pendingNearSourceCount(),
                value.nearCandidateCount(), value.importManifestHash(),
                value.programRevision(), value.importedAt(),
                value.idempotentReplay(), location
            );
        }
    }

    public record GoldenOverlapCandidateV1(
        UUID id,
        UUID programId,
        UUID sourceItemId,
        int sourceOrdinal,
        String sourceKey,
        String candidateScope,
        String candidateKey,
        String candidateHash,
        double similarity,
        String status,
        long revision,
        Instant createdAt
    ) {
        static GoldenOverlapCandidateV1 from(
            PushGoldenCorpusPort.OverlapCandidate value
        ) {
            return new GoldenOverlapCandidateV1(
                value.id(), value.programId(), value.sourceItemId(),
                value.sourceOrdinal(), value.sourceKey(),
                value.candidateScope(), value.candidateKey(),
                value.candidateHash(), value.similarity(), value.status(),
                value.aggregateRevision(), value.createdAt()
            );
        }
    }

    public record GoldenOverlapDecisionRequestV1(
        String decision,
        String rationale
    ) {
    }

    public record GoldenOverlapDecisionV1(
        UUID candidateId,
        UUID sourceItemId,
        String decision,
        String sourceEligibilityStatus,
        int remainingCandidatesForSource,
        int remainingSourcesForProgram,
        long candidateRevision,
        long programRevision,
        Instant reviewedAt,
        boolean idempotentReplay
    ) {
        static GoldenOverlapDecisionV1 from(
            PushGoldenCorpusPort.NearMatchDecision value
        ) {
            return new GoldenOverlapDecisionV1(
                value.candidateId(), value.sourceItemId(), value.decision(),
                value.sourceEligibilityStatus(),
                value.remainingCandidatesForSource(),
                value.remainingSourcesForProgram(),
                value.candidateRevision(), value.programRevision(),
                value.reviewedAt(), value.idempotentReplay()
            );
        }
    }

    public record GoldenCorpusAttestationRequestV1(
        String targetStatus,
        String reasonCode,
        String rationale,
        JsonNode evidence
    ) {
    }

    public record GoldenCorpusAttestationV1(
        UUID id,
        UUID programId,
        UUID projectId,
        long eventSequence,
        String targetStatus,
        String reasonCode,
        String evidenceHash,
        long programRevision,
        Instant occurredAt,
        boolean idempotentReplay
    ) {
        static GoldenCorpusAttestationV1 from(
            PushGoldenCorpusPort.CorpusAttestation value
        ) {
            return new GoldenCorpusAttestationV1(
                value.id(), value.programId(), value.projectId(),
                value.eventSequence(), value.targetStatus(),
                value.reasonCode(), value.evidenceHash(),
                value.programRevision(), value.occurredAt(),
                value.idempotentReplay()
            );
        }
    }

    public record GoldenFrozenCorpusV1(
        UUID programId,
        UUID projectId,
        String status,
        String sourceManifestHash,
        int sourceItemCount,
        String contaminationStatus,
        UUID contaminationAttestationId,
        long programRevision,
        Instant frozenAt,
        boolean idempotentReplay
    ) {
        static GoldenFrozenCorpusV1 from(
            PushGoldenCorpusPort.FrozenCorpus value
        ) {
            return new GoldenFrozenCorpusV1(
                value.programId(), value.projectId(), value.status(),
                value.sourceManifestHash(), value.sourceItemCount(),
                value.contaminationStatus(),
                value.contaminationAttestationId(), value.programRevision(),
                value.frozenAt(), value.idempotentReplay()
            );
        }
    }

    private static long revision(String value) {
        if (value == null || value.isBlank()) {
            throw new PushQualityFailure(
                PRECONDITION_REQUIRED, "IF_MATCH_REQUIRED"
            );
        }
        String normalized = value.trim();
        if (normalized.startsWith("W/")) {
            throw new PushQualityFailure(
                BAD_REQUEST, "WEAK_IF_MATCH_NOT_SUPPORTED"
            );
        }
        if (normalized.length() >= 2
            && normalized.startsWith("\"")
            && normalized.endsWith("\"")) {
            normalized = normalized.substring(1, normalized.length() - 1);
        }
        try {
            long revision = Long.parseLong(normalized);
            if (revision < 1) {
                throw new NumberFormatException("revision must be positive");
            }
            return revision;
        } catch (NumberFormatException error) {
            throw new PushQualityFailure(
                BAD_REQUEST, "IF_MATCH_REVISION_INVALID", error
            );
        }
    }

    private static Instant instant(String value) {
        if (value == null || value.isBlank()) {
            throw new PushQualityFailure(
                BAD_REQUEST, "GOLDEN_SOURCE_CREATED_AT_REQUIRED"
            );
        }
        try {
            return Instant.parse(value.trim());
        } catch (DateTimeParseException error) {
            throw new PushQualityFailure(
                BAD_REQUEST, "GOLDEN_SOURCE_CREATED_AT_INVALID", error
            );
        }
    }
}
