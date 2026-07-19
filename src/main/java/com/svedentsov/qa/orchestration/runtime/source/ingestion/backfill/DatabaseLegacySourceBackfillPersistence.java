package com.svedentsov.qa.orchestration.runtime.source.ingestion.backfill;

import com.svedentsov.qa.orchestration.determinism.OrchestrationIdSource;
import com.svedentsov.qa.orchestration.determinism.OrchestrationTimeSource;
import com.svedentsov.qa.orchestration.determinism.SystemOrchestrationIdSource;
import com.svedentsov.qa.orchestration.determinism.SystemOrchestrationTimeSource;
import com.svedentsov.qa.orchestration.runtime.source.SourceAccessScope;
import com.svedentsov.qa.orchestration.runtime.source.SourceFailureCode;
import com.svedentsov.qa.orchestration.runtime.source.SourceLifecycleStatus;
import com.svedentsov.qa.orchestration.runtime.source.ingestion.FileSourceIdentity;
import io.r2dbc.spi.Row;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.text.Normalizer;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;

@Repository
public class DatabaseLegacySourceBackfillPersistence implements LegacySourceBackfillPersistence {

    private static final Pattern WHITESPACE = Pattern.compile("[\\s\\p{Z}]+");

    private final DatabaseClient databaseClient;
    private final LegacyAttachmentBindingReconciler attachmentBindingReconciler;
    private final OrchestrationTimeSource timeSource;
    private final OrchestrationIdSource idSource;

    public DatabaseLegacySourceBackfillPersistence(DatabaseClient databaseClient) {
        this(databaseClient, null, new SystemOrchestrationTimeSource(), new SystemOrchestrationIdSource());
    }

    DatabaseLegacySourceBackfillPersistence(
            DatabaseClient databaseClient,
            LegacyAttachmentBindingReconciler attachmentBindingReconciler
    ) {
        this(databaseClient, attachmentBindingReconciler,
                new SystemOrchestrationTimeSource(), new SystemOrchestrationIdSource());
    }

    @Autowired
    DatabaseLegacySourceBackfillPersistence(
            DatabaseClient databaseClient,
            LegacyAttachmentBindingReconciler attachmentBindingReconciler,
            OrchestrationTimeSource timeSource,
            OrchestrationIdSource idSource
    ) {
        this.databaseClient = Objects.requireNonNull(databaseClient, "databaseClient");
        this.attachmentBindingReconciler = attachmentBindingReconciler;
        this.timeSource = Objects.requireNonNull(timeSource, "timeSource");
        this.idSource = Objects.requireNonNull(idSource, "idSource");
    }

    @Override
    public Flux<LegacyFileRecord> findFilesAfter(UUID afterExclusive) {
        String sql = afterExclusive == null
                ? """
                  SELECT id, user_name, file_name, file_path, mime_type, file_size,
                         created_at, updated_at, project_id, space_id
                  FROM file_metadata
                  ORDER BY id
                  """
                : """
                  SELECT id, user_name, file_name, file_path, mime_type, file_size,
                         created_at, updated_at, project_id, space_id
                  FROM file_metadata
                  WHERE id > :afterId
                  ORDER BY id
                  """;
        DatabaseClient.GenericExecuteSpec spec = databaseClient.sql(sql);
        if (afterExclusive != null) {
            spec = spec.bind("afterId", afterExclusive);
        }
        return spec.map((row, metadata) -> mapFile(row)).all();
    }

    @Override
    public Flux<LegacyKnowledgePageRecord> findLinkedPages(UUID fileId) {
        Objects.requireNonNull(fileId, "fileId");
        return databaseClient.sql("""
                        SELECT id, source_file_id, updated_at
                        FROM knowledge_pages
                        WHERE source_file_id = :fileId
                        ORDER BY id
                        """)
                .bind("fileId", fileId)
                .map((row, metadata) -> new LegacyKnowledgePageRecord(
                        row.get("id", UUID.class),
                        row.get("source_file_id", UUID.class),
                        instant(row, "updated_at")
                ))
                .all();
    }

