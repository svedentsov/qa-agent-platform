SET LOCAL lock_timeout = '2s';
SET LOCAL statement_timeout = '30s';

-- Stored generated columns are not populated in NEW for BEFORE UPDATE
-- triggers. Exclude only those derived columns from the immutable JSON
-- comparisons; their source display_metrics_json remains fenced.
CREATE OR REPLACE FUNCTION guard_terminal_push_row_evaluation()
RETURNS trigger
LANGUAGE plpgsql
SECURITY INVOKER
SET search_path = pg_catalog, pg_temp
AS $guard_row_evaluation$
DECLARE
    old_status_rank INTEGER;
    new_status_rank INTEGER;
    retry_is_fenced BOOLEAN;
BEGIN
    IF TG_OP = 'DELETE' THEN
        RAISE EXCEPTION 'push row evaluations cannot be deleted'
            USING ERRCODE = '23514';
    END IF;

    IF NEW.id IS DISTINCT FROM OLD.id
        OR NEW.project_id IS DISTINCT FROM OLD.project_id
        OR NEW.source_run_id IS DISTINCT FROM OLD.source_run_id
        OR NEW.root_run_id IS DISTINCT FROM OLD.root_run_id
        OR NEW.source_row_id IS DISTINCT FROM OLD.source_row_id
        OR NEW.origin_row_id IS DISTINCT FROM OLD.origin_row_id
        OR NEW.execution_kind IS DISTINCT FROM OLD.execution_kind
        OR NEW.parent_row_evaluation_id IS DISTINCT FROM OLD.parent_row_evaluation_id
        OR NEW.content_revision_id IS DISTINCT FROM OLD.content_revision_id
        OR NEW.revision_number IS DISTINCT FROM OLD.revision_number
        OR NEW.trigger IS DISTINCT FROM OLD.trigger
        OR NEW.contributes_to_batch_verdict IS DISTINCT FROM OLD.contributes_to_batch_verdict
        OR NEW.profile_version IS DISTINCT FROM OLD.profile_version
        OR NEW.rule_version IS DISTINCT FROM OLD.rule_version
        OR NEW.prompt_version IS DISTINCT FROM OLD.prompt_version
        OR NEW.rubric_version IS DISTINCT FROM OLD.rubric_version
        OR NEW.model_capability_profile_version IS DISTINCT FROM OLD.model_capability_profile_version
        OR NEW.model_fingerprint IS DISTINCT FROM OLD.model_fingerprint
        OR NEW.semantic_cache_policy IS DISTINCT FROM OLD.semantic_cache_policy
        OR NEW.approval_id IS DISTINCT FROM OLD.approval_id
        OR NEW.idempotency_key_hash IS DISTINCT FROM OLD.idempotency_key_hash
        OR NEW.request_fingerprint IS DISTINCT FROM OLD.request_fingerprint
        OR NEW.command_reason IS DISTINCT FROM OLD.command_reason
        OR NEW.created_by IS DISTINCT FROM OLD.created_by
        OR NEW.created_at IS DISTINCT FROM OLD.created_at
    THEN
        RAISE EXCEPTION 'push row evaluation snapshot is immutable'
            USING ERRCODE = '23514';
    END IF;

    IF NEW.version <> OLD.version + 1
        OR NEW.attempt_count < OLD.attempt_count
        OR NEW.attempt_count > OLD.attempt_count + 1
    THEN
        RAISE EXCEPTION
            'push row evaluation update requires one version step and monotonic attempt'
            USING ERRCODE = '23514';
    END IF;

    IF OLD.execution_kind = 'EVALUATOR_RERUN'
        OR NEW.execution_kind = 'EVALUATOR_RERUN' THEN
        IF OLD.execution_kind <> 'EVALUATOR_RERUN'
            OR NEW.execution_kind <> 'EVALUATOR_RERUN'
            OR OLD.status <> 'EVALUATING'
            OR NEW.status NOT IN ('COMPLETED', 'FAILED')
            OR NEW.attempt_count <> OLD.attempt_count + 1
            OR NEW.completed_at IS NULL
            OR (to_jsonb(NEW) - ARRAY[
                'status', 'semantic_state', 'failure_code', 'completed_at',
                'attempt_count', 'version', 'score_formula_result_json',
                'score_formula_engine_version', 'score_formula_digest'
            ]) IS DISTINCT FROM (to_jsonb(OLD) - ARRAY[
                'status', 'semantic_state', 'failure_code', 'completed_at',
                'attempt_count', 'version', 'score_formula_result_json',
                'score_formula_engine_version', 'score_formula_digest'
            ])
            OR NOT EXISTS (
                SELECT 1
                  FROM public.push_evaluator_rerun_targets target
                  JOIN public.push_evaluator_rerun_operations operation
                    ON operation.id = target.operation_id
                   AND operation.project_id = target.project_id
                   AND operation.source_run_id = target.source_run_id
                 WHERE target.id = NEW.id
                   AND target.project_id = NEW.project_id
                   AND target.source_run_id = NEW.source_run_id
                   AND target.source_row_id = NEW.source_row_id
                   AND target.status = NEW.status
                   AND target.completed_at = NEW.completed_at
                   AND target.failure_code IS NOT DISTINCT FROM NEW.failure_code
                   AND operation.status IN ('QUEUED', 'RUNNING')
            ) THEN
            RAISE EXCEPTION
                'evaluator rerun anchor terminal update is not target-fenced'
                USING ERRCODE = '23514';
        END IF;
        RETURN NEW;
    END IF;

    IF OLD.status IN ('COMPLETED', 'CANCELLED') THEN
        RAISE EXCEPTION 'terminal push row evaluation is immutable'
            USING ERRCODE = '23514';
    END IF;

    IF OLD.status = 'FAILED' AND NEW.status = 'EVALUATING'
        AND OLD.contributes_to_batch_verdict
        AND OLD.failure_code = 'DETERMINISTIC_EVALUATION_FAILED'
        AND NEW.failure_code IS NULL AND NEW.completed_at IS NULL
        AND NEW.semantic_state = 'RUNNING'
        AND (to_jsonb(NEW) - ARRAY[
            'status', 'semantic_state', 'failure_code', 'completed_at', 'version',
            'score_formula_result_json', 'score_formula_engine_version',
            'score_formula_digest'
        ]) = (to_jsonb(OLD) - ARRAY[
            'status', 'semantic_state', 'failure_code', 'completed_at', 'version',
            'score_formula_result_json', 'score_formula_engine_version',
            'score_formula_digest'
        ])
        AND EXISTS (
            SELECT 1 FROM public.push_evaluation_run_commands command
            JOIN public.push_evaluation_jobs job ON job.run_id = command.run_id
                AND job.project_id = command.project_id
            JOIN public.push_evaluation_runs run ON run.id = job.run_id AND run.project_id = job.project_id
            JOIN public.push_evaluation_rows row ON row.id = OLD.source_row_id AND row.run_id = run.id
            WHERE command.project_id = OLD.project_id AND command.run_id = OLD.source_run_id
                AND command.command_type = 'TECHNICAL_RETRY'
                AND command.previous_run_status = 'FAILED' AND command.result_run_status = 'EVALUATING'
                AND command.occurred_at = run.updated_at AND command.occurred_at >= OLD.completed_at
                AND run.status = 'EVALUATING' AND job.status = 'QUEUED'
                AND row.row_number > job.checkpoint_row_number
        )
    THEN
        RETURN NEW;
    END IF;

    IF OLD.status = 'FAILED' THEN
        IF NEW.status <> 'QUEUED'
            OR NEW.failure_code IS NOT NULL
            OR NEW.completed_at IS NOT NULL
            OR NEW.attempt_count <> OLD.attempt_count
            OR (to_jsonb(NEW) - ARRAY[
                'status', 'failure_code', 'completed_at', 'version',
                'score_formula_result_json', 'score_formula_engine_version',
                'score_formula_digest'
            ] IS DISTINCT FROM to_jsonb(OLD) - ARRAY[
                'status', 'failure_code', 'completed_at', 'version',
                'score_formula_result_json', 'score_formula_engine_version',
                'score_formula_digest'
            ])
        THEN
            RAISE EXCEPTION
                'terminal push row evaluation is immutable unless fenced technical retry requeues FAILED'
                USING ERRCODE = '23514';
        END IF;

        SELECT EXISTS (
            SELECT 1
              FROM public.push_row_evaluation_jobs job
              JOIN public.push_row_evaluation_commands command
                ON command.row_evaluation_id = job.row_evaluation_id
               AND command.id = job.last_command_id
             WHERE job.row_evaluation_id = OLD.id
               AND job.project_id = OLD.project_id
               AND job.source_run_id = OLD.source_run_id
               AND job.source_row_id = OLD.source_row_id
               AND job.status = 'READY'
               AND job.attempt_count = OLD.attempt_count
               AND job.lease_owner IS NULL
               AND job.lease_token IS NULL
               AND job.lease_expires_at IS NULL
               AND command.command_type = 'TECHNICAL_RETRY'
               AND command.previous_evaluation_status = 'FAILED'
               AND command.result_evaluation_status = 'QUEUED'
               AND command.next_attempt_number = OLD.attempt_count + 1
               AND command.occurred_at >= OLD.completed_at
        ) INTO retry_is_fenced;

        IF NOT retry_is_fenced THEN
            RAISE EXCEPTION
                'FAILED push row evaluation retry is not command/job fenced'
                USING ERRCODE = '23514';
        END IF;
        RETURN NEW;
    END IF;

    old_status_rank := CASE OLD.status
        WHEN 'QUEUED' THEN 1
        WHEN 'VALIDATING' THEN 2
        WHEN 'EVALUATING' THEN 3
        WHEN 'AGGREGATING' THEN 4
        ELSE NULL
    END;
    new_status_rank := CASE NEW.status
        WHEN 'QUEUED' THEN 1
        WHEN 'VALIDATING' THEN 2
        WHEN 'EVALUATING' THEN 3
        WHEN 'AGGREGATING' THEN 4
        ELSE NULL
    END;

    IF NEW.status <> OLD.status
        AND NEW.status NOT IN ('COMPLETED', 'FAILED', 'CANCELLED')
        AND (old_status_rank IS NULL OR new_status_rank IS NULL
            OR new_status_rank <= old_status_rank)
    THEN
        RAISE EXCEPTION 'invalid push row evaluation status transition'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END
$guard_row_evaluation$;
