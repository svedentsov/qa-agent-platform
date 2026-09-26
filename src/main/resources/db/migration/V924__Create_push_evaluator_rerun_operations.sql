-- Durable evaluator-specific reruns over an immutable completed audit.
-- Each target has a non-contributing row-evaluation anchor for semantic FK and
-- budget lineage. Source row pointers and verdict projections stay untouched.

SET LOCAL lock_timeout = '2s';
SET LOCAL statement_timeout = '30s';

ALTER TABLE push_row_evaluations
    ADD COLUMN execution_kind VARCHAR(24) NOT NULL DEFAULT 'ROW';

ALTER TABLE push_row_evaluations
    DROP CONSTRAINT uq_push_row_evaluations_revision,
    DROP CONSTRAINT chk_push_row_evaluations_trigger,
    ADD CONSTRAINT chk_push_row_evaluations_execution_kind
        CHECK (execution_kind IN ('ROW', 'DIAGNOSTIC', 'EVALUATOR_RERUN')),
    ADD CONSTRAINT chk_push_row_evaluations_trigger
        CHECK (trigger IN (
            'BATCH_INITIAL', 'BATCH_CHILD', 'FULL_RESCORE',
            'SAME_CONTENT', 'EDITED_CONTENT', 'EVALUATOR_RERUN'
        ));

CREATE UNIQUE INDEX uq_push_row_evaluations_revision
    ON push_row_evaluations(root_run_id, origin_row_id, revision_number)
    WHERE execution_kind <> 'EVALUATOR_RERUN';

DROP INDEX uq_push_row_evaluations_active_origin;
CREATE UNIQUE INDEX uq_push_row_evaluations_active_origin
    ON push_row_evaluations(project_id, root_run_id, origin_row_id)
    WHERE execution_kind <> 'EVALUATOR_RERUN'
      AND status IN ('QUEUED', 'VALIDATING', 'EVALUATING', 'AGGREGATING');

CREATE TABLE push_evaluator_rerun_operations
(
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL REFERENCES test_case_projects(id) ON DELETE RESTRICT,
    source_run_id UUID NOT NULL REFERENCES push_evaluation_runs(id) ON DELETE RESTRICT,
    evaluator_code VARCHAR(120) NOT NULL,
    target_kind VARCHAR(8) NOT NULL,
    pinned_evaluator_version_id UUID NOT NULL,
    pinned_evaluator_version INTEGER NOT NULL,
    definition_digest VARCHAR(64) NOT NULL,
    config_fingerprint VARCHAR(64) NOT NULL,
    pinned_material_json JSONB NOT NULL,
    task_versions_json JSONB NOT NULL,
    approval_id UUID NOT NULL,
    idempotency_key_hash VARCHAR(64) NOT NULL,
    request_fingerprint VARCHAR(64) NOT NULL,
    generation BIGINT NOT NULL,
    created_by VARCHAR(200) NOT NULL,
    status VARCHAR(16) NOT NULL,
    target_count INTEGER NOT NULL,
    completed_count INTEGER NOT NULL DEFAULT 0,
    failed_count INTEGER NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ NOT NULL,
    completed_at TIMESTAMPTZ,

    CONSTRAINT uq_push_evaluator_rerun_idempotency
        UNIQUE (project_id, source_run_id, idempotency_key_hash, generation),
    CONSTRAINT uq_push_evaluator_rerun_approval UNIQUE (approval_id),
    CONSTRAINT uq_push_evaluator_rerun_scope UNIQUE (project_id, source_run_id, id),
    CONSTRAINT chk_push_evaluator_rerun_evaluator
        CHECK (evaluator_code ~ '^[A-Z][A-Z0-9_]{2,119}$'),
    CONSTRAINT chk_push_evaluator_rerun_target
        CHECK (target_kind = 'AUDIT'),
    CONSTRAINT chk_push_evaluator_rerun_versions
        CHECK (pinned_evaluator_version > 0
            AND definition_digest ~ '^[0-9a-f]{64}$'
            AND config_fingerprint ~ '^[0-9a-f]{64}$'),
    CONSTRAINT chk_push_evaluator_rerun_idempotency
        CHECK (idempotency_key_hash ~ '^[0-9a-f]{64}$'
            AND request_fingerprint ~ '^[0-9a-f]{64}$'
            AND generation BETWEEN 0 AND 999999999),
    CONSTRAINT chk_push_evaluator_rerun_pins_json
        CHECK (jsonb_typeof(pinned_material_json) = 'object'
            AND jsonb_typeof(task_versions_json) = 'object'),
    CONSTRAINT chk_push_evaluator_rerun_actor
        CHECK (btrim(created_by) <> '' AND length(created_by) <= 200
            AND created_by !~ '[[:cntrl:]]'),
    CONSTRAINT chk_push_evaluator_rerun_status
        CHECK (status IN ('QUEUED', 'RUNNING', 'COMPLETED', 'PARTIAL', 'FAILED')),
    CONSTRAINT chk_push_evaluator_rerun_counters
        CHECK (target_count > 0 AND completed_count >= 0 AND failed_count >= 0
            AND completed_count + failed_count <= target_count
            AND (status <> 'COMPLETED' OR completed_count = target_count)
            AND (status NOT IN ('PARTIAL', 'FAILED')
                OR completed_count + failed_count = target_count)
            AND (status <> 'FAILED' OR failed_count = target_count)
            AND (status <> 'PARTIAL'
                OR (completed_count > 0 AND failed_count > 0))
            AND ((status IN ('COMPLETED', 'PARTIAL', 'FAILED'))
                = (completed_at IS NOT NULL))),
    CONSTRAINT fk_push_evaluator_rerun_source
        FOREIGN KEY (project_id, source_run_id)
        REFERENCES push_evaluation_runs(project_id, id) ON DELETE RESTRICT,
    CONSTRAINT fk_push_evaluator_rerun_approval
        FOREIGN KEY (approval_id) REFERENCES push_semantic_execution_approvals(id)
        ON DELETE RESTRICT DEFERRABLE INITIALLY DEFERRED
);

