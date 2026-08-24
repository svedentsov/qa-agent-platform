-- Normalize the full frozen frame and bind screening slots to an exact
-- dataset revision/publication. Sampling is admitted only after both required
-- screening runs have completed with exact evaluator binding lineage.

ALTER TABLE push_quality_annotation_batches
    ADD COLUMN sampling_seed BIGINT;

CREATE TABLE push_quality_annotation_frame_units
(
    id UUID PRIMARY KEY,
    batch_id UUID NOT NULL,
    project_id UUID NOT NULL,
    evaluator_code VARCHAR(120) NOT NULL,
    source_run_id UUID NOT NULL REFERENCES push_evaluation_runs(id) ON DELETE RESTRICT,
    source_row_id UUID NOT NULL,
    source_row_number INTEGER NOT NULL,
    origin_row_id UUID NOT NULL,
    ordinal INTEGER NOT NULL,
    frozen_input_hash CHAR(64) NOT NULL,
    base_stratum VARCHAR(120) NOT NULL,
    sampling_unit_id VARCHAR(200) NOT NULL,
    cluster_id VARCHAR(200) NOT NULL,
    encrypted_artifact_locator VARCHAR(1024) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,

    CONSTRAINT uq_push_quality_annotation_frame_ordinal
        UNIQUE (batch_id, ordinal),
    CONSTRAINT uq_push_quality_annotation_frame_source
        UNIQUE (batch_id, source_run_id, source_row_id),
    CONSTRAINT fk_push_quality_annotation_frame_batch
        FOREIGN KEY (batch_id, project_id, evaluator_code)
        REFERENCES push_quality_annotation_batches(id, project_id, evaluator_code)
        ON DELETE RESTRICT,
    CONSTRAINT ck_push_quality_annotation_frame_values CHECK (
        source_row_number > 0
        AND ordinal > 0
        AND frozen_input_hash ~ '^[0-9a-f]{64}$'
        AND btrim(base_stratum) <> ''
        AND btrim(sampling_unit_id) <> ''
        AND btrim(cluster_id) <> ''
        AND btrim(encrypted_artifact_locator) <> ''
    )
);

ALTER TABLE push_quality_annotation_screening_slots
    ADD COLUMN dataset_id UUID,
    ADD COLUMN dataset_revision_id UUID,
    ADD COLUMN profile_publication_id UUID,
    ADD COLUMN failure_code VARCHAR(120);

UPDATE push_quality_annotation_screening_slots slot
   SET dataset_id = run.dataset_id,
       dataset_revision_id = run.dataset_revision_id,
       profile_publication_id = run.profile_publication_id
  FROM push_quality_dataset_test_runs run
 WHERE slot.test_run_id = run.id;

ALTER TABLE push_quality_annotation_screening_slots
    ALTER COLUMN dataset_id SET NOT NULL,
    ALTER COLUMN dataset_revision_id SET NOT NULL,
    ALTER COLUMN profile_publication_id SET NOT NULL,
    ADD CONSTRAINT fk_push_quality_annotation_screening_revision
        FOREIGN KEY (dataset_revision_id, project_id, dataset_id)
        REFERENCES push_quality_dataset_revisions(id, project_id, dataset_id)
        ON DELETE RESTRICT,
    ADD CONSTRAINT fk_push_quality_annotation_screening_publication
        FOREIGN KEY (profile_publication_id)
        REFERENCES push_evaluator_profile_publications(id)
        ON DELETE RESTRICT,
    ADD CONSTRAINT fk_push_quality_annotation_screening_exact_run
        FOREIGN KEY (
            test_run_id, project_id, dataset_id, dataset_revision_id
        ) REFERENCES push_quality_dataset_test_runs(
            id, project_id, dataset_id, dataset_revision_id
        ) ON DELETE RESTRICT,
    ADD CONSTRAINT ck_push_quality_annotation_screening_failure CHECK (
        status <> 'FAILED' OR failure_code IS NOT NULL
    );

CREATE FUNCTION guard_push_quality_annotation_sampling_seed_update()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    IF OLD.status <> 'DRAFT'
       AND NEW.sampling_seed IS DISTINCT FROM OLD.sampling_seed THEN
        RAISE EXCEPTION 'Frozen annotation sampling seed is immutable'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_push_quality_annotation_sampling_seed_guard
    BEFORE UPDATE ON push_quality_annotation_batches
    FOR EACH ROW
    EXECUTE FUNCTION guard_push_quality_annotation_sampling_seed_update();

