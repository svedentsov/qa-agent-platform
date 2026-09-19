-- V872's deferred control guard runs on push_quality_golden_native_controls,
-- whose rows do not carry project_id. Resolve the project through the immutable
-- successor lineage instead. This is a forward repair: V872 remains unchanged
-- so already-applied Flyway history keeps its checksum.
SET LOCAL lock_timeout = '5s';
SET LOCAL statement_timeout = '60s';

CREATE OR REPLACE FUNCTION public.guard_golden_independent_control_v872()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    IF NOT EXISTS (
        SELECT 1
          FROM public.push_quality_golden_independent_control_successors successor
         WHERE successor.control_id = NEW.id
    ) THEN
        RETURN NEW;
    END IF;

    IF NOT EXISTS (
        SELECT 1
          FROM public.push_quality_golden_independent_control_successors successor
          JOIN public.push_quality_golden_native_controls parent_control
            ON parent_control.id = successor.parent_control_id
           AND parent_control.state = 'FAILED'
          JOIN public.push_quality_golden_native_admissions parent_admission
            ON parent_admission.run_id = parent_control.run_id
           AND parent_admission.project_id = successor.project_id
         WHERE successor.control_id = NEW.id
           AND successor.successor_pipeline_run_id = NEW.run_id
           AND successor.control_dataset_id = NEW.dataset_id
           AND successor.parent_control_id <> NEW.id
           AND NEW.golden_dataset_id = successor.golden_dataset_id
           AND NEW.candidate_id = parent_control.candidate_id
           AND NEW.previous_control_id IS NULL
           AND NEW.recovery_operation_id IS NULL
           AND NEW.recovery_response_hash IS NULL
           AND NEW.recovery_reason IS NULL
           AND NEW.attempt_number = 1
           AND NOT EXISTS (
               SELECT 1
                 FROM public.push_quality_dataset_items item
                WHERE item.dataset_id = NEW.dataset_id
           )
    ) THEN
        RAISE EXCEPTION 'GOLDEN_INDEPENDENT_SUCCESSOR_CONTROL_INVALID'
            USING ERRCODE = '23514';
    END IF;

    RETURN NEW;
END;
$$;

REVOKE ALL ON FUNCTION public.guard_golden_independent_control_v872() FROM PUBLIC;
