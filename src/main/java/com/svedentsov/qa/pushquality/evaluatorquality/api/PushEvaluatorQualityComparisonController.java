package com.svedentsov.qa.pushquality.evaluatorquality.api;

import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityComparisonPort.PreflightRequest;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityComparisonPort.ResolvedEvidence;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityComparisonPort.ResolvedPreflight;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityComparisonService;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityLifecycleService;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.BaselineMode;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.ComparisonPurpose;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.ComparisonStatus;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.ComparisonType;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.CostAttributionStatus;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.EvaluatorVersionRef;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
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
import java.util.UUID;

@RestController
@RequestMapping(
    "/api/v1/projects/{projectId}/push-evaluators/{evaluatorCode}/quality-comparisons"
)
public final class PushEvaluatorQualityComparisonController {

    private final PushEvaluatorQualityComparisonService comparisons;
    private final PushEvaluatorQualityLifecycleService lifecycle;
    private final PushEvaluatorQualityCapabilitiesService capabilities;

    public PushEvaluatorQualityComparisonController(
        PushEvaluatorQualityComparisonService comparisons,
        PushEvaluatorQualityLifecycleService lifecycle,
        PushEvaluatorQualityCapabilitiesService capabilities
    ) {
        this.comparisons = comparisons;
        this.lifecycle = lifecycle;
        this.capabilities = capabilities;
    }

    @PostMapping("/{comparisonId}/cancel")
    public Mono<ResponseEntity<ComparisonLifecycleAcceptedV1>> cancel(
        @PathVariable UUID projectId,
        @PathVariable String evaluatorCode,
        @PathVariable UUID comparisonId,
        @RequestHeader("Idempotency-Key") String idempotencyKey,
        @RequestHeader(value = "X-Correlation-Id", required = false)
        UUID correlationId
    ) {
        return capabilities.requireCommandsEnabled(projectId).then(
            lifecycle.cancel(
                projectId, evaluatorCode, comparisonId,
                idempotencyKey, correlationId
            )
        )
            .map(result -> ResponseEntity.accepted()
                .cacheControl(CacheControl.noStore())
                .body(new ComparisonLifecycleAcceptedV1(
                    result.comparisonId(), result.status(),
                    result.aggregateRevision(), result.completedSlotsReused(),
                    result.slotsChanged(), result.idempotentReplay()
                )));
    }

    @PostMapping("/{comparisonId}/retry")
    public Mono<ResponseEntity<ComparisonLifecycleAcceptedV1>> retry(
        @PathVariable UUID projectId,
        @PathVariable String evaluatorCode,
        @PathVariable UUID comparisonId,
        @RequestHeader("Idempotency-Key") String idempotencyKey,
        @RequestHeader(value = "X-Correlation-Id", required = false)
        UUID correlationId
    ) {
        return capabilities.requireCommandsEnabled(projectId).then(
            lifecycle.retry(
                projectId, evaluatorCode, comparisonId,
                idempotencyKey, correlationId
            )
        )
            .map(result -> ResponseEntity.accepted()
                .cacheControl(CacheControl.noStore())
                .body(new ComparisonLifecycleAcceptedV1(
                    result.comparisonId(), result.status(),
                    result.aggregateRevision(), result.completedSlotsReused(),
                    result.slotsChanged(), result.idempotentReplay()
                )));
    }

    @PostMapping("/preflight")
    public Mono<ResponseEntity<PreflightV1>> preflight(
        @PathVariable UUID projectId,
        @PathVariable String evaluatorCode,
        @RequestBody PreflightRequest request
    ) {
        return capabilities.requireCommandsEnabled(projectId).then(
                comparisons.preflight(projectId, evaluatorCode, request)
            )
            .map(value -> ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .eTag(value.resolvedHash())
                .body(response(value)));
    }

