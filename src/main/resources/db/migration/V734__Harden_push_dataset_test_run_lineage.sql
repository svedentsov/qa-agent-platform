-- Approval-grade hardening of the V613/V614 dataset evidence authority.
-- Additive V1 compatibility is preserved; comparison workers use the exact
-- normalized binding table introduced at the end of this migration.

ALTER TABLE push_quality_datasets
    DROP CONSTRAINT ck_push_quality_dataset_purpose,
    ADD CONSTRAINT ck_push_quality_dataset_purpose
        CHECK (purpose IN (
            'REGRESSION', 'CALIBRATION', 'HELD_OUT',
            'PRODUCTION_MONITORING'
        )) NOT VALID,
    ADD CONSTRAINT uq_push_quality_dataset_project_scope
        UNIQUE (id, project_id);
ALTER TABLE push_quality_datasets
    VALIDATE CONSTRAINT ck_push_quality_dataset_purpose;

ALTER TABLE push_quality_dataset_quality_runs
    DROP CONSTRAINT ck_push_quality_dataset_run_purpose,
    ADD CONSTRAINT ck_push_quality_dataset_run_purpose
        CHECK (purpose IN (
            'REGRESSION', 'CALIBRATION', 'HELD_OUT',
            'PRODUCTION_MONITORING'
        )) NOT VALID;
ALTER TABLE push_quality_dataset_quality_runs
    VALIDATE CONSTRAINT ck_push_quality_dataset_run_purpose;

ALTER TABLE push_quality_dataset_revisions
    DROP CONSTRAINT ck_push_quality_dataset_revision_values,
    ADD CONSTRAINT ck_push_quality_dataset_revision_values CHECK (
        revision_number > 0 AND dataset_revision > 0 AND item_count > 0
        AND purpose IN (
            'REGRESSION', 'CALIBRATION', 'HELD_OUT',
            'PRODUCTION_MONITORING'
        )
        AND content_sha256 ~ '^[0-9a-f]{64}$'
    ) NOT VALID,
    ADD CONSTRAINT uq_push_quality_dataset_revision_project_scope
        UNIQUE (id, project_id, dataset_id);
ALTER TABLE push_quality_dataset_revisions
    VALIDATE CONSTRAINT ck_push_quality_dataset_revision_values;

ALTER TABLE push_quality_dataset_test_runs
    DROP CONSTRAINT ck_push_quality_dataset_test_run_shape,
    ADD CONSTRAINT ck_push_quality_dataset_test_run_shape CHECK (
        profile_version > 0 AND revision > 0 AND attempt > 0 AND item_count > 0
        AND completed_item_count BETWEEN 0 AND item_count
        AND failed_item_count BETWEEN 0 AND item_count
        AND purpose IN (
            'REGRESSION', 'CALIBRATION', 'HELD_OUT',
            'PRODUCTION_MONITORING'
        )
        AND execution_plan_digest ~ '^[0-9a-f]{64}$'
        AND request_fingerprint ~ '^[0-9a-f]{64}$'
        AND idempotency_key_hash ~ '^[0-9a-f]{64}$'
        AND jsonb_typeof(run_plan) = 'object'
        AND (metrics IS NULL OR jsonb_typeof(metrics) = 'object')
    ) NOT VALID,
    ADD CONSTRAINT uq_push_quality_dataset_test_run_project
        UNIQUE (id, project_id),
    ADD CONSTRAINT uq_push_quality_dataset_test_run_project_scope
        UNIQUE (id, project_id, dataset_id, dataset_revision_id),
    ADD CONSTRAINT ck_push_quality_dataset_test_run_terminal_shape CHECK (
        (
            status IN ('PREPARING', 'RUNNING')
            AND completed_at IS NULL
            AND failure_code IS NULL
        ) OR (
            status IN ('COMPLETED', 'PARTIAL')
            AND completed_at IS NOT NULL
            AND metrics IS NOT NULL
            AND failure_code IS NULL
        ) OR (
            status = 'FAILED'
            AND completed_at IS NOT NULL
            AND failure_code IS NOT NULL
        )
    ) NOT VALID;
