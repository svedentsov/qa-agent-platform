package com.svedentsov.qa.pushquality.evaluatorquality.application;

import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.UUID;

/** Canonical, metadata-only audit boundary for refused fidelity commands. */
public interface PushGoldenSourceIntentFidelityAuditPort {

    Mono<Void> refused(Refusal refusal);

    record Refusal(
        UUID projectId,
        UUID goldenDatasetId,
        UUID waveId,
        UUID sourceItemId,
        UUID commandId,
        String reasonCode,
        Instant occurredAt
    ) {
    }
}
