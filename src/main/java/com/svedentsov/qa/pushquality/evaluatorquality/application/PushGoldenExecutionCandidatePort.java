package com.svedentsov.qa.pushquality.evaluatorquality.application;

import com.svedentsov.qa.pushquality.application.PushEvaluatorAttemptExchangeBindingPort.Selection;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import reactor.core.publisher.Mono;

/** Metadata persistence only; caller authorizes source/target and owns PostgreSQL artifact lifecycle. */
public interface PushGoldenExecutionCandidatePort {
    /** Internal selection only, not a blind-review DTO. Start must revalidate transactionally. */
    record ReviewSource(UUID id, String inputHash, String artifactHash, String artifactLocator, Instant expiresAt) { }

    /** Internal materialization projection. Never expose this oracle to blind reviewers. */
    record AdjudicatedSource(UUID candidateId, UUID unitId, int ordinal, String evaluatorCode,
        String finalLabel, UUID oracleId, String artifactHash, String artifactLocator, Instant expiresAt) { }

    reactor.core.publisher.Flux<AdjudicatedSource> adjudicatedSources(UUID projectId, UUID datasetId, UUID waveId);

    reactor.core.publisher.Flux<ReviewSource> reviewSources(UUID projectId, UUID datasetId,
            String evaluatorCode, java.util.List<UUID> candidateIds);
    /** Curator-only metadata; caller authorizes before reading. Cursor order is UUID, not chronology. */
    reactor.core.publisher.Flux<Intake> intakes(UUID projectId,UUID datasetId,UUID candidateId,UUID afterId,int limit);
    enum ContentRepresentation { ORIGINAL_V2 }
    record Intake(UUID id,UUID candidateId,UUID datasetId,Selection source,String sourceHash,
                  String contentHash,String preparationFingerprint,String actorId,Instant createdAt,
                  ContentRepresentation contentRepresentation) { }

    Mono<Receipt> createOrFind(Command command);

    /** Confirmation-aware write; revision is checked while holding the target row lock. */
    Mono<Receipt> createOrFindAtRevision(Command command, long expectedDatasetRevision);

    record Command(UUID id, UUID datasetId, Selection source, String sourceHash, String contentHash,
                   String preparationFingerprint, String artifactHash, String artifactLocator,
                   String actorId, Instant createdAt, Instant expiresAt) {
        public Command {
            Objects.requireNonNull(id); Objects.requireNonNull(datasetId); Objects.requireNonNull(source);
            Objects.requireNonNull(createdAt); Objects.requireNonNull(expiresAt);
            for(var hash:new String[]{sourceHash,contentHash,preparationFingerprint,artifactHash}) {
                if(hash==null || !hash.matches("[a-f0-9]{64}")) throw new IllegalArgumentException("Candidate digest invalid");
            }
            var locator="pushquality://projects/"+source.projectId()+"/golden-datasets/"+datasetId+"/execution-candidates/"+id;
            if(!locator.equals(artifactLocator) || source.evaluatorCode().length()>120
                || actorId==null || actorId.isBlank() || actorId.length()>255 || !expiresAt.isAfter(createdAt)) {
                throw new IllegalArgumentException("Candidate metadata invalid");
            }
        }
    }
    record Receipt(UUID id, UUID projectId, UUID datasetId, String status, long revision, boolean existing) { }
}
