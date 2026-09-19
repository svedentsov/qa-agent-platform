package com.svedentsov.qa.pushquality.evaluatorquality.api;

import com.svedentsov.qa.pushquality.domain.StrictJsonInput;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenSourceIntentFidelity;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenSourceIntentFidelityCommandService;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

import java.util.UUID;

/**
 * Records one human observation only. It never returns source content, an
 * oracle, model payload, actor identity, or a readiness decision.
 */
@RestController
@RequestMapping(
    "/api/v1/projects/{projectId}/push-quality/golden-datasets/"
        + "{goldenDatasetId}/source-intent-fidelity"
)
public final class PushGoldenSourceIntentFidelityController {
    private final PushGoldenSourceIntentFidelityCommandService commands;

    public PushGoldenSourceIntentFidelityController(
        PushGoldenSourceIntentFidelityCommandService commands
    ) {
        this.commands = java.util.Objects.requireNonNull(commands, "commands");
    }

    /**
     * Flat, strict command: actor, reviewer role and observedAt are prohibited
     * request fields and are resolved only by the trusted application path.
     */
    public record RecordObservationRequestV1(
        UUID programId,
        String evaluatorCode,
        UUID waveId,
        UUID sourceItemId,
        UUID intentEventId,
        PushGoldenSourceIntentFidelity.Verdict verdict,
        String observedContentSha256,
        String evidenceHash,
        long waveRevision
    ) implements StrictJsonInput {
        @Override
        public String toString() {
            return "SourceIntentFidelityObservationRequestV1[REDACTED]";
        }

        PushGoldenSourceIntentFidelityCommandService.RecordObservationCommand
            toCommand() {
            return new PushGoldenSourceIntentFidelityCommandService
                .RecordObservationCommand(
                    programId,
                    evaluatorCode,
                    waveId,
                    sourceItemId,
                    intentEventId,
                    verdict,
                    observedContentSha256,
                    evidenceHash,
                    waveRevision
                );
        }
    }

    public record ObservationReceiptV1(
        UUID observationId,
        UUID projectId,
        UUID goldenDatasetId,
        UUID waveId,
        UUID sourceItemId,
        String verdict,
        String reviewerRole,
        long datasetRevision,
        long waveRevision
    ) {
        static ObservationReceiptV1 from(
            PushGoldenSourceIntentFidelityCommandService.ObservationReceipt value
        ) {
            return new ObservationReceiptV1(
                value.observationId(),
                value.projectId(),
                value.goldenDatasetId(),
                value.waveId(),
                value.sourceItemId(),
                value.verdict().name(),
                value.reviewerRole().name(),
                value.datasetRevision(),
                value.waveRevision()
            );
        }
    }

    @PostMapping(
        path = "/observations",
        consumes = MediaType.APPLICATION_JSON_VALUE,
        produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<ResponseEntity<ObservationReceiptV1>> record(
        @PathVariable UUID projectId,
        @PathVariable UUID goldenDatasetId,
        @RequestHeader(value = "If-Match", required = false) String ifMatch,
        @RequestBody RecordObservationRequestV1 request
    ) {
        return commands.record(
                projectId,
                goldenDatasetId,
                ifMatch,
                request == null ? null : request.toCommand()
            )
            .map(receipt -> ResponseEntity.status(201)
                .cacheControl(CacheControl.noStore())
                .eTag(Long.toString(receipt.datasetRevision()))
                .body(ObservationReceiptV1.from(receipt)));
    }
}
