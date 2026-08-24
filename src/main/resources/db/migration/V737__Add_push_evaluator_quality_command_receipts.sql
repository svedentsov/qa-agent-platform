-- Durable idempotency receipts shared by evaluator-quality governance commands.

CREATE TABLE push_evaluator_quality_command_receipts
(
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL REFERENCES test_case_projects(id) ON DELETE RESTRICT,
    actor_id VARCHAR(255) NOT NULL,
    command_type VARCHAR(80) NOT NULL,
    idempotency_key_hash CHAR(64) NOT NULL,
    request_hash CHAR(64) NOT NULL,
    resource_id UUID NOT NULL,
    response_json JSONB NOT NULL,
    correlation_id UUID NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,

    CONSTRAINT uq_push_evaluator_quality_command_receipt
        UNIQUE (project_id, actor_id, command_type, idempotency_key_hash),
    CONSTRAINT ck_push_evaluator_quality_command_receipt_values CHECK (
        btrim(actor_id) <> ''
        AND command_type ~ '^[A-Z][A-Z0-9_]{1,79}$'
        AND idempotency_key_hash ~ '^[0-9a-f]{64}$'
        AND request_hash ~ '^[0-9a-f]{64}$'
        AND jsonb_typeof(response_json) = 'object'
    )
);

CREATE INDEX ix_push_evaluator_quality_command_resource
    ON push_evaluator_quality_command_receipts(
        project_id, command_type, resource_id, created_at DESC
    );

CREATE TRIGGER trg_push_evaluator_quality_command_receipts_append_only
    BEFORE UPDATE OR DELETE ON push_evaluator_quality_command_receipts
    FOR EACH ROW EXECUTE FUNCTION reject_pushquality_append_only_mutation();

DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_runtime') THEN
        GRANT SELECT, INSERT ON push_evaluator_quality_command_receipts
            TO qa_runtime;
        REVOKE UPDATE, DELETE ON push_evaluator_quality_command_receipts
            FROM qa_runtime;
    END IF;
END
$$;

COMMENT ON TABLE push_evaluator_quality_command_receipts IS
    'Append-only durable idempotency receipts; a reused key is valid only for the identical canonical request hash.';
