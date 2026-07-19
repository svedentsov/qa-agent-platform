package com.svedentsov.qa.orchestration.runtime.source.ingestion.backfill;

import com.svedentsov.qa.orchestration.runtime.source.SourceFailureCode;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.UUID;

public interface LegacySourceBackfillPersistence {

    Flux<LegacyFileRecord> findFilesAfter(UUID afterExclusive);

    Flux<LegacyKnowledgePageRecord> findLinkedPages(UUID fileId);

    Mono<LegacyFileBackfillOutcome> migrateVerifiedRaw(
            LegacyFileRecord file,
            LegacyRawArtifact rawArtifact,
            List<LegacyKnowledgePageRecord> linkedPages,
            UUID backfillRunId
    );

    Mono<LegacyFileBackfillOutcome> quarantine(
            LegacyFileRecord file,
            List<LegacyKnowledgePageRecord> linkedPages,
            UUID backfillRunId,
            SourceFailureCode failureCode,
            String failureMessage
    );

    Mono<LegacyFileBackfillOutcome> markFailed(
            LegacyFileRecord file,
            List<LegacyKnowledgePageRecord> linkedPages,
            UUID backfillRunId,
            String failureMessage
    );
}
