package com.svedentsov.qa.orchestration.runtime.source.ingestion.upload;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.determinism.OrchestrationIdSource;
import com.svedentsov.qa.orchestration.determinism.OrchestrationTimeSource;
import com.svedentsov.qa.orchestration.determinism.SystemOrchestrationIdSource;
import com.svedentsov.qa.orchestration.determinism.SystemOrchestrationTimeSource;
import com.svedentsov.qa.orchestration.runtime.source.SourceAccessScope;
import com.svedentsov.qa.orchestration.runtime.source.ingestion.FileSourceIdentity;
import com.svedentsov.qa.orchestration.runtime.source.ingestion.SourceIngestionOutboxEvent;
import com.svedentsov.qa.orchestration.runtime.source.ingestion.SourceIngestionRepository;
import com.svedentsov.qa.orchestration.runtime.source.ingestion.SourceIngestionStage;
import io.r2dbc.spi.Row;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Mono;

import java.text.Normalizer;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;

@Repository
public class DatabaseFileSourceUploadWriter implements FileSourceUploadWriter {

    private static final Pattern WHITESPACE = Pattern.compile("[\\s\\p{Z}]+");
    private static final int OUTBOX_MAX_ATTEMPTS = 5;

    private final DatabaseClient databaseClient;
    private final SourceIngestionRepository ingestionRepository;
    private final ObjectMapper objectMapper;
    private final OrchestrationTimeSource timeSource;
    private final OrchestrationIdSource idSource;

    public DatabaseFileSourceUploadWriter(
            DatabaseClient databaseClient,
            SourceIngestionRepository ingestionRepository,
            ObjectMapper objectMapper
    ) {
        this(databaseClient, ingestionRepository, objectMapper,
                new SystemOrchestrationTimeSource(), new SystemOrchestrationIdSource());
    }

    @Autowired
    public DatabaseFileSourceUploadWriter(
            DatabaseClient databaseClient,
            SourceIngestionRepository ingestionRepository,
            ObjectMapper objectMapper,
            OrchestrationTimeSource timeSource,
            OrchestrationIdSource idSource
    ) {
        this.databaseClient = Objects.requireNonNull(databaseClient, "databaseClient");
        this.ingestionRepository = Objects.requireNonNull(ingestionRepository, "ingestionRepository");
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper");
        this.timeSource = Objects.requireNonNull(timeSource, "timeSource");
        this.idSource = Objects.requireNonNull(idSource, "idSource");
    }

    @Override
    @Transactional
    public Mono<FileSourceUploadReceipt> register(FileSourceUploadRegistration registration) {
        FileSourceUploadRegistration upload = Objects.requireNonNull(registration, "registration");
        return Mono.defer(() -> resolveSourceId(upload.fileId())
                .flatMap(sourceId -> ensureSource(sourceId, upload)
                        .then(lockAndValidateSource(sourceId, upload))
                        .then(ensureCanonicalOrigin(sourceId, upload))
                        .then(findReceiptByStorageUri(upload.storageUri())
                                .flatMap(existing -> validateIdempotentReplay(
                                        sourceId,
                                        existing,
                                        upload
                                ))
                                .switchIfEmpty(createVersionAndOutbox(sourceId, upload)))));
    }

    private Mono<UUID> resolveSourceId(UUID fileId) {
        return databaseClient.sql("""
                        SELECT source_id
                        FROM agent_source_legacy_origins
                        WHERE origin_type = 'FILE_METADATA'
                          AND origin_id = :fileId
                        FOR UPDATE
                        """)
                .bind("fileId", fileId)
                .map((row, metadata) -> row.get("source_id", UUID.class))
                .one()
                .defaultIfEmpty(FileSourceIdentity.forFileMetadata(fileId));
    }

    private Mono<Long> ensureSource(UUID sourceId, FileSourceUploadRegistration upload) {
        SourceAccessScope scope = accessScope(upload);
        Instant now = timeSource.now();
        DatabaseClient.GenericExecuteSpec spec = databaseClient.sql("""
                        INSERT INTO agent_sources (
                            source_id, owner_id, project_id, space_id, access_scope,
                            display_name, normalized_name, aliases, created_at, updated_at
                        ) VALUES (
                            :sourceId, :ownerId, :projectId, :spaceId, :accessScope,
                            :displayName, :normalizedName, '[]'::jsonb, :now, :now
                        )
                        ON CONFLICT (source_id) DO NOTHING
                        """)
                .bind("sourceId", sourceId)
                .bind("ownerId", upload.ownerId())
                .bind("accessScope", scope.name())
                .bind("displayName", upload.displayName())
                .bind("normalizedName", normalizeName(upload.displayName()))
                .bind("now", now);
        spec = bindNullable(spec, "projectId", upload.projectId(), UUID.class);
        spec = bindNullable(spec, "spaceId", upload.spaceId(), UUID.class);
        return spec.fetch().rowsUpdated();
    }

