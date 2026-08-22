package com.svedentsov.qa.pushquality.evaluatorquality.api;

import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenProgramService;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenProgramService.GoldenPreflight;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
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
import java.util.UUID;

import static com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.BAD_REQUEST;
import static com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.PRECONDITION_REQUIRED;

@RestController
@RequestMapping("/api/v1/projects/{projectId}/push-quality/golden-programs")
public final class PushGoldenProgramController {

    private final PushGoldenProgramService programs;
    private final PushEvaluatorQualityCapabilitiesService capabilities;

    public PushGoldenProgramController(
        PushGoldenProgramService programs,
        PushEvaluatorQualityCapabilitiesService capabilities
    ) {
        this.programs = programs;
        this.capabilities = capabilities;
    }

    @GetMapping("/preflight")
    public Mono<ResponseEntity<GoldenPreflight>> preflight(
        @PathVariable UUID projectId,
        @RequestParam UUID profilePublicationId
    ) {
        return programs.preflight(projectId, profilePublicationId)
            .map(value -> ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(value));
    }

    @GetMapping("/eligible-participants")
    public Mono<ResponseEntity<List<GoldenEligibleParticipantV1>>>
    eligibleParticipants(@PathVariable UUID projectId) {
        return programs.eligibleParticipants(projectId)
            .map(values -> ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(values.stream()
                    .map(GoldenEligibleParticipantV1::from)
                    .toList()));
    }

    @PostMapping
    public Mono<ResponseEntity<GoldenDraftV1>> createDraft(
        @PathVariable UUID projectId,
        @RequestHeader("Idempotency-Key") String idempotencyKey,
        @RequestHeader(value = "X-Correlation-Id", required = false)
        UUID correlationId,
        @RequestBody CreateGoldenDraftRequestV1 request
    ) {
        return capabilities.requireCommandsEnabled(projectId)
            .then(Mono.defer(() -> programs.createDraft(
                projectId, request.profilePublicationId(),
                idempotencyKey, correlationId
            )))
            .map(value -> {
                String location = "/api/v1/projects/" + projectId
                    + "/push-quality/golden-programs/" + value.id();
                return ResponseEntity
                    .status(value.idempotentReplay()
                        ? HttpStatus.OK : HttpStatus.CREATED)
                    .location(URI.create(location))
                    .cacheControl(CacheControl.noStore())
                    .eTag(Long.toString(value.aggregateRevision()))
                    .body(new GoldenDraftV1(
                        value.id(), value.projectId(),
                        value.profilePublicationId(), value.status(),
                        value.evaluatorPlanCount(),
                        value.activeCatalogDigest(),
                        value.executionPlanDigest(),
                        value.requestFingerprint(),
                        value.aggregateRevision(), value.createdAt(),
                        value.idempotentReplay(), location
                    ));
            });
    }

    @PostMapping("/{programId}/participants")
    public Mono<ResponseEntity<GoldenParticipantConfigurationV1>>
    assignParticipants(
        @PathVariable UUID projectId,
        @PathVariable UUID programId,
        @RequestHeader("If-Match") String ifMatch,
        @RequestHeader("Idempotency-Key") String idempotencyKey,
        @RequestHeader(value = "X-Correlation-Id", required = false)
        UUID correlationId,
        @RequestBody AssignGoldenParticipantsRequestV1 request
    ) {
        List<PushGoldenProgramService.ParticipantAssignment> participants =
            request.participants() == null ? List.of()
                : request.participants().stream()
                    .map(value -> new PushGoldenProgramService
                        .ParticipantAssignment(
                            value.membershipId(), value.userId(), value.role(),
                            value.assignmentReason()
                        ))
                    .toList();
        return capabilities.requireCommandsEnabled(projectId)
            .then(Mono.defer(() -> programs.assignParticipants(
                projectId, programId, revision(ifMatch), participants,
                idempotencyKey, correlationId
            )))
            .map(value -> ResponseEntity
                .status(value.idempotentReplay()
                    ? HttpStatus.OK : HttpStatus.CREATED)
                .cacheControl(CacheControl.noStore())
                .eTag(Long.toString(value.aggregateRevision()))
                .body(new GoldenParticipantConfigurationV1(
                    value.id(), value.projectId(), value.status(),
                    value.participantCount(), value.aggregateRevision(),
                    value.updatedAt(), value.idempotentReplay()
                )));
    }

