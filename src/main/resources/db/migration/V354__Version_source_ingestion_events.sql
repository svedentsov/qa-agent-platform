-- ORCH-308: make the process-boundary event contract explicit without changing
-- existing queue operations or requiring a coordinated old/new application rollout.

ALTER TABLE agent_source_ingestion_outbox
    ADD COLUMN IF NOT EXISTS event_schema_version INTEGER NOT NULL DEFAULT 1;

ALTER TABLE agent_source_ingestion_outbox
    ADD COLUMN IF NOT EXISTS event_type VARCHAR(64)
        GENERATED ALWAYS AS (
            CASE stage
                WHEN 'EXTRACTION' THEN 'EXTRACTION_REQUESTED'
                WHEN 'INDEXING' THEN 'INDEXING_REQUESTED'
                ELSE 'UNSUPPORTED'
            END
        ) STORED;

ALTER TABLE agent_source_ingestion_outbox
    DROP CONSTRAINT IF EXISTS chk_agent_source_ingestion_event_schema;
ALTER TABLE agent_source_ingestion_outbox
    ADD CONSTRAINT chk_agent_source_ingestion_event_schema CHECK (
        event_schema_version = 1
        AND event_type IN ('EXTRACTION_REQUESTED', 'INDEXING_REQUESTED')
        AND (
            (stage = 'EXTRACTION' AND event_type = 'EXTRACTION_REQUESTED')
            OR (stage = 'INDEXING' AND event_type = 'INDEXING_REQUESTED')
        )
    );

CREATE OR REPLACE FUNCTION guard_agent_source_ingestion_event_identity()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    IF NEW.source_id IS DISTINCT FROM OLD.source_id
       OR NEW.version_id IS DISTINCT FROM OLD.version_id
       OR NEW.stage IS DISTINCT FROM OLD.stage
       OR NEW.event_schema_version IS DISTINCT FROM OLD.event_schema_version
       OR NEW.idempotency_key IS DISTINCT FROM OLD.idempotency_key
       OR NEW.payload IS DISTINCT FROM OLD.payload THEN
        RAISE EXCEPTION 'source ingestion event identity and payload are immutable'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

DROP TRIGGER IF EXISTS trg_guard_agent_source_ingestion_event_identity
    ON agent_source_ingestion_outbox;
CREATE TRIGGER trg_guard_agent_source_ingestion_event_identity
BEFORE UPDATE OF source_id, version_id, stage, event_schema_version, idempotency_key, payload
ON agent_source_ingestion_outbox
FOR EACH ROW
EXECUTE FUNCTION guard_agent_source_ingestion_event_identity();

COMMENT ON COLUMN agent_source_ingestion_outbox.event_schema_version IS
    'Explicit version of the source-ingestion process-boundary event contract.';
COMMENT ON COLUMN agent_source_ingestion_outbox.event_type IS
    'Stable event name derived from the immutable ingestion stage.';