    @Override
    @Transactional
    public Mono<LegacyFileBackfillOutcome> migrateVerifiedRaw(
            LegacyFileRecord file,
            LegacyRawArtifact rawArtifact,
            List<LegacyKnowledgePageRecord> linkedPages,
            UUID backfillRunId
    ) {
        LegacyFileRecord legacyFile = Objects.requireNonNull(file, "file");
        LegacyRawArtifact raw = Objects.requireNonNull(rawArtifact, "rawArtifact");
        List<LegacyKnowledgePageRecord> pages = List.copyOf(
                Objects.requireNonNull(linkedPages, "linkedPages")
        );
        UUID runId = Objects.requireNonNull(backfillRunId, "backfillRunId");
        Instant now = timeSource.now();

        return ensureCanonicalOrigin(legacyFile, runId, now)
                .flatMap(origin -> {
                    boolean unchangedActiveVersion = origin.state() == LegacyOriginState.MIGRATED
                            && isActiveVersion(origin.versionStatus())
                            && (origin.versionStatus() != SourceLifecycleStatus.READY
                                || origin.indexingCompleted())
                            && origin.lastVersionId() != null
                            && raw.sha256().equals(origin.lastObservedContentHash());
                    Mono<VersionResolution> version = unchangedActiveVersion
                            ? repairUnchanged(origin, legacyFile, runId, now)
                            : createNextVersion(origin, legacyFile, raw, runId, now);
                    return version.flatMap(resolution -> reconcilePages(
                                    legacyFile,
                                    pages,
                                    origin.sourceId(),
                                    resolution.versionId(),
                                    runId,
                                    now
                            )
                            .flatMap(reconciledPages -> reconcileAttachmentBindings(
                                            legacyFile,
                                            origin.sourceId(),
                                            resolution.versionId(),
                                            now
                                    )
                                    .flatMap(reconciledBindings -> (resolution.requiresIngestion()
                                            ? enqueueLegacyExtraction(
                                                    legacyFile,
                                                    pages,
                                                    origin.sourceId(),
                                                    resolution.versionId(),
                                                    now
                                            )
                                            : Mono.empty())
                                    .thenReturn(new LegacyFileBackfillOutcome(
                                            legacyFile.fileId(),
                                            origin.sourceId(),
                                            resolution.versionId(),
                                            resolution.created(),
                                            reconciledPages,
                                            reconciledBindings,
                                            false,
                                            false,
                                            null
                                    )))));
                });
    }

    private Mono<Integer> reconcileAttachmentBindings(
            LegacyFileRecord file,
            UUID sourceId,
            UUID versionId,
            Instant now
    ) {
        return attachmentBindingReconciler == null
                ? Mono.just(0)
                : attachmentBindingReconciler.reconcile(file, sourceId, versionId, now);
    }

    @Override
    @Transactional
    public Mono<LegacyFileBackfillOutcome> quarantine(
            LegacyFileRecord file,
            List<LegacyKnowledgePageRecord> linkedPages,
            UUID backfillRunId,
            SourceFailureCode failureCode,
            String failureMessage
    ) {
        SourceFailureCode code = Objects.requireNonNull(failureCode, "failureCode");
        if (code != SourceFailureCode.SOURCE_GONE
                && code != SourceFailureCode.SOURCE_FORBIDDEN
                && code != SourceFailureCode.PAYLOAD_TOO_LARGE) {
            return Mono.error(new IllegalArgumentException(
                    "legacy raw quarantine requires SOURCE_GONE, SOURCE_FORBIDDEN or PAYLOAD_TOO_LARGE"
            ));
        }
        return recordUnavailableOrigin(
                file,
                linkedPages,
                backfillRunId,
                LegacyOriginState.QUARANTINED,
                code,
                failureMessage,
                true
        );
    }

    @Override
    @Transactional
    public Mono<LegacyFileBackfillOutcome> markFailed(
            LegacyFileRecord file,
            List<LegacyKnowledgePageRecord> linkedPages,
            UUID backfillRunId,
            String failureMessage
    ) {
        return recordUnavailableOrigin(
                file,
                linkedPages,
                backfillRunId,
                LegacyOriginState.FAILED,
                SourceFailureCode.EXTRACTION_FAILED,
                failureMessage,
                false
        );
    }

    public static UUID deterministicSourceId(UUID fileId) {
        return FileSourceIdentity.forFileMetadata(fileId);
    }

