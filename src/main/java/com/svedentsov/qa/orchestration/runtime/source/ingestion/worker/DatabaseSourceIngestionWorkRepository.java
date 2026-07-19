package com.svedentsov.qa.orchestration.runtime.source.ingestion.worker;

import com.svedentsov.qa.orchestration.determinism.OrchestrationIdSource;
import com.svedentsov.qa.orchestration.determinism.OrchestrationTimeSource;
import com.svedentsov.qa.orchestration.determinism.SystemOrchestrationIdSource;
import com.svedentsov.qa.orchestration.determinism.SystemOrchestrationTimeSource;
import com.svedentsov.qa.orchestration.runtime.source.SourceAccessScope;
import com.svedentsov.qa.orchestration.runtime.source.ingestion.SourceIngestionOutboxEvent;
import io.r2dbc.spi.Row;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Objects;
import java.util.UUID;

@Repository
public class DatabaseSourceIngestionWorkRepository implements SourceIngestionWorkRepository {

    private final DatabaseClient databaseClient;
    private final OrchestrationTimeSource timeSource;
    private final OrchestrationIdSource idSource;

    public DatabaseSourceIngestionWorkRepository(DatabaseClient databaseClient) {
        this(databaseClient, new SystemOrchestrationTimeSource(), new SystemOrchestrationIdSource());
    }

    @Autowired
    public DatabaseSourceIngestionWorkRepository(
            DatabaseClient databaseClient,
            OrchestrationTimeSource timeSource,
            OrchestrationIdSource idSource
    ) {
        this.databaseClient = Objects.requireNonNull(databaseClient, "databaseClient");
        this.timeSource = Objects.requireNonNull(timeSource, "timeSource");
        this.idSource = Objects.requireNonNull(idSource, "idSource");
    }

    @Override
    public Mono<SourceIngestionWorkItem> findCanonicalWorkItem(SourceIngestionOutboxEvent event) {
        SourceIngestionOutboxEvent claim = requireClaim(event);
        return databaseClient.sql("""
                        SELECT source.source_id,
                               version.version_id,
                               COALESCE(upload.file_id, legacy_lineage.origin_id) AS file_id,
                               COALESCE(upload.knowledge_page_id, legacy_page.origin_id) AS knowledge_page_id,
                               source.display_name,
                               source.owner_id,
                               source.tenant_id,
                               source.project_id,
                               source.space_id,
                               source.access_scope,
                               version.content_hash,
                               version.storage_uri,
                               version.mime_type,
                               version.content_size_bytes
                        FROM agent_source_versions version
                        JOIN agent_sources source
                          ON source.source_id = version.source_id
                        LEFT JOIN agent_source_file_upload_receipts upload
                          ON upload.source_id = version.source_id
                         AND upload.version_id = version.version_id
                        LEFT JOIN agent_source_legacy_version_lineage legacy_lineage
                          ON legacy_lineage.source_id = version.source_id
                         AND legacy_lineage.version_id = version.version_id
                        JOIN file_metadata file
                          ON file.id = COALESCE(upload.file_id, legacy_lineage.origin_id)
                        JOIN agent_source_legacy_origins file_origin
                          ON file_origin.origin_type = 'FILE_METADATA'
                         AND file_origin.origin_id = file.id
                        LEFT JOIN LATERAL (
                            SELECT candidate.origin_id
                            FROM agent_source_legacy_origins candidate
                            WHERE candidate.origin_type = 'KNOWLEDGE_PAGE'
                              AND candidate.source_id = version.source_id
                              AND candidate.canonical_origin_type = 'FILE_METADATA'
                              AND candidate.canonical_origin_id = file.id
                              AND candidate.relation_type = 'DERIVED'
                              AND candidate.last_version_id = version.version_id
                            ORDER BY candidate.origin_id
                            LIMIT 1
                        ) legacy_page ON TRUE
                        LEFT JOIN knowledge_pages page
                          ON page.id = COALESCE(upload.knowledge_page_id, legacy_page.origin_id)
                        WHERE version.source_id = :sourceId
                          AND version.version_id = :versionId
                          AND (upload.receipt_id IS NOT NULL OR legacy_lineage.lineage_id IS NOT NULL)
                          AND source.current_version_id = version.version_id
                          AND source.deleted_at IS NULL
                          AND version.deleted_at IS NULL
                          AND (
                              upload.receipt_id IS NULL
                              OR (
                                  upload.storage_uri = version.storage_uri
                                  AND upload.content_hash = version.content_hash
                                  AND upload.content_size_bytes = version.content_size_bytes
                              )
                          )
                          AND (
                              legacy_lineage.lineage_id IS NULL
                              OR (
                                  legacy_lineage.origin_type = 'FILE_METADATA'
                                  AND legacy_lineage.storage_uri = version.storage_uri
                                  AND legacy_lineage.content_hash = version.content_hash
                                  AND legacy_lineage.raw_size_bytes = version.content_size_bytes
                              )
                          )
                          AND file.user_name = source.owner_id
                          AND file.project_id IS NOT DISTINCT FROM source.project_id
                          AND file.space_id IS NOT DISTINCT FROM source.space_id
                          AND (
                              page.id IS NULL
                              OR (
                                  page.source_file_id = file.id
                                  AND page.source_owner_id = source.owner_id
                                  AND page.space_id IS NOT DISTINCT FROM file.space_id
                              )
                          )
                          AND file_origin.source_id = source.source_id
                          AND file_origin.canonical_origin_type = 'FILE_METADATA'
                          AND file_origin.canonical_origin_id = file.id
                          AND file_origin.relation_type = 'CANONICAL'
                          AND file_origin.last_version_id = version.version_id
                        """)
                .bind("sourceId", claim.sourceId())
                .bind("versionId", claim.versionId())
                .map((row, metadata) -> new SourceIngestionWorkItem(
                        row.get("source_id", UUID.class),
                        row.get("version_id", UUID.class),
                        row.get("file_id", UUID.class),
                        row.get("knowledge_page_id", UUID.class),
                        row.get("display_name", String.class),
                        row.get("owner_id", String.class),
                        row.get("tenant_id", String.class),
                        row.get("project_id", UUID.class),
                        row.get("space_id", UUID.class),
                        SourceAccessScope.valueOf(row.get("access_scope", String.class)),
                        row.get("content_hash", String.class),
                        row.get("storage_uri", String.class),
                        row.get("mime_type", String.class),
                        row.get("content_size_bytes", Long.class)
                ))
                .one()
                .switchIfEmpty(Mono.error(new SourceIngestionPermanentException(
                        "Canonical source lineage is missing, stale, or its ACL snapshot changed"
                )));
    }

