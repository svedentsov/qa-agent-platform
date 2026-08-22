-- Allow an operator to cancel one active individual row revision without
-- weakening the lease fence. The cancellation command is durable and
-- idempotent; a worker that was already processing the row loses its job
-- fence and therefore cannot publish a late terminal result.

ALTER TABLE push_row_evaluation_commands
    DROP CONSTRAINT chk_push_row_evaluation_commands_type,
    DROP CONSTRAINT chk_push_row_evaluation_commands_semantics,
    ADD CONSTRAINT chk_push_row_evaluation_commands_type
        CHECK (command_type IN ('CREATE', 'TECHNICAL_RETRY', 'CANCEL')),
    ADD CONSTRAINT chk_push_row_evaluation_commands_semantics
        CHECK (
            (
                command_type = 'CREATE'
                AND previous_evaluation_status IS NULL
                AND result_evaluation_status = 'QUEUED'
                AND next_attempt_number = 1
            )
            OR
            (
                command_type = 'TECHNICAL_RETRY'
                AND previous_evaluation_status = 'FAILED'
                AND result_evaluation_status = 'QUEUED'
            )
            OR
            (
                command_type = 'CANCEL'
                AND previous_evaluation_status IN (
                    'QUEUED', 'VALIDATING', 'EVALUATING', 'AGGREGATING'
                )
                AND result_evaluation_status = 'CANCELLED'
            )
        );

ALTER TABLE push_row_evaluation_jobs
    DROP CONSTRAINT chk_push_row_evaluation_jobs_status,
    DROP CONSTRAINT chk_push_row_evaluation_jobs_completion,
    ADD CONSTRAINT chk_push_row_evaluation_jobs_status
        CHECK (status IN (
            'READY', 'RUNNING', 'RETRY_WAIT',
            'COMPLETED', 'FAILED', 'CANCELLED'
        )),
    ADD CONSTRAINT chk_push_row_evaluation_jobs_completion
        CHECK (
            (
                status IN ('COMPLETED', 'FAILED', 'CANCELLED')
                AND completed_at IS NOT NULL
            )
            OR
            (
                status NOT IN ('COMPLETED', 'FAILED', 'CANCELLED')
                AND completed_at IS NULL
            )
        );

CREATE OR REPLACE FUNCTION guard_push_row_evaluation_job_mutation()
RETURNS trigger
LANGUAGE plpgsql
AS $guard_row_evaluation_job$
DECLARE
    retry_is_commanded BOOLEAN;
    cancel_is_commanded BOOLEAN;
    expired_running_reclaim BOOLEAN;