    private Mono<LegacyFileBackfillOutcome> recordUnavailableOrigin(
            LegacyFileRecord file,
            List<LegacyKnowledgePageRecord> linkedPages,
            UUID backfillRunId,
            LegacyOriginState state,
            SourceFailureCode failureCode,
            String failureMessage,
            boolean quarantined
    ) {
        LegacyFileRecord legacyFile = Objects.requireNonNull(file, "file");
        List<LegacyKnowledgePageRecord> pages = List.copyOf(
                Objects.requireNonNull(linkedPages, "linkedPages")
        );
        UUID runId = Objects.requireNonNull(backfillRunId, "backfillRunId");
        Instant now = timeSource.now();
        String safeMessage = safeFailureMessage(failureCode, failureMessage);

        return ensureCanonicalOrigin(legacyFile, runId, now)
                .flatMap(origin -> disableCurrentVersion(
                                origin,
                                failureCode,
                                safeMessage,
                                now
                        )
                        .then(updateUnavailableOrigin(
                                legacyFile,
                                origin,
                                state,
                                failureCode,
                                safeMessage,
                                runId,
                                now
                        ))
                        .then(reconcilePages(
                                legacyFile,
                                pages,
                                origin.sourceId(),
                                origin.lastVersionId(),
                                runId,
                                now
                        ))
                        .map(reconciled -> new LegacyFileBackfillOutcome(
                                legacyFile.fileId(),
                                origin.sourceId(),
                                origin.lastVersionId(),
                                false,
                                reconciled,
                                quarantined,
                                !quarantined,
                                failureCode
                        )));
    }

    private Mono<LegacyOriginSnapshot> ensureCanonicalOrigin(
            LegacyFileRecord file,
            UUID runId,
            Instant now
    ) {
        UUID deterministicId = deterministicSourceId(file.fileId());
        SourceAccessScope scope = scope(file);
        String normalizedName = normalizeName(file.fileName());
        DatabaseClient.GenericExecuteSpec sourceSpec = databaseClient.sql("""
                        INSERT INTO agent_sources (
                            source_id, owner_id, project_id, space_id, access_scope,
                            display_name, normalized_name, aliases, created_at, updated_at
                        ) VALUES (
                            :sourceId, :ownerId, :projectId, :spaceId, :accessScope,
                            :displayName, :normalizedName, '[]'::jsonb, :createdAt, :now
                        )
                        ON CONFLICT (source_id) DO UPDATE
                        SET owner_id = EXCLUDED.owner_id,
                            project_id = EXCLUDED.project_id,
                            space_id = EXCLUDED.space_id,
                            access_scope = EXCLUDED.access_scope,
                            display_name = EXCLUDED.display_name,
                            normalized_name = EXCLUDED.normalized_name,
                            updated_at = EXCLUDED.updated_at
                        """)
                .bind("sourceId", deterministicId)
                .bind("ownerId", file.ownerId())
                .bind("accessScope", scope.name())
                .bind("displayName", file.fileName())
                .bind("normalizedName", normalizedName)
                .bind("createdAt", file.createdAt())
                .bind("now", now);
        sourceSpec = bindNullable(sourceSpec, "projectId", file.projectId(), UUID.class);
        sourceSpec = bindNullable(sourceSpec, "spaceId", file.spaceId(), UUID.class);

        Mono<Long> upsertSource = sourceSpec.fetch().rowsUpdated();
        Mono<Long> ensureOrigin = databaseClient.sql("""
                        INSERT INTO agent_source_legacy_origins (
                            origin_type, origin_id, source_id,
                            canonical_origin_type, canonical_origin_id,
                            relation_type, state, legacy_updated_at,
                            first_backfill_run_id, last_backfill_run_id,
                            created_at, updated_at
                        ) VALUES (
                            'FILE_METADATA', :fileId, :sourceId,
                            'FILE_METADATA', :fileId,
                            'CANONICAL', 'DISCOVERED', :legacyUpdatedAt,
                            :runId, :runId, :now, :now
                        )
                        ON CONFLICT (origin_type, origin_id) DO NOTHING
                        """)
                .bind("fileId", file.fileId())
                .bind("sourceId", deterministicId)
                .bind("legacyUpdatedAt", file.updatedAt())
                .bind("runId", runId)
                .bind("now", now)
                .fetch()
                .rowsUpdated();

        return upsertSource
                .then(ensureOrigin)
                .then(lockCanonicalOrigin(file.fileId()));
    }