CREATE INDEX idx_push_evaluator_rerun_source
    ON push_evaluator_rerun_operations(project_id, source_run_id, created_at DESC, id DESC);
CREATE INDEX idx_push_evaluator_rerun_queue
    ON push_evaluator_rerun_operations(status, created_at, id)
    WHERE status IN ('QUEUED', 'RUNNING');

CREATE TABLE push_evaluator_rerun_targets
(
    id UUID PRIMARY KEY,
    operation_id UUID NOT NULL,
    project_id UUID NOT NULL,
    source_run_id UUID NOT NULL,
    source_row_id UUID NOT NULL,
    origin_row_id UUID NOT NULL,
    source_row_evaluation_id UUID NOT NULL,
    row_number INTEGER NOT NULL,
    content_revision_id UUID NOT NULL,
    content_artifact_locator VARCHAR(320) NOT NULL,
    content_hash VARCHAR(64) NOT NULL,
    retention_deadline TIMESTAMPTZ NOT NULL,
    status VARCHAR(16) NOT NULL,
    attempt_number INTEGER NOT NULL DEFAULT 0,
    next_attempt_at TIMESTAMPTZ NOT NULL,
    lease_owner VARCHAR(160),
    lease_token UUID,
    lease_expires_at TIMESTAMPTZ,
    version BIGINT NOT NULL DEFAULT 0,
    result_envelope_json JSONB,
    failure_code VARCHAR(80),
    created_at TIMESTAMPTZ NOT NULL,
    completed_at TIMESTAMPTZ,

    CONSTRAINT uq_push_evaluator_rerun_target_source
        UNIQUE (operation_id, source_row_id),
    CONSTRAINT uq_push_evaluator_rerun_target_scope
        UNIQUE (project_id, source_run_id, operation_id, id),
    CONSTRAINT fk_push_evaluator_rerun_target_operation
        FOREIGN KEY (project_id, source_run_id, operation_id)
        REFERENCES push_evaluator_rerun_operations(project_id, source_run_id, id)
        ON DELETE RESTRICT,
    CONSTRAINT fk_push_evaluator_rerun_target_row
        FOREIGN KEY (source_row_id) REFERENCES push_evaluation_rows(id)
        ON DELETE RESTRICT,
    CONSTRAINT fk_push_evaluator_rerun_target_source_evaluation
        FOREIGN KEY (source_row_evaluation_id) REFERENCES push_row_evaluations(id)
        ON DELETE RESTRICT,
    CONSTRAINT fk_push_evaluator_rerun_target_content
        FOREIGN KEY (content_revision_id) REFERENCES push_content_revisions(id)
        ON DELETE RESTRICT,
    CONSTRAINT chk_push_evaluator_rerun_target_scope
        CHECK (row_number > 0 AND content_hash ~ '^[0-9a-f]{64}$'
            AND retention_deadline > created_at
            AND content_artifact_locator ~
              '^pushquality://projects/[0-9a-f-]{36}/runs/[0-9a-f-]{36}/'),
    CONSTRAINT chk_push_evaluator_rerun_target_status
        CHECK (status IN ('READY', 'RUNNING', 'RETRY_WAIT', 'COMPLETED', 'FAILED')),
    CONSTRAINT chk_push_evaluator_rerun_target_lease
        CHECK ((status = 'RUNNING' AND lease_owner IS NOT NULL
                AND lease_token IS NOT NULL AND lease_expires_at IS NOT NULL)
            OR (status <> 'RUNNING' AND lease_owner IS NULL
                AND lease_token IS NULL AND lease_expires_at IS NULL)),
    CONSTRAINT chk_push_evaluator_rerun_target_completion
        CHECK ((status IN ('COMPLETED', 'FAILED')) = (completed_at IS NOT NULL)
            AND (result_envelope_json IS NULL
                OR jsonb_typeof(result_envelope_json) = 'object')
            AND (status <> 'COMPLETED' OR result_envelope_json IS NOT NULL)
            AND (failure_code IS NULL OR failure_code ~ '^[A-Z0-9_]{1,80}$')),
    CONSTRAINT chk_push_evaluator_rerun_target_counters
        CHECK (attempt_number >= 0 AND version >= 0)
);