    @PostMapping("/{programId}/risk-decisions")
    public Mono<ResponseEntity<GoldenRiskConfigurationV1>>
    approveRiskDecisions(
        @PathVariable UUID projectId,
        @PathVariable UUID programId,
        @RequestHeader("If-Match") String ifMatch,
        @RequestHeader("Idempotency-Key") String idempotencyKey,
        @RequestHeader(value = "X-Correlation-Id", required = false)
        UUID correlationId,
        @RequestBody ApproveGoldenRiskDecisionsRequestV1 request
    ) {
        List<PushGoldenProgramService.RiskDecision> decisions =
            request.decisions() == null ? List.of()
                : request.decisions().stream()
                    .map(value -> new PushGoldenProgramService.RiskDecision(
                        value.evaluatorCode(), value.qaRiskMode(),
                        value.rationale()
                    ))
                    .toList();
        return capabilities.requireCommandsEnabled(projectId)
            .then(Mono.defer(() -> programs.approveRiskDecisions(
                projectId, programId, revision(ifMatch), decisions,
                idempotencyKey, correlationId
            )))
            .map(value -> ResponseEntity
                .status(value.idempotentReplay()
                    ? HttpStatus.OK : HttpStatus.CREATED)
                .cacheControl(CacheControl.noStore())
                .eTag(Long.toString(value.aggregateRevision()))
                .body(new GoldenRiskConfigurationV1(
                    value.id(), value.projectId(), value.status(),
                    value.riskDecisionCount(), value.aggregateRevision(),
                    value.updatedAt(), value.idempotentReplay()
                )));
    }

    @PostMapping("/{programId}/registry/freeze")
    public Mono<ResponseEntity<GoldenRegistryV1>> freezeRegistry(
        @PathVariable UUID projectId,
        @PathVariable UUID programId,
        @RequestHeader("If-Match") String ifMatch,
        @RequestHeader("Idempotency-Key") String idempotencyKey,
        @RequestHeader(value = "X-Correlation-Id", required = false)
        UUID correlationId
    ) {
        return capabilities.requireCommandsEnabled(projectId)
            .then(Mono.defer(() -> programs.freezeRegistry(
                projectId, programId, revision(ifMatch),
                idempotencyKey, correlationId
            )))
            .map(value -> ResponseEntity
                .status(value.idempotentReplay()
                    ? HttpStatus.OK : HttpStatus.CREATED)
                .cacheControl(CacheControl.noStore())
                .eTag(Long.toString(value.aggregateRevision()))
                .body(new GoldenRegistryV1(
                    value.id(), value.projectId(), value.status(),
                    value.registryHash(), value.evaluatorPlanCount(),
                    value.participantCount(), value.riskDecisionCount(),
                    value.sourceCutoffAt(), value.aggregateRevision(),
                    value.updatedAt(), value.idempotentReplay()
                )));
    }

