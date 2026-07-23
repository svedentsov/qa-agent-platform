package com.svedentsov.qa.orchestration.runtime.source;

import com.svedentsov.qa.orchestration.determinism.OrchestrationTimeSource;
import com.svedentsov.qa.shared.security.RequestIdentity;
import lombok.RequiredArgsConstructor;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Objects;
import java.util.UUID;

/** Retires Source Registry lineage without deleting its durable origin tombstone. */
@Service
@RequiredArgsConstructor
public class SourceFileRetirementService {

    private final DatabaseClient databaseClient;
    private final OrchestrationTimeSource timeSource;

    @Transactional
    public Mono<Void> retire(UUID fileId, RequestIdentity identity) {
        return retireOrigin(SourceOriginType.FILE_METADATA, fileId, identity);
    }

    @Transactional
    public Mono<Void> retireKnowledgePage(UUID pageId, RequestIdentity identity) {
        return retireOrigin(SourceOriginType.KNOWLEDGE_PAGE, pageId, identity);
    }

    private Mono<Void> retireOrigin(SourceOriginType originType, UUID originId, RequestIdentity identity) {
        Objects.requireNonNull(originType, "originType");
        Objects.requireNonNull(originId, "originId");
        if (identity == null || !identity.trustedForWorkflow()) {
            return Mono.error(new SourceResolutionException(
                    SourceFailureCode.SOURCE_FORBIDDEN,
                    null
            ));
        }

        return lockOriginSource(originType, originId)
                .flatMap(target -> owns(target.ownerId(), identity)
                        ? retire(target.sourceId(), timeSource.now())
                        : Mono.error(new SourceResolutionException(
                                SourceFailureCode.SOURCE_FORBIDDEN,
                                target.sourceId()
                        )))
                // Files created before Source Registry rollout have no mapping and remain
                // deletable. A registered source, however, must be retired atomically.
                .then();
    }

    private Mono<OriginSourceTarget> lockOriginSource(SourceOriginType originType, UUID originId) {
        return databaseClient.sql("""
                        SELECT source.source_id, source.owner_id
                        FROM agent_source_legacy_origins origin
                        JOIN agent_sources source ON source.source_id = origin.source_id
                        WHERE origin.origin_type = :originType
                          AND origin.origin_id = :originId
                        FOR UPDATE OF source
                        """)
                .bind("originType", originType.name())
                .bind("originId", originId)
                .map((row, metadata) -> new OriginSourceTarget(
                        row.get("source_id", UUID.class),
                        row.get("owner_id", String.class)
                ))
                .one();
    }

    private Mono<Void> retire(UUID sourceId, Instant now) {
        return deadLetterOpenIngestion(sourceId, now)
                .then(retireVersions(sourceId, now))
                .then(retireSource(sourceId, now))
                .then();
    }

    private Mono<Long> deadLetterOpenIngestion(UUID sourceId, Instant now) {
        return databaseClient.sql("""
                        UPDATE agent_source_ingestion_outbox
                        SET status = 'DEAD_LETTER',
                            claimed_by = NULL,
                            claim_token = NULL,
                            claimed_at = NULL,
                            lease_expires_at = NULL,
                            last_error_code = 'SOURCE_GONE',
                            last_error_message = 'Source deleted by its owner.',
                            updated_at = GREATEST(updated_at, :now),
                            completed_at = NULL,
                            dead_lettered_at = GREATEST(created_at, updated_at, :now),
                            optimistic_version = optimistic_version + 1
                        WHERE source_id = :sourceId
                          AND status NOT IN ('COMPLETED', 'DEAD_LETTER')
                        """)
                .bind("sourceId", sourceId)
                .bind("now", OffsetDateTime.ofInstant(now, java.time.ZoneOffset.UTC))
                .fetch()
                .rowsUpdated();
    }

    private Mono<Long> retireVersions(UUID sourceId, Instant now) {
        return databaseClient.sql("""
                        UPDATE agent_source_versions
                        SET status = 'DELETED',
                            failure_code = NULL,
                            failure_message = NULL,
                            updated_at = GREATEST(updated_at, :now),
                            deleted_at = GREATEST(created_at, updated_at, :now)
                        WHERE source_id = :sourceId
                          AND status <> 'DELETED'
                        """)
                .bind("sourceId", sourceId)
                .bind("now", OffsetDateTime.ofInstant(now, java.time.ZoneOffset.UTC))
                .fetch()
                .rowsUpdated();
    }

    private Mono<Long> retireSource(UUID sourceId, Instant now) {
        return databaseClient.sql("""
                        UPDATE agent_sources
                        SET updated_at = GREATEST(updated_at, :now),
                            deleted_at = GREATEST(created_at, updated_at, :now)
                        WHERE source_id = :sourceId
                          AND deleted_at IS NULL
                        """)
                .bind("sourceId", sourceId)
                .bind("now", OffsetDateTime.ofInstant(now, java.time.ZoneOffset.UTC))
                .fetch()
                .rowsUpdated();
    }

    private boolean owns(String ownerId, RequestIdentity identity) {
        return samePrincipal(ownerId, identity.userId())
                || samePrincipal(ownerId, identity.username());
    }

    private boolean samePrincipal(String expected, String actual) {
        return expected != null && actual != null && expected.equals(actual.trim());
    }

    private record OriginSourceTarget(UUID sourceId, String ownerId) {
        private OriginSourceTarget {
            Objects.requireNonNull(sourceId, "sourceId");
            if (ownerId == null || ownerId.isBlank()) {
                throw new IllegalArgumentException("ownerId is required");
            }
            ownerId = ownerId.trim();
        }
    }
}
