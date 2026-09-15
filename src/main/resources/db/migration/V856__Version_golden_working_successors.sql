-- A readiness pass creates a new, versioned successor candidate. It never
-- overwrites the legacy one-candidate-per-Golden tables and never changes the
-- currently published revision before independent control has passed.
SET LOCAL lock_timeout = '2s';
SET LOCAL statement_timeout = '30s';

CREATE TABLE push_quality_golden_working_successors (
    id UUID PRIMARY KEY,
    readiness_gate_id UUID NOT NULL UNIQUE
        REFERENCES push_quality_golden_working_revision_gates(id) ON DELETE RESTRICT,
    project_id UUID NOT NULL REFERENCES test_case_projects(id) ON DELETE RESTRICT,
    program_id UUID NOT NULL REFERENCES push_quality_golden_programs(id) ON DELETE RESTRICT,
    golden_dataset_id UUID NOT NULL REFERENCES push_quality_golden_datasets(id) ON DELETE RESTRICT,
    dataset_revision_id UUID NOT NULL REFERENCES push_quality_dataset_revisions(id) ON DELETE RESTRICT,
    evaluator_code VARCHAR(120) NOT NULL,
    evaluator_version_id UUID NOT NULL,
    profile_publication_id UUID NOT NULL,
    candidate_hash CHAR(64) NOT NULL,
    state VARCHAR(32) NOT NULL DEFAULT 'CONTROL_PENDING',
    control_dataset_id UUID REFERENCES push_quality_datasets(id) ON DELETE RESTRICT,
    control_revision_id UUID REFERENCES push_quality_dataset_revisions(id) ON DELETE RESTRICT,
    control_run_id UUID REFERENCES push_quality_dataset_test_runs(id) ON DELETE RESTRICT,
    isolation_evidence_hash CHAR(64),
    decision VARCHAR(16),
    failure_code VARCHAR(120),
    released_revision_id UUID REFERENCES push_quality_dataset_revisions(id) ON DELETE RESTRICT,
    released_content_sha256 CHAR(64),
    owner_id VARCHAR(255),
    fence_generation BIGINT NOT NULL DEFAULT 0,
    lease_until TIMESTAMPTZ,
    revision BIGINT NOT NULL DEFAULT 1,
    created_at TIMESTAMPTZ NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,
    completed_at TIMESTAMPTZ,
    CONSTRAINT uq_push_quality_golden_working_successor_revision
        UNIQUE (project_id, golden_dataset_id, dataset_revision_id),
    CONSTRAINT ck_push_quality_golden_working_successor_state CHECK (
        state IN ('CONTROL_PENDING', 'CONTROL_PREPARING', 'CONTROL_RUNNING',
                  'CONTROL_PASSED', 'CONTROL_FAILED', 'RELEASED', 'FAILED')
    ),
    CONSTRAINT ck_push_quality_golden_working_successor_hashes CHECK (
        candidate_hash ~ '^[0-9a-f]{64}$'
        AND (isolation_evidence_hash IS NULL
             OR isolation_evidence_hash ~ '^[0-9a-f]{64}$')
        AND (released_content_sha256 IS NULL
             OR released_content_sha256 ~ '^[0-9a-f]{64}$')
    ),
    CONSTRAINT ck_push_quality_golden_working_successor_fence CHECK (
        fence_generation >= 0 AND revision > 0
        AND ((owner_id IS NULL AND lease_until IS NULL)
             OR (owner_id IS NOT NULL AND lease_until IS NOT NULL))
    ),
    CONSTRAINT ck_push_quality_golden_working_successor_control CHECK (
        (control_dataset_id IS NULL AND control_revision_id IS NULL
            AND control_run_id IS NULL AND isolation_evidence_hash IS NULL)
        OR (control_dataset_id IS NOT NULL AND control_revision_id IS NULL
            AND control_run_id IS NULL AND isolation_evidence_hash IS NULL)
        OR (control_dataset_id IS NOT NULL AND control_revision_id IS NOT NULL
            AND control_run_id IS NULL AND isolation_evidence_hash IS NULL)
        OR (control_dataset_id IS NOT NULL AND control_revision_id IS NOT NULL
            AND control_run_id IS NULL AND isolation_evidence_hash IS NOT NULL)
        OR (control_dataset_id IS NOT NULL AND control_revision_id IS NOT NULL
            AND control_run_id IS NOT NULL AND isolation_evidence_hash IS NOT NULL)
    ),
    CONSTRAINT ck_push_quality_golden_working_successor_terminal CHECK (
        (state IN ('CONTROL_PENDING', 'CONTROL_PREPARING', 'CONTROL_RUNNING')
            AND decision IS NULL AND failure_code IS NULL AND completed_at IS NULL
            AND released_revision_id IS NULL AND released_content_sha256 IS NULL)
        OR (state IN ('CONTROL_PASSED', 'RELEASED')
            AND decision = 'APPROVED' AND failure_code IS NULL
            AND completed_at IS NOT NULL)
        OR (state = 'CONTROL_FAILED'
            AND decision = 'REJECTED' AND failure_code IS NOT NULL
            AND completed_at IS NOT NULL
            AND released_revision_id IS NULL AND released_content_sha256 IS NULL)
        OR (state = 'FAILED' AND decision IS NULL AND failure_code IS NOT NULL
            AND completed_at IS NOT NULL
            AND released_revision_id IS NULL AND released_content_sha256 IS NULL)
    ),
    CONSTRAINT ck_push_quality_golden_working_successor_release CHECK (
        (state = 'RELEASED' AND released_revision_id = dataset_revision_id
            AND released_content_sha256 IS NOT NULL)
        OR (state <> 'RELEASED' AND released_revision_id IS NULL
            AND released_content_sha256 IS NULL)
    )
);