BEGIN
    IF TG_OP = 'DELETE' THEN
        RAISE EXCEPTION 'push row evaluation jobs cannot be deleted'
            USING ERRCODE = '23514';
    END IF;

    IF NEW.row_evaluation_id IS DISTINCT FROM OLD.row_evaluation_id
        OR NEW.project_id IS DISTINCT FROM OLD.project_id
        OR NEW.source_run_id IS DISTINCT FROM OLD.source_run_id
        OR NEW.source_row_id IS DISTINCT FROM OLD.source_row_id
        OR NEW.created_at IS DISTINCT FROM OLD.created_at
    THEN
        RAISE EXCEPTION 'push row evaluation job identity is immutable'
            USING ERRCODE = '23514';
    END IF;

    IF OLD.status IN ('COMPLETED', 'CANCELLED') THEN
        RAISE EXCEPTION 'terminal push row evaluation job is immutable'
            USING ERRCODE = '23514';
    END IF;

    IF NEW.version <> OLD.version + 1
        OR NEW.updated_at < OLD.updated_at
    THEN
        RAISE EXCEPTION
            'push row evaluation job update requires a fresh fence version'
            USING ERRCODE = '23514';
    END IF;

    expired_running_reclaim :=
        OLD.status = 'RUNNING'
        AND NEW.status = 'RUNNING'
        AND OLD.lease_expires_at <= statement_timestamp()
        AND NEW.lease_token IS DISTINCT FROM OLD.lease_token;

    IF (OLD.status = 'READY' AND NEW.status = 'RUNNING')
        OR expired_running_reclaim
    THEN
        IF NEW.attempt_count <> OLD.attempt_count + 1 THEN
            RAISE EXCEPTION
                'claim must increment Push row evaluation job attempt'
                USING ERRCODE = '23514';
        END IF;
    ELSIF NEW.attempt_count <> OLD.attempt_count THEN
        RAISE EXCEPTION
            'Push row evaluation job attempt changes only on claim'
            USING ERRCODE = '23514';
    END IF;

    IF OLD.status = 'RUNNING' AND NEW.status = 'RUNNING' THEN
        IF OLD.lease_expires_at <= statement_timestamp()
            AND NOT expired_running_reclaim
        THEN
            RAISE EXCEPTION
                'expired Push row evaluation job lease requires a fresh claim token'
                USING ERRCODE = '23514';
        ELSIF NOT expired_running_reclaim
            AND (
                NEW.lease_owner IS DISTINCT FROM OLD.lease_owner
                OR NEW.lease_token IS DISTINCT FROM OLD.lease_token
                OR NEW.lease_expires_at < OLD.lease_expires_at
            )
        THEN
            RAISE EXCEPTION
                'active Push row evaluation job lease identity is immutable'
                USING ERRCODE = '23514';
        END IF;
    END IF;

    IF NEW.last_command_id IS DISTINCT FROM OLD.last_command_id
        AND NOT (OLD.status = 'FAILED' AND NEW.status = 'READY')
        AND NEW.status <> 'CANCELLED'
    THEN
        RAISE EXCEPTION
            'Push row evaluation job command changes only on retry or cancellation'
            USING ERRCODE = '23514';
    END IF;

    IF NEW.status = 'CANCELLED' THEN
        IF OLD.status NOT IN ('READY', 'RUNNING', 'RETRY_WAIT')
            OR NEW.last_command_id IS NOT DISTINCT FROM OLD.last_command_id
        THEN
            RAISE EXCEPTION
                'Push row evaluation cancellation requires active work and a command'
                USING ERRCODE = '23514';
        END IF;

        SELECT EXISTS (
            SELECT 1
              FROM push_row_evaluation_commands command
             WHERE command.id = NEW.last_command_id
               AND command.row_evaluation_id = OLD.row_evaluation_id
               AND command.project_id = OLD.project_id
               AND command.source_run_id = OLD.source_run_id
               AND command.source_row_id = OLD.source_row_id
               AND command.command_type = 'CANCEL'
               AND command.previous_evaluation_status IN (
                   'QUEUED', 'VALIDATING', 'EVALUATING', 'AGGREGATING'
               )
               AND command.result_evaluation_status = 'CANCELLED'
               AND command.next_attempt_number = GREATEST(
                   OLD.attempt_count,
                   1
               )
               AND command.occurred_at >= OLD.created_at
        ) INTO cancel_is_commanded;

        IF NOT cancel_is_commanded THEN
            RAISE EXCEPTION
                'Push row evaluation cancellation is not command fenced'
                USING ERRCODE = '23514';
        END IF;
        RETURN NEW;
    END IF;

    IF OLD.status = 'FAILED' THEN
        IF NEW.status <> 'READY'
            OR NEW.last_command_id IS NOT DISTINCT FROM OLD.last_command_id
        THEN
            RAISE EXCEPTION
                'failed Push row evaluation job requires a new retry command'
                USING ERRCODE = '23514';
        END IF;

        SELECT EXISTS (
            SELECT 1
              FROM push_row_evaluation_commands command
             WHERE command.id = NEW.last_command_id
               AND command.row_evaluation_id = OLD.row_evaluation_id
               AND command.project_id = OLD.project_id
               AND command.source_run_id = OLD.source_run_id
               AND command.source_row_id = OLD.source_row_id
               AND command.command_type = 'TECHNICAL_RETRY'
               AND command.previous_evaluation_status = 'FAILED'
               AND command.result_evaluation_status = 'QUEUED'
               AND command.next_attempt_number = OLD.attempt_count + 1
               AND command.occurred_at >= OLD.completed_at
        ) INTO retry_is_commanded;

        IF NOT retry_is_commanded THEN
            RAISE EXCEPTION
                'failed Push row evaluation job retry is not command fenced'
                USING ERRCODE = '23514';
        END IF;
        RETURN NEW;
    END IF;

    IF NOT (
        NEW.status = OLD.status
        OR (OLD.status = 'READY' AND NEW.status IN ('RUNNING', 'FAILED'))
        OR (
            OLD.status = 'RUNNING'
            AND NEW.status IN ('RETRY_WAIT', 'COMPLETED', 'FAILED')
        )
        OR (
            OLD.status = 'RETRY_WAIT'
            AND NEW.status IN ('READY', 'FAILED')
        )
    ) THEN
        RAISE EXCEPTION 'invalid Push row evaluation job status transition'
            USING ERRCODE = '23514';
    END IF;

    RETURN NEW;
