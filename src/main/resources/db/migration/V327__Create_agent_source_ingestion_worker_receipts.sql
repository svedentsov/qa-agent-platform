-- Durable, fail-closed worker checkpoints for the Source Registry ingestion pipeline.
-- Extraction output is immutable and indexing completion is accepted only while the
-- corresponding outbox lease is still owned. A file-backed source version cannot become
-- READY until an indexing receipt exists for the exact source/version/content hash.

CREATE TABLE IF NOT EXISTS agent_source_extraction_results
(
    extraction_id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    source_id UUID NOT NULL,
    version_id UUID NOT NULL,
    extraction_event_id UUID NOT NULL,
    claim_token UUID NOT NULL,
    file_id UUID NOT NULL,
    knowledge_page_id UUID,
    raw_content_hash VARCHAR(64) NOT NULL,
    extracted_content_hash VARCHAR(64) NOT NULL,
    extracted_content TEXT NOT NULL,
    extracted_char_count BIGINT NOT NULL,
    extracted_byte_count BIGINT NOT NULL,
    parser_id VARCHAR(255) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),

    CONSTRAINT fk_agent_source_extraction_result_version
        FOREIGN KEY (source_id, version_id)
        REFERENCES agent_source_versions(source_id, version_id)
        ON DELETE RESTRICT,
    CONSTRAINT fk_agent_source_extraction_result_event
        FOREIGN KEY (extraction_event_id)
        REFERENCES agent_source_ingestion_outbox(event_id)
        ON DELETE RESTRICT,
    CONSTRAINT uq_agent_source_extraction_result_version
        UNIQUE (source_id, version_id),
    CONSTRAINT uq_agent_source_extraction_result_event
        UNIQUE (extraction_event_id),
    CONSTRAINT chk_agent_source_extraction_result_raw_hash
        CHECK (raw_content_hash ~ '^[0-9a-f]{64}$'),
    CONSTRAINT chk_agent_source_extraction_result_content_hash
        CHECK (extracted_content_hash ~ '^[0-9a-f]{64}$'),
    CONSTRAINT chk_agent_source_extraction_result_lengths
        CHECK (
            extracted_char_count = char_length(extracted_content)
            AND extracted_byte_count = octet_length(convert_to(extracted_content, 'UTF8'))
            AND extracted_char_count > 0
            AND extracted_byte_count > 0
        ),
    CONSTRAINT chk_agent_source_extraction_result_parser
        CHECK (btrim(parser_id) <> '')
);

CREATE TABLE IF NOT EXISTS agent_source_indexing_receipts
(
    indexing_receipt_id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    source_id UUID NOT NULL,
    version_id UUID NOT NULL,
    indexing_event_id UUID NOT NULL,
    claim_token UUID NOT NULL,
    document_id VARCHAR(1024) NOT NULL,
    raw_content_hash VARCHAR(64) NOT NULL,
    extracted_content_hash VARCHAR(64) NOT NULL,
    indexed_chunk_count BIGINT NOT NULL,
    indexed_at TIMESTAMPTZ NOT NULL DEFAULT now(),

    CONSTRAINT fk_agent_source_indexing_receipt_version
        FOREIGN KEY (source_id, version_id)
        REFERENCES agent_source_versions(source_id, version_id)
        ON DELETE RESTRICT,
    CONSTRAINT fk_agent_source_indexing_receipt_extraction
        FOREIGN KEY (source_id, version_id)
        REFERENCES agent_source_extraction_results(source_id, version_id)
        ON DELETE RESTRICT,
    CONSTRAINT fk_agent_source_indexing_receipt_event
        FOREIGN KEY (indexing_event_id)
        REFERENCES agent_source_ingestion_outbox(event_id)
        ON DELETE RESTRICT,
    CONSTRAINT uq_agent_source_indexing_receipt_version
        UNIQUE (source_id, version_id),
    CONSTRAINT uq_agent_source_indexing_receipt_event
        UNIQUE (indexing_event_id),
    CONSTRAINT chk_agent_source_indexing_receipt_document
        CHECK (btrim(document_id) <> ''),
    CONSTRAINT chk_agent_source_indexing_receipt_raw_hash
        CHECK (raw_content_hash ~ '^[0-9a-f]{64}$'),
    CONSTRAINT chk_agent_source_indexing_receipt_content_hash
        CHECK (extracted_content_hash ~ '^[0-9a-f]{64}$'),
    CONSTRAINT chk_agent_source_indexing_receipt_chunks
        CHECK (indexed_chunk_count > 0)
);

