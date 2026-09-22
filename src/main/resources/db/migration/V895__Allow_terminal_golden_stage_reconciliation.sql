-- Permit only the terminal-parent reconciliation that closes durable stage
-- attempts after their parent and dataset projection have already failed.
-- No payload, retry, dispatch, or new model operation is introduced here.
SET LOCAL lock_timeout = '2s';
SET LOCAL statement_timeout = '30s';

CREATE OR REPLACE FUNCTION public.guard_push_quality_golden_pipeline_stage_attempt_v892()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
DECLARE
    previous_stage VARCHAR(24);
    source_binding_snapshot RECORD;
    recovered_expired_owner BOOLEAN := FALSE;
    reclaimed_expired_owner BOOLEAN := FALSE;
    terminal_parent_reconciliation BOOLEAN := FALSE;
BEGIN
    IF TG_OP = 'DELETE' THEN
        RAISE EXCEPTION 'GOLDEN_PIPELINE_STAGE_ATTEMPT_IMMUTABLE' USING ERRCODE = '23514';
    END IF;

    IF TG_OP = 'INSERT' THEN
        IF NOT EXISTS (
            SELECT 1
              FROM public.push_quality_golden_pipeline_run_datasets dataset
              JOIN public.push_quality_golden_pipeline_runs run
                ON run.id = dataset.run_id AND run.project_id = dataset.project_id
             WHERE dataset.run_id = NEW.run_id
               AND dataset.golden_dataset_id = NEW.golden_dataset_id
               AND dataset.project_id = NEW.project_id
               AND dataset.evaluator_code = NEW.evaluator_code
               AND run.status = 'RUNNING'
        ) THEN
            RAISE EXCEPTION 'GOLDEN_PIPELINE_STAGE_ATTEMPT_SCOPE_INVALID' USING ERRCODE = '23514';
        END IF;
        IF NEW.state <> 'PENDING' OR NEW.revision <> 1 THEN
            RAISE EXCEPTION 'GOLDEN_PIPELINE_STAGE_ATTEMPT_INITIAL_STATE_INVALID' USING ERRCODE = '23514';
        END IF;
        IF NEW.attempt > 1 THEN
            IF NOT EXISTS (
                SELECT 1
                  FROM public.push_quality_golden_pipeline_stage_attempts prior
                 WHERE prior.run_id = NEW.run_id
                   AND prior.golden_dataset_id = NEW.golden_dataset_id
                   AND prior.stage = NEW.stage
                   AND prior.attempt = NEW.attempt - 1
                   AND prior.state = 'FAILED'
                   AND prior.logical_operation_sha256 = NEW.logical_operation_sha256
                   AND prior.input_sha256 = NEW.input_sha256
            ) OR EXISTS (
                SELECT 1
                  FROM public.push_quality_golden_pipeline_stage_attempts unknown
                 WHERE unknown.run_id = NEW.run_id
                   AND unknown.golden_dataset_id = NEW.golden_dataset_id
                   AND unknown.stage = NEW.stage
                   AND unknown.state = 'UNKNOWN'
            ) THEN
                RAISE EXCEPTION 'GOLDEN_PIPELINE_STAGE_RETRY_NOT_PERMITTED' USING ERRCODE = '23514';
            END IF;
        ELSE
            previous_stage := CASE NEW.stage
                WHEN 'SOURCE' THEN NULL
                WHEN 'IMPORT' THEN 'SOURCE'
                WHEN 'ANNOTATION' THEN 'IMPORT'
                WHEN 'ADJUDICATION' THEN 'ANNOTATION'
                WHEN 'READINESS' THEN 'ADJUDICATION'
                WHEN 'MATERIALIZE' THEN 'READINESS'
                WHEN 'CONTROL' THEN 'MATERIALIZE'
                WHEN 'DECISION' THEN 'CONTROL'
                WHEN 'MANIFEST' THEN 'DECISION'
            END;
            IF previous_stage IS NOT NULL AND NOT EXISTS (
                SELECT 1
                  FROM public.push_quality_golden_pipeline_stage_attempts prior
                 WHERE prior.run_id = NEW.run_id
                   AND prior.golden_dataset_id = NEW.golden_dataset_id
                   AND prior.stage = previous_stage
                   AND prior.state = 'SUCCEEDED'
            ) THEN
                RAISE EXCEPTION 'GOLDEN_PIPELINE_STAGE_PREDECESSOR_NOT_SUCCEEDED' USING ERRCODE = '23514';
            END IF;
        END IF;
        IF NEW.stage = 'SOURCE' THEN
            PERFORM 1
              FROM public.push_quality_golden_pipeline_import_bindings binding
             WHERE binding.run_id = NEW.run_id
               AND binding.golden_dataset_id = NEW.golden_dataset_id;
            IF NOT FOUND THEN
                RAISE EXCEPTION 'GOLDEN_PIPELINE_SOURCE_BINDING_INCOMPLETE' USING ERRCODE = '23514';
            END IF;
            FOR source_binding_snapshot IN
                SELECT binding.row_count AS expected_source_count,
                       count(source.source_item_id) AS bound_source_count
              FROM public.push_quality_golden_pipeline_import_bindings binding
              LEFT JOIN public.push_quality_golden_pipeline_source_bindings source
                ON source.run_id = binding.run_id
               AND source.golden_dataset_id = binding.golden_dataset_id
               AND source.import_id = binding.import_id
             WHERE binding.run_id = NEW.run_id
               AND binding.golden_dataset_id = NEW.golden_dataset_id
             GROUP BY binding.run_id, binding.golden_dataset_id, binding.import_id, binding.row_count
            LOOP
                IF source_binding_snapshot.bound_source_count::BIGINT
                    <> source_binding_snapshot.expected_source_count::BIGINT THEN
                    RAISE EXCEPTION 'GOLDEN_PIPELINE_SOURCE_BINDING_INCOMPLETE' USING ERRCODE = '23514';
                END IF;
            END LOOP;
        END IF;
        RETURN NEW;
    END IF;

    IF NEW.run_id IS DISTINCT FROM OLD.run_id
       OR NEW.golden_dataset_id IS DISTINCT FROM OLD.golden_dataset_id
       OR NEW.project_id IS DISTINCT FROM OLD.project_id
       OR NEW.evaluator_code IS DISTINCT FROM OLD.evaluator_code
       OR NEW.stage IS DISTINCT FROM OLD.stage
       OR NEW.stage_rank IS DISTINCT FROM OLD.stage_rank
       OR NEW.attempt IS DISTINCT FROM OLD.attempt
       OR NEW.logical_operation_sha256 IS DISTINCT FROM OLD.logical_operation_sha256
       OR NEW.input_sha256 IS DISTINCT FROM OLD.input_sha256
       OR NEW.created_at IS DISTINCT FROM OLD.created_at
       OR NEW.revision <> OLD.revision + 1
       OR NEW.updated_at < OLD.updated_at THEN
        RAISE EXCEPTION 'GOLDEN_PIPELINE_STAGE_ATTEMPT_MUTATION_INVALID' USING ERRCODE = '23514';
    END IF;

    terminal_parent_reconciliation :=
        ((OLD.state = 'PENDING' AND NEW.state = 'FAILED')
            OR (OLD.state = 'IN_FLIGHT' AND NEW.state = 'UNKNOWN'))
        AND NEW.output_sha256 IS NULL
        AND NEW.failure_code IS NOT NULL
        AND NEW.completed_at IS NOT NULL
        AND EXISTS (
            SELECT 1
              FROM public.push_quality_golden_pipeline_runs parent
              JOIN public.push_quality_golden_pipeline_run_datasets dataset
                ON dataset.run_id = parent.id
               AND dataset.project_id = parent.project_id
               AND dataset.golden_dataset_id = NEW.golden_dataset_id
             WHERE parent.id = NEW.run_id
               AND parent.project_id = NEW.project_id
               AND parent.status = 'FAILED'
               AND dataset.status = 'FAILED'
               AND NEW.failure_code IS NOT DISTINCT FROM
                    coalesce(parent.failure_code, 'GOLDEN_NATIVE_PARENT_FAILURE_PROPAGATED')
               AND dataset.failure_code IS NOT DISTINCT FROM NEW.failure_code
               AND NEW.worker_id IS NOT DISTINCT FROM coalesce(OLD.worker_id, parent.worker_id)
               AND NEW.fencing_token IS NOT DISTINCT FROM coalesce(OLD.fencing_token, parent.fencing_token)
               AND NEW.fence_generation IS NOT DISTINCT FROM coalesce(OLD.fence_generation, parent.fence_generation)
               AND NEW.lease_until IS NOT DISTINCT FROM coalesce(OLD.lease_until, parent.lease_until)
               AND NEW.heartbeat_at IS NOT DISTINCT FROM coalesce(OLD.heartbeat_at, parent.heartbeat_at)
        );

    IF NOT (
        (OLD.state = 'PENDING' AND NEW.state = 'IN_FLIGHT')
        OR (OLD.state = 'PENDING' AND NEW.state = 'FAILED' AND terminal_parent_reconciliation)
        OR (OLD.state = 'IN_FLIGHT' AND NEW.state IN ('IN_FLIGHT', 'SUCCEEDED', 'FAILED', 'UNKNOWN'))
    ) THEN
        RAISE EXCEPTION 'GOLDEN_PIPELINE_STAGE_ATTEMPT_TRANSITION_INVALID' USING ERRCODE = '23514';
    END IF;
    recovered_expired_owner := OLD.state = 'IN_FLIGHT'
        AND NEW.state = 'UNKNOWN'
        AND OLD.lease_until <= clock_timestamp()
        AND NEW.fence_generation > OLD.fence_generation
        AND NEW.heartbeat_at >= OLD.heartbeat_at;
    reclaimed_expired_owner := OLD.state = 'IN_FLIGHT'
        AND NEW.state = 'IN_FLIGHT'
        AND OLD.lease_until <= clock_timestamp()
        AND NEW.fence_generation > OLD.fence_generation
        AND NEW.heartbeat_at >= OLD.heartbeat_at;
    IF OLD.state = 'IN_FLIGHT' AND NOT recovered_expired_owner
       AND NOT reclaimed_expired_owner AND (
        NEW.worker_id IS DISTINCT FROM OLD.worker_id
        OR NEW.fencing_token IS DISTINCT FROM OLD.fencing_token
        OR NEW.fence_generation IS DISTINCT FROM OLD.fence_generation
        OR NEW.lease_until < OLD.lease_until
        OR NEW.heartbeat_at < OLD.heartbeat_at
    ) THEN
        RAISE EXCEPTION 'GOLDEN_PIPELINE_STAGE_ATTEMPT_FENCE_MUTATION_INVALID' USING ERRCODE = '23514';
    END IF;
    IF NEW.state IN ('IN_FLIGHT', 'SUCCEEDED', 'FAILED', 'UNKNOWN')
       AND NOT terminal_parent_reconciliation
       AND NOT EXISTS (
        SELECT 1
          FROM public.push_quality_golden_pipeline_runs run
         WHERE run.id = NEW.run_id
           AND run.project_id = NEW.project_id
           AND run.status = 'RUNNING'
           AND run.worker_id = NEW.worker_id
           AND run.fencing_token = NEW.fencing_token
           AND run.fence_generation = NEW.fence_generation
           AND run.lease_until > clock_timestamp()
    ) THEN
        RAISE EXCEPTION 'GOLDEN_PIPELINE_STAGE_ATTEMPT_OWNER_FENCED' USING ERRCODE = '23514';
    END IF;
    IF NEW.state = 'SUCCEEDED' AND NEW.stage = 'IMPORT' THEN
        FOR source_binding_snapshot IN
            SELECT binding.row_count AS expected_source_count,
                   count(source.source_item_id) AS bound_source_count
              FROM public.push_quality_golden_pipeline_import_bindings binding
              LEFT JOIN public.push_quality_golden_pipeline_source_bindings source
                ON source.run_id = binding.run_id
               AND source.golden_dataset_id = binding.golden_dataset_id
               AND source.import_id = binding.import_id
             WHERE binding.run_id = NEW.run_id
               AND binding.golden_dataset_id = NEW.golden_dataset_id
             GROUP BY binding.run_id, binding.golden_dataset_id, binding.import_id, binding.row_count
        LOOP
            IF source_binding_snapshot.bound_source_count::BIGINT
                <> source_binding_snapshot.expected_source_count::BIGINT THEN
                RAISE EXCEPTION 'GOLDEN_PIPELINE_IMPORT_BINDING_INCOMPLETE' USING ERRCODE = '23514';
            END IF;
        END LOOP;
    END IF;
    RETURN NEW;
END;
$$;