    @Override
    public Mono<SourceExtractionResult> findExtraction(SourceIngestionWorkItem item) {
        SourceIngestionWorkItem workItem = Objects.requireNonNull(item, "item");
        return databaseClient.sql("""
                        SELECT *
                        FROM agent_source_extraction_results
                        WHERE source_id = :sourceId
                          AND version_id = :versionId
                        """)
                .bind("sourceId", workItem.sourceId())
                .bind("versionId", workItem.versionId())
                .map((row, metadata) -> mapExtraction(row))
                .one();
    }

    @Override
    public Mono<SourceExtractionResult> saveExtraction(
            SourceIngestionOutboxEvent event,
            SourceIngestionWorkItem item,
            SourceExtractionDraft draft
    ) {
        SourceIngestionOutboxEvent claim = requireClaim(event);
        SourceIngestionWorkItem workItem = Objects.requireNonNull(item, "item");
        SourceExtractionDraft extraction = Objects.requireNonNull(draft, "draft");
        UUID extractionId = idSource.next("source-extraction-result");
        Instant now = timeSource.now();
        DatabaseClient.GenericExecuteSpec spec = databaseClient.sql("""
                        INSERT INTO agent_source_extraction_results (
                            extraction_id, source_id, version_id, extraction_event_id, claim_token,
                            file_id, knowledge_page_id, raw_content_hash,
                            extracted_content_hash, extracted_content,
                            extracted_char_count, extracted_byte_count, parser_id, created_at
                        ) VALUES (
                            :extractionId, :sourceId, :versionId, :eventId, :claimToken,
                            :fileId, :pageId, :rawContentHash,
                            :extractedContentHash, :extractedContent,
                            :charCount, :byteCount, :parserId, :now
                        )
                        ON CONFLICT (source_id, version_id) DO NOTHING
                        RETURNING *
                        """)
                .bind("extractionId", extractionId)
                .bind("sourceId", workItem.sourceId())
                .bind("versionId", workItem.versionId())
                .bind("eventId", claim.eventId())
                .bind("claimToken", claim.claimToken())
                .bind("fileId", workItem.fileId())
                .bind("rawContentHash", workItem.contentHash())
                .bind("extractedContentHash", extraction.contentHash())
                .bind("extractedContent", extraction.content())
                .bind("charCount", extraction.characterCount())
                .bind("byteCount", extraction.byteCount())
                .bind("parserId", extraction.parserId())
                .bind("now", now);
        spec = bindNullable(spec, "pageId", workItem.knowledgePageId(), UUID.class);
        return spec.map((row, metadata) -> mapExtraction(row))
                .one()
                .switchIfEmpty(findExtraction(workItem))
                .flatMap(stored -> extractionMatches(stored, claim, workItem, extraction)
                        ? Mono.just(stored)
                        : Mono.error(new SourceIngestionPermanentException(
                                "Stored extraction checkpoint conflicts with the claimed source version"
                        )));
    }

