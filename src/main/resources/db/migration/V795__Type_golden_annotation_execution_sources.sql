-- Execution-derived examples never become eligible independent source items.
ALTER TABLE public.push_quality_golden_dataset_waves
    ADD COLUMN source_purpose VARCHAR(32) NOT NULL DEFAULT 'INDEPENDENT_SOURCE'
        CHECK (source_purpose IN ('INDEPENDENT_SOURCE', 'EXECUTION_REGRESSION'));

ALTER TABLE public.push_quality_golden_dataset_waves
    DROP CONSTRAINT ck_push_quality_golden_ds_wave_values_v769,
    ADD CONSTRAINT ck_push_quality_golden_ds_wave_values_v795 CHECK (
        wave_number > 0
        AND status IN ('DRAFT','LABELING','ADJUDICATING','READY','INSUFFICIENT_EVIDENCE','CANCELLED')
        AND target_size >= CASE WHEN source_purpose='EXECUTION_REGRESSION' THEN 1 ELSE 60 END
        AND selected_size BETWEEN 0 AND target_size
        AND adjudicated_size BETWEEN 0 AND selected_size
        AND (selection_manifest IS NULL OR jsonb_typeof(selection_manifest)='object')
        AND ((selection_manifest IS NULL)=(selection_hash IS NULL))
        AND (selection_hash IS NULL OR selection_hash ~ '^[0-9a-f]{64}$')
        AND (selection_manifest IS NULL OR selection_hash=encode(digest(convert_to(selection_manifest::TEXT,'UTF8'),'sha256'),'hex'))
        AND aggregate_revision > 0
        AND request_fingerprint ~ '^[0-9a-f]{64}$'
        AND idempotency_key_hash ~ '^[0-9a-f]{64}$'
        AND btrim(created_by)<>'' AND btrim(updated_by)<>'' AND updated_at>=created_at
    );

ALTER TABLE public.push_quality_golden_dataset_annotation_units
    ALTER COLUMN source_item_id DROP NOT NULL,
    ADD COLUMN execution_candidate_id UUID,
    ADD CONSTRAINT ck_golden_unit_exact_source_v795 CHECK (
        (source_item_id IS NOT NULL AND execution_candidate_id IS NULL)
        OR (source_item_id IS NULL AND execution_candidate_id IS NOT NULL)
    ),
    ADD CONSTRAINT fk_golden_unit_execution_source_v795
        FOREIGN KEY (execution_candidate_id,project_id,golden_dataset_id,evaluator_code)
        REFERENCES public.push_quality_golden_execution_candidates(id,project_id,golden_dataset_id,evaluator_code)
        ON DELETE RESTRICT,
    ADD CONSTRAINT uq_golden_unit_execution_source_v795 UNIQUE(golden_dataset_id,execution_candidate_id);

-- Regression numbering must not advance the independent control-wave counter.
ALTER TABLE public.push_quality_golden_dataset_waves
    DROP CONSTRAINT uq_push_quality_golden_ds_wave_number_v769,
    ADD CONSTRAINT uq_golden_wave_purpose_number_v795
        UNIQUE(golden_dataset_id,source_purpose,wave_number);

-- Retain the original control validator unchanged and dispatch by immutable purpose.
DROP TRIGGER trg_push_quality_golden_ds_wave_insert_v769 ON public.push_quality_golden_dataset_waves;
CREATE TRIGGER trg_push_quality_golden_ds_wave_insert_v769
    BEFORE INSERT ON public.push_quality_golden_dataset_waves
    FOR EACH ROW WHEN (NEW.source_purpose='INDEPENDENT_SOURCE')
    EXECUTE FUNCTION public.validate_push_quality_golden_ds_wave_v769();

CREATE FUNCTION public.validate_golden_regression_wave_v795() RETURNS TRIGGER
LANGUAGE plpgsql SET search_path=pg_catalog,public AS $$
DECLARE
    next_number INTEGER;