ALTER TABLE push_quality_dataset_test_runs
    VALIDATE CONSTRAINT ck_push_quality_dataset_test_run_shape;
ALTER TABLE push_quality_dataset_test_runs
    VALIDATE CONSTRAINT ck_push_quality_dataset_test_run_terminal_shape;

ALTER TABLE push_quality_dataset_items
    ADD CONSTRAINT uq_push_quality_dataset_item_project_scope
        UNIQUE (id, project_id, dataset_id),
    ADD CONSTRAINT fk_push_quality_dataset_item_project_dataset
        FOREIGN KEY (dataset_id, project_id)
        REFERENCES push_quality_datasets(id, project_id)
        ON DELETE CASCADE NOT VALID;
ALTER TABLE push_quality_dataset_items
    VALIDATE CONSTRAINT fk_push_quality_dataset_item_project_dataset;

ALTER TABLE push_quality_dataset_revisions
    ADD CONSTRAINT fk_push_quality_dataset_revision_project_dataset
        FOREIGN KEY (dataset_id, project_id)
        REFERENCES push_quality_datasets(id, project_id)
        ON DELETE RESTRICT NOT VALID;
ALTER TABLE push_quality_dataset_revisions
    VALIDATE CONSTRAINT fk_push_quality_dataset_revision_project_dataset;

ALTER TABLE push_quality_dataset_revision_items
    ADD COLUMN project_id UUID,
    ADD COLUMN dataset_id UUID;

ALTER TABLE push_quality_dataset_revision_items
    DISABLE TRIGGER trg_push_quality_dataset_revision_items_append_only;

UPDATE push_quality_dataset_revision_items item
   SET project_id = revision.project_id,
       dataset_id = revision.dataset_id
  FROM push_quality_dataset_revisions revision
 WHERE revision.id = item.revision_id
   AND (item.project_id IS NULL OR item.dataset_id IS NULL);

ALTER TABLE push_quality_dataset_revision_items
    ENABLE TRIGGER trg_push_quality_dataset_revision_items_append_only;

ALTER TABLE push_quality_dataset_revision_items
    ADD CONSTRAINT uq_push_quality_dataset_revision_item_full_scope
        UNIQUE (revision_id, item_id, project_id, dataset_id),
    ADD CONSTRAINT fk_push_quality_dataset_revision_item_revision_scope
        FOREIGN KEY (revision_id, project_id, dataset_id)
        REFERENCES push_quality_dataset_revisions(id, project_id, dataset_id)
        ON DELETE RESTRICT NOT VALID,
    ADD CONSTRAINT fk_push_quality_dataset_revision_item_source_scope
        FOREIGN KEY (item_id, project_id, dataset_id)
        REFERENCES push_quality_dataset_items(id, project_id, dataset_id)
        ON DELETE RESTRICT NOT VALID;
ALTER TABLE push_quality_dataset_revision_items
    VALIDATE CONSTRAINT fk_push_quality_dataset_revision_item_revision_scope;
ALTER TABLE push_quality_dataset_revision_items
    VALIDATE CONSTRAINT fk_push_quality_dataset_revision_item_source_scope;
ALTER TABLE push_quality_dataset_revision_items
    ALTER COLUMN project_id SET NOT NULL,
    ALTER COLUMN dataset_id SET NOT NULL;

ALTER TABLE push_quality_dataset_test_runs
    ADD CONSTRAINT fk_push_quality_dataset_test_run_dataset_scope
        FOREIGN KEY (dataset_id, project_id)
        REFERENCES push_quality_datasets(id, project_id)
        ON DELETE RESTRICT NOT VALID,
    ADD CONSTRAINT fk_push_quality_dataset_test_run_revision_scope
        FOREIGN KEY (dataset_revision_id, project_id, dataset_id)
        REFERENCES push_quality_dataset_revisions(id, project_id, dataset_id)
        ON DELETE RESTRICT NOT VALID;