CREATE INDEX idx_push_evaluator_rerun_targets_queue
    ON push_evaluator_rerun_targets(status, next_attempt_at, lease_expires_at, created_at, id)
    WHERE status IN ('READY', 'RUNNING', 'RETRY_WAIT');
CREATE INDEX idx_push_evaluator_rerun_targets_operation
    ON push_evaluator_rerun_targets(operation_id, row_number, id);

ALTER TABLE push_evaluator_rerun_targets
    ADD CONSTRAINT fk_push_evaluator_rerun_target_anchor
    FOREIGN KEY (project_id, source_run_id, source_row_id, id)
    REFERENCES push_row_evaluations(project_id, source_run_id, source_row_id, id)
    ON DELETE RESTRICT DEFERRABLE INITIALLY DEFERRED;

ALTER TABLE push_semantic_execution_approvals
    DROP CONSTRAINT chk_push_semantic_execution_approval_subject,
    ADD CONSTRAINT chk_push_semantic_execution_approval_subject
        CHECK (evaluation_subject_type IN (
            'BATCH_RUN', 'ROW_REVISION', 'EVALUATOR_RERUN'
        )),
    ADD CONSTRAINT chk_push_semantic_execution_approval_rerun_binding
        CHECK (evaluation_subject_type <> 'EVALUATOR_RERUN'
            OR evaluation_subject_id IS NOT NULL);

ALTER TABLE push_semantic_batches
    DROP CONSTRAINT chk_push_semantic_batches_subject,
    ADD CONSTRAINT chk_push_semantic_batches_subject
        CHECK (evaluation_subject_type IN (
                'BATCH_RUN', 'ROW_REVISION', 'EVALUATOR_RERUN'
            ) AND (evaluation_subject_type <> 'BATCH_RUN'
                OR evaluation_subject_id = run_id)),
    VALIDATE CONSTRAINT chk_push_semantic_batches_subject;

CREATE OR REPLACE FUNCTION bind_push_semantic_batch_scope()
RETURNS trigger
LANGUAGE plpgsql
SECURITY INVOKER
SET search_path = pg_catalog, pg_temp
AS $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM public.push_evaluation_runs run
         WHERE run.project_id = NEW.project_id AND run.id = NEW.run_id
    ) THEN
        RAISE EXCEPTION 'push semantic batch project/run scope is invalid'
            USING ERRCODE = '23503';
    END IF;
    IF NEW.evaluation_subject_type = 'ROW_REVISION'
       AND NOT EXISTS (
            SELECT 1 FROM public.push_row_evaluations evaluation
             WHERE evaluation.project_id = NEW.project_id
               AND evaluation.source_run_id = NEW.run_id
               AND evaluation.id = NEW.evaluation_subject_id
               AND evaluation.execution_kind <> 'EVALUATOR_RERUN'
       ) THEN
        RAISE EXCEPTION 'push semantic row-revision subject scope is invalid'
            USING ERRCODE = '23503';
    END IF;
    IF NEW.evaluation_subject_type = 'EVALUATOR_RERUN'
       AND NOT EXISTS (
            SELECT 1 FROM public.push_evaluator_rerun_operations operation
             WHERE operation.project_id = NEW.project_id
               AND operation.source_run_id = NEW.run_id
               AND operation.id = NEW.evaluation_subject_id
               AND operation.status IN ('QUEUED', 'RUNNING')
       ) THEN
        RAISE EXCEPTION 'push evaluator rerun subject scope is invalid'
            USING ERRCODE = '23503';
    END IF;
    RETURN NEW;
END
$$;

