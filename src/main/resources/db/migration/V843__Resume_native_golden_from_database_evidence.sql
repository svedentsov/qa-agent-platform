SET LOCAL lock_timeout='2s';
SET LOCAL statement_timeout='30s';

ALTER TABLE push_quality_golden_native_targets
    ADD COLUMN ready_wave_id UUID REFERENCES push_quality_golden_dataset_waves(id) ON DELETE RESTRICT,
    ADD COLUMN previous_run_id UUID REFERENCES push_quality_golden_pipeline_runs(id) ON DELETE RESTRICT,
    ADD COLUMN previous_dataset_revision BIGINT,
    ADD COLUMN preserved_failure_code VARCHAR(160),
    ADD CONSTRAINT native_golden_checkpoint_shape CHECK (
        (ready_wave_id IS NULL AND previous_run_id IS NULL AND previous_dataset_revision IS NULL AND preserved_failure_code IS NULL)
        OR (ready_wave_id IS NOT NULL AND previous_run_id IS NULL AND previous_dataset_revision IS NULL AND preserved_failure_code IS NULL)
        OR (ready_wave_id IS NULL AND previous_run_id IS NOT NULL AND previous_dataset_revision IS NOT NULL AND previous_dataset_revision>0
            AND preserved_failure_code IS NOT NULL AND preserved_failure_code ~ '^[A-Z][A-Z0-9_]{1,159}$'));

CREATE OR REPLACE FUNCTION guard_native_golden_target_v839() RETURNS TRIGGER LANGUAGE plpgsql AS $$
DECLARE dataset push_quality_golden_datasets%ROWTYPE;
BEGIN
    IF TG_OP='DELETE' OR (TG_OP='UPDATE' AND (OLD.wave_id IS NOT NULL OR NEW.wave_id IS NULL
        OR NEW.ready_wave_id IS NOT NULL OR NEW.preserved_failure_code IS NOT NULL
        OR (to_jsonb(NEW)-'wave_id') IS DISTINCT FROM (to_jsonb(OLD)-'wave_id'))) THEN
        RAISE EXCEPTION 'GOLDEN_NATIVE_TARGET_IMMUTABLE' USING ERRCODE='23514';
    END IF;
    IF TG_OP='INSERT' THEN
        SELECT d.* INTO dataset FROM push_quality_golden_datasets d
            JOIN push_quality_golden_native_admissions a ON a.run_id=NEW.run_id AND a.project_id=d.project_id AND a.program_id=d.program_id
            WHERE d.id=NEW.golden_dataset_id AND d.evaluator_code=NEW.evaluator_code AND d.aggregate_revision=NEW.admitted_revision
                AND d.source_manifest_hash=NEW.source_manifest_hash AND d.authority_manifest_hash=NEW.authority_manifest_hash
                AND d.source_item_count=NEW.source_count AND d.authority_model='AI_OPERATED' FOR SHARE OF d;
        IF NOT FOUND THEN RAISE EXCEPTION 'GOLDEN_NATIVE_TARGET_NOT_PREPARED' USING ERRCODE='23514'; END IF;
        IF NEW.ready_wave_id IS NOT NULL THEN
            IF dataset.status<>'READY_TO_PUBLISH' OR NOT EXISTS(
                SELECT 1 FROM push_quality_golden_dataset_waves w
                WHERE w.id=NEW.ready_wave_id AND w.golden_dataset_id=dataset.id AND w.project_id=dataset.project_id
                    AND w.wave_number=dataset.current_wave_number AND w.status='READY' AND w.selected_size>0
                    AND w.selected_size=(SELECT count(*) FROM push_quality_golden_dataset_annotation_units u
                        WHERE u.wave_id=w.id AND u.assignment_state='ADJUDICATED')
                    AND w.selected_size=(SELECT count(*) FROM push_quality_golden_dataset_votes v
                        WHERE v.wave_id=w.id AND v.reviewer_role='REVIEWER_A' AND v.vote_revision=1)
                    AND w.selected_size=(SELECT count(*) FROM push_quality_golden_dataset_votes v
                        WHERE v.wave_id=w.id AND v.reviewer_role='REVIEWER_B' AND v.vote_revision=1)
            ) THEN RAISE EXCEPTION 'GOLDEN_NATIVE_READY_CHECKPOINT_INVALID' USING ERRCODE='23514'; END IF;
        ELSIF NEW.previous_run_id IS NOT NULL THEN
            IF dataset.status NOT IN ('LABELING','INSUFFICIENT_EVIDENCE') OR NOT EXISTS(
                SELECT 1 FROM push_quality_golden_pipeline_runs r
                    JOIN push_quality_golden_pipeline_run_datasets p ON p.run_id=r.id
                WHERE r.id=NEW.previous_run_id AND r.id<>NEW.run_id AND r.project_id=dataset.project_id AND r.program_id=dataset.program_id
                    AND r.status IN ('FAILED','COMPLETED_WITH_REJECTIONS','CANCELLED') AND r.completed_at IS NOT NULL
                    AND p.golden_dataset_id=dataset.id AND p.project_id=dataset.project_id AND p.evaluator_code=dataset.evaluator_code
                    AND p.status='FAILED' AND p.revision=NEW.previous_dataset_revision AND p.failure_code=NEW.preserved_failure_code
            ) THEN RAISE EXCEPTION 'GOLDEN_NATIVE_FAILURE_CHECKPOINT_INVALID' USING ERRCODE='23514'; END IF;
        ELSIF dataset.status<>'CORPUS_FROZEN' THEN
            RAISE EXCEPTION 'GOLDEN_NATIVE_TARGET_NOT_PREPARED' USING ERRCODE='23514';
        END IF;
    END IF;
    IF NEW.wave_id IS NOT NULL AND NOT EXISTS(SELECT 1 FROM push_quality_golden_wave_executions e
        WHERE e.wave_id=NEW.wave_id AND e.run_id=NEW.run_id AND e.golden_dataset_id=NEW.golden_dataset_id) THEN
        RAISE EXCEPTION 'GOLDEN_NATIVE_TARGET_WAVE_SCOPE_INVALID' USING ERRCODE='23514';
    END IF;
    RETURN NEW;
END;
$$;

COMMENT ON COLUMN push_quality_golden_native_targets.ready_wave_id IS
    'Exact existing READY evidence resumed without regenerating sources, replaying votes or pretending a new annotation execution occurred.';
COMMENT ON COLUMN push_quality_golden_native_targets.previous_run_id IS
    'Immutable provenance of a preserved terminal dataset failure. Not an instruction to repeat the failed operation.';
