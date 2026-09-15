-- Durable, server-owned gate for an editable Golden dataset revision.
-- It deliberately stops at READINESS_PASSED: independent control and release
-- remain separate mandatory states and cannot be inferred from a completed run.
SET LOCAL lock_timeout = '2s';
SET LOCAL statement_timeout = '30s';

CREATE TABLE push_quality_golden_working_revision_gates (
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL REFERENCES test_case_projects(id) ON DELETE RESTRICT,
    program_id UUID NOT NULL REFERENCES push_quality_golden_programs(id) ON DELETE RESTRICT,
    golden_dataset_id UUID NOT NULL REFERENCES push_quality_golden_datasets(id) ON DELETE RESTRICT,
    dataset_revision_id UUID NOT NULL REFERENCES push_quality_dataset_revisions(id) ON DELETE RESTRICT,
    dataset_revision BIGINT NOT NULL,
    dataset_content_sha256 CHAR(64) NOT NULL,
    evaluator_code VARCHAR(120) NOT NULL,
    evaluator_version_id UUID NOT NULL,
    profile_publication_id UUID NOT NULL,
    test_run_id UUID NOT NULL REFERENCES push_quality_dataset_test_runs(id) ON DELETE RESTRICT,
    state VARCHAR(32) NOT NULL,
    failure_code VARCHAR(120),
    readiness_summary JSONB,
    owner_id VARCHAR(255),
    fence_generation BIGINT NOT NULL DEFAULT 0,
    lease_until TIMESTAMPTZ,
    revision BIGINT NOT NULL DEFAULT 1,
    created_at TIMESTAMPTZ NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,
    completed_at TIMESTAMPTZ,
    CONSTRAINT uq_push_quality_golden_working_gate_revision
        UNIQUE (project_id, golden_dataset_id, dataset_revision_id),
    CONSTRAINT uq_push_quality_golden_working_gate_run UNIQUE (test_run_id),
    CONSTRAINT ck_push_quality_golden_working_gate_state CHECK (
        state IN ('EVALUATING', 'READINESS_PASSED', 'READINESS_FAILED')
    ),
    CONSTRAINT ck_push_quality_golden_working_gate_revision CHECK (
        dataset_revision > 0 AND revision > 0 AND fence_generation >= 0
    ),
    CONSTRAINT ck_push_quality_golden_working_gate_hash CHECK (
        dataset_content_sha256 ~ '^[0-9a-f]{64}$'
    ),
    CONSTRAINT ck_push_quality_golden_working_gate_terminal CHECK (
        (state = 'EVALUATING' AND failure_code IS NULL
            AND readiness_summary IS NULL AND completed_at IS NULL)
        OR (state = 'READINESS_PASSED' AND failure_code IS NULL
            AND readiness_summary IS NOT NULL AND completed_at IS NOT NULL)
        OR (state = 'READINESS_FAILED' AND failure_code IS NOT NULL
            AND readiness_summary IS NOT NULL AND completed_at IS NOT NULL)
    ),
    CONSTRAINT ck_push_quality_golden_working_gate_lease CHECK (
        (owner_id IS NULL AND lease_until IS NULL)
        OR (owner_id IS NOT NULL AND lease_until IS NOT NULL)
    )
);

CREATE INDEX ix_push_quality_golden_working_gate_pending
    ON push_quality_golden_working_revision_gates
    (state, lease_until, updated_at, id);

COMMENT ON TABLE push_quality_golden_working_revision_gates IS
    'DB-only successor readiness state. No test values, model payloads or caller-owned bindings.';

DO $migration$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_runtime') THEN
        GRANT SELECT, INSERT, UPDATE ON TABLE
            push_quality_golden_working_revision_gates TO qa_runtime;
    END IF;
END
$migration$;