CREATE INDEX ix_push_quality_golden_working_successor_pending
    ON push_quality_golden_working_successors
    (state, lease_until, updated_at, id)
    WHERE state IN ('CONTROL_PENDING', 'CONTROL_PREPARING', 'CONTROL_RUNNING');

CREATE TABLE push_quality_golden_working_control_isolation_receipts (
    id UUID PRIMARY KEY,
    successor_id UUID NOT NULL UNIQUE
        REFERENCES push_quality_golden_working_successors(id) ON DELETE RESTRICT,
    project_id UUID NOT NULL REFERENCES test_case_projects(id) ON DELETE RESTRICT,
    golden_dataset_id UUID NOT NULL REFERENCES push_quality_golden_datasets(id) ON DELETE RESTRICT,
    evaluator_code VARCHAR(120) NOT NULL,
    evaluator_version_id UUID NOT NULL,
    profile_publication_id UUID NOT NULL,
    control_dataset_id UUID NOT NULL REFERENCES push_quality_datasets(id) ON DELETE RESTRICT,
    control_revision_id UUID NOT NULL REFERENCES push_quality_dataset_revisions(id) ON DELETE RESTRICT,
    control_content_sha256 CHAR(64) NOT NULL,
    item_count INTEGER NOT NULL CHECK (item_count >= 120),
    binding_canonical_json TEXT NOT NULL,
    binding_hash CHAR(64) NOT NULL,
    evidence_canonical_json TEXT NOT NULL,
    evidence_hash CHAR(64) NOT NULL,
    reference_scope_hash CHAR(64) NOT NULL,
    request_hash CHAR(64) NOT NULL,
    audited_by VARCHAR(255) NOT NULL,
    audited_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT uq_push_quality_golden_working_control_receipt_revision
        UNIQUE (successor_id, control_revision_id),
    CONSTRAINT ck_push_quality_golden_working_control_receipt_hashes CHECK (
        control_content_sha256 ~ '^[0-9a-f]{64}$'
        AND binding_hash = encode(digest(convert_to(binding_canonical_json, 'UTF8'), 'sha256'), 'hex')
        AND evidence_hash = encode(digest(convert_to(evidence_canonical_json, 'UTF8'), 'sha256'), 'hex')
        AND reference_scope_hash ~ '^[0-9a-f]{64}$'
        AND request_hash ~ '^[0-9a-f]{64}$'
    )
);

