-- Immutable dataset revisions and trusted test-run orchestration.
-- Dataset oracles stay in server-owned snapshots and are never copied into
-- operational Push Quality source artifacts.

CREATE TABLE push_quality_dataset_revisions (
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL REFERENCES test_case_projects(id) ON DELETE RESTRICT,
    dataset_id UUID NOT NULL REFERENCES push_quality_datasets(id) ON DELETE RESTRICT,
    revision_number BIGINT NOT NULL,
    dataset_revision BIGINT NOT NULL,
    purpose VARCHAR(24) NOT NULL,
    item_count INTEGER NOT NULL,
    content_sha256 CHAR(64) NOT NULL,
    created_by VARCHAR(255) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT uq_push_quality_dataset_revision_number
        UNIQUE (dataset_id, revision_number),
    CONSTRAINT uq_push_quality_dataset_revision_content
        UNIQUE (dataset_id, content_sha256),
    CONSTRAINT ck_push_quality_dataset_revision_values CHECK (
        revision_number > 0 AND dataset_revision > 0 AND item_count > 0
        AND purpose IN ('REGRESSION', 'CALIBRATION', 'HELD_OUT')
        AND content_sha256 ~ '^[0-9a-f]{64}$'
    )
);

CREATE TABLE push_quality_dataset_revision_items (
    revision_id UUID NOT NULL REFERENCES push_quality_dataset_revisions(id) ON DELETE RESTRICT,
    item_id UUID NOT NULL REFERENCES push_quality_dataset_items(id) ON DELETE RESTRICT,
    ordinal INTEGER NOT NULL,
    item_revision BIGINT NOT NULL,
    item_name VARCHAR(160) NOT NULL,
    input_snapshot JSONB NOT NULL,
    oracle_snapshot JSONB NOT NULL,
    label_status VARCHAR(16) NOT NULL,
    PRIMARY KEY (revision_id, item_id),
    CONSTRAINT uq_push_quality_dataset_revision_item_ordinal
        UNIQUE (revision_id, ordinal),
    CONSTRAINT ck_push_quality_dataset_revision_item_values CHECK (
        ordinal > 0 AND item_revision > 0
        AND label_status IN ('LABELED', 'REVIEWED', 'ADJUDICATED')
        AND jsonb_typeof(input_snapshot) = 'object'
        AND jsonb_typeof(oracle_snapshot) = 'object'
    )
);

CREATE TABLE push_quality_dataset_test_suites (
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL REFERENCES test_case_projects(id) ON DELETE RESTRICT,
    name VARCHAR(160) NOT NULL,
    status VARCHAR(24) NOT NULL,
    revision BIGINT NOT NULL DEFAULT 1,
    request_fingerprint CHAR(64) NOT NULL,
    idempotency_key_hash CHAR(64) NOT NULL,
    summary JSONB,
    failure_code VARCHAR(120),
    created_by VARCHAR(255) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,
    completed_at TIMESTAMPTZ,
    CONSTRAINT uq_push_quality_dataset_suite_idempotency
        UNIQUE (project_id, created_by, idempotency_key_hash),
    CONSTRAINT ck_push_quality_dataset_suite_status CHECK (
        status IN ('PREPARING', 'RUNNING', 'COMPLETED', 'PARTIAL', 'FAILED')
    ),
    CONSTRAINT ck_push_quality_dataset_suite_shape CHECK (
        revision > 0
        AND request_fingerprint ~ '^[0-9a-f]{64}$'
        AND idempotency_key_hash ~ '^[0-9a-f]{64}$'
        AND (summary IS NULL OR jsonb_typeof(summary) = 'object')
    )
);