    @Override
    public Mono<Void> markKnowledgePageIndexing(SourceIngestionWorkItem item, String extractedContent) {
        SourceIngestionWorkItem workItem = Objects.requireNonNull(item, "item");
        String content = Objects.requireNonNull(extractedContent, "extractedContent");
        if (workItem.knowledgePageId() == null) {
            return Mono.empty();
        }
        return databaseClient.sql("""
                        UPDATE knowledge_pages
                        SET content = :content,
                            status = 'INDEXING',
                            error_message = NULL,
                            updated_at = now()
                        WHERE id = :pageId
                          AND source_file_id = :fileId
                          AND source_owner_id = :ownerId
                        """)
                .bind("content", content)
                .bind("pageId", workItem.knowledgePageId())
                .bind("fileId", workItem.fileId())
                .bind("ownerId", workItem.ownerId())
                .fetch()
                .rowsUpdated()
                .flatMap(rows -> requireOne(rows, "Knowledge page lineage changed before extraction completion"))
                .then();
    }

    @Override
    public Mono<Long> countIndexedChunks(SourceIngestionWorkItem item) {
        SourceIngestionWorkItem workItem = Objects.requireNonNull(item, "item");
        DatabaseClient.GenericExecuteSpec spec = databaseClient.sql("""
                        SELECT count(*) AS chunk_count
                        FROM vector_store
                        WHERE metadata ->> 'documentId' = :documentId
                          AND metadata ->> 'source_id' = :sourceId
                          AND metadata ->> 'version_id' = :versionId
                          AND metadata ->> 'content_hash' = :contentHash
                          AND metadata ->> 'source_file_id' = :fileId
                          AND (
                              (:pageId IS NULL AND COALESCE(metadata ->> 'page_id', '') = '')
                              OR metadata ->> 'page_id' = :pageId
                          )
                          AND metadata ->> 'source_owner_id' = :ownerId
                          AND metadata ->> 'index_status' = 'INDEXED'
                        """)
                .bind("documentId", workItem.documentId())
                .bind("sourceId", workItem.sourceId().toString())
                .bind("versionId", workItem.versionId().toString())
                .bind("contentHash", workItem.contentHash())
                .bind("fileId", workItem.fileId().toString())
                .bind("ownerId", workItem.ownerId());
        spec = bindNullable(
                spec,
                "pageId",
                workItem.knowledgePageId() == null ? null : workItem.knowledgePageId().toString(),
                String.class
        );
        return spec.map((row, metadata) -> row.get("chunk_count", Long.class))
                .one();
    }

    @Override
    public Mono<Long> countConflictingIndexedArtifacts(SourceIngestionWorkItem item) {
        SourceIngestionWorkItem workItem = Objects.requireNonNull(item, "item");
        return databaseClient.sql("""
                        SELECT
                            (
                                SELECT count(*)
                                FROM vector_store
                                WHERE metadata ->> 'documentId' = :documentId
                                  AND NOT (
                                      metadata ->> 'source_id' = :sourceId
                                      AND metadata ->> 'version_id' = :versionId
                                      AND metadata ->> 'content_hash' = :contentHash
                                  )
                            ) + (
                                SELECT count(*)
                                FROM rag_fast_facts
                                WHERE document_id = :documentId
                                  AND (
                                      source_version IS DISTINCT FROM :versionId
                                      OR metadata ->> 'source_id' IS DISTINCT FROM :sourceId
                                      OR metadata ->> 'version_id' IS DISTINCT FROM :versionId
                                      OR metadata ->> 'content_hash' IS DISTINCT FROM :contentHash
                                  )
                            ) AS conflict_count
                        """)
                .bind("documentId", workItem.documentId())
                .bind("sourceId", workItem.sourceId().toString())
                .bind("versionId", workItem.versionId().toString())
                .bind("contentHash", workItem.contentHash())
                .map((row, metadata) -> row.get("conflict_count", Long.class))
                .one();
    }

