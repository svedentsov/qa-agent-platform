-- A screening slot stores the immutable evaluator-version content digest, while
-- a dataset-run binding stores the publication definition digest. They are
-- intentionally different hashes and must be validated against their own
-- authoritative artifacts instead of being compared to each other.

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
          JOIN push_quality_dataset_test_runs run
            ON run.id = binding.run_id
           AND run.project_id = binding.project_id
           AND run.dataset_id = binding.dataset_id
           AND run.dataset_revision_id = binding.dataset_revision_id
          JOIN push_evaluator_template_versions evaluator_version
            ON evaluator_version.id = binding.evaluator_version_id
           AND evaluator_version.evaluator_code = binding.evaluator_code
           AND evaluator_version.version_number = binding.evaluator_version_number
           AND evaluator_version.content_digest = NEW.artifact_digest
          JOIN push_evaluator_profile_publications base_publication
            ON base_publication.id = NEW.profile_publication_id
           AND base_publication.project_id = NEW.project_id
          JOIN push_evaluator_profile_publications run_publication
            ON run_publication.id = run.profile_publication_id
           AND run_publication.project_id = run.project_id
           AND run_publication.profile_id = base_publication.profile_id
    CROSS JOIN LATERAL jsonb_array_elements(
               run_publication.evaluator_bindings_json
           ) actual_binding
         WHERE binding.run_id = NEW.test_run_id
           AND binding.project_id = NEW.project_id
           AND binding.dataset_id = NEW.dataset_id
           AND binding.dataset_revision_id = NEW.dataset_revision_id
           AND binding.evaluator_code = NEW.evaluator_code
           AND binding.evaluator_version_id = NEW.evaluator_version_id
           AND binding.evaluator_version_number = NEW.evaluator_version_number
           AND run.status = 'COMPLETED'
           AND run.purpose = 'SCREENING'
           AND run.run_plan #>> '{request,profilePublicationId}'
               = base_publication.id::TEXT
           AND run.run_plan ->> 'publicationId'
               = run_publication.id::TEXT
           AND jsonb_array_length(
                   run_publication.evaluator_bindings_json
               ) = 1
           AND (
               SELECT count(*)
                 FROM jsonb_array_elements(
                      base_publication.evaluator_bindings_json
                 ) base_binding
                WHERE base_binding ->> 'evaluatorCode' = NEW.evaluator_code
           ) = 1
           AND actual_binding ->> 'evaluatorCode' = NEW.evaluator_code
           AND (actual_binding ->> 'evaluatorVersionId')::UUID
               = NEW.evaluator_version_id
           AND (actual_binding ->> 'evaluatorVersion')::INTEGER
               = NEW.evaluator_version_number
           AND actual_binding ->> 'definitionDigest'
               = binding.artifact_digest
    ) THEN
        RAISE EXCEPTION 'Completed screening slot lacks exact evaluator lineage'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;