CREATE TABLE push_quality_dataset_test_runs (
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL REFERENCES test_case_projects(id) ON DELETE RESTRICT,
    dataset_id UUID NOT NULL REFERENCES push_quality_datasets(id) ON DELETE RESTRICT,
    dataset_revision_id UUID NOT NULL REFERENCES push_quality_dataset_revisions(id) ON DELETE RESTRICT,
    suite_id UUID REFERENCES push_quality_dataset_test_suites(id) ON DELETE RESTRICT,
    parent_run_id UUID REFERENCES push_quality_dataset_test_runs(id) ON DELETE RESTRICT,
    operational_run_id UUID REFERENCES push_evaluation_runs(id) ON DELETE RESTRICT,
    profile_publication_id UUID NOT NULL REFERENCES push_evaluator_profile_publications(id) ON DELETE RESTRICT,
    profile_id UUID NOT NULL,
    profile_version BIGINT NOT NULL,
    execution_plan_digest CHAR(64) NOT NULL,
    run_plan JSONB NOT NULL,
    purpose VARCHAR(24) NOT NULL,
    status VARCHAR(24) NOT NULL,
    revision BIGINT NOT NULL DEFAULT 1,
    attempt INTEGER NOT NULL DEFAULT 1,
    item_count INTEGER NOT NULL,
    completed_item_count INTEGER NOT NULL DEFAULT 0,
    failed_item_count INTEGER NOT NULL DEFAULT 0,
    request_fingerprint CHAR(64) NOT NULL,
    idempotency_key_hash CHAR(64) NOT NULL,
    metrics JSONB,
    failure_code VARCHAR(120),
    created_by VARCHAR(255) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    started_at TIMESTAMPTZ,
    updated_at TIMESTAMPTZ NOT NULL,
    completed_at TIMESTAMPTZ,
    CONSTRAINT uq_push_quality_dataset_test_run_idempotency
        UNIQUE (project_id, created_by, idempotency_key_hash),
    CONSTRAINT ck_push_quality_dataset_test_run_status CHECK (
        status IN ('PREPARING', 'RUNNING', 'COMPLETED', 'PARTIAL', 'FAILED')
    ),
    CONSTRAINT ck_push_quality_dataset_test_run_shape CHECK (
        profile_version > 0 AND revision > 0 AND attempt > 0 AND item_count > 0
        AND completed_item_count BETWEEN 0 AND item_count
        AND failed_item_count BETWEEN 0 AND item_count
        AND purpose IN ('REGRESSION', 'CALIBRATION', 'HELD_OUT')
        AND execution_plan_digest ~ '^[0-9a-f]{64}$'
        AND request_fingerprint ~ '^[0-9a-f]{64}$'
        AND idempotency_key_hash ~ '^[0-9a-f]{64}$'
        AND jsonb_typeof(run_plan) = 'object'
        AND (metrics IS NULL OR jsonb_typeof(metrics) = 'object')
    )
);

CREATE TABLE push_quality_dataset_test_run_items (
    run_id UUID NOT NULL REFERENCES push_quality_dataset_test_runs(id) ON DELETE RESTRICT,
    revision_item_id UUID NOT NULL,
    ordinal INTEGER NOT NULL,
    item_snapshot JSONB NOT NULL,
    status VARCHAR(24) NOT NULL DEFAULT 'QUEUED',
    prediction JSONB,
    quality JSONB,
    error_code VARCHAR(120),
    started_at TIMESTAMPTZ,
    completed_at TIMESTAMPTZ,
    PRIMARY KEY (run_id, revision_item_id),
    CONSTRAINT uq_push_quality_dataset_test_run_item_ordinal UNIQUE (run_id, ordinal),
    CONSTRAINT ck_push_quality_dataset_test_run_item_shape CHECK (
        ordinal > 0
        AND status IN ('QUEUED', 'RUNNING', 'COMPLETED', 'FAILED')
        AND jsonb_typeof(item_snapshot) = 'object'
        AND (prediction IS NULL OR jsonb_typeof(prediction) = 'object')
        AND (quality IS NULL OR jsonb_typeof(quality) = 'object')
    )
);

CREATE INDEX ix_push_quality_dataset_revisions_dataset
    ON push_quality_dataset_revisions(project_id, dataset_id, revision_number DESC);
CREATE INDEX ix_push_quality_dataset_test_runs_dataset
    ON push_quality_dataset_test_runs(project_id, dataset_id, created_at DESC, id);
CREATE INDEX ix_push_quality_dataset_test_runs_worker
    ON push_quality_dataset_test_runs(status, updated_at, id)
    WHERE status IN ('PREPARING', 'RUNNING');
CREATE INDEX ix_push_quality_dataset_test_suites_worker
    ON push_quality_dataset_test_suites(status, updated_at, id)
    WHERE status IN ('PREPARING', 'RUNNING');

COMMENT ON TABLE push_quality_dataset_revision_items IS
    'Immutable server-side input and oracle snapshots. Oracle data must never enter an operational evaluator payload.';
COMMENT ON TABLE push_quality_dataset_test_runs IS
    'Reproducible dataset run plan linked to a trusted operational Push Quality run.';

CREATE TRIGGER trg_push_quality_dataset_revisions_append_only
    BEFORE UPDATE OR DELETE ON push_quality_dataset_revisions
    FOR EACH ROW
    EXECUTE FUNCTION reject_pushquality_append_only_mutation();

CREATE TRIGGER trg_push_quality_dataset_revision_items_append_only
    BEFORE UPDATE OR DELETE ON push_quality_dataset_revision_items
    FOR EACH ROW
    EXECUTE FUNCTION reject_pushquality_append_only_mutation();