    @Override
    public Mono<SourceIndexingReceipt> saveIndexingReceipt(
            SourceIngestionOutboxEvent event,
            SourceIngestionWorkItem item,
            SourceExtractionResult extraction,
            long indexedChunkCount
    ) {
        SourceIngestionOutboxEvent claim = requireClaim(event);
        SourceIngestionWorkItem workItem = Objects.requireNonNull(item, "item");
        SourceExtractionResult result = Objects.requireNonNull(extraction, "extraction");
        if (indexedChunkCount <= 0) {
            return Mono.error(new SourceIngestionPermanentException(
                    "Indexing produced no chunks for the exact source lineage"
            ));
        }
        UUID receiptId = idSource.next("source-indexing-receipt");
        Instant now = timeSource.now();
        return databaseClient.sql("""
                        INSERT INTO agent_source_indexing_receipts (
                            indexing_receipt_id, source_id, version_id, indexing_event_id,
                            claim_token, document_id, raw_content_hash,
                            extracted_content_hash, indexed_chunk_count, indexed_at
                        ) VALUES (
                            :receiptId, :sourceId, :versionId, :eventId,
                            :claimToken, :documentId, :rawContentHash,
                            :extractedContentHash, :chunkCount, :now
                        )
                        ON CONFLICT (source_id, version_id) DO NOTHING
                        RETURNING *
                        """)
                .bind("receiptId", receiptId)
                .bind("sourceId", workItem.sourceId())
                .bind("versionId", workItem.versionId())
                .bind("eventId", claim.eventId())
                .bind("claimToken", claim.claimToken())
                .bind("documentId", workItem.documentId())
                .bind("rawContentHash", workItem.contentHash())
                .bind("extractedContentHash", result.extractedContentHash())
                .bind("chunkCount", indexedChunkCount)
                .bind("now", now)
                .map((row, metadata) -> mapIndexingReceipt(row))
                .one()
                .switchIfEmpty(findIndexingReceipt(workItem))
                .flatMap(stored -> indexingReceiptMatches(
                                stored, claim, workItem, result, indexedChunkCount
                        )
                        ? Mono.just(stored)
                        : Mono.error(new SourceIngestionPermanentException(
                                "Stored indexing receipt conflicts with the claimed source version"
                        )));
    }

    @Override
    public Mono<Void> markKnowledgePageReady(SourceIngestionWorkItem item) {
        return updatePageStatus(item, "SUCCESS", null);
    }

    @Override
    public Mono<Void> markKnowledgePageFailed(SourceIngestionWorkItem item, String errorMessage) {
        String safeMessage = errorMessage == null || errorMessage.isBlank()
                ? "Source ingestion failed."
                : errorMessage.trim();
        return updatePageStatus(item, "FAILED", safeMessage);
    }

    private Mono<Void> updatePageStatus(SourceIngestionWorkItem item, String status, String errorMessage) {
        SourceIngestionWorkItem workItem = Objects.requireNonNull(item, "item");
        if (workItem.knowledgePageId() == null) {
            return Mono.empty();
        }
        DatabaseClient.GenericExecuteSpec spec = databaseClient.sql("""
                        UPDATE knowledge_pages
                        SET status = :status,
                            error_message = :errorMessage,
                            updated_at = now()
                        WHERE id = :pageId
                          AND source_file_id = :fileId
                          AND source_owner_id = :ownerId
                        """)
                .bind("status", status)
                .bind("pageId", workItem.knowledgePageId())
                .bind("fileId", workItem.fileId())
                .bind("ownerId", workItem.ownerId());
        spec = errorMessage == null
                ? spec.bindNull("errorMessage", String.class)
                : spec.bind("errorMessage", errorMessage);
        return spec.fetch().rowsUpdated()
                .flatMap(rows -> requireOne(rows, "Knowledge page lineage changed before status update"))
                .then();
    }