    private Mono<Long> ensureCanonicalOrigin(UUID sourceId, FileSourceUploadRegistration upload) {
        Instant now = timeSource.now();
        return databaseClient.sql("""
                        INSERT INTO agent_source_legacy_origins (
                            origin_type, origin_id, source_id,
                            canonical_origin_type, canonical_origin_id,
                            relation_type, state, legacy_updated_at,
                            created_at, updated_at
                        ) VALUES (
                            'FILE_METADATA', :fileId, :sourceId,
                            'FILE_METADATA', :fileId,
                            'CANONICAL', 'DISCOVERED', :legacyUpdatedAt,
                            :now, :now
                        )
                        ON CONFLICT (origin_type, origin_id) DO UPDATE
                        SET legacy_updated_at = EXCLUDED.legacy_updated_at,
                            updated_at = EXCLUDED.updated_at
                        WHERE agent_source_legacy_origins.source_id = EXCLUDED.source_id
                        """)
                .bind("fileId", upload.fileId())
                .bind("sourceId", sourceId)
                .bind("legacyUpdatedAt", upload.legacyUpdatedAt())
                .bind("now", now)
                .fetch()
                .rowsUpdated()
                .flatMap(rows -> rows == 1
                        ? Mono.just(rows)
                        : Mono.error(new FileSourceUploadConflictException(
                                "FILE_METADATA origin is mapped to a different source: " + upload.fileId()
                        )));
    }

    private Mono<UUID> lockAndValidateSource(
            UUID sourceId,
            FileSourceUploadRegistration upload
    ) {
        return databaseClient.sql("""
                        SELECT source_id, owner_id, project_id, space_id, access_scope
                        FROM agent_sources
                        WHERE source_id = :sourceId
                          AND deleted_at IS NULL
                        FOR UPDATE
                        """)
                .bind("sourceId", sourceId)
                .map((row, metadata) -> new SourceAclSnapshot(
                        row.get("source_id", UUID.class),
                        row.get("owner_id", String.class),
                        row.get("project_id", UUID.class),
                        row.get("space_id", UUID.class),
                        SourceAccessScope.valueOf(row.get("access_scope", String.class))
                ))
                .one()
                .switchIfEmpty(Mono.error(new FileSourceUploadConflictException(
                        "Source is missing or deleted: " + sourceId
                )))
                .flatMap(snapshot -> snapshot.matches(upload)
                        ? Mono.just(snapshot.sourceId())
                        : Mono.error(new FileSourceUploadConflictException(
                                "Canonical source ACL does not match FILE_METADATA owner/scope: "
                                        + upload.fileId()
                        )));
    }