BEGIN
    -- Serialize with other starts on this exact aggregate; preserve the existing
    -- unique active-wave index until application claim routing supports both purposes.
    PERFORM 1 FROM public.push_quality_golden_datasets dataset
    WHERE dataset.id=NEW.golden_dataset_id AND dataset.project_id=NEW.project_id
      AND dataset.evaluator_code=NEW.evaluator_code
      AND dataset.status NOT IN ('BLOCKED','CANCELLED','SUPERSEDED')
      AND EXISTS (
          SELECT 1 FROM public.push_quality_golden_dataset_participants curator
          JOIN public.iam_users actor ON actor.id=curator.participant_user_id
          WHERE curator.golden_dataset_id=dataset.id AND curator.project_id=dataset.project_id
            AND curator.evaluator_code=dataset.evaluator_code AND curator.participant_role='CURATOR'
            AND curator.revoked_at IS NULL AND (actor.username=NEW.created_by OR actor.id::TEXT=NEW.created_by)
      ) FOR UPDATE OF dataset;
    IF NOT FOUND THEN
        RAISE EXCEPTION 'Regression wave requires its exact active dataset and curator' USING ERRCODE='23514';
    END IF;
    SELECT coalesce(max(wave_number),0)+1 INTO next_number
      FROM public.push_quality_golden_dataset_waves
     WHERE golden_dataset_id=NEW.golden_dataset_id AND project_id=NEW.project_id
       AND source_purpose='EXECUTION_REGRESSION';
    IF NEW.wave_number<>next_number OR NEW.target_size<1
       OR NEW.status<>'DRAFT' OR NEW.selected_size<>0 OR NEW.adjudicated_size<>0
       OR NEW.selection_manifest IS NOT NULL OR NEW.aggregate_revision<>1 THEN
        RAISE EXCEPTION 'Regression wave must start as its next empty DRAFT' USING ERRCODE='23514';
    END IF;
    RETURN NEW;
END;
$$;
CREATE TRIGGER validate_golden_regression_wave_v795
    BEFORE INSERT ON public.push_quality_golden_dataset_waves
    FOR EACH ROW WHEN (NEW.source_purpose='EXECUTION_REGRESSION')
    EXECUTE FUNCTION public.validate_golden_regression_wave_v795();

CREATE FUNCTION public.guard_golden_review_source_kind_v795() RETURNS TRIGGER
LANGUAGE plpgsql SET search_path=pg_catalog,public AS $$
BEGIN
    IF TG_TABLE_NAME='push_quality_golden_dataset_waves' THEN
        IF NEW.source_purpose IS DISTINCT FROM OLD.source_purpose THEN
            RAISE EXCEPTION 'Golden wave source purpose is immutable' USING ERRCODE='23514';
        END IF;
    ELSE
        IF NEW.execution_candidate_id IS DISTINCT FROM OLD.execution_candidate_id THEN
            RAISE EXCEPTION 'Golden unit execution source is immutable' USING ERRCODE='23514';
        END IF;
    END IF;
    RETURN NEW;
END;
$$;
CREATE TRIGGER guard_golden_wave_source_kind_v795 BEFORE UPDATE ON public.push_quality_golden_dataset_waves
    FOR EACH ROW EXECUTE FUNCTION public.guard_golden_review_source_kind_v795();
CREATE TRIGGER guard_golden_unit_source_kind_v795 BEFORE UPDATE ON public.push_quality_golden_dataset_annotation_units
    FOR EACH ROW EXECUTE FUNCTION public.guard_golden_review_source_kind_v795();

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
                  AND candidate.redacted_content_hash=NEW.frozen_input_hash
                  AND NEW.slice_codes='["EXECUTION_REGRESSION"]'::jsonb
            ))
          )
    ) THEN
        RAISE EXCEPTION 'Golden annotation unit requires its exact scoped source and wave purpose' USING ERRCODE='23514';
    END IF;
    RETURN NEW;
END;
$$;

-- Independent readiness counts must come from independent finalized units only.
CREATE FUNCTION public.guard_golden_control_readiness_sources_v795() RETURNS TRIGGER
LANGUAGE plpgsql SET search_path=pg_catalog,public AS $$
DECLARE
    independent_total INTEGER;
    independent_positive INTEGER;
    independent_negative INTEGER;