    private Mono<LegacyOriginSnapshot> lockCanonicalOrigin(UUID fileId) {
        return databaseClient.sql("""
                        SELECT origin.source_id,
                               origin.state,
                               origin.last_observed_content_hash,
                               origin.last_version_id,
                               version.status AS version_status,
                               origin.failure_code,
                               EXISTS (
                                   SELECT 1
                                   FROM agent_source_ingestion_outbox indexing_event
                                   WHERE indexing_event.source_id = origin.source_id
                                     AND indexing_event.version_id = origin.last_version_id
                                     AND indexing_event.stage = 'INDEXING'
                                     AND indexing_event.status = 'COMPLETED'
                               ) AS indexing_completed
                        FROM agent_source_legacy_origins origin
                        LEFT JOIN agent_source_versions version
                          ON version.source_id = origin.source_id
                         AND version.version_id = origin.last_version_id
                        WHERE origin.origin_type = 'FILE_METADATA'
                          AND origin.origin_id = :fileId
                        FOR UPDATE OF origin
                        """)
                .bind("fileId", fileId)
                .map((row, metadata) -> new LegacyOriginSnapshot(
                        row.get("source_id", UUID.class),
                        LegacyOriginState.valueOf(row.get("state", String.class)),
                        row.get("last_observed_content_hash", String.class),
                        row.get("last_version_id", UUID.class),
                        enumValue(SourceLifecycleStatus.class, row.get("version_status", String.class)),
                        enumValue(SourceFailureCode.class, row.get("failure_code", String.class)),
                        Boolean.TRUE.equals(row.get("indexing_completed", Boolean.class))
                ))
                .one()
                .switchIfEmpty(Mono.error(new IllegalStateException(
                        "Could not lock legacy file origin " + fileId
                )));
    }

    private Mono<VersionResolution> repairUnchanged(
            LegacyOriginSnapshot origin,
            LegacyFileRecord file,
            UUID runId,
            Instant now
    ) {
        return pointSourceAtVersion(origin.sourceId(), origin.lastVersionId(), now)
                .then(databaseClient.sql("""
                                UPDATE agent_source_legacy_origins
                                SET state = 'MIGRATED',
                                    failure_code = NULL,
                                    failure_message = NULL,
                                    legacy_updated_at = :legacyUpdatedAt,
                                    last_backfill_run_id = :runId,
                                    updated_at = :now
                                WHERE origin_type = 'FILE_METADATA'
                                  AND origin_id = :fileId
                                """)
                        .bind("legacyUpdatedAt", file.updatedAt())
                        .bind("runId", runId)
                        .bind("now", now)
                        .bind("fileId", file.fileId())
                        .fetch()
                        .rowsUpdated())
                .thenReturn(new VersionResolution(
                        origin.lastVersionId(),
                        false,
                        origin.versionStatus() != SourceLifecycleStatus.READY
                ));
    }

    private Mono<VersionResolution> createNextVersion(
            LegacyOriginSnapshot origin,
            LegacyFileRecord file,
            LegacyRawArtifact raw,
            UUID runId,
            Instant now
    ) {
        return nextVersionNumber(origin.sourceId())
                .flatMap(versionNumber -> {
                    UUID versionId = idSource.next("legacy-source-version");
                    return insertUploadedVersion(
                                    origin.sourceId(),
                                    versionId,
                                    versionNumber,
                                    file,
                                    raw,
                                    now
                            )
                            .then(pointSourceAtVersion(origin.sourceId(), versionId, now))
                            .then(updateMigratedOrigin(
                                    file,
                                    origin.sourceId(),
                                    versionId,
                                    raw.sha256(),
                                    runId,
                                    now
                            ))
                            .then(insertLineage(
                                    file,
                                    raw,
                                    origin.sourceId(),
                                    versionId,
                                    origin.lastVersionId(),
                                    versionNumber,
                                    runId,
                                    now
                            ))
                            .thenReturn(new VersionResolution(versionId, true, true));
                });
    }

    private Mono<Long> nextVersionNumber(UUID sourceId) {
        return databaseClient.sql("""
                        SELECT COALESCE(MAX(version_number), 0) + 1 AS next_version
                        FROM agent_source_versions
                        WHERE source_id = :sourceId
                        """)
                .bind("sourceId", sourceId)
                .map((row, metadata) -> row.get("next_version", Long.class))
                .one();
    }