    @PostMapping("/{programId}/labeling/start")
    public Mono<ResponseEntity<GoldenLabelingV1>> startLabeling(
        @PathVariable UUID projectId,
        @PathVariable UUID programId,
        @RequestHeader("If-Match") String ifMatch,
        @RequestHeader("Idempotency-Key") String idempotencyKey,
        @RequestHeader(value = "X-Correlation-Id", required = false)
        UUID correlationId
    ) {
        return capabilities.requireCommandsEnabled(projectId)
            .then(Mono.defer(() -> programs.startLabeling(
                projectId, programId, revision(ifMatch),
                idempotencyKey, correlationId
            )))
            .map(value -> {
                String location = "/api/v1/projects/" + projectId
                    + "/push-quality/golden-programs/" + value.id();
                return ResponseEntity
                    .status(value.idempotentReplay()
                        ? HttpStatus.OK : HttpStatus.CREATED)
                    .location(URI.create(location))
                    .cacheControl(CacheControl.noStore())
                    .eTag(Long.toString(value.aggregateRevision()))
                    .body(new GoldenLabelingV1(
                        value.id(), value.projectId(), value.status(),
                        value.evaluatorPlanCount(),
                        value.annotationBatchCount(), value.sourceItemCount(),
                        value.annotationUnitCount(), value.aggregateRevision(),
                        value.updatedAt(), value.idempotentReplay(), location
                    ));
            });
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
            if (revision < 1) throw new NumberFormatException();
            return revision;
        } catch (NumberFormatException invalid) {
            throw new PushQualityFailure(
                BAD_REQUEST, "IF_MATCH_REVISION_INVALID"
            );
        }
    }

    public record CreateGoldenDraftRequestV1(UUID profilePublicationId) {
    }

    public record GoldenParticipantV1(
        UUID membershipId,
        UUID userId,
        String role,
        String assignmentReason
    ) {
    }

    public record GoldenEligibleParticipantV1(
        UUID membershipId,
        UUID userId,
        String username,
        String displayName,
        boolean canAnnotate,
        boolean canAdjudicate,
        boolean canApprove
    ) {
        static GoldenEligibleParticipantV1 from(
            com.svedentsov.qa.pushquality.evaluatorquality.application
                .PushGoldenProgramPort.EligibleParticipant value
        ) {
            return new GoldenEligibleParticipantV1(
                value.membershipId(), value.userId(), value.username(),
                value.displayName(), value.canAnnotate(),
                value.canAdjudicate(), value.canApprove()
            );
        }
    }

    public record AssignGoldenParticipantsRequestV1(
        List<GoldenParticipantV1> participants
    ) {
    }

    public record GoldenRiskDecisionV1(
        String evaluatorCode,
        String qaRiskMode,
        String rationale
    ) {
    }

    public record ApproveGoldenRiskDecisionsRequestV1(
        List<GoldenRiskDecisionV1> decisions
    ) {
    }

    public record GoldenDraftV1(
        UUID id,
        UUID projectId,
        UUID profilePublicationId,
        String status,
        int evaluatorPlanCount,
        String activeCatalogDigest,
        String executionPlanDigest,
        String requestFingerprint,
        long aggregateRevision,
        Instant createdAt,
        boolean idempotentReplay,
        String location
    ) {
    }

    public record GoldenLabelingV1(
        UUID id,
        UUID projectId,
        String status,
        int evaluatorPlanCount,
        int annotationBatchCount,
        int sourceItemCount,
        int annotationUnitCount,
        long aggregateRevision,
        Instant updatedAt,
        boolean idempotentReplay,
        String location
    ) {
    }

    public record GoldenParticipantConfigurationV1(
        UUID id,
        UUID projectId,
        String status,
        int participantCount,
        long aggregateRevision,
        Instant updatedAt,
        boolean idempotentReplay
    ) {
    }

    public record GoldenRiskConfigurationV1(
        UUID id,
        UUID projectId,
        String status,
        int riskDecisionCount,
        long aggregateRevision,
        Instant updatedAt,
        boolean idempotentReplay
    ) {
    }

    public record GoldenRegistryV1(
        UUID id,
        UUID projectId,
        String status,
        String registryHash,
        int evaluatorPlanCount,
        int participantCount,
        int riskDecisionCount,
        Instant sourceCutoffAt,
        long aggregateRevision,
        Instant updatedAt,
        boolean idempotentReplay
    ) {
    }
}