BEGIN
    IF EXISTS (SELECT 1 FROM public.push_quality_golden_dataset_waves
               WHERE id=NEW.wave_id AND source_purpose<>'INDEPENDENT_SOURCE')
    THEN
        RAISE EXCEPTION 'Execution regression requires isolated readiness and release projections' USING ERRCODE='23514';
    END IF;
    SELECT count(*)::INTEGER,
           count(*) FILTER (WHERE oracle.final_label='PASS')::INTEGER,
           count(*) FILTER (WHERE oracle.final_label='FAIL')::INTEGER
      INTO independent_total, independent_positive, independent_negative
      FROM public.push_quality_golden_dataset_annotation_units unit
      JOIN public.push_quality_golden_dataset_waves wave ON wave.id=unit.wave_id
       AND wave.golden_dataset_id=unit.golden_dataset_id AND wave.project_id=unit.project_id
      JOIN public.push_quality_golden_dataset_oracles oracle ON oracle.unit_id=unit.id
       AND oracle.golden_dataset_id=unit.golden_dataset_id AND oracle.project_id=unit.project_id
     WHERE unit.golden_dataset_id=NEW.golden_dataset_id AND unit.project_id=NEW.project_id
       AND wave.source_purpose='INDEPENDENT_SOURCE' AND unit.source_item_id IS NOT NULL
       AND unit.execution_candidate_id IS NULL AND unit.assignment_state='ADJUDICATED';
    IF NEW.labeled_count<>independent_total OR NEW.oracle_positive_count<>independent_positive
       OR NEW.oracle_negative_count<>independent_negative THEN
        RAISE EXCEPTION 'Golden control counts must match independent finalized sources' USING ERRCODE='23514';
    END IF;
    RETURN NEW;
END;
$$;
CREATE TRIGGER guard_golden_control_readiness_sources_v795
    BEFORE INSERT ON public.push_quality_golden_dataset_readiness_assessments
    FOR EACH ROW EXECUTE FUNCTION public.guard_golden_control_readiness_sources_v795();

-- A lease cannot extend artifact retention. Enforce this at persistence, not
-- only when the browser initially obtains the blind input.
CREATE FUNCTION public.guard_golden_execution_review_retention_v795() RETURNS TRIGGER
LANGUAGE plpgsql SET search_path=pg_catalog,public AS $$
DECLARE
    candidate_id UUID;
BEGIN
    SELECT unit.execution_candidate_id INTO candidate_id
      FROM public.push_quality_golden_dataset_annotation_units unit
     WHERE unit.id=NEW.unit_id AND unit.golden_dataset_id=NEW.golden_dataset_id
       AND unit.project_id=NEW.project_id;
    IF candidate_id IS NOT NULL THEN
        PERFORM 1 FROM public.push_quality_golden_execution_candidates candidate
         WHERE candidate.id=candidate_id AND candidate.project_id=NEW.project_id
           AND candidate.golden_dataset_id=NEW.golden_dataset_id
           AND candidate.expires_at>clock_timestamp()
           AND candidate.status IN ('PENDING_REVIEW','IN_REVIEW')
           AND candidate.source_classification='EXECUTION_DERIVED' AND NOT candidate.control_eligible
         FOR SHARE;
        IF NOT FOUND THEN
            RAISE EXCEPTION 'Execution-derived review source expired or is no longer reviewable' USING ERRCODE='23514';
        END IF;
    END IF;
    RETURN NEW;
END;
$$;
CREATE TRIGGER guard_golden_execution_vote_retention_v795
    BEFORE INSERT ON public.push_quality_golden_dataset_votes
    FOR EACH ROW EXECUTE FUNCTION public.guard_golden_execution_review_retention_v795();
CREATE TRIGGER guard_golden_execution_oracle_retention_v795
    BEFORE INSERT ON public.push_quality_golden_dataset_oracles
    FOR EACH ROW EXECUTE FUNCTION public.guard_golden_execution_review_retention_v795();

-- Preserve the original readiness policy, counting independent evidence only.
CREATE OR REPLACE FUNCTION validate_push_quality_golden_ds_readiness_v769()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
DECLARE
    expected_sequence INTEGER;
    actual_labeled INTEGER;
    actual_positive INTEGER;
    actual_negative INTEGER;
    actual_minimum_slice INTEGER;