    private Mono<SourceIndexingReceipt> findIndexingReceipt(SourceIngestionWorkItem item) {
        return databaseClient.sql("""
                        SELECT *
                        FROM agent_source_indexing_receipts
                        WHERE source_id = :sourceId
                          AND version_id = :versionId
                        """)
                .bind("sourceId", item.sourceId())
                .bind("versionId", item.versionId())
                .map((row, metadata) -> mapIndexingReceipt(row))
                .one();
    }

    private static boolean extractionMatches(
            SourceExtractionResult stored,
            SourceIngestionOutboxEvent event,
            SourceIngestionWorkItem item,
            SourceExtractionDraft draft
    ) {
        return stored.sourceId().equals(item.sourceId())
                && stored.versionId().equals(item.versionId())
                && stored.extractionEventId().equals(event.eventId())
                && stored.claimToken().equals(event.claimToken())
                && stored.fileId().equals(item.fileId())
                && Objects.equals(stored.knowledgePageId(), item.knowledgePageId())
                && stored.rawContentHash().equals(item.contentHash())
                && stored.extractedContentHash().equals(draft.contentHash())
                && stored.extractedContent().equals(draft.content())
                && stored.parserId().equals(draft.parserId());
    }

    private static boolean indexingReceiptMatches(
            SourceIndexingReceipt stored,
            SourceIngestionOutboxEvent event,
            SourceIngestionWorkItem item,
            SourceExtractionResult extraction,
            long indexedChunkCount
    ) {
        return stored.sourceId().equals(item.sourceId())
                && stored.versionId().equals(item.versionId())
                && stored.indexingEventId().equals(event.eventId())
                && stored.claimToken().equals(event.claimToken())
                && stored.documentId().equals(item.documentId())
                && stored.rawContentHash().equals(item.contentHash())
                && stored.extractedContentHash().equals(extraction.extractedContentHash())
                && stored.indexedChunkCount() == indexedChunkCount;
    }

    private static SourceExtractionResult mapExtraction(Row row) {
        return new SourceExtractionResult(
                row.get("extraction_id", UUID.class),
                row.get("source_id", UUID.class),
                row.get("version_id", UUID.class),
                row.get("extraction_event_id", UUID.class),
                row.get("claim_token", UUID.class),
                row.get("file_id", UUID.class),
                row.get("knowledge_page_id", UUID.class),
                row.get("raw_content_hash", String.class),
                row.get("extracted_content_hash", String.class),
                row.get("extracted_content", String.class),
                row.get("extracted_char_count", Long.class),
                row.get("extracted_byte_count", Long.class),
                row.get("parser_id", String.class),
                instant(row, "created_at")
        );
    }

    private static SourceIndexingReceipt mapIndexingReceipt(Row row) {
        return new SourceIndexingReceipt(
                row.get("indexing_receipt_id", UUID.class),
                row.get("source_id", UUID.class),
                row.get("version_id", UUID.class),
                row.get("indexing_event_id", UUID.class),
                row.get("claim_token", UUID.class),
                row.get("document_id", String.class),
                row.get("raw_content_hash", String.class),
                row.get("extracted_content_hash", String.class),
                row.get("indexed_chunk_count", Long.class),
                instant(row, "indexed_at")
        );
    }

    private static Instant instant(Row row, String column) {
        OffsetDateTime value = row.get(column, OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }

    private static SourceIngestionOutboxEvent requireClaim(SourceIngestionOutboxEvent event) {
        SourceIngestionOutboxEvent claim = Objects.requireNonNull(event, "event");
        if (!claim.claimed()) {
            throw new IllegalArgumentException("source ingestion event must be CLAIMED");
        }
        return claim;
    }

    private static Mono<Long> requireOne(Long rows, String message) {
        return rows != null && rows == 1
                ? Mono.just(rows)
                : Mono.error(new SourceIngestionPermanentException(message));
    }

    private static <T> DatabaseClient.GenericExecuteSpec bindNullable(
            DatabaseClient.GenericExecuteSpec spec,
            String name,
            T value,
            Class<T> type
    ) {
        return value == null ? spec.bindNull(name, type) : spec.bind(name, value);
    }
}