CREATE FUNCTION validate_push_quality_golden_working_control_v856()
RETURNS TRIGGER LANGUAGE plpgsql AS $$
DECLARE
    evidence JSONB := NEW.evidence_canonical_json::JSONB;
BEGIN
    IF NOT EXISTS (
        SELECT 1
          FROM push_quality_golden_working_successors successor
          JOIN push_quality_golden_working_revision_gates gate
            ON gate.id = successor.readiness_gate_id
          JOIN push_quality_dataset_revisions revision
            ON revision.id = NEW.control_revision_id
           AND revision.project_id = successor.project_id
           AND revision.dataset_id = NEW.control_dataset_id
           AND revision.purpose = 'HELD_OUT'
           AND revision.contamination_status = 'CLEAN'
           AND revision.content_sha256 = NEW.control_content_sha256
           AND revision.item_count = NEW.item_count
          JOIN push_quality_datasets dataset
            ON dataset.id = revision.dataset_id
           AND dataset.project_id = revision.project_id
           AND dataset.status = 'ACTIVE'
         WHERE successor.id = NEW.successor_id
           AND successor.state = 'CONTROL_PREPARING'
           AND successor.project_id = NEW.project_id
           AND successor.golden_dataset_id = NEW.golden_dataset_id
           AND successor.evaluator_code = NEW.evaluator_code
           AND successor.evaluator_version_id = NEW.evaluator_version_id
           AND successor.profile_publication_id = NEW.profile_publication_id
           AND successor.dataset_revision_id <> NEW.control_revision_id
           AND successor.golden_dataset_id <> NEW.control_dataset_id
           AND gate.state = 'READINESS_PASSED'
    ) OR evidence ->> 'schemaVersion'
            IS DISTINCT FROM 'ai-operated-golden-control-isolation-evidence-v1'
       OR evidence ->> 'projectId' IS DISTINCT FROM NEW.project_id::text
       OR evidence ->> 'goldenDatasetId' IS DISTINCT FROM NEW.golden_dataset_id::text
       OR evidence ->> 'controlDatasetId' IS DISTINCT FROM NEW.control_dataset_id::text
       OR evidence ->> 'controlRevisionId' IS DISTINCT FROM NEW.control_revision_id::text
       OR evidence ->> 'bindingHash' IS DISTINCT FROM NEW.binding_hash
       OR evidence ->> 'referenceScopeHash' IS DISTINCT FROM NEW.reference_scope_hash
       OR evidence ->> 'sourceCount' IS DISTINCT FROM NEW.item_count::text
       OR evidence ->> 'status' IS DISTINCT FROM 'PASSED'
       OR evidence -> 'containsSourceContent' IS DISTINCT FROM 'false'::jsonb
       OR evidence -> 'checks' IS DISTINCT FROM
            '["EXACT","NORMALIZED","SEMANTIC","TEMPLATE","NEAR"]'::jsonb
    THEN
        RAISE EXCEPTION 'GOLDEN_WORKING_CONTROL_ISOLATION_INVALID'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END
$$;

CREATE TRIGGER trg_push_quality_golden_working_control_validate_v856
BEFORE INSERT ON push_quality_golden_working_control_isolation_receipts
FOR EACH ROW EXECUTE FUNCTION validate_push_quality_golden_working_control_v856();

CREATE FUNCTION reject_push_quality_golden_working_control_mutation_v856()
RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN
    RAISE EXCEPTION 'GOLDEN_WORKING_CONTROL_RECEIPT_IMMUTABLE'
        USING ERRCODE = '23514';
