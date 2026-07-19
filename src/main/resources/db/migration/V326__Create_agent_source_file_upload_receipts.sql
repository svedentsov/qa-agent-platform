-- Durable idempotency boundary for the legacy FileManager -> Source Registry dual-write.
-- The receipt deliberately keeps the legacy file/page identifiers as compatibility metadata,
-- while source_id/version_id/content_hash remain the canonical indexing and evidence lineage.

CREATE TABLE IF NOT EXISTS agent_source_file_upload_receipts
(
    receipt_id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    file_id UUID NOT NULL,
    knowledge_page_id UUID NOT NULL,
    source_id UUID NOT NULL,
    version_id UUID NOT NULL,
    extraction_event_id UUID NOT NULL,
    storage_uri TEXT NOT NULL,
    content_hash VARCHAR(64) NOT NULL,
    content_size_bytes BIGINT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),

    CONSTRAINT fk_agent_source_file_upload_receipt_version
        FOREIGN KEY (source_id, version_id)
        REFERENCES agent_source_versions(source_id, version_id)
        ON DELETE RESTRICT,
    CONSTRAINT fk_agent_source_file_upload_receipt_event
        FOREIGN KEY (extraction_event_id)
        REFERENCES agent_source_ingestion_outbox(event_id)
        ON DELETE RESTRICT,
    CONSTRAINT uq_agent_source_file_upload_receipt_storage
        UNIQUE (storage_uri),
    CONSTRAINT uq_agent_source_file_upload_receipt_version
        UNIQUE (source_id, version_id),
    CONSTRAINT chk_agent_source_file_upload_receipt_storage_uri
        CHECK (btrim(storage_uri) <> '' AND storage_uri ~ '^[A-Za-z][A-Za-z0-9+.-]*://[^[:space:]]+$'),
    CONSTRAINT chk_agent_source_file_upload_receipt_hash
        CHECK (content_hash ~ '^[0-9a-f]{64}$'),
    CONSTRAINT chk_agent_source_file_upload_receipt_size
        CHECK (content_size_bytes >= 0)
);

CREATE INDEX IF NOT EXISTS idx_agent_source_file_upload_receipts_file
    ON agent_source_file_upload_receipts(file_id, created_at DESC, receipt_id);

CREATE INDEX IF NOT EXISTS idx_agent_source_file_upload_receipts_page
    ON agent_source_file_upload_receipts(knowledge_page_id, created_at DESC, receipt_id);

CREATE OR REPLACE FUNCTION validate_agent_source_file_upload_receipt()
RETURNS trigger
LANGUAGE plpgsql
AS $$
DECLARE
    registered_storage_uri TEXT;
    registered_content_hash VARCHAR(64);
    registered_content_size BIGINT;
    registered_mime_type VARCHAR(255);
    event_source_id UUID;
    event_version_id UUID;
    event_stage VARCHAR(20);
    event_payload JSONB;
    origin_source_id UUID;
BEGIN
    SELECT version.storage_uri, version.content_hash, version.content_size_bytes, version.mime_type
      INTO registered_storage_uri, registered_content_hash, registered_content_size, registered_mime_type
      FROM agent_source_versions version
     WHERE version.source_id = NEW.source_id
       AND version.version_id = NEW.version_id
     FOR SHARE;

    IF NOT FOUND THEN
        RAISE EXCEPTION 'file upload receipt source version does not exist'
            USING ERRCODE = '23503';
    END IF;
    IF NEW.storage_uri IS DISTINCT FROM registered_storage_uri
        OR NEW.content_hash IS DISTINCT FROM registered_content_hash
        OR NEW.content_size_bytes IS DISTINCT FROM registered_content_size THEN
        RAISE EXCEPTION 'file upload receipt does not match immutable source version metadata'
            USING ERRCODE = '23514';
    END IF;

    SELECT event.source_id, event.version_id, event.stage, event.payload
      INTO event_source_id, event_version_id, event_stage, event_payload
      FROM agent_source_ingestion_outbox event
     WHERE event.event_id = NEW.extraction_event_id
     FOR SHARE;

    IF NOT FOUND THEN
        RAISE EXCEPTION 'file upload receipt extraction event does not exist'
            USING ERRCODE = '23503';
    END IF;
    IF event_source_id IS DISTINCT FROM NEW.source_id
        OR event_version_id IS DISTINCT FROM NEW.version_id
        OR event_stage <> 'EXTRACTION' THEN
        RAISE EXCEPTION 'file upload receipt extraction event lineage does not match source version'
            USING ERRCODE = '23514';
    END IF;
    IF event_payload ->> 'sourceId' IS DISTINCT FROM NEW.source_id::text
        OR event_payload ->> 'versionId' IS DISTINCT FROM NEW.version_id::text
        OR event_payload ->> 'contentHash' IS DISTINCT FROM NEW.content_hash
        OR event_payload ->> 'fileId' IS DISTINCT FROM NEW.file_id::text
        OR event_payload ->> 'knowledgePageId' IS DISTINCT FROM NEW.knowledge_page_id::text
        OR event_payload ->> 'storageUri' IS DISTINCT FROM NEW.storage_uri
        OR event_payload ->> 'contentSizeBytes' IS DISTINCT FROM NEW.content_size_bytes::text
        OR event_payload ->> 'mimeType' IS DISTINCT FROM registered_mime_type THEN
        RAISE EXCEPTION 'file upload extraction payload is missing canonical source lineage'
            USING ERRCODE = '23514';
    END IF;

    SELECT origin.source_id
      INTO origin_source_id
      FROM agent_source_legacy_origins origin
     WHERE origin.origin_type = 'FILE_METADATA'
       AND origin.origin_id = NEW.file_id
     FOR SHARE;

    IF NOT FOUND OR origin_source_id IS DISTINCT FROM NEW.source_id THEN
        RAISE EXCEPTION 'file upload receipt does not match canonical FILE_METADATA origin'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END $$;

