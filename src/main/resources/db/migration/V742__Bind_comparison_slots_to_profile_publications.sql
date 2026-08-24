-- Freeze the profile publication used to derive each exact single-evaluator
-- execution. A comparison slot is now reproducible without consulting a
-- mutable "current profile" pointer.

ALTER TABLE push_evaluator_profile_publications
    ADD CONSTRAINT uq_push_evaluator_profile_publication_project_scope
        UNIQUE (id, project_id);

ALTER TABLE push_evaluator_quality_comparison_run_slots
    ADD COLUMN profile_publication_id UUID;

UPDATE push_evaluator_quality_comparison_run_slots slot
   SET profile_publication_id = run.profile_publication_id
  FROM push_quality_dataset_test_runs run
 WHERE run.id = slot.test_run_id
   AND slot.profile_publication_id IS NULL;

UPDATE push_evaluator_quality_comparison_run_slots slot
   SET profile_publication_id = (
      SELECT event.publication_id
        FROM push_evaluator_profile_default_events event
       WHERE event.project_id = slot.project_id
       ORDER BY event.selected_at DESC, event.id DESC
       LIMIT 1
  )
 WHERE slot.profile_publication_id IS NULL;

DO $comparison_slot_publication_backfill$
BEGIN
    IF EXISTS (
        SELECT 1
          FROM push_evaluator_quality_comparison_run_slots
         WHERE profile_publication_id IS NULL
    ) THEN
        RAISE EXCEPTION
            'Cannot bind existing evaluator-quality slots to a profile publication';
    END IF;
END
$comparison_slot_publication_backfill$;

ALTER TABLE push_evaluator_quality_comparison_run_slots
    ALTER COLUMN profile_publication_id SET NOT NULL,
    ADD CONSTRAINT fk_push_evaluator_quality_slot_publication_scope
        FOREIGN KEY (profile_publication_id, project_id)
        REFERENCES push_evaluator_profile_publications(id, project_id)
        ON DELETE RESTRICT;

CREATE OR REPLACE FUNCTION guard_push_evaluator_quality_slot_update()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    IF OLD.status IN ('COMPLETED', 'CANCELLED') THEN
        RAISE EXCEPTION 'Terminal evaluator quality slot is immutable'
            USING ERRCODE = '23514';
    END IF;
    IF NEW.id IS DISTINCT FROM OLD.id
       OR NEW.comparison_id IS DISTINCT FROM OLD.comparison_id
       OR NEW.project_id IS DISTINCT FROM OLD.project_id
       OR NEW.evaluator_code IS DISTINCT FROM OLD.evaluator_code
       OR NEW.source_type IS DISTINCT FROM OLD.source_type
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
        RAISE EXCEPTION 'Evaluator quality slot request is immutable'
            USING ERRCODE = '23514';
    END IF;
    IF NEW.aggregate_revision <> OLD.aggregate_revision + 1
       OR NEW.fencing_token < OLD.fencing_token THEN
        RAISE EXCEPTION 'Evaluator quality slot CAS/fence violation'
            USING ERRCODE = '40001';
    END IF;
    IF NOT (
        OLD.status = 'RESERVED' AND NEW.status = 'RESERVED'
            AND NEW.fencing_token > OLD.fencing_token
            AND NEW.lease_owner IS NOT NULL
            AND NEW.lease_expires_at IS NOT NULL
        OR OLD.status = 'RESERVED'
            AND NEW.status IN ('QUEUED', 'FAILED', 'CANCELLED')
        OR OLD.status = 'QUEUED'
            AND NEW.status IN ('RUNNING', 'FAILED', 'CANCELLED')
        OR OLD.status = 'RUNNING'
            AND NEW.status IN ('COMPLETED', 'FAILED', 'CANCELLED')
        OR OLD.status = 'FAILED'
            AND NEW.status = 'RESERVED'
            AND NEW.attempt = OLD.attempt + 1
            AND NEW.test_run_id IS NULL
            AND NEW.failure_code IS NULL
        OR OLD.status = 'FAILED' AND NEW.status = 'CANCELLED'
    ) THEN
        RAISE EXCEPTION 'Invalid evaluator quality slot transition'
            USING ERRCODE = '23514';
    END IF;
    IF NEW.status IN ('QUEUED', 'RUNNING', 'COMPLETED')
       AND NEW.test_run_id IS NULL THEN
        RAISE EXCEPTION 'Active evaluator quality slot requires a test run'
            USING ERRCODE = '23514';
    END IF;
    IF NEW.status = 'COMPLETED' AND NOT EXISTS (
        SELECT 1
          FROM push_quality_dataset_test_runs run
          JOIN push_quality_dataset_test_run_bindings binding
            ON binding.run_id = run.id
           AND binding.project_id = run.project_id
           AND binding.dataset_id = run.dataset_id
           AND binding.dataset_revision_id = run.dataset_revision_id
         WHERE run.id = NEW.test_run_id
           AND run.project_id = NEW.project_id
           AND run.dataset_id = NEW.dataset_id
           AND run.dataset_revision_id = NEW.dataset_revision_id
           AND run.run_plan #>> '{request,profilePublicationId}'
               = NEW.profile_publication_id::TEXT
           AND run.status = 'COMPLETED'
           AND binding.evaluator_code = NEW.evaluator_code
           AND binding.evaluator_version_id = NEW.evaluator_version_id
           AND binding.evaluator_version_number = NEW.evaluator_version_number
           AND binding.artifact_digest = NEW.artifact_digest
    ) THEN
        RAISE EXCEPTION 'Completed slot lacks exact immutable execution lineage'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

CREATE INDEX ix_push_evaluator_quality_slots_publication
    ON push_evaluator_quality_comparison_run_slots(
        project_id, profile_publication_id, status, id
    );