END
$$;

CREATE TRIGGER trg_push_quality_golden_working_control_immutable_v856
BEFORE UPDATE OR DELETE ON push_quality_golden_working_control_isolation_receipts
FOR EACH ROW EXECUTE FUNCTION reject_push_quality_golden_working_control_mutation_v856();

CREATE FUNCTION guard_push_quality_golden_working_successor_v856()
RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN
    IF TG_OP = 'DELETE' THEN
        RAISE EXCEPTION 'GOLDEN_WORKING_SUCCESSOR_IMMUTABLE' USING ERRCODE = '23514';
    END IF;
    IF TG_OP = 'UPDATE' AND (
        (NEW.id, NEW.readiness_gate_id, NEW.project_id, NEW.program_id,
         NEW.golden_dataset_id, NEW.dataset_revision_id, NEW.evaluator_code,
         NEW.evaluator_version_id, NEW.profile_publication_id,
         NEW.candidate_hash, NEW.created_at)
        IS DISTINCT FROM
        (OLD.id, OLD.readiness_gate_id, OLD.project_id, OLD.program_id,
         OLD.golden_dataset_id, OLD.dataset_revision_id, OLD.evaluator_code,
         OLD.evaluator_version_id, OLD.profile_publication_id,
         OLD.candidate_hash, OLD.created_at)
        OR OLD.state IN ('CONTROL_FAILED', 'RELEASED', 'FAILED')
        OR NEW.revision <> OLD.revision + 1
        OR NEW.fence_generation < OLD.fence_generation
        OR (OLD.control_dataset_id IS NOT NULL
            AND NEW.control_dataset_id IS DISTINCT FROM OLD.control_dataset_id)
        OR (OLD.control_revision_id IS NOT NULL
            AND NEW.control_revision_id IS DISTINCT FROM OLD.control_revision_id)
        OR (OLD.control_run_id IS NOT NULL
            AND NEW.control_run_id IS DISTINCT FROM OLD.control_run_id)
        OR (OLD.isolation_evidence_hash IS NOT NULL
            AND NEW.isolation_evidence_hash IS DISTINCT FROM OLD.isolation_evidence_hash)
    ) THEN
        RAISE EXCEPTION 'GOLDEN_WORKING_SUCCESSOR_IMMUTABLE' USING ERRCODE = '23514';
    END IF;
    IF NOT EXISTS (
        SELECT 1
          FROM push_quality_golden_working_revision_gates gate
         WHERE gate.id = NEW.readiness_gate_id
           AND gate.state = 'READINESS_PASSED'
           AND gate.project_id = NEW.project_id
           AND gate.program_id = NEW.program_id
           AND gate.golden_dataset_id = NEW.golden_dataset_id
           AND gate.dataset_revision_id = NEW.dataset_revision_id
           AND gate.evaluator_code = NEW.evaluator_code
           AND gate.evaluator_version_id = NEW.evaluator_version_id
           AND gate.profile_publication_id = NEW.profile_publication_id
    ) THEN
        RAISE EXCEPTION 'GOLDEN_WORKING_SUCCESSOR_READINESS_REQUIRED'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END
$$;

CREATE TRIGGER trg_push_quality_golden_working_successor_v856
BEFORE INSERT OR UPDATE OR DELETE ON push_quality_golden_working_successors
FOR EACH ROW EXECUTE FUNCTION guard_push_quality_golden_working_successor_v856();

COMMENT ON TABLE push_quality_golden_working_successors IS
    'Versioned DB-only successor lifecycle. Contains IDs, hashes and status only; independent control is mandatory before release.';

DO $migration$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_runtime') THEN
        GRANT SELECT, INSERT, UPDATE ON TABLE
            push_quality_golden_working_successors TO qa_runtime;
        GRANT SELECT, INSERT ON TABLE
            push_quality_golden_working_control_isolation_receipts TO qa_runtime;
    END IF;
END
$migration$;