DROP TRIGGER IF EXISTS trg_agent_source_file_upload_receipt_validate
    ON agent_source_file_upload_receipts;
CREATE TRIGGER trg_agent_source_file_upload_receipt_validate
    BEFORE INSERT ON agent_source_file_upload_receipts
    FOR EACH ROW
    EXECUTE FUNCTION validate_agent_source_file_upload_receipt();

CREATE OR REPLACE FUNCTION reject_agent_source_file_upload_receipt_mutation()
RETURNS trigger
LANGUAGE plpgsql
AS $$
BEGIN
    RAISE EXCEPTION 'agent source file upload receipts are append-only'
        USING ERRCODE = '23514';
END $$;

DROP TRIGGER IF EXISTS trg_agent_source_file_upload_receipt_append_only
    ON agent_source_file_upload_receipts;
CREATE TRIGGER trg_agent_source_file_upload_receipt_append_only
    BEFORE UPDATE OR DELETE ON agent_source_file_upload_receipts
    FOR EACH ROW
    EXECUTE FUNCTION reject_agent_source_file_upload_receipt_mutation();

CREATE OR REPLACE FUNCTION validate_agent_source_file_outbox_lineage()
RETURNS trigger
LANGUAGE plpgsql
AS $$
DECLARE
    receipt agent_source_file_upload_receipts%ROWTYPE;
    registered_mime_type VARCHAR(255);
BEGIN
    SELECT stored_receipt.*
      INTO receipt
      FROM agent_source_file_upload_receipts stored_receipt
     WHERE stored_receipt.source_id = NEW.source_id
       AND stored_receipt.version_id = NEW.version_id
     FOR SHARE;

    IF NOT FOUND THEN
        RETURN NEW;
    END IF;

    SELECT version.mime_type
      INTO registered_mime_type
      FROM agent_source_versions version
     WHERE version.source_id = NEW.source_id
       AND version.version_id = NEW.version_id
     FOR SHARE;

    IF NEW.stage NOT IN ('EXTRACTION', 'INDEXING')
        OR NEW.payload ->> 'sourceId' IS DISTINCT FROM receipt.source_id::text
        OR NEW.payload ->> 'versionId' IS DISTINCT FROM receipt.version_id::text
        OR NEW.payload ->> 'contentHash' IS DISTINCT FROM receipt.content_hash
        OR NEW.payload ->> 'fileId' IS DISTINCT FROM receipt.file_id::text
        OR NEW.payload ->> 'knowledgePageId' IS DISTINCT FROM receipt.knowledge_page_id::text
        OR NEW.payload ->> 'storageUri' IS DISTINCT FROM receipt.storage_uri
        OR NEW.payload ->> 'contentSizeBytes' IS DISTINCT FROM receipt.content_size_bytes::text
        OR NEW.payload ->> 'mimeType' IS DISTINCT FROM registered_mime_type THEN
        RAISE EXCEPTION 'file upload outbox event is missing canonical immutable source lineage'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END $$;

DROP TRIGGER IF EXISTS trg_agent_source_file_outbox_lineage
    ON agent_source_ingestion_outbox;
CREATE TRIGGER trg_agent_source_file_outbox_lineage
    BEFORE INSERT OR UPDATE OF source_id, version_id, stage, payload
    ON agent_source_ingestion_outbox
    FOR EACH ROW
    EXECUTE FUNCTION validate_agent_source_file_outbox_lineage();

COMMENT ON TABLE agent_source_file_upload_receipts IS
    'Append-only idempotency and lineage mapping for each immutable artifact accepted through the legacy FileManager API.';
COMMENT ON COLUMN agent_source_file_upload_receipts.file_id IS
    'Compatibility identifier only. Canonical retrieval/evidence lineage is source_id + version_id + content_hash.';
COMMENT ON COLUMN agent_source_file_upload_receipts.storage_uri IS
    'Internal ArtifactStorage URI. It must never be exposed through SourceHandle, trace, or public API DTOs.';
