package com.svedentsov.qa.pushquality.evaluatorquality.api;

import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityDecisionPort.BaselineHead;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityDecisionPort.DecisionCommitted;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityDecisionService;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.HumanVerdict;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

import java.net.URI;
import java.time.Instant;
import java.util.UUID;

@RestController
public final class PushEvaluatorQualityDecisionController {

    private final PushEvaluatorQualityDecisionService decisions;
    private final PushEvaluatorQualityCapabilitiesService capabilities;

    public PushEvaluatorQualityDecisionController(
        PushEvaluatorQualityDecisionService decisions,
        PushEvaluatorQualityCapabilitiesService capabilities
    ) {
        this.decisions = decisions;
        this.capabilities = capabilities;
    }

    @PostMapping(
        "/api/v1/projects/{projectId}/push-evaluators/{evaluatorCode}"
            + "/quality-comparisons/{comparisonId}/decisions"
    )
    public Mono<ResponseEntity<DecisionCommittedV1>> decide(
        @PathVariable UUID projectId,
        @PathVariable String evaluatorCode,
        @PathVariable UUID comparisonId,
        @RequestHeader("Idempotency-Key") String idempotencyKey,
        @RequestHeader(HttpHeaders.IF_MATCH) String ifMatch,
        @RequestHeader(value = "X-Correlation-Id", required = false)
        UUID correlationId,
        @RequestBody DecisionRequestV1 request
    ) {
        MappedVerdict mapped = verdict(request.verdict());
        return capabilities.requireCommandsEnabled(projectId).then(
            decisions.decide(
                projectId, evaluatorCode, comparisonId, mapped.verdict(),
                request.rationale(), mapped.override(),
                request.recommendationSnapshot(), request.contentHash(),
                ifMatch, idempotencyKey, correlationId
            )
        )
            .map(value -> ResponseEntity.created(URI.create(
                    "/api/v1/projects/" + projectId
                        + "/push-evaluators/" + evaluatorCode
                        + "/quality-comparisons/" + comparisonId
                        + "/decisions/" + value.eventId()
                ))
                .cacheControl(CacheControl.noStore())
                .body(new DecisionCommittedV1(
                    value.eventId(), value.aggregateRevision(),
                    value.aggregateRevision(), value.committedAt()
                )));
    }

    @GetMapping(
        "/api/v1/projects/{projectId}/push-evaluators/{evaluatorCode}"
            + "/quality-baselines/head"
    )
    public Mono<ResponseEntity<BaselineHeadV1>> head(
        @PathVariable UUID projectId,
        @PathVariable String evaluatorCode
    ) {
        return decisionsHead(projectId, evaluatorCode)
            .map(value -> ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .eTag(Long.toString(value.aggregateRevision()))
                .body(baseline(value)));
    }

    @PostMapping(
        "/api/v1/projects/{projectId}/push-evaluators/{evaluatorCode}"
            + "/quality-baselines/golden-events"
    )
    public Mono<ResponseEntity<BaselineHeadV1>> golden(
        @PathVariable UUID projectId,
        @PathVariable String evaluatorCode,
        @RequestHeader("Idempotency-Key") String idempotencyKey,
        @RequestHeader(HttpHeaders.IF_MATCH) String ifMatch,
        @RequestHeader(value = "X-Correlation-Id", required = false)
        UUID correlationId,
        @RequestBody GoldenEventRequestV1 request
    ) {
        return capabilities.requireCommandsEnabled(projectId).then(
            decisions.golden(
                projectId, evaluatorCode, request.versionId(), request.pin(),
                revision(ifMatch), request.rationale(), idempotencyKey,
                correlationId
            )
        )
            .map(value -> ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .eTag(Long.toString(value.aggregateRevision()))
                .body(baseline(value)));
    }

    private Mono<BaselineHead> decisionsHead(UUID projectId, String evaluatorCode) {
        return decisions.head(projectId, evaluatorCode);
    }

    private record MappedVerdict(HumanVerdict verdict, boolean override) {
    }

    private static MappedVerdict verdict(String value) {
        return switch (value == null ? "" : value) {
            case "APPROVE" -> new MappedVerdict(HumanVerdict.APPROVED, false);
            case "OVERRIDE_APPROVE" -> new MappedVerdict(
                HumanVerdict.APPROVED, true
            );
            case "REJECT" -> new MappedVerdict(HumanVerdict.REJECTED, false);
            case "OVERRIDE_REJECT" -> new MappedVerdict(
                HumanVerdict.REJECTED, true
            );
            case "NEEDS_MORE_EVIDENCE" -> new MappedVerdict(
                HumanVerdict.NEEDS_MORE_DATA, false
            );
            case "REVOKE" -> new MappedVerdict(HumanVerdict.REVOKED, false);
            default -> throw new PushQualityFailure(
                PushQualityFailure.FailureKind.BAD_REQUEST,
                "UNKNOWN_HUMAN_VERDICT"
            );
        };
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

    public record DecisionRequestV1(
        String verdict,
        String rationale,
        String recommendationSnapshot,
        String contentHash
    ) {
    }

    public record DecisionCommittedV1(
        UUID eventId,
        long aggregateRevision,
        long expectedReadModelVersion,
        Instant committedAt
    ) {
    }

    public record GoldenEventRequestV1(
        boolean pin,
        UUID versionId,
        String rationale
    ) {
    }

    public record BaselineVersionV1(
        UUID versionId,
        int version,
        String artifactDigest,
        String label
    ) {
    }

    public record BaselineHeadV1(
        UUID projectId,
        String evaluatorCode,
        BaselineVersionV1 approvedVersion,
        UUID approvedDecisionId,
        BaselineVersionV1 goldenVersion,
        long aggregateRevision,
        long monotonicSequence,
        String updatedBy,
        Instant updatedAt
    ) {
    }

    private static BaselineHeadV1 baseline(BaselineHead value) {
        return new BaselineHeadV1(
            value.projectId(), value.evaluatorCode(),
            version(value.approved()), value.approvedDecisionId(),
            version(value.golden()), value.aggregateRevision(),
            value.monotonicSequence(), value.updatedBy(), value.updatedAt()
        );
    }

    private static BaselineVersionV1 version(
        com.svedentsov.qa.pushquality.evaluatorquality.domain
            .PushEvaluatorQualityContracts.EvaluatorVersionRef value
    ) {
        return value == null ? null : new BaselineVersionV1(
            value.versionId(), value.versionNumber(), value.artifactDigest(),
            value.authorId()
        );
    }
}
