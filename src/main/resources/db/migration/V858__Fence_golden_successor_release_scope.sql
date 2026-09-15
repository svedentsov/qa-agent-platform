-- Recheck the live scope at publication, not only when control was completed.
-- No payloads or compatibility paths are introduced by this migration.
SET LOCAL lock_timeout = '2s';
SET LOCAL statement_timeout = '30s';

CREATE FUNCTION validate_push_quality_golden_release_scope_v858()
RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN
    -- Hold the same rows through publication so a concurrent contamination or
    -- retirement update cannot slip between validation and the aggregate write.
    PERFORM golden.id
      FROM push_quality_golden_datasets golden
      JOIN push_quality_dataset_revisions candidate
        ON candidate.id = NEW.dataset_revision_id
       AND candidate.project_id = golden.project_id
       AND candidate.dataset_id = golden.id
      JOIN push_quality_datasets dataset
        ON dataset.id = candidate.dataset_id AND dataset.project_id = golden.project_id
      JOIN push_quality_dataset_revisions control
        ON control.id = NEW.control_revision_id
       AND control.project_id = golden.project_id
       AND control.dataset_id = NEW.control_dataset_id
      JOIN push_quality_datasets control_dataset
        ON control_dataset.id = control.dataset_id
       AND control_dataset.project_id = golden.project_id
     WHERE golden.id = NEW.golden_dataset_id
       AND golden.project_id = NEW.project_id
       AND golden.status NOT IN ('CANCELLED', 'SUPERSEDED')
       AND golden.contamination_status = 'CLEAN'
       AND dataset.status = 'ACTIVE'
       AND candidate.contamination_status = 'CLEAN'
       AND candidate.content_sha256 = NEW.content_sha256
       AND control_dataset.status = 'ACTIVE'
       AND control.purpose = 'HELD_OUT' AND control.contamination_status = 'CLEAN'
       AND control.dataset_id <> candidate.dataset_id
     FOR UPDATE OF golden, dataset, control_dataset
     FOR SHARE OF candidate, control;
    IF NOT FOUND THEN
        RAISE EXCEPTION 'GOLDEN_WORKING_RELEASE_SCOPE_INVALID' USING ERRCODE = '23514';
    END IF;

    IF (SELECT count(*) FROM push_quality_dataset_test_run_bindings binding
         WHERE binding.run_id = NEW.control_run_id) <> 1
       OR NOT EXISTS (
           SELECT 1 FROM push_quality_dataset_test_run_bindings binding
            WHERE binding.run_id = NEW.control_run_id
              AND binding.project_id = NEW.project_id
              AND binding.dataset_id = NEW.control_dataset_id
              AND binding.dataset_revision_id = NEW.control_revision_id
              AND binding.evaluator_code = NEW.evaluator_code
              AND binding.evaluator_version_id = NEW.evaluator_version_id
       ) THEN
        RAISE EXCEPTION 'GOLDEN_WORKING_RELEASE_BINDING_INVALID' USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END
$$;

CREATE TRIGGER trg_push_quality_golden_release_scope_v858
BEFORE INSERT ON push_quality_golden_working_release_receipts
FOR EACH ROW EXECUTE FUNCTION validate_push_quality_golden_release_scope_v858();