ALTER TABLE push_quality_dataset_test_runs
    VALIDATE CONSTRAINT fk_push_quality_dataset_test_run_dataset_scope;
ALTER TABLE push_quality_dataset_test_runs
    VALIDATE CONSTRAINT fk_push_quality_dataset_test_run_revision_scope;

ALTER TABLE push_quality_dataset_test_run_items
    ADD COLUMN project_id UUID,
    ADD COLUMN dataset_id UUID,
    ADD COLUMN dataset_revision_id UUID;

ALTER TABLE push_quality_dataset_test_run_items
    DISABLE TRIGGER trg_push_quality_dataset_test_run_items_guard;

UPDATE push_quality_dataset_test_run_items item
   SET project_id = run.project_id,
       dataset_id = run.dataset_id,
       dataset_revision_id = run.dataset_revision_id
  FROM push_quality_dataset_test_runs run
 WHERE run.id = item.run_id
   AND (
       item.project_id IS NULL
       OR item.dataset_id IS NULL
       OR item.dataset_revision_id IS NULL
   );

ALTER TABLE push_quality_dataset_test_run_items
    ENABLE TRIGGER trg_push_quality_dataset_test_run_items_guard;

ALTER TABLE push_quality_dataset_test_run_items
    ADD CONSTRAINT fk_push_quality_dataset_test_run_item_run_scope
        FOREIGN KEY (run_id, project_id, dataset_id, dataset_revision_id)
        REFERENCES push_quality_dataset_test_runs(
            id, project_id, dataset_id, dataset_revision_id
        ) ON DELETE RESTRICT NOT VALID,
    ADD CONSTRAINT fk_push_quality_dataset_test_run_item_revision_item
        FOREIGN KEY (
            dataset_revision_id, revision_item_id, project_id, dataset_id
        ) REFERENCES push_quality_dataset_revision_items(
            revision_id, item_id, project_id, dataset_id
        ) ON DELETE RESTRICT NOT VALID,
    ADD CONSTRAINT ck_push_quality_dataset_test_run_item_terminal_shape CHECK (
        (
            status IN ('QUEUED', 'RUNNING')
            AND completed_at IS NULL
        ) OR (
            status = 'COMPLETED'
            AND prediction IS NOT NULL
            AND quality IS NOT NULL
            AND error_code IS NULL
            AND completed_at IS NOT NULL
        ) OR (
            status = 'FAILED'
            AND error_code IS NOT NULL
            AND completed_at IS NOT NULL
        )
    ) NOT VALID;
ALTER TABLE push_quality_dataset_test_run_items
    VALIDATE CONSTRAINT fk_push_quality_dataset_test_run_item_run_scope;
ALTER TABLE push_quality_dataset_test_run_items
    VALIDATE CONSTRAINT fk_push_quality_dataset_test_run_item_revision_item;
ALTER TABLE push_quality_dataset_test_run_items
    VALIDATE CONSTRAINT ck_push_quality_dataset_test_run_item_terminal_shape;
ALTER TABLE push_quality_dataset_test_run_items
    ALTER COLUMN project_id SET NOT NULL,
    ALTER COLUMN dataset_id SET NOT NULL,
    ALTER COLUMN dataset_revision_id SET NOT NULL;

CREATE TABLE push_quality_dataset_test_run_bindings
(
    run_id UUID NOT NULL,
    project_id UUID NOT NULL,
    dataset_id UUID NOT NULL,
    dataset_revision_id UUID NOT NULL,
    evaluator_code VARCHAR(120) NOT NULL,
    evaluator_version_id UUID NOT NULL,
    evaluator_version_number INTEGER NOT NULL,
    artifact_digest CHAR(64) NOT NULL,
    output_schema_digest CHAR(64) NOT NULL,
    binding_fingerprint CHAR(64) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,

    PRIMARY KEY (run_id, evaluator_code),
    CONSTRAINT uq_push_quality_dataset_test_run_binding_version
        UNIQUE (run_id, evaluator_version_id),
    CONSTRAINT fk_push_quality_dataset_test_run_binding_scope
        FOREIGN KEY (run_id, project_id, dataset_id, dataset_revision_id)
        REFERENCES push_quality_dataset_test_runs(
            id, project_id, dataset_id, dataset_revision_id
        ) ON DELETE RESTRICT,
    CONSTRAINT ck_push_quality_dataset_test_run_binding_values CHECK (
        evaluator_code ~ '^[A-Z][A-Z0-9_]{1,119}$'
        AND evaluator_version_number > 0
        AND artifact_digest ~ '^[0-9a-f]{64}$'
        AND output_schema_digest ~ '^[0-9a-f]{64}$'
        AND binding_fingerprint ~ '^[0-9a-f]{64}$'
    )
);