    private Mono<Long> insertUploadedVersion(
            UUID sourceId,
            UUID versionId,
            long versionNumber,
            LegacyFileRecord file,
            LegacyRawArtifact raw,
            Instant now
    ) {
        return databaseClient.sql("""
                        INSERT INTO agent_source_versions (
                            version_id, source_id, version_number,
                            content_hash, content_hash_algorithm, storage_uri,
                            mime_type, content_size_bytes, status,
                            created_at, updated_at
                        ) VALUES (
                            :versionId, :sourceId, :versionNumber,
                            :contentHash, 'SHA-256', :storageUri,
                            :mimeType, :contentSize, 'UPLOADED',
                            :now, :now
                        )
                        """)
                .bind("versionId", versionId)
                .bind("sourceId", sourceId)
                .bind("versionNumber", versionNumber)
                .bind("contentHash", raw.sha256())
                .bind("storageUri", raw.storageUri())
                .bind("mimeType", file.mimeType())
                .bind("contentSize", raw.byteSize())
                .bind("now", now)
                .fetch()
                .rowsUpdated();
    }

    private Mono<Void> enqueueLegacyExtraction(
            LegacyFileRecord file,
            List<LegacyKnowledgePageRecord> linkedPages,
            UUID sourceId,
            UUID versionId,
            Instant now
    ) {
        UUID pageId = linkedPages.isEmpty() ? null : linkedPages.getFirst().pageId();
        DatabaseClient.GenericExecuteSpec spec = databaseClient.sql("""
                        INSERT INTO agent_source_ingestion_outbox (
                            event_id, source_id, version_id, stage, status,
                            idempotency_key, payload, available_at, max_attempts,
                            created_at, updated_at
                        )
                        SELECT
                            :eventId, version.source_id, version.version_id,
                            'EXTRACTION', 'PENDING',
                            :idempotencyKey,
                            jsonb_build_object(
                                'schemaVersion', 1,
                                'sourceId', version.source_id::text,
                                'versionId', version.version_id::text,
                                'contentHash', version.content_hash,
                                'fileId', CAST(:fileId AS text),
                                'knowledgePageId', CAST(:pageId AS text),
                                'mimeType', version.mime_type,
                                'contentSizeBytes', version.content_size_bytes,
                                'storageUri', version.storage_uri
                            ),
                            :now, 5, :now, :now
                        FROM agent_source_versions version
                        WHERE version.source_id = :sourceId
                          AND version.version_id = :versionId
                          AND NOT EXISTS (
                              SELECT 1
                              FROM agent_source_ingestion_outbox existing
                              WHERE existing.version_id = version.version_id
                                AND existing.stage = 'EXTRACTION'
                          )
                        ON CONFLICT (version_id, stage) DO NOTHING
                        """)
                .bind("eventId", idSource.next("legacy-source-ingestion-event"))
                .bind("sourceId", sourceId)
                .bind("versionId", versionId)
                .bind("idempotencyKey", "source-version/" + versionId + "/extraction")
                .bind("fileId", file.fileId())
                .bind("now", now);
        spec = bindNullable(spec, "pageId", pageId, UUID.class);
        return spec.then();
    }

    private Mono<Long> pointSourceAtVersion(UUID sourceId, UUID versionId, Instant now) {
        return databaseClient.sql("""
                        UPDATE agent_sources
                        SET current_version_id = :versionId,
                            updated_at = :now
                        WHERE source_id = :sourceId
                          AND deleted_at IS NULL
                        """)
                .bind("versionId", versionId)
                .bind("now", now)
                .bind("sourceId", sourceId)
                .fetch()
                .rowsUpdated();
    }

    private Mono<Long> updateMigratedOrigin(
            LegacyFileRecord file,
            UUID sourceId,
            UUID versionId,
            String contentHash,
            UUID runId,
            Instant now
    ) {
        return databaseClient.sql("""
                        UPDATE agent_source_legacy_origins
                        SET source_id = :sourceId,
                            state = 'MIGRATED',
                            last_observed_content_hash = :contentHash,
                            last_version_id = :versionId,
                            failure_code = NULL,
                            failure_message = NULL,
                            legacy_updated_at = :legacyUpdatedAt,
                            last_backfill_run_id = :runId,
                            updated_at = :now
                        WHERE origin_type = 'FILE_METADATA'
                          AND origin_id = :fileId
                        """)
                .bind("sourceId", sourceId)
                .bind("contentHash", contentHash)
                .bind("versionId", versionId)
                .bind("legacyUpdatedAt", file.updatedAt())
                .bind("runId", runId)
                .bind("now", now)
                .bind("fileId", file.fileId())
                .fetch()
                .rowsUpdated();
    }

