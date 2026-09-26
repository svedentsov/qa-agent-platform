package com.svedentsov.qa.pushquality.application.port.evaluation;

import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.RunStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.SourceState;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.UUID;

/** Persistence boundary for metadata editable on an uploaded audit draft. */
public interface PushEvaluationMetadataPort {

    Mono<DraftState> findDraft(UUID runId);

    Mono<Boolean> updateMetadata(UpdateMetadata update);

    record DraftState(
        UUID runId,
        UUID projectId,
        String ownerId,
        RunStatus status,
        Instant startedAt,
        long version,
        SourceState sourceState,
        Instant retentionDeadline,
        Instant observedAt
    ) {
    }

    record UpdateMetadata(
        UUID runId,
        UUID projectId,
        String ownerId,
        long expectedVersion,
        String auditName,
        String auditDescription
    ) {
    }
}
