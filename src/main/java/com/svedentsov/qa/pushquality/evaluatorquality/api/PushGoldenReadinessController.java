package com.svedentsov.qa.pushquality.evaluatorquality.api;

import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushGoldenReadinessService;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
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
public final class PushGoldenReadinessController {

    private final PushGoldenReadinessService readiness;
    private final PushEvaluatorQualityCapabilitiesService capabilities;

    public PushGoldenReadinessController(
        PushGoldenReadinessService readiness,
        PushEvaluatorQualityCapabilitiesService capabilities
    ) {
        this.readiness = readiness;
        this.capabilities = capabilities;
    }

    @PostMapping("/{programId}/readiness/assess")
    public Mono<ResponseEntity<GoldenReadinessV1>> assess(
        @PathVariable UUID projectId,
        @PathVariable UUID programId,
        @RequestHeader("If-Match") String ifMatch,
        @RequestHeader("Idempotency-Key") String idempotencyKey,
        @RequestHeader(value = "X-Correlation-Id", required = false)
        UUID correlationId
    ) {
        return capabilities.requireCommandsEnabled(projectId)
            .then(Mono.defer(() -> readiness.assess(
                projectId, programId, revision(ifMatch), idempotencyKey,
                correlationId
            )))
            .map(value -> ResponseEntity
                .status(value.idempotentReplay()
                    ? HttpStatus.OK : HttpStatus.CREATED)
                .cacheControl(CacheControl.noStore())
                .eTag(Long.toString(value.aggregateRevision()))
                .body(new GoldenReadinessV1(
                    value.programId(), value.projectId(), value.status(),
                    value.evaluatorCount(), value.readyCount(),
                    value.insufficientCount(), value.currentTarget(),
                    value.nextTarget(), value.recommendation(),
                    value.aggregateRevision(), value.assessedAt(),
                    value.idempotentReplay()
                )));
    }

    @PostMapping("/{programId}/labeling/expand")
    public Mono<ResponseEntity<GoldenWaveExpansionV1>> expand(
        @PathVariable UUID projectId,
        @PathVariable UUID programId,
        @RequestHeader("If-Match") String ifMatch,
        @RequestHeader("Idempotency-Key") String idempotencyKey,
        @RequestHeader(value = "X-Correlation-Id", required = false)
        UUID correlationId
    ) {
        return capabilities.requireCommandsEnabled(projectId)
            .then(Mono.defer(() -> readiness.expand(
                projectId, programId, revision(ifMatch), idempotencyKey,
                correlationId
            )))
            .map(value -> ResponseEntity
                .status(value.idempotentReplay()
                    ? HttpStatus.OK : HttpStatus.CREATED)
                .cacheControl(CacheControl.noStore())
                .eTag(Long.toString(value.aggregateRevision()))
                .body(new GoldenWaveExpansionV1(
                    value.programId(), value.projectId(), value.status(),
                    value.evaluatorCount(), value.previousTarget(),
                    value.expandedTarget(), value.addedUnits(),
                    value.aggregateRevision(), value.expandedAt(),
                    value.idempotentReplay()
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

    public record GoldenReadinessV1(
        UUID programId,
        UUID projectId,
        String status,
        int evaluatorCount,
        int readyCount,
        int insufficientCount,
        int currentTarget,
        Integer nextTarget,
        String recommendation,
        long aggregateRevision,
        Instant assessedAt,
        boolean idempotentReplay
    ) {
    }

    public record GoldenWaveExpansionV1(
        UUID programId,
        UUID projectId,
        String status,
        int evaluatorCount,
        int previousTarget,
        int expandedTarget,
        int addedUnits,
        long aggregateRevision,
        Instant expandedAt,
        boolean idempotentReplay
    ) {
    }
}