CREATE OR REPLACE FUNCTION guard_push_quality_screening_slot_update()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    IF OLD.status IN ('COMPLETED', 'CANCELLED') THEN
        RAISE EXCEPTION 'Terminal annotation screening slot is immutable'
            USING ERRCODE = '23514';
    END IF;
    IF NEW.id IS DISTINCT FROM OLD.id
       OR NEW.batch_id IS DISTINCT FROM OLD.batch_id
       OR NEW.project_id IS DISTINCT FROM OLD.project_id
       OR NEW.evaluator_code IS DISTINCT FROM OLD.evaluator_code
       OR NEW.side IS DISTINCT FROM OLD.side
       OR NEW.dataset_id IS DISTINCT FROM OLD.dataset_id
       OR NEW.dataset_revision_id IS DISTINCT FROM OLD.dataset_revision_id
       OR NEW.profile_publication_id IS DISTINCT FROM OLD.profile_publication_id
       OR NEW.evaluator_version_id IS DISTINCT FROM OLD.evaluator_version_id
       OR NEW.evaluator_version_number IS DISTINCT FROM OLD.evaluator_version_number
       OR NEW.artifact_digest IS DISTINCT FROM OLD.artifact_digest
       OR NEW.request_fingerprint IS DISTINCT FROM OLD.request_fingerprint
       OR NEW.idempotency_key_hash IS DISTINCT FROM OLD.idempotency_key_hash
       OR NEW.created_at IS DISTINCT FROM OLD.created_at THEN
        RAISE EXCEPTION 'Annotation screening slot request is immutable'
            USING ERRCODE = '23514';
    END IF;
    IF NEW.aggregate_revision <> OLD.aggregate_revision + 1
       OR NEW.fencing_token < OLD.fencing_token THEN
        RAISE EXCEPTION 'Annotation screening slot CAS/fence violation'
            USING ERRCODE = '40001';
    END IF;
    IF NOT (
        OLD.status = 'RESERVED'
            AND NEW.status IN ('QUEUED', 'FAILED', 'CANCELLED')
        OR OLD.status = 'QUEUED'
            AND NEW.status IN ('RUNNING', 'FAILED', 'CANCELLED')
        OR OLD.status = 'RUNNING'
            AND NEW.status IN ('COMPLETED', 'FAILED', 'CANCELLED')
        OR OLD.status = 'FAILED'
            AND NEW.status = 'RESERVED'
            AND NEW.attempt = OLD.attempt + 1
    ) THEN
        RAISE EXCEPTION 'Invalid annotation screening slot transition'
            USING ERRCODE = '23514';
    END IF;
    IF NEW.status IN ('QUEUED', 'RUNNING', 'COMPLETED')
       AND NEW.test_run_id IS NULL THEN
        RAISE EXCEPTION 'Active annotation screening slot requires a test run'
            USING ERRCODE = '23514';
    END IF;
    IF NEW.status = 'COMPLETED' AND NOT EXISTS (
        SELECT 1
          FROM push_quality_dataset_test_run_bindings binding
         WHERE binding.run_id = NEW.test_run_id
           AND binding.project_id = NEW.project_id
           AND binding.dataset_id = NEW.dataset_id
           AND binding.dataset_revision_id = NEW.dataset_revision_id
           AND binding.evaluator_code = NEW.evaluator_code
           AND binding.evaluator_version_id = NEW.evaluator_version_id
           AND binding.evaluator_version_number = NEW.evaluator_version_number
           AND binding.artifact_digest = NEW.artifact_digest
    ) THEN
        RAISE EXCEPTION 'Completed screening slot lacks exact evaluator lineage'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_push_quality_annotation_frame_append_only
    BEFORE UPDATE OR DELETE ON push_quality_annotation_frame_units
    FOR EACH ROW EXECUTE FUNCTION reject_pushquality_append_only_mutation();

REVOKE ALL ON TABLE push_quality_annotation_frame_units FROM PUBLIC;

DO $push_quality_annotation_frame_acl$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_runtime') THEN
        GRANT SELECT, INSERT ON TABLE push_quality_annotation_frame_units
        TO qa_runtime;
        REVOKE UPDATE, DELETE ON TABLE push_quality_annotation_frame_units
        FROM qa_runtime;
    END IF;
END
$push_quality_annotation_frame_acl$;
