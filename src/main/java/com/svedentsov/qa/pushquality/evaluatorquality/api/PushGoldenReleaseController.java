package com.svedentsov.qa.pushquality.evaluatorquality.api;

import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushGoldenReleaseService;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.application.PushQualityFailure
    .FailureKind.BAD_REQUEST;
import static com.svedentsov.qa.pushquality.application.PushQualityFailure
    .FailureKind.PRECONDITION_REQUIRED;

@RestController
@RequestMapping("/api/v1/projects/{projectId}/push-quality/golden-programs")
public final class PushGoldenReleaseController {

    private final PushGoldenReleaseService releases;
    private final PushEvaluatorQualityCapabilitiesService capabilities;

    public PushGoldenReleaseController(
        PushGoldenReleaseService releases,
        PushEvaluatorQualityCapabilitiesService capabilities
    ) {
        this.releases = releases;
        this.capabilities = capabilities;
    }

    @GetMapping("/{programId}/release-status")
    public Mono<ResponseEntity<GoldenReleaseStatusV1>> status(
        @PathVariable UUID projectId,
        @PathVariable UUID programId
    ) {
        return releases.view(projectId, programId)
            .map(value -> ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .eTag(Long.toString(value.aggregateRevision()))
                .body(new GoldenReleaseStatusV1(
                    value.programId(), value.projectId(), value.status(),
                    value.aggregateRevision(), value.evaluatorCount(),
                    value.participantCount(), value.riskDecisionCount(),
                    value.sourceItemCount(),
                    value.pendingNearDuplicateCount(), value.overlapStatus(),
                    value.contaminationStatus(),
                    value.contaminationAttestationId(),
                    value.contaminationAttestationStatus(),
                    value.selectedItemCount(), value.systemRecommendation(),
                    value.candidateId(), value.datasetId(), value.revisionId(),
                    value.releaseHash(), value.qaLeadVerdict(),
                    value.decidedAt()
                )));
    }

    @PostMapping("/{programId}/release-candidates")
    public Mono<ResponseEntity<GoldenReleaseCandidateV1>> materialize(
        @PathVariable UUID projectId,
        @PathVariable UUID programId,
        @RequestHeader("If-Match") String ifMatch,
        @RequestHeader("Idempotency-Key") String idempotencyKey,
        @RequestHeader(value = "X-Correlation-Id", required = false)
        UUID correlationId
    ) {
        return capabilities.requireCommandsEnabled(projectId)
            .then(Mono.defer(() -> releases.materialize(
                projectId, programId, revision(ifMatch), idempotencyKey,
                correlationId
            )))
            .map(value -> ResponseEntity
                .status(value.idempotentReplay()
                    ? HttpStatus.OK : HttpStatus.CREATED)
                .cacheControl(CacheControl.noStore())
                .eTag(Long.toString(value.programRevision()))
                .body(new GoldenReleaseCandidateV1(
                    value.candidateId(), value.programId(),
                    value.projectId(), value.datasetId(), value.revisionId(),
                    value.status(), value.itemCount(), value.evaluatorCount(),
                    value.revisionContentHash(), value.releaseHash(),
                    value.programRevision(), value.materializedAt(),
                    value.idempotentReplay()
                )));
    }

    @PostMapping("/{programId}/release-candidates/{candidateId}/decision")
    public Mono<ResponseEntity<GoldenReleaseDecisionV1>> decide(
        @PathVariable UUID projectId,
        @PathVariable UUID programId,
        @PathVariable UUID candidateId,
        @RequestHeader("If-Match") String ifMatch,
        @RequestHeader("Idempotency-Key") String idempotencyKey,
        @RequestHeader(value = "X-Correlation-Id", required = false)
        UUID correlationId,
        @RequestBody GoldenReleaseDecisionCommandV1 command
    ) {
        if (command == null) {
            throw new PushQualityFailure(
                BAD_REQUEST, "GOLDEN_RELEASE_DECISION_BODY_REQUIRED"
            );
        }
        return capabilities.requireCommandsEnabled(projectId)
            .then(Mono.defer(() -> releases.decide(
                projectId, programId, candidateId, revision(ifMatch),
                command.verdict(), command.rationale(), idempotencyKey,
                correlationId
            )))
            .map(value -> ResponseEntity
                .status(value.idempotentReplay()
                    ? HttpStatus.OK : HttpStatus.CREATED)
                .cacheControl(CacheControl.noStore())
                .eTag(Long.toString(value.programRevision()))
                .body(new GoldenReleaseDecisionV1(
                    value.decisionId(), value.candidateId(),
                    value.programId(), value.projectId(), value.datasetId(),
                    value.revisionId(), value.verdict(),
                    value.systemRecommendation(), value.status(),
                    value.releaseHash(), value.programRevision(),
                    value.decidedAt(), value.idempotentReplay()
                )));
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
            long result = Long.parseLong(normalized);
            if (result < 1) throw new NumberFormatException();
            return result;
        } catch (NumberFormatException invalid) {
            throw new PushQualityFailure(
                BAD_REQUEST, "IF_MATCH_REVISION_INVALID"
            );
        }
    }

    public record GoldenReleaseDecisionCommandV1(
        String verdict,
        String rationale
    ) {
    }

    public record GoldenReleaseStatusV1(
        UUID programId,
        UUID projectId,
        String status,
        long aggregateRevision,
        int evaluatorCount,
        int participantCount,
        int riskDecisionCount,
        int sourceItemCount,
        int pendingNearDuplicateCount,
        String overlapStatus,
        String contaminationStatus,
        UUID contaminationAttestationId,
        String contaminationAttestationStatus,
        int selectedItemCount,
        String systemRecommendation,
        UUID candidateId,
        UUID datasetId,
        UUID revisionId,
        String releaseHash,
        String qaLeadVerdict,
        Instant decidedAt
    ) {
    }

    public record GoldenReleaseCandidateV1(
        UUID candidateId,
        UUID programId,
        UUID projectId,
        UUID datasetId,
        UUID revisionId,
        String status,
        int itemCount,
        int evaluatorCount,
        String revisionContentHash,
        String releaseHash,
        long programRevision,
        Instant materializedAt,
        boolean idempotentReplay
    ) {
    }

    public record GoldenReleaseDecisionV1(
        UUID decisionId,
        UUID candidateId,
        UUID programId,
        UUID projectId,
        UUID datasetId,
        UUID revisionId,
        String verdict,
        String systemRecommendation,
        String status,
        String releaseHash,
        long programRevision,
        Instant decidedAt,
        boolean idempotentReplay
    ) {
    }
}