CREATE INDEX IF NOT EXISTS idx_agent_source_extraction_results_page
    ON agent_source_extraction_results(knowledge_page_id, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_agent_source_indexing_receipts_document
    ON agent_source_indexing_receipts(document_id, indexed_at DESC);

CREATE OR REPLACE FUNCTION validate_agent_source_extraction_result()
RETURNS trigger
LANGUAGE plpgsql
AS $$
DECLARE
    registered_version agent_source_versions%ROWTYPE;
    upload_receipt agent_source_file_upload_receipts%ROWTYPE;
    legacy_lineage agent_source_legacy_version_lineage%ROWTYPE;
    extraction_event agent_source_ingestion_outbox%ROWTYPE;
    canonical_file_id UUID;
    canonical_page_id UUID;
BEGIN
    SELECT version.* INTO registered_version
      FROM agent_source_versions version
     WHERE version.source_id = NEW.source_id
       AND version.version_id = NEW.version_id
     FOR SHARE;
    SELECT receipt.* INTO upload_receipt
      FROM agent_source_file_upload_receipts receipt
     WHERE receipt.source_id = NEW.source_id
       AND receipt.version_id = NEW.version_id
     FOR SHARE;
    SELECT lineage.* INTO legacy_lineage
      FROM agent_source_legacy_version_lineage lineage
     WHERE lineage.source_id = NEW.source_id
       AND lineage.version_id = NEW.version_id
     FOR SHARE;
    SELECT event.* INTO extraction_event
      FROM agent_source_ingestion_outbox event
     WHERE event.event_id = NEW.extraction_event_id
     FOR SHARE;

    IF registered_version.version_id IS NULL
        OR (upload_receipt.receipt_id IS NULL AND legacy_lineage.lineage_id IS NULL)
        OR extraction_event.event_id IS NULL THEN
        RAISE EXCEPTION 'source extraction result lineage is incomplete'
            USING ERRCODE = '23514';
    END IF;
    canonical_file_id := COALESCE(upload_receipt.file_id, legacy_lineage.origin_id);
    canonical_page_id := upload_receipt.knowledge_page_id;
    IF canonical_page_id IS NULL THEN
        SELECT origin.origin_id INTO canonical_page_id
          FROM agent_source_legacy_origins origin
         WHERE origin.origin_type = 'KNOWLEDGE_PAGE'
           AND origin.source_id = NEW.source_id
           AND origin.canonical_origin_type = 'FILE_METADATA'
           AND origin.canonical_origin_id = canonical_file_id
           AND origin.relation_type = 'DERIVED'
           AND origin.last_version_id = NEW.version_id
         ORDER BY origin.origin_id
         LIMIT 1;
    END IF;

    IF canonical_file_id IS DISTINCT FROM NEW.file_id
        OR canonical_page_id IS DISTINCT FROM NEW.knowledge_page_id
        OR COALESCE(upload_receipt.content_hash, legacy_lineage.content_hash)
            IS DISTINCT FROM NEW.raw_content_hash
        OR registered_version.content_hash IS DISTINCT FROM NEW.raw_content_hash
        OR registered_version.status <> 'EXTRACTING'
        OR extraction_event.source_id IS DISTINCT FROM NEW.source_id
        OR extraction_event.version_id IS DISTINCT FROM NEW.version_id
        OR extraction_event.stage <> 'EXTRACTION'
        OR extraction_event.status <> 'CLAIMED'
        OR extraction_event.claim_token IS DISTINCT FROM NEW.claim_token
        OR extraction_event.payload ->> 'sourceId' IS DISTINCT FROM NEW.source_id::text
        OR extraction_event.payload ->> 'versionId' IS DISTINCT FROM NEW.version_id::text
        OR extraction_event.payload ->> 'contentHash' IS DISTINCT FROM NEW.raw_content_hash
        OR extraction_event.payload ->> 'fileId' IS DISTINCT FROM NEW.file_id::text
        OR extraction_event.payload ->> 'knowledgePageId' IS DISTINCT FROM NEW.knowledge_page_id::text
        OR extraction_event.payload ->> 'storageUri' IS DISTINCT FROM registered_version.storage_uri
        OR extraction_event.payload ->> 'contentSizeBytes' IS DISTINCT FROM registered_version.content_size_bytes::text
        OR extraction_event.payload ->> 'mimeType' IS DISTINCT FROM registered_version.mime_type THEN
        RAISE EXCEPTION 'source extraction result does not match the claimed immutable lineage'
            USING ERRCODE = '23514';
    END IF;
    IF NEW.extracted_content_hash IS DISTINCT FROM
       encode(digest(convert_to(NEW.extracted_content, 'UTF8'), 'sha256'), 'hex') THEN
        RAISE EXCEPTION 'source extraction result content hash mismatch'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END $$;

DROP TRIGGER IF EXISTS trg_agent_source_extraction_result_validate
    ON agent_source_extraction_results;
CREATE TRIGGER trg_agent_source_extraction_result_validate
    BEFORE INSERT ON agent_source_extraction_results
    FOR EACH ROW
    EXECUTE FUNCTION validate_agent_source_extraction_result();

CREATE OR REPLACE FUNCTION reject_agent_source_ingestion_receipt_mutation()
RETURNS trigger
LANGUAGE plpgsql
AS $$
BEGIN
    RAISE EXCEPTION 'agent source ingestion worker receipts are append-only'
        USING ERRCODE = '23514';
END $$;

DROP TRIGGER IF EXISTS trg_agent_source_extraction_result_append_only
    ON agent_source_extraction_results;
CREATE TRIGGER trg_agent_source_extraction_result_append_only
    BEFORE UPDATE OR DELETE ON agent_source_extraction_results
    FOR EACH ROW
    EXECUTE FUNCTION reject_agent_source_ingestion_receipt_mutation();

CREATE OR REPLACE FUNCTION validate_agent_source_indexing_receipt()
RETURNS trigger
LANGUAGE plpgsql
AS $$
DECLARE
    registered_version agent_source_versions%ROWTYPE;
    extraction_result agent_source_extraction_results%ROWTYPE;
    indexing_event agent_source_ingestion_outbox%ROWTYPE;
BEGIN
    SELECT version.* INTO registered_version
      FROM agent_source_versions version
     WHERE version.source_id = NEW.source_id
       AND version.version_id = NEW.version_id
     FOR SHARE;
    SELECT extraction.* INTO extraction_result
      FROM agent_source_extraction_results extraction
     WHERE extraction.source_id = NEW.source_id
       AND extraction.version_id = NEW.version_id
     FOR SHARE;
    SELECT event.* INTO indexing_event
      FROM agent_source_ingestion_outbox event
     WHERE event.event_id = NEW.indexing_event_id
     FOR SHARE;

    IF registered_version.version_id IS NULL
        OR extraction_result.extraction_id IS NULL
        OR indexing_event.event_id IS NULL THEN
        RAISE EXCEPTION 'source indexing receipt lineage is incomplete'
            USING ERRCODE = '23514';
    END IF;
    IF registered_version.status <> 'INDEXING'
        OR registered_version.content_hash IS DISTINCT FROM NEW.raw_content_hash
        OR extraction_result.raw_content_hash IS DISTINCT FROM NEW.raw_content_hash
        OR extraction_result.extracted_content_hash IS DISTINCT FROM NEW.extracted_content_hash
        OR indexing_event.source_id IS DISTINCT FROM NEW.source_id
        OR indexing_event.version_id IS DISTINCT FROM NEW.version_id
        OR indexing_event.stage <> 'INDEXING'
        OR indexing_event.status <> 'CLAIMED'
        OR indexing_event.claim_token IS DISTINCT FROM NEW.claim_token THEN
        RAISE EXCEPTION 'source indexing receipt does not match the active claimed lineage'
            USING ERRCODE = '23514';
    END IF;
    IF NOT EXISTS (
        SELECT 1
        FROM agent_sources source
        JOIN file_metadata file
          ON file.id = extraction_result.file_id
        LEFT JOIN knowledge_pages page
          ON page.id = extraction_result.knowledge_page_id
        WHERE source.source_id = NEW.source_id
          AND source.current_version_id = NEW.version_id
          AND source.deleted_at IS NULL
          AND file.user_name = source.owner_id
          AND file.project_id IS NOT DISTINCT FROM source.project_id
          AND file.space_id IS NOT DISTINCT FROM source.space_id
          AND (
              extraction_result.knowledge_page_id IS NULL
              OR (
                  page.source_file_id = file.id
                  AND page.source_owner_id = source.owner_id
                  AND page.space_id IS NOT DISTINCT FROM file.space_id
              )
          )
    ) THEN
        RAISE EXCEPTION 'source indexing receipt ACL or canonical current-version lineage changed'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END $$;

DROP TRIGGER IF EXISTS trg_agent_source_indexing_receipt_validate
    ON agent_source_indexing_receipts;
CREATE TRIGGER trg_agent_source_indexing_receipt_validate
    BEFORE INSERT ON agent_source_indexing_receipts
    FOR EACH ROW
    EXECUTE FUNCTION validate_agent_source_indexing_receipt();

DROP TRIGGER IF EXISTS trg_agent_source_indexing_receipt_append_only
    ON agent_source_indexing_receipts;
CREATE TRIGGER trg_agent_source_indexing_receipt_append_only
    BEFORE UPDATE OR DELETE ON agent_source_indexing_receipts
    FOR EACH ROW
    EXECUTE FUNCTION reject_agent_source_ingestion_receipt_mutation();

CREATE OR REPLACE FUNCTION enforce_agent_source_ready_indexing_receipt()
RETURNS trigger
LANGUAGE plpgsql
AS $$
BEGIN
    IF NEW.status = 'READY'
        AND (
          EXISTS (
            SELECT 1
              FROM agent_source_file_upload_receipts upload
             WHERE upload.source_id = NEW.source_id
               AND upload.version_id = NEW.version_id
          )
          OR EXISTS (
            SELECT 1
              FROM agent_source_legacy_version_lineage lineage
             WHERE lineage.source_id = NEW.source_id
               AND lineage.version_id = NEW.version_id
          )
        )
        AND NOT EXISTS (
            SELECT 1
              FROM agent_source_indexing_receipts receipt
             WHERE receipt.source_id = NEW.source_id
               AND receipt.version_id = NEW.version_id
               AND receipt.raw_content_hash = NEW.content_hash
        ) THEN
        RAISE EXCEPTION 'file-backed source version cannot become READY without an indexing receipt'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END $$;

DROP TRIGGER IF EXISTS trg_agent_source_ready_indexing_receipt
    ON agent_source_versions;
CREATE TRIGGER trg_agent_source_ready_indexing_receipt
    BEFORE INSERT OR UPDATE OF status ON agent_source_versions
    FOR EACH ROW
    EXECUTE FUNCTION enforce_agent_source_ready_indexing_receipt();

CREATE OR REPLACE FUNCTION enforce_agent_source_ready_when_file_lineage_added()
RETURNS trigger
LANGUAGE plpgsql
AS $$
BEGIN
    IF EXISTS (
        SELECT 1
        FROM agent_source_versions version
        WHERE version.source_id = NEW.source_id
          AND version.version_id = NEW.version_id
          AND version.status = 'READY'
    ) AND NOT EXISTS (
        SELECT 1
        FROM agent_source_indexing_receipts receipt
        WHERE receipt.source_id = NEW.source_id
          AND receipt.version_id = NEW.version_id
    ) THEN
        RAISE EXCEPTION 'file-backed READY source lineage cannot be committed without an indexing receipt'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END $$;

DROP TRIGGER IF EXISTS trg_agent_source_ready_upload_lineage_deferred
    ON agent_source_file_upload_receipts;
CREATE CONSTRAINT TRIGGER trg_agent_source_ready_upload_lineage_deferred
    AFTER INSERT OR UPDATE ON agent_source_file_upload_receipts
    DEFERRABLE INITIALLY DEFERRED
    FOR EACH ROW
    EXECUTE FUNCTION enforce_agent_source_ready_when_file_lineage_added();

DROP TRIGGER IF EXISTS trg_agent_source_ready_legacy_lineage_deferred
    ON agent_source_legacy_version_lineage;
CREATE CONSTRAINT TRIGGER trg_agent_source_ready_legacy_lineage_deferred
    AFTER INSERT OR UPDATE ON agent_source_legacy_version_lineage
    DEFERRABLE INITIALLY DEFERRED
    FOR EACH ROW
    EXECUTE FUNCTION enforce_agent_source_ready_when_file_lineage_added();

COMMENT ON TABLE agent_source_extraction_results IS
    'Immutable parser output checkpoint for restart-safe, idempotent source ingestion.';
COMMENT ON TABLE agent_source_indexing_receipts IS
    'Proof that the exact source version lineage produced at least one indexed vector chunk before READY.';
