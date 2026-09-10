-- Explicit dataset recovery endpoints serialize each key before any mutation.
-- A key identifies one command globally; actor, project, operation and payload
-- are checked on replay instead of silently establishing a new key scope.
CREATE TABLE push_quality_dataset_mutation_receipts (
    idempotency_key_hash CHAR(64) PRIMARY KEY,
    operation VARCHAR(24) NOT NULL,
    project_id UUID NOT NULL REFERENCES test_case_projects(id) ON DELETE RESTRICT,
    dataset_id UUID REFERENCES push_quality_datasets(id) ON DELETE RESTRICT,
    actor_id VARCHAR(255) NOT NULL,
    request_hash CHAR(64) NOT NULL,
    response_json JSONB NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    CONSTRAINT ck_push_dataset_mutation_receipt_shape CHECK ((
        idempotency_key_hash ~ '^[0-9a-f]{64}$' AND request_hash ~ '^[0-9a-f]{64}$'
        AND btrim(actor_id) <> '' AND jsonb_typeof(response_json) = 'object'
        AND jsonb_typeof(response_json -> 'id') = 'string'
        AND (response_json ->> 'id') ~ '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$'
        AND jsonb_typeof(response_json -> 'projectId') = 'string'
        AND response_json ->> 'projectId' = project_id::text
        AND ((operation = 'CREATE_DATASET' AND dataset_id IS NULL)
            OR (operation IN ('CREATE_ITEM', 'CREATE_REVISION') AND dataset_id IS NOT NULL
                AND jsonb_typeof(response_json -> 'datasetId') = 'string'
                AND response_json ->> 'datasetId' = dataset_id::text))
    ) IS TRUE)
);

CREATE TRIGGER trg_push_dataset_mutation_receipts_append_only
    BEFORE UPDATE OR DELETE ON push_quality_dataset_mutation_receipts
    FOR EACH ROW EXECUTE FUNCTION reject_pushquality_append_only_mutation();

DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_runtime') THEN
        GRANT SELECT, INSERT ON push_quality_dataset_mutation_receipts TO qa_runtime;
    END IF;
END
$$;
