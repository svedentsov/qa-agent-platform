-- Immutable, short-lived resolution snapshots separating read-only preflight
-- from the explicit comparison command.

CREATE TABLE push_evaluator_quality_preflights
(
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL REFERENCES test_case_projects(id) ON DELETE RESTRICT,
    evaluator_code VARCHAR(120) NOT NULL,
    actor_id VARCHAR(255) NOT NULL,
    request_json JSONB NOT NULL,
    request_hash CHAR(64) NOT NULL,
    resolved_json JSONB NOT NULL,
    resolved_hash CHAR(64) NOT NULL,
    eligible BOOLEAN NOT NULL,
    reason_codes JSONB NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    expires_at TIMESTAMPTZ NOT NULL,

    CONSTRAINT uq_push_evaluator_quality_preflight_scope
        UNIQUE (id, project_id, evaluator_code, actor_id),
    CONSTRAINT ck_push_evaluator_quality_preflight_values CHECK (
        evaluator_code ~ '^[A-Z][A-Z0-9_]{1,119}$'
        AND btrim(actor_id) <> ''
        AND jsonb_typeof(request_json) = 'object'
        AND request_hash ~ '^[0-9a-f]{64}$'
        AND jsonb_typeof(resolved_json) = 'object'
        AND resolved_hash ~ '^[0-9a-f]{64}$'
        AND jsonb_typeof(reason_codes) = 'array'
        AND expires_at > created_at
    )
);

CREATE INDEX ix_push_evaluator_quality_preflight_lookup
    ON push_evaluator_quality_preflights(
        project_id, evaluator_code, actor_id, expires_at DESC, id
    );

CREATE TRIGGER trg_push_evaluator_quality_preflights_append_only
    BEFORE UPDATE OR DELETE ON push_evaluator_quality_preflights
    FOR EACH ROW EXECUTE FUNCTION reject_pushquality_append_only_mutation();

DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_runtime') THEN
        GRANT SELECT, INSERT ON push_evaluator_quality_preflights TO qa_runtime;
        REVOKE UPDATE, DELETE ON push_evaluator_quality_preflights FROM qa_runtime;
    END IF;
END
$$;

COMMENT ON TABLE push_evaluator_quality_preflights IS
    'Immutable resolved selector snapshots. They never launch runs; only an explicit idempotent create command consumes their facts.';