CREATE INDEX ix_push_quality_dataset_test_run_bindings_exact_version
    ON push_quality_dataset_test_run_bindings(
        project_id, evaluator_code, evaluator_version_id, run_id
    );

CREATE OR REPLACE FUNCTION guard_push_quality_dataset_test_run_update()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    IF OLD.status IN ('COMPLETED', 'PARTIAL', 'FAILED')
       AND NEW IS DISTINCT FROM OLD THEN
        RAISE EXCEPTION 'Terminal Push Quality dataset run is immutable'
            USING ERRCODE = '23514';
    END IF;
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
    IF NEW.revision <> OLD.revision + 1 THEN
        RAISE EXCEPTION 'Push Quality dataset run revision must advance once'
            USING ERRCODE = '23514';
    END IF;
    IF NOT (
        (OLD.status = 'PREPARING'
            AND NEW.status IN ('RUNNING', 'FAILED'))
        OR (OLD.status = 'RUNNING'
            AND NEW.status IN ('COMPLETED', 'PARTIAL', 'FAILED'))
    ) THEN
        RAISE EXCEPTION 'Invalid Push Quality dataset run status transition'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

CREATE OR REPLACE FUNCTION guard_push_quality_dataset_test_run_item_update()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    IF OLD.status IN ('COMPLETED', 'FAILED')
       AND NEW IS DISTINCT FROM OLD THEN
        RAISE EXCEPTION 'Terminal Push Quality dataset run item is immutable'
            USING ERRCODE = '23514';
    END IF;
    IF NEW.run_id IS DISTINCT FROM OLD.run_id
       OR NEW.revision_item_id IS DISTINCT FROM OLD.revision_item_id
       OR NEW.ordinal IS DISTINCT FROM OLD.ordinal
       OR NEW.item_snapshot IS DISTINCT FROM OLD.item_snapshot
       OR NEW.project_id IS DISTINCT FROM OLD.project_id
       OR NEW.dataset_id IS DISTINCT FROM OLD.dataset_id
       OR NEW.dataset_revision_id IS DISTINCT FROM OLD.dataset_revision_id THEN
        RAISE EXCEPTION 'Push Quality dataset run item snapshot is immutable'
            USING ERRCODE = '23514';
    END IF;
    IF NOT (
        (OLD.status = 'QUEUED'
            AND NEW.status IN ('RUNNING', 'COMPLETED', 'FAILED'))
        OR (OLD.status = 'RUNNING'
            AND NEW.status IN ('COMPLETED', 'FAILED'))
    ) THEN
        RAISE EXCEPTION 'Invalid Push Quality dataset run item status transition'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_push_quality_dataset_test_run_bindings_append_only
    BEFORE UPDATE OR DELETE ON push_quality_dataset_test_run_bindings
    FOR EACH ROW
    EXECUTE FUNCTION reject_pushquality_append_only_mutation();

DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_runtime') THEN
        REVOKE DELETE, UPDATE
            ON push_quality_dataset_test_run_bindings FROM qa_runtime;
        GRANT SELECT, INSERT
            ON push_quality_dataset_test_run_bindings TO qa_runtime;
    END IF;
END
$$;

COMMENT ON TABLE push_quality_dataset_test_run_bindings IS
    'Normalized exact evaluator-version binding. Approval slots require exactly one row per run and validate every output against it.';