BEGIN
    SELECT COALESCE(max(value.assessment_sequence), 0) + 1
      INTO expected_sequence
      FROM push_quality_golden_dataset_readiness_assessments value
     WHERE value.golden_dataset_id = NEW.golden_dataset_id;
    SELECT count(*)::INTEGER,
           count(*) FILTER (WHERE oracle.final_label = 'PASS')::INTEGER,
           count(*) FILTER (WHERE oracle.final_label = 'FAIL')::INTEGER
      INTO actual_labeled, actual_positive, actual_negative
      FROM push_quality_golden_dataset_oracles oracle
     WHERE oracle.golden_dataset_id = NEW.golden_dataset_id
       AND oracle.project_id = NEW.project_id
       AND EXISTS (
           SELECT 1 FROM push_quality_golden_dataset_annotation_units unit
           JOIN push_quality_golden_dataset_waves wave ON wave.id=unit.wave_id
             AND wave.golden_dataset_id=unit.golden_dataset_id AND wave.project_id=unit.project_id
           WHERE unit.id=oracle.unit_id AND unit.golden_dataset_id=oracle.golden_dataset_id
             AND unit.project_id=oracle.project_id AND unit.source_item_id IS NOT NULL
             AND unit.execution_candidate_id IS NULL AND wave.source_purpose='INDEPENDENT_SOURCE'
       );
    SELECT COALESCE(min(slice_count), 0)::INTEGER
      INTO actual_minimum_slice
      FROM (
          SELECT slice.value, count(*) AS slice_count
            FROM push_quality_golden_dataset_oracles oracle
            JOIN push_quality_golden_dataset_annotation_units unit
              ON unit.id = oracle.unit_id
             AND unit.golden_dataset_id = oracle.golden_dataset_id
      CROSS JOIN LATERAL jsonb_array_elements_text(unit.slice_codes) slice
           WHERE oracle.golden_dataset_id = NEW.golden_dataset_id
             AND oracle.project_id = NEW.project_id
             AND unit.project_id = oracle.project_id
             AND unit.source_item_id IS NOT NULL AND unit.execution_candidate_id IS NULL
             AND EXISTS (SELECT 1 FROM push_quality_golden_dataset_waves wave
                 WHERE wave.id=unit.wave_id AND wave.golden_dataset_id=unit.golden_dataset_id
                   AND wave.project_id=unit.project_id AND wave.source_purpose='INDEPENDENT_SOURCE')
           GROUP BY slice.value
      ) counts;

    IF NEW.assessment_sequence <> expected_sequence
       OR NEW.labeled_count <> actual_labeled
       OR NEW.oracle_positive_count <> actual_positive
       OR NEW.oracle_negative_count <> actual_negative
       OR NEW.minimum_slice_count <> actual_minimum_slice
       OR NEW.assessment_snapshot ->> 'goldenDatasetId'
            <> NEW.golden_dataset_id::TEXT
       OR NEW.assessment_snapshot ->> 'evaluatorCode' <> NEW.evaluator_code
       OR NEW.assessment_snapshot ->> 'waveId' <> NEW.wave_id::TEXT
       OR NEW.assessment_snapshot ->> 'status' <> NEW.status
       OR NOT EXISTS (
           SELECT 1
             FROM push_quality_golden_datasets dataset
             JOIN push_quality_golden_dataset_waves wave
               ON wave.id = NEW.wave_id
              AND wave.golden_dataset_id = dataset.id
              AND wave.project_id = dataset.project_id
              AND wave.evaluator_code = dataset.evaluator_code
            WHERE dataset.id = NEW.golden_dataset_id
              AND dataset.project_id = NEW.project_id
              AND dataset.evaluator_code = NEW.evaluator_code
              AND dataset.status = 'LABELING'
              AND dataset.required_target = NEW.required_target
              AND wave.source_purpose = 'INDEPENDENT_SOURCE'
              AND wave.status IN ('READY', 'INSUFFICIENT_EVIDENCE')
       ) THEN
        RAISE EXCEPTION
            'Golden readiness assessment does not match its exact dataset evidence'
            USING ERRCODE = '23514';
    END IF;

    IF NEW.status = 'READY'
       AND (
           NEW.labeled_count < NEW.required_target
           OR NEW.oracle_positive_count < 60
           OR NEW.oracle_negative_count < 60
           OR NEW.minimum_slice_count < 20
           OR NEW.agreement_alpha_lower IS NULL
           OR NEW.agreement_alpha_lower < 0.800000
           OR NEW.agreement_ci_half_width IS NULL
           OR NEW.agreement_ci_half_width > 0.050000
           OR jsonb_array_length(NEW.reason_codes) <> 0
       ) THEN
        RAISE EXCEPTION 'READY Golden assessment does not meet quality policy'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;