CREATE OR REPLACE FUNCTION guard_push_diagnostic_operational_evaluation()
RETURNS trigger LANGUAGE plpgsql SECURITY INVOKER
SET search_path = pg_catalog, pg_temp AS $$
DECLARE diagnostic_id UUID;
BEGIN
    IF NEW.execution_kind = 'EVALUATOR_RERUN' THEN
        IF NEW.profile_version IS NOT NULL OR NEW.contributes_to_batch_verdict
            OR NEW.system_verdict IS NOT NULL OR NEW.quality_score IS NOT NULL
            OR NEW.max_severity IS NOT NULL OR NEW.parent_row_evaluation_id IS NOT NULL
            OR NEW.trigger <> 'EVALUATOR_RERUN' OR NEW.revision_number < 1
            OR NOT EXISTS (
                SELECT 1 FROM public.push_evaluator_rerun_targets target
                 WHERE target.id = NEW.id AND target.project_id = NEW.project_id
                   AND target.source_run_id = NEW.source_run_id
                   AND target.source_row_id = NEW.source_row_id
                   AND target.source_row_evaluation_id <> NEW.id
                   AND target.content_revision_id = NEW.content_revision_id
                   AND EXISTS (
                       SELECT 1
                         FROM public.push_evaluator_rerun_operations operation
                        WHERE operation.id = target.operation_id
                          AND operation.project_id = target.project_id
                          AND operation.source_run_id = target.source_run_id
                          AND operation.target_kind = 'AUDIT'
                   )
                   AND (
                       (TG_OP = 'INSERT' AND NEW.status = 'EVALUATING'
                           AND target.status = 'READY'
                           AND target.completed_at IS NULL)
                       OR
                       (TG_OP = 'UPDATE' AND OLD.status = 'EVALUATING'
                           AND NEW.status IN ('COMPLETED', 'FAILED')
                           AND target.status = NEW.status
                           AND target.completed_at = NEW.completed_at
                           AND target.failure_code IS NOT DISTINCT FROM NEW.failure_code)
                   )
            ) THEN
            RAISE EXCEPTION 'Evaluator rerun anchor must be non-contributing and source-bound'
                USING ERRCODE = '23514';
        END IF;
        RETURN NEW;
    END IF;
    SELECT evaluator_test_run_id INTO diagnostic_id
      FROM public.push_evaluation_runs
     WHERE id = NEW.source_run_id AND project_id = NEW.project_id;
    IF diagnostic_id IS NULL THEN
        IF NEW.profile_version IS NULL THEN
            RAISE EXCEPTION 'A profile evaluation requires a profile version'
                USING ERRCODE = '23514';
        END IF;
        RETURN NEW;
    END IF;
    IF NEW.profile_version IS NOT NULL OR NEW.contributes_to_batch_verdict
        OR NEW.root_run_id <> NEW.source_run_id
        OR NEW.parent_row_evaluation_id IS NOT NULL
        OR NEW.trigger <> 'BATCH_INITIAL' OR NEW.revision_number <> 1
        OR NOT EXISTS (
            SELECT 1 FROM public.push_evaluator_test_run_items selected
            JOIN public.push_evaluation_rows source
              ON source.id = selected.execution_item_id
             AND source.run_id = selected.run_id
             AND source.project_id = selected.project_id
             AND source.row_number = selected.execution_ordinal
            WHERE selected.project_id = NEW.project_id
              AND selected.run_id = diagnostic_id
              AND source.id = NEW.source_row_id
              AND source.origin_row_id = NEW.origin_row_id
        ) THEN
        RAISE EXCEPTION 'Diagnostic row cannot claim profile or batch-decision authority'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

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
                'attempt_count', 'version'
            ]) IS DISTINCT FROM (to_jsonb(OLD) - ARRAY[
                'status', 'semantic_state', 'failure_code', 'completed_at',
                'attempt_count', 'version'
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
        AND (to_jsonb(NEW) - ARRAY['status','semantic_state','failure_code','completed_at','version'])
            = (to_jsonb(OLD) - ARRAY['status','semantic_state','failure_code','completed_at','version'])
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
            OR (to_jsonb(NEW) - ARRAY['status', 'failure_code', 'completed_at', 'version']
                IS DISTINCT FROM
                to_jsonb(OLD) - ARRAY['status', 'failure_code', 'completed_at', 'version'])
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

CREATE OR REPLACE FUNCTION guard_push_evaluator_rerun_operation_v924()
RETURNS trigger LANGUAGE plpgsql SECURITY INVOKER
SET search_path = pg_catalog, pg_temp AS $$
DECLARE expected_status TEXT;
BEGIN
    IF TG_OP = 'DELETE' THEN
        RAISE EXCEPTION 'evaluator rerun operations cannot be deleted'
            USING ERRCODE = '23514';
    END IF;
    IF NEW.id IS DISTINCT FROM OLD.id
        OR NEW.project_id IS DISTINCT FROM OLD.project_id
        OR NEW.source_run_id IS DISTINCT FROM OLD.source_run_id
        OR NEW.evaluator_code IS DISTINCT FROM OLD.evaluator_code
        OR NEW.target_kind IS DISTINCT FROM OLD.target_kind
        OR NEW.pinned_evaluator_version_id IS DISTINCT FROM OLD.pinned_evaluator_version_id
        OR NEW.pinned_evaluator_version IS DISTINCT FROM OLD.pinned_evaluator_version
        OR NEW.definition_digest IS DISTINCT FROM OLD.definition_digest
        OR NEW.config_fingerprint IS DISTINCT FROM OLD.config_fingerprint
        OR NEW.pinned_material_json IS DISTINCT FROM OLD.pinned_material_json
        OR NEW.task_versions_json IS DISTINCT FROM OLD.task_versions_json
        OR NEW.approval_id IS DISTINCT FROM OLD.approval_id
        OR NEW.idempotency_key_hash IS DISTINCT FROM OLD.idempotency_key_hash
        OR NEW.request_fingerprint IS DISTINCT FROM OLD.request_fingerprint
        OR NEW.generation IS DISTINCT FROM OLD.generation
        OR NEW.created_by IS DISTINCT FROM OLD.created_by
        OR NEW.target_count IS DISTINCT FROM OLD.target_count
        OR NEW.created_at IS DISTINCT FROM OLD.created_at THEN
        RAISE EXCEPTION 'evaluator rerun operation binding is immutable'
            USING ERRCODE = '23514';
    END IF;
    IF OLD.status IN ('COMPLETED', 'PARTIAL', 'FAILED')
        OR NEW.completed_count < OLD.completed_count
        OR NEW.failed_count < OLD.failed_count
        OR NEW.completed_count + NEW.failed_count
            > OLD.completed_count + OLD.failed_count + 1
        OR NEW.completed_count - OLD.completed_count > 1
        OR NEW.failed_count - OLD.failed_count > 1 THEN
        RAISE EXCEPTION 'evaluator rerun operation progress is invalid'
            USING ERRCODE = '23514';
    END IF;
    expected_status := CASE
        WHEN NEW.completed_count + NEW.failed_count < NEW.target_count
            THEN 'RUNNING'
        WHEN NEW.failed_count = 0 THEN 'COMPLETED'
        WHEN NEW.completed_count = 0 THEN 'FAILED'
        ELSE 'PARTIAL'
    END;
    IF NEW.status <> expected_status THEN
        RAISE EXCEPTION 'evaluator rerun operation status does not match progress'
            USING ERRCODE = '23514';
    END IF;
    IF NEW.status IN ('COMPLETED', 'PARTIAL', 'FAILED') AND (
        NEW.completed_count <> (
            SELECT count(*)
              FROM public.push_evaluator_rerun_targets target
             WHERE target.operation_id = NEW.id
               AND target.project_id = NEW.project_id
               AND target.source_run_id = NEW.source_run_id
               AND target.status = 'COMPLETED'
        )
        OR NEW.failed_count <> (
            SELECT count(*)
              FROM public.push_evaluator_rerun_targets target
             WHERE target.operation_id = NEW.id
               AND target.project_id = NEW.project_id
               AND target.source_run_id = NEW.source_run_id
               AND target.status = 'FAILED'
        )
        OR NEW.target_count <> (
            SELECT count(*)
              FROM public.push_evaluator_rerun_targets target
             WHERE target.operation_id = NEW.id
               AND target.project_id = NEW.project_id
               AND target.source_run_id = NEW.source_run_id
        )
    ) THEN
        RAISE EXCEPTION 'terminal evaluator rerun progress differs from target ledger'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

CREATE OR REPLACE FUNCTION guard_push_evaluator_rerun_target_v924()
RETURNS trigger LANGUAGE plpgsql SECURITY INVOKER
SET search_path = pg_catalog, pg_temp AS $$
BEGIN
    IF TG_OP = 'DELETE' THEN
        RAISE EXCEPTION 'evaluator rerun targets cannot be deleted'
            USING ERRCODE = '23514';
    END IF;
    IF NEW.id IS DISTINCT FROM OLD.id
        OR NEW.operation_id IS DISTINCT FROM OLD.operation_id
        OR NEW.project_id IS DISTINCT FROM OLD.project_id
        OR NEW.source_run_id IS DISTINCT FROM OLD.source_run_id
        OR NEW.source_row_id IS DISTINCT FROM OLD.source_row_id
        OR NEW.origin_row_id IS DISTINCT FROM OLD.origin_row_id
        OR NEW.source_row_evaluation_id IS DISTINCT FROM OLD.source_row_evaluation_id
        OR NEW.row_number IS DISTINCT FROM OLD.row_number
        OR NEW.content_revision_id IS DISTINCT FROM OLD.content_revision_id
        OR NEW.content_artifact_locator IS DISTINCT FROM OLD.content_artifact_locator
        OR NEW.content_hash IS DISTINCT FROM OLD.content_hash
        OR NEW.retention_deadline IS DISTINCT FROM OLD.retention_deadline
        OR NEW.created_at IS DISTINCT FROM OLD.created_at
        OR NEW.version <> OLD.version + 1
        OR OLD.status IN ('COMPLETED', 'FAILED') THEN
        RAISE EXCEPTION 'evaluator rerun target source binding is immutable'
            USING ERRCODE = '23514';
    END IF;

    IF NEW.status = 'RUNNING' THEN
        IF NEW.completed_at IS NOT NULL OR NEW.result_envelope_json IS NOT NULL
            OR NEW.lease_owner IS NULL OR NEW.lease_token IS NULL
            OR NEW.lease_expires_at IS NULL THEN
            RAISE EXCEPTION 'running evaluator rerun target requires an active lease'
                USING ERRCODE = '23514';
        END IF;
        IF NEW.attempt_number = OLD.attempt_number + 1 THEN
            IF OLD.status NOT IN ('READY', 'RETRY_WAIT', 'RUNNING')
                OR NEW.failure_code IS NOT NULL THEN
                RAISE EXCEPTION 'evaluator rerun target claim is invalid'
                    USING ERRCODE = '23514';
            END IF;
        ELSIF NEW.attempt_number = OLD.attempt_number THEN
            IF OLD.status <> 'RUNNING'
                OR NEW.lease_owner IS DISTINCT FROM OLD.lease_owner
                OR NEW.lease_token IS DISTINCT FROM OLD.lease_token
                OR NEW.lease_expires_at <= OLD.lease_expires_at
                OR NEW.next_attempt_at IS DISTINCT FROM OLD.next_attempt_at
                OR NEW.failure_code IS DISTINCT FROM OLD.failure_code
                OR NEW.result_envelope_json IS DISTINCT FROM OLD.result_envelope_json
                OR NEW.completed_at IS DISTINCT FROM OLD.completed_at THEN
                RAISE EXCEPTION 'evaluator rerun lease renewal is invalid'
                    USING ERRCODE = '23514';
            END IF;
        ELSE
            RAISE EXCEPTION 'evaluator rerun target attempt is not monotonic'
                USING ERRCODE = '23514';
        END IF;
    ELSIF NEW.status = 'RETRY_WAIT' THEN
        IF OLD.status <> 'RUNNING'
            OR NEW.attempt_number <> OLD.attempt_number
            OR NEW.lease_owner IS NOT NULL OR NEW.lease_token IS NOT NULL
            OR NEW.lease_expires_at IS NOT NULL
            OR NEW.failure_code IS NULL
            OR NEW.result_envelope_json IS NOT NULL
            OR NEW.completed_at IS NOT NULL THEN
            RAISE EXCEPTION 'evaluator rerun retry transition is invalid'
                USING ERRCODE = '23514';
        END IF;
    ELSIF NEW.status = 'COMPLETED' THEN
        IF OLD.status <> 'RUNNING'
            OR NEW.attempt_number <> OLD.attempt_number
            OR NEW.lease_owner IS NOT NULL OR NEW.lease_token IS NOT NULL
            OR NEW.lease_expires_at IS NOT NULL
            OR NEW.failure_code IS NOT NULL
            OR NEW.result_envelope_json IS NULL
            OR NEW.completed_at IS NULL THEN
            RAISE EXCEPTION 'evaluator rerun completion transition is invalid'
                USING ERRCODE = '23514';
        END IF;
        IF NOT EXISTS (
            SELECT 1
              FROM public.push_evaluator_rerun_operations operation
             WHERE operation.id = NEW.operation_id
               AND operation.project_id = NEW.project_id
               AND operation.source_run_id = NEW.source_run_id
               AND NEW.result_envelope_json ->> 'evaluatorCode' =
                   operation.evaluator_code
               AND NEW.result_envelope_json ->> 'evaluatorVersionId' =
                   operation.pinned_evaluator_version_id::TEXT
               AND NEW.result_envelope_json ->> 'evaluatorVersion' =
                   operation.pinned_evaluator_version::TEXT
               AND NEW.result_envelope_json ->> 'definitionDigest' =
                   operation.definition_digest
               AND NEW.result_envelope_json ->> 'decisionAuthority' =
                   'ADVISORY'
               AND (
                   (NEW.result_envelope_json ->> 'status' IN (
                       'COMPLETED', 'ABSTAINED'
                   ) AND NEW.result_envelope_json ->> 'executionStatus' =
                       'COMPLETED')
                   OR (NEW.result_envelope_json ->> 'status' = 'SKIPPED'
                       AND NEW.result_envelope_json ->> 'executionStatus' =
                           'NOT_CALLED')
               )
        ) THEN
            RAISE EXCEPTION 'evaluator rerun result differs from its pinned successful binding'
                USING ERRCODE = '23514';
        END IF;
    ELSIF NEW.status = 'FAILED' THEN
        IF OLD.status NOT IN ('READY', 'RETRY_WAIT', 'RUNNING')
            OR NEW.attempt_number <> OLD.attempt_number
            OR NEW.lease_owner IS NOT NULL OR NEW.lease_token IS NOT NULL
            OR NEW.lease_expires_at IS NOT NULL
            OR NEW.failure_code IS NULL
            OR NEW.result_envelope_json IS NOT NULL
            OR NEW.completed_at IS NULL THEN
            RAISE EXCEPTION 'evaluator rerun failure transition is invalid'
                USING ERRCODE = '23514';
        END IF;
        IF OLD.status = 'RUNNING' AND OLD.lease_expires_at > NEW.completed_at
            AND NEW.failure_code IN (
                'EVALUATOR_RERUN_SOURCE_CONTENT_EXPIRED',
                'EVALUATOR_RERUN_APPROVAL_EXPIRED'
            ) THEN
            RAISE EXCEPTION 'active evaluator rerun lease cannot expire early'
                USING ERRCODE = '23514';
        END IF;
    ELSE
        RAISE EXCEPTION 'unsupported evaluator rerun target transition'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

CREATE OR REPLACE FUNCTION public.resolve_push_evaluator_attempt_subjects_v788(
    p_project UUID, p_run UUID, p_batch UUID, p_attempt UUID, p_subjects JSONB
) RETURNS JSONB LANGUAGE sql STABLE SECURITY INVOKER
SET search_path = pg_catalog, pg_temp AS $$
    WITH requested AS (
        SELECT * FROM jsonb_to_recordset(p_subjects)
            AS item("rowEvaluationId" UUID, "evaluatorCode" TEXT, "itemRef" TEXT, "contentHash" TEXT)
    ), resolved AS (
        SELECT jsonb_build_object(
            'rowEvaluationId', evaluation.id, 'rowId', source.id,
            'rowNumber', source.row_number, 'evaluatorCode', version.evaluator_code,
            'evaluatorVersionId', member.evaluator_version_id,
            'itemRef', item."itemRef", 'contentHash', item."contentHash") AS subject,
            item."itemRef" AS item_ref, evaluation.id AS evaluation_id,
            member.evaluator_version_id AS version_id
          FROM requested item
          JOIN public.push_semantic_stage_attempts attempt
            ON attempt.project_id = p_project AND attempt.run_id = p_run
           AND attempt.id = p_attempt AND attempt.semantic_batch_id = p_batch
           AND attempt.semantic_task_type = 'CONFIGURABLE_EVALUATOR_EXECUTE'
          JOIN public.push_semantic_batches batch ON batch.id = p_batch
           AND batch.project_id = p_project AND batch.run_id = p_run
           AND batch.semantic_task_type = attempt.semantic_task_type
          JOIN public.push_evaluator_quality_attempt_members member
            ON member.project_id = p_project AND member.run_id = p_run
           AND member.attempt_id = p_attempt
          JOIN public.push_evaluator_template_versions version
            ON version.id = member.evaluator_version_id
           AND version.evaluator_code = item."evaluatorCode"
          JOIN public.push_row_evaluations evaluation
            ON evaluation.project_id = p_project AND evaluation.source_run_id = p_run
           AND evaluation.id = item."rowEvaluationId"
           AND (
             (batch.evaluation_subject_type = 'BATCH_RUN'
                AND batch.evaluation_subject_id = p_run)
             OR (batch.evaluation_subject_type = 'ROW_REVISION'
                AND batch.evaluation_subject_id = evaluation.id
                AND evaluation.execution_kind <> 'EVALUATOR_RERUN')
             OR (batch.evaluation_subject_type = 'EVALUATOR_RERUN'
                AND evaluation.execution_kind = 'EVALUATOR_RERUN'
                AND EXISTS (
                    SELECT 1 FROM public.push_evaluator_rerun_targets target
                    JOIN public.push_evaluator_rerun_operations operation
                      ON operation.id = target.operation_id
                     AND operation.project_id = target.project_id
                     AND operation.source_run_id = target.source_run_id
                    WHERE target.id = evaluation.id
                      AND target.project_id = p_project AND target.source_run_id = p_run
                      AND target.operation_id = batch.evaluation_subject_id
                      AND target.status = 'RUNNING'
                      AND operation.status = 'RUNNING'
                      AND operation.evaluator_code = item."evaluatorCode"
                      AND operation.pinned_evaluator_version_id = member.evaluator_version_id
                      AND item."itemRef" = target.id::TEXT
                      AND item."contentHash" = target.content_hash
                ))
           )
          JOIN public.push_evaluation_rows source
            ON source.id = evaluation.source_row_id
           AND source.project_id = p_project AND source.run_id = p_run
         WHERE item."evaluatorCode" ~ '^[A-Z][A-Z0-9_]{2,159}$'
           AND item."itemRef" ~ '^[A-Za-z0-9][A-Za-z0-9._:-]{0,159}$'
           AND item."contentHash" ~ '^[0-9a-f]{64}$'
    )
    SELECT CASE WHEN count(*) = jsonb_array_length(p_subjects)
        AND count(DISTINCT item_ref) = count(*)
        AND count(DISTINCT (evaluation_id, version_id)) = count(*)
        AND count(DISTINCT version_id) = (
            SELECT count(*) FROM public.push_evaluator_quality_attempt_members
             WHERE project_id = p_project AND run_id = p_run AND attempt_id = p_attempt)
        THEN jsonb_agg(subject ORDER BY item_ref COLLATE "C") ELSE NULL END
      FROM resolved;
$$;

CREATE OR REPLACE FUNCTION guard_push_evaluator_rerun_target_anchor_v924()
RETURNS trigger LANGUAGE plpgsql SECURITY INVOKER
SET search_path = pg_catalog, pg_temp AS $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM public.push_evaluator_rerun_operations operation
        JOIN public.push_evaluator_rerun_targets target
          ON target.operation_id = operation.id
         AND target.project_id = operation.project_id
         AND target.source_run_id = operation.source_run_id
        JOIN public.push_evaluation_runs run
          ON run.project_id = operation.project_id
         AND run.id = operation.source_run_id
        JOIN public.push_evaluation_rows source_row
          ON source_row.project_id = target.project_id
         AND source_row.run_id = target.source_run_id
         AND source_row.id = target.source_row_id
         AND source_row.origin_row_id = target.origin_row_id
         AND source_row.origin_row_id = NEW.origin_row_id
        JOIN public.push_row_evaluations source_eval
          ON source_eval.id = target.source_row_evaluation_id
         AND source_eval.project_id = target.project_id
         AND source_eval.source_run_id = target.source_run_id
         AND source_eval.source_row_id = target.source_row_id
         AND source_eval.content_revision_id = target.content_revision_id
        JOIN public.push_content_revisions revision
          ON revision.id = target.content_revision_id
         AND revision.project_id = target.project_id
         AND revision.origin_row_id = target.origin_row_id
         AND revision.content_hash = target.content_hash
        WHERE target.id = NEW.id
          AND target.project_id = NEW.project_id
          AND target.source_run_id = NEW.source_run_id
          AND target.source_row_id = NEW.source_row_id
          AND target.content_revision_id = NEW.content_revision_id
          AND operation.status IN ('QUEUED', 'RUNNING')
          AND run.status = 'COMPLETED'
          AND source_eval.status = 'COMPLETED'
          AND source_eval.execution_kind <> 'EVALUATOR_RERUN'
          AND revision.content_visibility = 'AVAILABLE'
          AND revision.retention_deadline > clock_timestamp()
          AND run.retention_deadline > clock_timestamp()
          AND target.retention_deadline <= revision.retention_deadline
          AND target.retention_deadline <= run.retention_deadline
    ) THEN
        RAISE EXCEPTION 'Evaluator rerun anchor target is not bound to an available immutable source'
            USING ERRCODE = '23514';
    END IF;
    IF NEW.execution_kind <> 'EVALUATOR_RERUN'
        OR NEW.profile_version IS NOT NULL
        OR NEW.contributes_to_batch_verdict
        OR NEW.system_verdict IS NOT NULL
        OR NEW.quality_score IS NOT NULL
        OR NEW.max_severity IS NOT NULL
        OR NEW.status <> 'EVALUATING'
        OR NEW.trigger <> 'EVALUATOR_RERUN'
        OR NEW.semantic_cache_policy <> 'BYPASS'
        OR NEW.root_run_id <> NEW.source_run_id THEN
        RAISE EXCEPTION 'Evaluator rerun row anchor cannot carry audit verdict authority'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_push_evaluator_rerun_target_anchor_v924
    BEFORE INSERT ON push_row_evaluations
    FOR EACH ROW WHEN (NEW.execution_kind = 'EVALUATOR_RERUN')
    EXECUTE FUNCTION guard_push_evaluator_rerun_target_anchor_v924();

CREATE TRIGGER trg_push_evaluator_rerun_operation_guard_v924
    BEFORE UPDATE ON push_evaluator_rerun_operations
    FOR EACH ROW EXECUTE FUNCTION guard_push_evaluator_rerun_operation_v924();
CREATE TRIGGER trg_push_evaluator_rerun_target_guard_v924
    BEFORE UPDATE ON push_evaluator_rerun_targets
    FOR EACH ROW EXECUTE FUNCTION guard_push_evaluator_rerun_target_v924();

CREATE TRIGGER trg_push_evaluator_rerun_operation_append_only_v924
    BEFORE DELETE ON push_evaluator_rerun_operations
    FOR EACH ROW EXECUTE FUNCTION reject_pushquality_append_only_mutation();
CREATE TRIGGER trg_push_evaluator_rerun_operation_no_truncate_v924
    BEFORE TRUNCATE ON push_evaluator_rerun_operations
    FOR EACH STATEMENT EXECUTE FUNCTION reject_pushquality_append_only_mutation();

CREATE TRIGGER trg_push_evaluator_rerun_target_append_only_v924
    BEFORE DELETE ON push_evaluator_rerun_targets
    FOR EACH ROW EXECUTE FUNCTION reject_pushquality_append_only_mutation();
CREATE TRIGGER trg_push_evaluator_rerun_target_no_truncate_v924
    BEFORE TRUNCATE ON push_evaluator_rerun_targets
    FOR EACH STATEMENT EXECUTE FUNCTION reject_pushquality_append_only_mutation();

REVOKE ALL ON FUNCTION bind_push_semantic_batch_scope() FROM PUBLIC;
REVOKE ALL ON FUNCTION guard_push_diagnostic_operational_evaluation() FROM PUBLIC;
REVOKE ALL ON FUNCTION guard_terminal_push_row_evaluation() FROM PUBLIC;
REVOKE ALL ON FUNCTION guard_push_evaluator_rerun_target_anchor_v924() FROM PUBLIC;
REVOKE ALL ON FUNCTION guard_push_evaluator_rerun_operation_v924() FROM PUBLIC;
REVOKE ALL ON FUNCTION guard_push_evaluator_rerun_target_v924() FROM PUBLIC;

DO $push_evaluator_rerun_grants_v924$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_runtime') THEN
        GRANT SELECT, INSERT, UPDATE ON push_evaluator_rerun_operations TO qa_runtime;
        GRANT SELECT, INSERT, UPDATE ON push_evaluator_rerun_targets TO qa_runtime;
        GRANT USAGE ON SCHEMA public TO qa_runtime;
        GRANT EXECUTE ON FUNCTION bind_push_semantic_batch_scope() TO qa_runtime;
        GRANT EXECUTE ON FUNCTION guard_push_diagnostic_operational_evaluation() TO qa_runtime;
        GRANT EXECUTE ON FUNCTION guard_terminal_push_row_evaluation() TO qa_runtime;
        GRANT EXECUTE ON FUNCTION guard_push_evaluator_rerun_target_anchor_v924() TO qa_runtime;
        GRANT EXECUTE ON FUNCTION guard_push_evaluator_rerun_operation_v924() TO qa_runtime;
        GRANT EXECUTE ON FUNCTION guard_push_evaluator_rerun_target_v924() TO qa_runtime;
    END IF;
END
$push_evaluator_rerun_grants_v924$;

COMMENT ON TABLE push_evaluator_rerun_operations IS
    'Durable selected-evaluator reruns pinned to one immutable source audit version; never changes audit verdict or row score.';
COMMENT ON TABLE push_evaluator_rerun_targets IS
    'One per-source-row execution target with a dedicated non-contributing row-evaluation anchor and lease-fenced result projection.';