CREATE FUNCTION guard_push_quality_dataset_test_suite_update()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    IF NEW.id IS DISTINCT FROM OLD.id
       OR NEW.project_id IS DISTINCT FROM OLD.project_id
       OR NEW.name IS DISTINCT FROM OLD.name
       OR NEW.request_fingerprint IS DISTINCT FROM OLD.request_fingerprint
       OR NEW.idempotency_key_hash IS DISTINCT FROM OLD.idempotency_key_hash
       OR NEW.created_by IS DISTINCT FROM OLD.created_by
       OR NEW.created_at IS DISTINCT FROM OLD.created_at THEN
        RAISE EXCEPTION 'Push Quality dataset suite identity and request are immutable'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_push_quality_dataset_test_suites_guard
    BEFORE UPDATE ON push_quality_dataset_test_suites
    FOR EACH ROW
    EXECUTE FUNCTION guard_push_quality_dataset_test_suite_update();

CREATE FUNCTION guard_push_quality_dataset_test_run_update()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    IF NEW.id IS DISTINCT FROM OLD.id
       OR NEW.project_id IS DISTINCT FROM OLD.project_id
       OR NEW.dataset_id IS DISTINCT FROM OLD.dataset_id
       OR NEW.dataset_revision_id IS DISTINCT FROM OLD.dataset_revision_id
       OR NEW.suite_id IS DISTINCT FROM OLD.suite_id
       OR NEW.parent_run_id IS DISTINCT FROM OLD.parent_run_id
       OR NEW.profile_publication_id IS DISTINCT FROM OLD.profile_publication_id
       OR NEW.profile_id IS DISTINCT FROM OLD.profile_id
       OR NEW.profile_version IS DISTINCT FROM OLD.profile_version
       OR NEW.execution_plan_digest IS DISTINCT FROM OLD.execution_plan_digest
       OR NEW.run_plan IS DISTINCT FROM OLD.run_plan
       OR NEW.purpose IS DISTINCT FROM OLD.purpose
       OR NEW.attempt IS DISTINCT FROM OLD.attempt
       OR NEW.item_count IS DISTINCT FROM OLD.item_count
       OR NEW.request_fingerprint IS DISTINCT FROM OLD.request_fingerprint
       OR NEW.idempotency_key_hash IS DISTINCT FROM OLD.idempotency_key_hash
       OR NEW.created_by IS DISTINCT FROM OLD.created_by
       OR NEW.created_at IS DISTINCT FROM OLD.created_at THEN
        RAISE EXCEPTION 'Push Quality dataset run plan is immutable'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_push_quality_dataset_test_runs_guard
    BEFORE UPDATE ON push_quality_dataset_test_runs
    FOR EACH ROW
    EXECUTE FUNCTION guard_push_quality_dataset_test_run_update();

CREATE FUNCTION guard_push_quality_dataset_test_run_item_update()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    IF NEW.run_id IS DISTINCT FROM OLD.run_id
       OR NEW.revision_item_id IS DISTINCT FROM OLD.revision_item_id
       OR NEW.ordinal IS DISTINCT FROM OLD.ordinal
       OR NEW.item_snapshot IS DISTINCT FROM OLD.item_snapshot THEN
        RAISE EXCEPTION 'Push Quality dataset run item snapshot is immutable'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_push_quality_dataset_test_run_items_guard
    BEFORE UPDATE ON push_quality_dataset_test_run_items
    FOR EACH ROW
    EXECUTE FUNCTION guard_push_quality_dataset_test_run_item_update();

DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_runtime') THEN
        REVOKE DELETE ON TABLE
            push_quality_datasets,
            push_quality_dataset_items,
            push_quality_dataset_quality_runs,
            push_quality_dataset_predictions,
            push_quality_dataset_revisions,
            push_quality_dataset_revision_items,
            push_quality_dataset_test_suites,
            push_quality_dataset_test_runs,
            push_quality_dataset_test_run_items
        FROM qa_runtime;
        REVOKE UPDATE ON TABLE
            push_quality_dataset_revisions,
            push_quality_dataset_revision_items
        FROM qa_runtime;
        GRANT SELECT, INSERT ON TABLE
            push_quality_dataset_revisions,
            push_quality_dataset_revision_items
        TO qa_runtime;
        GRANT SELECT, INSERT, UPDATE ON TABLE
            push_quality_dataset_test_suites,
            push_quality_dataset_test_runs,
            push_quality_dataset_test_run_items
        TO qa_runtime;
    END IF;
END
$$;
