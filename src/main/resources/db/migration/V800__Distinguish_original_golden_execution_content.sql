-- Preserve historical hashes and artifacts; a rename cannot restore originals.
ALTER TABLE public.push_quality_golden_execution_candidates
    RENAME COLUMN redacted_content_hash TO prepared_content_hash;
ALTER TABLE public.push_quality_golden_execution_candidates
    RENAME COLUMN redaction_policy_hash TO preparation_fingerprint;
ALTER TABLE public.push_quality_golden_execution_candidate_intakes
    RENAME COLUMN redacted_content_hash TO prepared_content_hash;
ALTER TABLE public.push_quality_golden_execution_candidate_intakes
    RENAME COLUMN redaction_policy_hash TO preparation_fingerprint;

ALTER TABLE public.push_quality_golden_execution_candidates
    ADD COLUMN content_representation VARCHAR(32) NOT NULL DEFAULT 'LEGACY_TRANSFORMED_V1'
        CHECK (content_representation IN ('LEGACY_TRANSFORMED_V1','ORIGINAL_V2'));
ALTER TABLE public.push_quality_golden_execution_candidate_intakes
    ADD COLUMN content_representation VARCHAR(32) NOT NULL DEFAULT 'LEGACY_TRANSFORMED_V1'
        CHECK (content_representation IN ('LEGACY_TRANSFORMED_V1','ORIGINAL_V2'));

ALTER TABLE public.push_quality_golden_execution_candidates
    DROP CONSTRAINT uq_golden_execution_candidate_lineage,
    DROP CONSTRAINT uq_golden_execution_candidate_content,
    ADD CONSTRAINT uq_golden_execution_candidate_lineage UNIQUE
        (golden_dataset_id,source_run_id,source_attempt_id,source_row_evaluation_id,
         source_member_id,evaluator_version_id,content_representation),
    ADD CONSTRAINT uq_golden_execution_candidate_content UNIQUE
        (golden_dataset_id,prepared_content_hash,content_representation);

COMMENT ON COLUMN public.push_quality_golden_execution_candidates.content_representation IS
    'LEGACY_TRANSFORMED_V1 retains historical processing; original bytes are not implied. ORIGINAL_V2 preserves received source values without masking.';
COMMENT ON COLUMN public.push_quality_golden_execution_candidates.preparation_fingerprint IS
    'Historical processing policy hash or original-content identity version hash; never used as authority.';

-- PL/pgSQL bodies are text: column renames do not update this source guard.
CREATE OR REPLACE FUNCTION public.validate_push_quality_golden_ds_unit_v769() RETURNS TRIGGER
LANGUAGE plpgsql SET search_path=pg_catalog,public AS $$
BEGIN
    IF NEW.assignment_state<>'AVAILABLE' OR NOT EXISTS (
        SELECT 1 FROM public.push_quality_golden_dataset_waves wave
        WHERE wave.id=NEW.wave_id AND wave.golden_dataset_id=NEW.golden_dataset_id
          AND wave.project_id=NEW.project_id AND wave.evaluator_code=NEW.evaluator_code AND wave.status='DRAFT'
          AND (
            (wave.source_purpose='INDEPENDENT_SOURCE' AND NEW.execution_candidate_id IS NULL AND EXISTS (
                SELECT 1 FROM public.push_quality_golden_dataset_source_items source
                WHERE source.id=NEW.source_item_id AND source.golden_dataset_id=NEW.golden_dataset_id
                  AND source.project_id=NEW.project_id AND source.evaluator_code=NEW.evaluator_code
                  AND source.eligibility_status='ELIGIBLE' AND source.content_sha256=NEW.frozen_input_hash
                  AND source.slice_codes=NEW.slice_codes
            ))
            OR (wave.source_purpose='EXECUTION_REGRESSION' AND NEW.source_item_id IS NULL AND EXISTS (
                SELECT 1 FROM public.push_quality_golden_execution_candidates candidate
                WHERE candidate.id=NEW.execution_candidate_id AND candidate.golden_dataset_id=NEW.golden_dataset_id
                  AND candidate.project_id=NEW.project_id AND candidate.evaluator_code=NEW.evaluator_code
                  AND candidate.source_classification='EXECUTION_DERIVED' AND NOT candidate.control_eligible
                  AND candidate.status IN ('PENDING_REVIEW','IN_REVIEW') AND candidate.expires_at>clock_timestamp()
                  AND candidate.prepared_content_hash=NEW.frozen_input_hash
                  AND NEW.slice_codes='["EXECUTION_REGRESSION"]'::jsonb
            ))
          )
    ) THEN
        RAISE EXCEPTION 'Golden annotation unit requires its exact scoped source and wave purpose' USING ERRCODE='23514';
    END IF;
    RETURN NEW;
END;
$$;