    private Mono<FileSourceUploadReceipt> createVersionAndOutbox(
            UUID sourceId,
            FileSourceUploadRegistration upload
    ) {
        Instant now = timeSource.now();
        return nextVersionNumber(sourceId)
                .flatMap(versionNumber -> {
                    UUID versionId = idSource.next("file-source-version");
                    return insertVersion(sourceId, versionId, versionNumber, upload, now)
                            .then(pointSourceAtVersion(sourceId, versionId, now))
                            .then(updateCanonicalOrigin(sourceId, versionId, upload, now))
                            .then(upsertKnowledgePageOrigin(sourceId, versionId, upload, now))
                            .then(ingestionRepository.enqueue(
                                    sourceId,
                                    versionId,
                                    SourceIngestionStage.EXTRACTION,
                                    outboxPayload(sourceId, versionId, upload),
                                    now,
                                    OUTBOX_MAX_ATTEMPTS
                            ))
                            .flatMap(event -> insertReceipt(
                                    sourceId,
                                    versionId,
                                    versionNumber,
                                    event,
                                    upload,
                                    now
                            ));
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

    private Mono<Long> insertVersion(
            UUID sourceId,
            UUID versionId,
            long versionNumber,
            FileSourceUploadRegistration upload,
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
                .bind("contentHash", upload.contentHash())
                .bind("storageUri", upload.storageUri())
                .bind("mimeType", upload.mimeType())
                .bind("contentSize", upload.contentSizeBytes())
                .bind("now", now)
                .fetch()
                .rowsUpdated();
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
                .rowsUpdated()
                .flatMap(rows -> requireSingleRow(rows, "Could not advance current source version"));
    }

    private Mono<Long> updateCanonicalOrigin(
            UUID sourceId,
            UUID versionId,
            FileSourceUploadRegistration upload,
            Instant now
    ) {
        return databaseClient.sql("""
                        UPDATE agent_source_legacy_origins
                        SET state = 'MIGRATED',
                            last_observed_content_hash = :contentHash,
                            last_version_id = :versionId,
                            failure_code = NULL,
                            failure_message = NULL,
                            legacy_updated_at = :legacyUpdatedAt,
                            updated_at = :now
                        WHERE origin_type = 'FILE_METADATA'
                          AND origin_id = :fileId
                          AND source_id = :sourceId
                        """)
                .bind("contentHash", upload.contentHash())
                .bind("versionId", versionId)
                .bind("legacyUpdatedAt", upload.legacyUpdatedAt())
                .bind("now", now)
                .bind("fileId", upload.fileId())
                .bind("sourceId", sourceId)
                .fetch()
                .rowsUpdated()
                .flatMap(rows -> requireSingleRow(rows, "Could not advance FILE_METADATA origin"));
    }

    private Mono<Long> upsertKnowledgePageOrigin(
            UUID sourceId,
            UUID versionId,
            FileSourceUploadRegistration upload,
            Instant now
    ) {
        return databaseClient.sql("""
                        INSERT INTO agent_source_legacy_origins (
                            origin_type, origin_id, source_id,
                            canonical_origin_type, canonical_origin_id,
                            relation_type, state, last_version_id,
                            legacy_updated_at, created_at, updated_at
                        ) VALUES (
                            'KNOWLEDGE_PAGE', :pageId, :sourceId,
                            'FILE_METADATA', :fileId,
                            'DERIVED', 'RECONCILED', :versionId,
                            :legacyUpdatedAt, :now, :now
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
                            updated_at = EXCLUDED.updated_at
                        WHERE agent_source_legacy_origins.source_id = EXCLUDED.source_id
                          AND agent_source_legacy_origins.canonical_origin_type = 'FILE_METADATA'
                          AND agent_source_legacy_origins.canonical_origin_id = EXCLUDED.canonical_origin_id
                          AND agent_source_legacy_origins.relation_type = 'DERIVED'
                        """)
                .bind("pageId", upload.knowledgePageId())
                .bind("sourceId", sourceId)
                .bind("fileId", upload.fileId())
                .bind("versionId", versionId)
                .bind("legacyUpdatedAt", upload.legacyUpdatedAt())
                .bind("now", now)
                .fetch()
                .rowsUpdated()
                .flatMap(rows -> rows == 1
                        ? Mono.just(rows)
                        : Mono.error(new FileSourceUploadConflictException(
                                "KNOWLEDGE_PAGE origin is already bound to another canonical source: "
                                        + upload.knowledgePageId()
                        )));
    }

    private Mono<FileSourceUploadReceipt> insertReceipt(
            UUID sourceId,
            UUID versionId,
            long versionNumber,
            SourceIngestionOutboxEvent event,
            FileSourceUploadRegistration upload,
            Instant now
    ) {
        UUID receiptId = idSource.next("file-source-upload-receipt");
        return databaseClient.sql("""
                        INSERT INTO agent_source_file_upload_receipts (
                            receipt_id, file_id, knowledge_page_id,
                            source_id, version_id, extraction_event_id,
                            storage_uri, content_hash, content_size_bytes, created_at
                        ) VALUES (
                            :receiptId, :fileId, :pageId,
                            :sourceId, :versionId, :eventId,
                            :storageUri, :contentHash, :contentSize, :now
                        )
                        """)
                .bind("receiptId", receiptId)
                .bind("fileId", upload.fileId())
                .bind("pageId", upload.knowledgePageId())
                .bind("sourceId", sourceId)
                .bind("versionId", versionId)
                .bind("eventId", event.eventId())
                .bind("storageUri", upload.storageUri())
                .bind("contentHash", upload.contentHash())
                .bind("contentSize", upload.contentSizeBytes())
                .bind("now", now)
                .fetch()
                .rowsUpdated()
                .flatMap(rows -> requireSingleRow(rows, "Could not persist file upload receipt"))
                .thenReturn(new FileSourceUploadReceipt(
                        receiptId,
                        upload.fileId(),
                        upload.knowledgePageId(),
                        sourceId,
                        versionId,
                        versionNumber,
                        event.eventId(),
                        upload.storageUri(),
                        upload.mimeType(),
                        upload.contentHash(),
                        upload.contentSizeBytes(),
                        now,
                        true
                ));
    }

    private Mono<FileSourceUploadReceipt> findReceiptByStorageUri(String storageUri) {
        return databaseClient.sql("""
                        SELECT receipt.receipt_id,
                               receipt.file_id,
                               receipt.knowledge_page_id,
                               receipt.source_id,
                               receipt.version_id,
                               version.version_number,
                               receipt.extraction_event_id,
                               receipt.storage_uri,
                               version.mime_type,
                               receipt.content_hash,
                               receipt.content_size_bytes,
                               receipt.created_at
                        FROM agent_source_file_upload_receipts receipt
                        JOIN agent_source_versions version
                          ON version.source_id = receipt.source_id
                         AND version.version_id = receipt.version_id
                        WHERE receipt.storage_uri = :storageUri
                        """)
                .bind("storageUri", storageUri)
                .map((row, metadata) -> mapReceipt(row, false))
                .one();
    }

    private Mono<FileSourceUploadReceipt> validateIdempotentReplay(
            UUID sourceId,
            FileSourceUploadReceipt existing,
            FileSourceUploadRegistration upload
    ) {
        if (!existing.sourceId().equals(sourceId)
                || !existing.fileId().equals(upload.fileId())
                || !existing.knowledgePageId().equals(upload.knowledgePageId())
                || !existing.storageUri().equals(upload.storageUri())
                || !existing.mimeType().equals(upload.mimeType())
                || !existing.contentHash().equals(upload.contentHash())
                || existing.contentSizeBytes() != upload.contentSizeBytes()) {
            return Mono.error(new FileSourceUploadConflictException(
                    "Immutable upload locator was already registered with different metadata"
            ));
        }
        return Mono.just(existing.asExisting());
    }

    private String outboxPayload(
            UUID sourceId,
            UUID versionId,
            FileSourceUploadRegistration upload
    ) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("schemaVersion", 1);
        payload.put("sourceId", sourceId.toString());
        payload.put("versionId", versionId.toString());
        payload.put("contentHash", upload.contentHash());
        payload.put("fileId", upload.fileId().toString());
        payload.put("knowledgePageId", upload.knowledgePageId().toString());
        payload.put("mimeType", upload.mimeType());
        payload.put("contentSizeBytes", upload.contentSizeBytes());
        payload.put("storageUri", upload.storageUri());
        try {
            return objectMapper.writeValueAsString(payload);
        } catch (JsonProcessingException error) {
            throw new IllegalStateException("Could not serialize immutable source ingestion payload", error);
        }
    }

    private static FileSourceUploadReceipt mapReceipt(Row row, boolean newlyCreated) {
        OffsetDateTime createdAt = row.get("created_at", OffsetDateTime.class);
        return new FileSourceUploadReceipt(
                row.get("receipt_id", UUID.class),
                row.get("file_id", UUID.class),
                row.get("knowledge_page_id", UUID.class),
                row.get("source_id", UUID.class),
                row.get("version_id", UUID.class),
                row.get("version_number", Long.class),
                row.get("extraction_event_id", UUID.class),
                row.get("storage_uri", String.class),
                row.get("mime_type", String.class),
                row.get("content_hash", String.class),
                row.get("content_size_bytes", Long.class),
                createdAt.toInstant(),
                newlyCreated
        );
    }

    private static SourceAccessScope accessScope(FileSourceUploadRegistration upload) {
        if (upload.projectId() != null) {
            return SourceAccessScope.PROJECT;
        }
        if (upload.spaceId() != null) {
            return SourceAccessScope.SPACE;
        }
        return SourceAccessScope.OWNER;
    }

    private static String normalizeName(String name) {
        String normalized = Normalizer.normalize(name, Normalizer.Form.NFKC).trim();
        if (normalized.isEmpty()) {
            throw new IllegalArgumentException("displayName must not be blank");
        }
        return WHITESPACE.matcher(normalized).replaceAll(" ").toLowerCase(Locale.ROOT);
    }

    private static Mono<Long> requireSingleRow(Long rows, String message) {
        return rows != null && rows == 1
                ? Mono.just(rows)
                : Mono.error(new FileSourceUploadConflictException(message));
    }

    private static <T> DatabaseClient.GenericExecuteSpec bindNullable(
            DatabaseClient.GenericExecuteSpec spec,
            String name,
            T value,
            Class<T> type
    ) {
        return value == null ? spec.bindNull(name, type) : spec.bind(name, value);
    }

    private record SourceAclSnapshot(
            UUID sourceId,
            String ownerId,
            UUID projectId,
            UUID spaceId,
            SourceAccessScope accessScope
    ) {

        private boolean matches(FileSourceUploadRegistration upload) {
            return Objects.equals(ownerId, upload.ownerId())
                    && Objects.equals(projectId, upload.projectId())
                    && Objects.equals(spaceId, upload.spaceId())
                    && accessScope == DatabaseFileSourceUploadWriter.accessScope(upload);
        }
    }
}