END
$guard_row_evaluation_job$;

CREATE OR REPLACE VIEW push_quality_operation_ledger_v1 AS
SELECT 'RUN_' || command.command_type AS operation_kind,
       command.project_id,
       'RUN'::TEXT AS scope_type,
       command.run_id AS scope_primary_id,
       NULL::UUID AS scope_secondary_id,
       NULL::UUID AS scope_tertiary_id,
       command.operation_generation,
       command.idempotency_key_hash,
       command.request_fingerprint,
       command.run_id AS result_id,
       command.occurred_at AS recorded_at
  FROM push_evaluation_run_commands command
UNION ALL
SELECT CASE command.command_type
           WHEN 'CREATE' THEN 'ROW_EVALUATION_CREATE'
           WHEN 'TECHNICAL_RETRY' THEN 'ROW_TECHNICAL_RETRY'
           WHEN 'CANCEL' THEN 'ROW_EVALUATION_CANCEL'
       END,
       command.project_id,
       'ROW',
       command.source_run_id,
       command.source_row_id,
       command.row_evaluation_id,
       command.operation_generation,
       command.idempotency_key_hash,
       command.request_fingerprint,
       command.row_evaluation_id,
       command.occurred_at
  FROM push_row_evaluation_commands command
UNION ALL
SELECT 'CORRECTED_RUN_CREATE',
       input.project_id,
       'CORRECTED_RUN',
       input.parent_run_id,
       input.source_row_id,
       input.selected_row_evaluation_id,
       input.operation_generation,
       child.idempotency_key_hash,
       input.request_fingerprint,
       input.child_run_id,
       input.created_at
  FROM push_corrected_run_inputs input
  JOIN push_evaluation_runs child
    ON child.id = input.child_run_id
   AND child.project_id = input.project_id
UNION ALL
SELECT 'CORRECTED_EXPORT_CREATE',
       export.project_id,
       'EXPORT',
       export.run_id,
       NULL::UUID,
       NULL::UUID,
       export.operation_generation,
       export.idempotency_key_hash,
       export.selection_fingerprint,
       export.id,
       export.created_at
  FROM push_evaluation_exports export
UNION ALL
SELECT 'PERSONALIZATION_DECISION',
       decision.project_id,
       'PERSONALIZATION_DECISION',
       decision.context_snapshot_id,
       decision.experiment_id,
       NULL::UUID,
       decision.operation_generation,
       decision.idempotency_key_hash,
       decision.request_fingerprint,
       decision.id,
       decision.decided_at
  FROM push_personalization_decisions decision
UNION ALL
SELECT 'PERSONALIZATION_SEND',
       send.project_id,
       'PERSONALIZATION_SEND',
       send.decision_id,
       NULL::UUID,
       NULL::UUID,
       send.operation_generation,
       send.idempotency_key_hash,
       send.request_fingerprint,
       send.id,
       send.recorded_at
  FROM push_personalization_send_events send
UNION ALL
SELECT 'PERSONALIZATION_OUTCOME',
       outcome.project_id,
       'PERSONALIZATION_OUTCOME',
       outcome.decision_id,
       outcome.send_event_id,
       NULL::UUID,
       outcome.operation_generation,
       outcome.idempotency_key_hash,
       outcome.request_fingerprint,
       outcome.id,
       outcome.recorded_at
  FROM push_personalization_outcomes outcome;

COMMENT ON VIEW push_quality_operation_ledger_v1 IS
    'Privacy-safe authoritative projection of typed Push Quality operation identities and result coordinates.';