    private Mono<Long> insertLineage(
            LegacyFileRecord file,
            LegacyRawArtifact raw,
            UUID sourceId,
            UUID versionId,
            UUID previousVersionId,
            long versionNumber,
            UUID runId,
            Instant now
    ) {
        DatabaseClient.GenericExecuteSpec spec = databaseClient.sql("""
                        INSERT INTO agent_source_legacy_version_lineage (
                            lineage_id, origin_type, origin_id, source_id,
                            version_id, previous_version_id, version_number,
                            content_hash, storage_uri, raw_size_bytes,
                            legacy_updated_at, backfill_run_id, observed_at
                        ) VALUES (
                            :lineageId, 'FILE_METADATA', :fileId, :sourceId,
                            :versionId, :previousVersionId, :versionNumber,
                            :contentHash, :storageUri, :rawSize,
                            :legacyUpdatedAt, :runId, :now
                        )
                        """)
                .bind("lineageId", idSource.next("legacy-source-lineage"))
                .bind("fileId", file.fileId())
                .bind("sourceId", sourceId)
                .bind("versionId", versionId)
                .bind("versionNumber", versionNumber)
                .bind("contentHash", raw.sha256())
                .bind("storageUri", raw.storageUri())
                .bind("rawSize", raw.byteSize())
                .bind("legacyUpdatedAt", file.updatedAt())
                .bind("runId", runId)
                .bind("now", now);
        spec = bindNullable(spec, "previousVersionId", previousVersionId, UUID.class);
        return spec.fetch().rowsUpdated();
    }

    private Mono<Long> updateUnavailableOrigin(
            LegacyFileRecord file,
            LegacyOriginSnapshot origin,
            LegacyOriginState state,
            SourceFailureCode failureCode,
            String failureMessage,
            UUID runId,
            Instant now
    ) {
        DatabaseClient.GenericExecuteSpec spec = databaseClient.sql("""
                        UPDATE agent_source_legacy_origins
                        SET state = :state,
                            failure_code = :failureCode,
                            failure_message = :failureMessage,
                            legacy_updated_at = :legacyUpdatedAt,
                            last_backfill_run_id = :runId,
                            updated_at = :now
                        WHERE origin_type = 'FILE_METADATA'
                          AND origin_id = :fileId
                          AND source_id = :sourceId
                        """)
                .bind("state", state.name())
                .bind("failureCode", failureCode.name())
                .bind("legacyUpdatedAt", file.updatedAt())
                .bind("runId", runId)
                .bind("now", now)
                .bind("fileId", file.fileId())
                .bind("sourceId", origin.sourceId());
        spec = bindNullable(spec, "failureMessage", failureMessage, String.class);
        return spec.fetch().rowsUpdated();
    }

    private Mono<Long> disableCurrentVersion(
            LegacyOriginSnapshot origin,
            SourceFailureCode failureCode,
            String failureMessage,
            Instant now
    ) {
        if (origin.lastVersionId() == null) {
            return Mono.just(0L);
        }
        DatabaseClient.GenericExecuteSpec spec = databaseClient.sql("""
                        UPDATE agent_source_versions
                        SET status = 'QUARANTINED',
                            failure_code = :failureCode,
                            failure_message = :failureMessage,
                            updated_at = :now
                        WHERE source_id = :sourceId
                          AND version_id = :versionId
                          AND status IN ('UPLOADED', 'EXTRACTING', 'INDEXING', 'READY')
                        """)
                .bind("failureCode", failureCode.name())
                .bind("now", now)
                .bind("sourceId", origin.sourceId())
                .bind("versionId", origin.lastVersionId());
        spec = bindNullable(spec, "failureMessage", failureMessage, String.class);
        return spec.fetch().rowsUpdated();
    }

    private Mono<Integer> reconcilePages(
            LegacyFileRecord file,
            List<LegacyKnowledgePageRecord> pages,
            UUID sourceId,
            UUID versionId,
            UUID runId,
            Instant now
    ) {
        return Flux.fromIterable(pages)
                .concatMap(page -> upsertPageOrigin(file, page, sourceId, versionId, runId, now))
                .count()
                .map(Math::toIntExact);
    }