    @PostMapping
    public Mono<ResponseEntity<ComparisonAcceptedV1>> create(
        @PathVariable UUID projectId,
        @PathVariable String evaluatorCode,
        @RequestHeader("Idempotency-Key") String idempotencyKey,
        @RequestHeader(value = "X-Correlation-Id", required = false)
        UUID correlationId,
        @RequestBody CreateComparisonRequestV1 request
    ) {
        return capabilities.requireCommandsEnabled(projectId).then(
            comparisons.create(
                projectId, evaluatorCode, request.preflightId(),
                idempotencyKey, correlationId
            )
        )
            .map(comparison -> {
                String location = "/api/v1/projects/" + projectId
                    + "/push-evaluators/" + evaluatorCode
                    + "/quality-comparisons/" + comparison.id();
                return ResponseEntity.accepted()
                    .location(URI.create(location))
                    .cacheControl(CacheControl.noStore())
                    .body(new ComparisonAcceptedV1(
                        comparison.id(), comparison.status(), location,
                        comparison.aggregateRevision()
                    ));
            });
    }

    private static PreflightV1 response(ResolvedPreflight value) {
        return new PreflightV1(
            value.preflightId(), value.eligible(), value.request().type(),
            value.request().purpose(), version(value.baseline()),
            version(value.candidate()),
            new PolicyRefV1(
                value.policy().id(), value.policy().version(),
                "Policy v" + value.policy().version(), value.policy().published()
            ),
            value.evidence().stream().map(PushEvaluatorQualityComparisonController::evidence)
                .toList(),
            value.estimatedRuns(), value.estimatedTokens(), value.estimatedCost(),
            value.costStatus(), value.reasonCodes(), value.expiresAt()
        );
    }

    private static VersionRefV1 version(EvaluatorVersionRef value) {
        return value == null ? null : new VersionRefV1(
            value.versionId(), value.versionNumber(), value.artifactDigest(),
            "v" + value.versionNumber()
        );
    }

    private static EvidenceRevisionV1 evidence(ResolvedEvidence value) {
        return new EvidenceRevisionV1(
            value.revision().source().name(),
            value.revision().oracleAuthorityModel().name(),
            value.revision().datasetRevisionId(), value.revision().datasetId(),
            value.revision().populationFingerprint(),
            value.revision().samplingDesignDigest() == null
                ? value.revision().manifestDigest()
                : value.revision().samplingDesignDigest(),
            value.labelStatus(), value.labeledCount(), value.targetCount(),
            value.remainingCount(), value.effectiveSampleSize()
        );
    }

    public record CreateComparisonRequestV1(UUID preflightId) {
    }

    public record VersionRefV1(
        UUID versionId,
        int version,
        String artifactDigest,
        String label
    ) {
    }

    public record PolicyRefV1(
        UUID policyVersionId,
        long version,
        String label,
        boolean published
    ) {
    }

    public record EvidenceRevisionV1(
        String source,
        String oracleAuthorityModel,
        UUID revisionId,
        UUID manifestId,
        String populationFingerprint,
        String samplingFingerprint,
        String labelStatus,
        int labeledCount,
        int targetCount,
        int remainingCount,
        Double effectiveSampleSize
    ) {
    }

    public record PreflightV1(
        UUID preflightId,
        boolean eligible,
        ComparisonType type,
        ComparisonPurpose purpose,
        VersionRefV1 baseline,
        VersionRefV1 candidate,
        PolicyRefV1 policy,
        List<EvidenceRevisionV1> evidence,
        int estimatedRuns,
        long estimatedTokens,
        Double estimatedCost,
        CostAttributionStatus costStatus,
        List<String> reasonCodes,
        Instant expiresAt
    ) {
    }

    public record ComparisonAcceptedV1(
        UUID comparisonId,
        ComparisonStatus status,
        String location,
        long readModelVersion
    ) {
    }

    public record ComparisonLifecycleAcceptedV1(
        UUID comparisonId,
        ComparisonStatus status,
        long readModelVersion,
        int completedSlotsReused,
        int slotsChanged,
        boolean idempotentReplay
    ) {
    }
}