    private Mono<Long> upsertPageOrigin(
            LegacyFileRecord file,
            LegacyKnowledgePageRecord page,
            UUID sourceId,
            UUID versionId,
            UUID runId,
            Instant now
    ) {
        DatabaseClient.GenericExecuteSpec spec = databaseClient.sql("""
                        INSERT INTO agent_source_legacy_origins (
                            origin_type, origin_id, source_id,
                            canonical_origin_type, canonical_origin_id,
                            relation_type, state, last_version_id,
                            legacy_updated_at, first_backfill_run_id,
                            last_backfill_run_id, created_at, updated_at
                        ) VALUES (
                            'KNOWLEDGE_PAGE', :pageId, :sourceId,
                            'FILE_METADATA', :fileId,
                            'DERIVED', 'RECONCILED', :versionId,
                            :legacyUpdatedAt, :runId,
                            :runId, :now, :now
                        )
                        ON CONFLICT (origin_type, origin_id) DO UPDATE
                        SET source_id = EXCLUDED.source_id,
                            canonical_origin_type = EXCLUDED.canonical_origin_type,
                            canonical_origin_id = EXCLUDED.canonical_origin_id,
                            relation_type = 'DERIVED',
                            state = 'RECONCILED',
                            last_observed_content_hash = NULL,
                            last_version_id = EXCLUDED.last_version_id,
                            failure_code = NULL,
                            failure_message = NULL,
                            legacy_updated_at = EXCLUDED.legacy_updated_at,
                            last_backfill_run_id = EXCLUDED.last_backfill_run_id,
                            updated_at = EXCLUDED.updated_at
                        """)
                .bind("pageId", page.pageId())
                .bind("sourceId", sourceId)
                .bind("fileId", file.fileId())
                .bind("legacyUpdatedAt", page.updatedAt())
                .bind("runId", runId)
                .bind("now", now);
        spec = bindNullable(spec, "versionId", versionId, UUID.class);
        return spec.fetch().rowsUpdated();
    }

    private LegacyFileRecord mapFile(Row row) {
        return new LegacyFileRecord(
                row.get("id", UUID.class),
                row.get("user_name", String.class),
                row.get("file_name", String.class),
                row.get("file_path", String.class),
                row.get("mime_type", String.class),
                row.get("file_size", Long.class),
                instant(row, "created_at"),
                instant(row, "updated_at"),
                row.get("project_id", UUID.class),
                row.get("space_id", UUID.class)
        );
    }

    private static SourceAccessScope scope(LegacyFileRecord file) {
        if (file.projectId() != null) {
            return SourceAccessScope.PROJECT;
        }
        if (file.spaceId() != null) {
            return SourceAccessScope.SPACE;
        }
        return SourceAccessScope.OWNER;
    }

    private static boolean isActiveVersion(SourceLifecycleStatus status) {
        return status == SourceLifecycleStatus.UPLOADED
                || status == SourceLifecycleStatus.EXTRACTING
                || status == SourceLifecycleStatus.INDEXING
                || status == SourceLifecycleStatus.READY;
    }

    private static String normalizeName(String name) {
        String normalized = Normalizer.normalize(name, Normalizer.Form.NFKC).trim();
        if (normalized.isEmpty()) {
            throw new IllegalArgumentException("fileName must not be blank");
        }
        return WHITESPACE.matcher(normalized).replaceAll(" ").toLowerCase(Locale.ROOT);
    }

    private static String safeFailureMessage(SourceFailureCode code, String ignoredDetails) {
        return switch (code) {
            case SOURCE_GONE -> "Legacy raw artifact is missing.";
            case SOURCE_FORBIDDEN -> "Legacy raw artifact is outside the configured storage boundary.";
            case PAYLOAD_TOO_LARGE -> "Legacy raw artifact exceeds the configured size limit.";
            default -> "Legacy raw artifact could not be verified.";
        };
    }

    private static Instant instant(Row row, String column) {
        OffsetDateTime value = row.get(column, OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }

    private static <E extends Enum<E>> E enumValue(Class<E> type, String value) {
        return value == null ? null : Enum.valueOf(type, value);
    }

    private static <T> DatabaseClient.GenericExecuteSpec bindNullable(
            DatabaseClient.GenericExecuteSpec spec,
            String name,
            T value,
            Class<T> type
    ) {
        return value == null ? spec.bindNull(name, type) : spec.bind(name, value);
    }

    private record VersionResolution(UUID versionId, boolean created, boolean requiresIngestion) {
    }
}
