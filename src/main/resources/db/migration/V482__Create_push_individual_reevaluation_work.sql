-- Durable, project-scoped work model for an individual Push Quality row
-- re-evaluation.  A row revision is not a child run: it keeps the source run
-- snapshot immutable and advances only the selected row's latest revision
-- pointer in the application transaction.
--
-- The command ledger intentionally contains bounded control-plane metadata
-- only. Raw idempotency keys, recipient identifiers, push content, encrypted
-- content, model payloads and model reasoning are prohibited.

DROP TRIGGER IF EXISTS trg_push_row_evaluations_terminal_immutable
    ON push_row_evaluations;

ALTER TABLE push_row_evaluations
    ADD COLUMN request_fingerprint VARCHAR(64),
    ADD COLUMN command_reason VARCHAR(500),
    ADD COLUMN display_metrics_json JSONB,
    ADD COLUMN requires_human_review BOOLEAN;

-- Preserve the exact row projection that existed when legacy revisions were
-- migrated.  The source-row FK makes the join total for valid pre-V482 data.
UPDATE push_row_evaluations evaluation
   SET request_fingerprint = COALESCE(
           evaluation.evaluation_fingerprint,
           evaluation.idempotency_key_hash
       ),
       command_reason = CASE
           WHEN evaluation.trigger IN ('SAME_CONTENT', 'EDITED_CONTENT')
               THEN 'LEGACY_' || evaluation.trigger
           ELSE 'SYSTEM_BATCH_EVALUATION'
       END,
       display_metrics_json = source_row.display_metrics_json,
       requires_human_review = source_row.requires_human_review
  FROM push_evaluation_rows source_row
 WHERE source_row.id = evaluation.source_row_id
   AND source_row.project_id = evaluation.project_id;

ALTER TABLE push_row_evaluations
    ALTER COLUMN request_fingerprint SET NOT NULL,
    ALTER COLUMN command_reason SET NOT NULL,
    ALTER COLUMN display_metrics_json SET NOT NULL,
    ALTER COLUMN requires_human_review SET NOT NULL,
    ADD CONSTRAINT chk_push_row_evaluations_request_fingerprint
        CHECK (request_fingerprint ~ '^[0-9a-f]{64}$'),
    ADD CONSTRAINT chk_push_row_evaluations_command_reason
        CHECK (
            btrim(command_reason) <> ''
            AND length(command_reason) <= 500
            AND command_reason !~ '[[:cntrl:]]'
        ),
    ADD CONSTRAINT chk_push_row_evaluations_display_metrics
        CHECK (jsonb_typeof(display_metrics_json) = 'object');

-- Existing batch writers do not yet name the V482 columns. Populate their
-- immutable request metadata without a sentinel hash and copy their source-row
-- presentation snapshot. Individual revisions must provide an explicit reason.
CREATE OR REPLACE FUNCTION default_push_row_evaluation_revision_metadata()
RETURNS trigger
LANGUAGE plpgsql
AS $default_row_revision_metadata$
DECLARE
    source_display_metrics JSONB;
    source_requires_review BOOLEAN;
BEGIN
    IF NEW.request_fingerprint IS NULL THEN
        NEW.request_fingerprint := COALESCE(
            NEW.evaluation_fingerprint,
            NEW.idempotency_key_hash
        );
    END IF;

    IF NEW.command_reason IS NULL
        AND NEW.trigger NOT IN ('SAME_CONTENT', 'EDITED_CONTENT')
    THEN
        NEW.command_reason := 'SYSTEM_BATCH_EVALUATION';
    END IF;

    IF NEW.display_metrics_json IS NULL
        OR NEW.requires_human_review IS NULL
    THEN
        SELECT source_row.display_metrics_json,
               source_row.requires_human_review
          INTO source_display_metrics, source_requires_review
          FROM push_evaluation_rows source_row
         WHERE source_row.project_id = NEW.project_id
           AND source_row.id = NEW.source_row_id;

        IF NEW.display_metrics_json IS NULL THEN
            NEW.display_metrics_json := source_display_metrics;
        END IF;
        IF NEW.requires_human_review IS NULL THEN
            NEW.requires_human_review := source_requires_review;
        END IF;
    END IF;

    RETURN NEW;
END
$default_row_revision_metadata$;

CREATE TRIGGER trg_push_row_evaluations_revision_metadata
    BEFORE INSERT ON push_row_evaluations
    FOR EACH ROW
    EXECUTE FUNCTION default_push_row_evaluation_revision_metadata();

-- Composite identities keep command and job coordinates project/run/row
-- scoped. They also prevent a caller from binding work to a different row
-- evaluation that merely has a valid UUID.
CREATE UNIQUE INDEX uq_push_row_evaluations_project_source_identity
    ON push_row_evaluations(
        project_id,
        source_run_id,
        source_row_id,
        id
    );

DO $push_row_evaluation_active_preflight$
BEGIN
    IF EXISTS (
        SELECT 1
          FROM push_row_evaluations evaluation
         WHERE evaluation.status IN (
             'QUEUED', 'VALIDATING', 'EVALUATING', 'AGGREGATING'
         )
         GROUP BY
             evaluation.project_id,
             evaluation.root_run_id,
             evaluation.origin_row_id
        HAVING count(*) > 1
    ) THEN
        RAISE EXCEPTION
            'cannot enforce one active Push row evaluation per root/origin'
            USING ERRCODE = '23505';
    END IF;
END
$push_row_evaluation_active_preflight$;

CREATE UNIQUE INDEX uq_push_row_evaluations_active_origin
    ON push_row_evaluations(project_id, root_run_id, origin_row_id)
    WHERE status IN (
        'QUEUED', 'VALIDATING', 'EVALUATING', 'AGGREGATING'
    );

CREATE TABLE push_row_evaluation_commands
(
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL
        REFERENCES test_case_projects(id) ON DELETE RESTRICT,
    source_run_id UUID NOT NULL,
    source_row_id UUID NOT NULL,
    row_evaluation_id UUID NOT NULL,
    command_type VARCHAR(32) NOT NULL,
    idempotency_key_hash VARCHAR(64) NOT NULL,
    request_fingerprint VARCHAR(64) NOT NULL,
    actor_id VARCHAR(200) NOT NULL,
    reason VARCHAR(500) NOT NULL,
    reason_code VARCHAR(80) NOT NULL,
    previous_evaluation_status VARCHAR(24),
    result_evaluation_status VARCHAR(24) NOT NULL,
    next_attempt_number INTEGER NOT NULL,
    occurred_at TIMESTAMPTZ NOT NULL,

    CONSTRAINT fk_push_row_evaluation_commands_scope
        FOREIGN KEY (
            project_id,
            source_run_id,
            source_row_id,
            row_evaluation_id
        )
        REFERENCES push_row_evaluations(
            project_id,
            source_run_id,
            source_row_id,
            id
        )
        ON DELETE RESTRICT,
    CONSTRAINT uq_push_row_evaluation_commands_idempotency
        UNIQUE (project_id, idempotency_key_hash),
    CONSTRAINT uq_push_row_evaluation_commands_evaluation_identity
        UNIQUE (row_evaluation_id, id),
    CONSTRAINT chk_push_row_evaluation_commands_type
        CHECK (command_type IN ('CREATE', 'TECHNICAL_RETRY')),
    CONSTRAINT chk_push_row_evaluation_commands_hashes
        CHECK (
            idempotency_key_hash ~ '^[0-9a-f]{64}$'
            AND request_fingerprint ~ '^[0-9a-f]{64}$'
        ),
    CONSTRAINT chk_push_row_evaluation_commands_actor
        CHECK (
            btrim(actor_id) <> ''
            AND length(actor_id) <= 200
            AND actor_id !~ '[[:cntrl:]]'
        ),
    CONSTRAINT chk_push_row_evaluation_commands_reason
        CHECK (
            btrim(reason) <> ''
            AND length(reason) <= 500
            AND reason !~ '[[:cntrl:]]'
            AND reason_code ~ '^[A-Z][A-Z0-9_]{0,79}$'
        ),
    CONSTRAINT chk_push_row_evaluation_commands_status
        CHECK (
            previous_evaluation_status IS NULL
            OR previous_evaluation_status IN (
                'QUEUED', 'VALIDATING', 'EVALUATING', 'AGGREGATING',
                'COMPLETED', 'FAILED', 'CANCELLED'
            )
        ),
    CONSTRAINT chk_push_row_evaluation_commands_result
        CHECK (
            result_evaluation_status IN (
                'QUEUED', 'VALIDATING', 'EVALUATING', 'AGGREGATING',
                'COMPLETED', 'FAILED', 'CANCELLED'
            )
            AND next_attempt_number > 0
        ),
    CONSTRAINT chk_push_row_evaluation_commands_semantics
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
        )
);

CREATE INDEX idx_push_row_evaluation_commands_timeline
    ON push_row_evaluation_commands(
        project_id,
        source_run_id,
        source_row_id,
        occurred_at,
        id
    );

CREATE TRIGGER trg_push_row_evaluation_commands_append_only
    BEFORE UPDATE OR DELETE ON push_row_evaluation_commands
    FOR EACH ROW
    EXECUTE FUNCTION reject_pushquality_append_only_mutation();

CREATE TABLE push_row_evaluation_jobs
(
    row_evaluation_id UUID PRIMARY KEY,
    project_id UUID NOT NULL,
    source_run_id UUID NOT NULL,
    source_row_id UUID NOT NULL,
    status VARCHAR(24) NOT NULL,
    last_command_id UUID NOT NULL,
    lease_owner VARCHAR(200),
    lease_token UUID,
    lease_expires_at TIMESTAMPTZ,
    available_at TIMESTAMPTZ NOT NULL,
    attempt_count INTEGER NOT NULL DEFAULT 0,
    version BIGINT NOT NULL DEFAULT 0,
    failure_code VARCHAR(80),
    created_at TIMESTAMPTZ NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,
    started_at TIMESTAMPTZ,
    failed_at TIMESTAMPTZ,
    completed_at TIMESTAMPTZ,

    CONSTRAINT fk_push_row_evaluation_jobs_scope
        FOREIGN KEY (
            project_id,
            source_run_id,
            source_row_id,
            row_evaluation_id
        )
        REFERENCES push_row_evaluations(
            project_id,
            source_run_id,
            source_row_id,
            id
        )
        ON DELETE RESTRICT,
    CONSTRAINT fk_push_row_evaluation_jobs_last_command
        FOREIGN KEY (row_evaluation_id, last_command_id)
        REFERENCES push_row_evaluation_commands(row_evaluation_id, id)
        ON DELETE RESTRICT,
    CONSTRAINT chk_push_row_evaluation_jobs_status
        CHECK (status IN (
            'READY', 'RUNNING', 'RETRY_WAIT', 'COMPLETED', 'FAILED'
        )),
    CONSTRAINT chk_push_row_evaluation_jobs_lease
        CHECK (
            (
                status = 'RUNNING'
                AND lease_owner IS NOT NULL
                AND btrim(lease_owner) <> ''
                AND length(lease_owner) <= 200
                AND lease_owner !~ '[[:cntrl:]]'
                AND lease_token IS NOT NULL
                AND lease_expires_at IS NOT NULL
                AND lease_expires_at > updated_at
            )
            OR
            (
                status <> 'RUNNING'
                AND lease_owner IS NULL
                AND lease_token IS NULL
                AND lease_expires_at IS NULL
            )
        ),
    CONSTRAINT chk_push_row_evaluation_jobs_counters
        CHECK (attempt_count >= 0 AND version >= 0),
    CONSTRAINT chk_push_row_evaluation_jobs_failure
        CHECK (
            (
                status IN ('RETRY_WAIT', 'FAILED')
                AND failure_code ~ '^[A-Z][A-Z0-9_]{0,79}$'
                AND failed_at IS NOT NULL
            )
            OR
            (
                status NOT IN ('RETRY_WAIT', 'FAILED')
                AND failure_code IS NULL
                AND failed_at IS NULL
            )
        ),
    CONSTRAINT chk_push_row_evaluation_jobs_completion
        CHECK (
            (
                status IN ('COMPLETED', 'FAILED')
                AND completed_at IS NOT NULL
            )
            OR
            (
                status NOT IN ('COMPLETED', 'FAILED')
                AND completed_at IS NULL
            )
        ),
    CONSTRAINT chk_push_row_evaluation_jobs_timestamps
        CHECK (
            updated_at >= created_at
            AND available_at >= created_at
            AND (started_at IS NULL OR started_at >= created_at)
            AND (failed_at IS NULL OR failed_at >= created_at)
            AND (completed_at IS NULL OR completed_at >= created_at)
        )
);

CREATE INDEX idx_push_row_evaluation_jobs_claim
    ON push_row_evaluation_jobs(available_at, created_at, row_evaluation_id)
    WHERE status = 'READY';

CREATE INDEX idx_push_row_evaluation_jobs_lease_recovery
    ON push_row_evaluation_jobs(lease_expires_at, row_evaluation_id)
    WHERE status = 'RUNNING';

CREATE INDEX idx_push_row_evaluation_jobs_origin
    ON push_row_evaluation_jobs(
        project_id,
        source_run_id,
        source_row_id,
        status
    );

CREATE OR REPLACE FUNCTION guard_push_row_evaluation_job_mutation()
RETURNS trigger
LANGUAGE plpgsql
AS $guard_row_evaluation_job$
DECLARE
    retry_is_commanded BOOLEAN;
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

    IF OLD.status = 'COMPLETED' THEN
        RAISE EXCEPTION 'completed push row evaluation job is immutable'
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
    THEN
        RAISE EXCEPTION
            'Push row evaluation job command changes only on failed retry'
            USING ERRCODE = '23514';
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

CREATE TRIGGER trg_push_row_evaluation_jobs_fenced
    BEFORE UPDATE OR DELETE ON push_row_evaluation_jobs
    FOR EACH ROW
    EXECUTE FUNCTION guard_push_row_evaluation_job_mutation();

-- Freeze request, content, lineage and configuration for every active revision.
-- COMPLETED/CANCELLED never reopen. FAILED may return to QUEUED only after the
-- same transaction has recorded a fresh retry command and made its fenced job
-- READY for exactly the next attempt.
CREATE OR REPLACE FUNCTION guard_terminal_push_row_evaluation()
RETURNS trigger
LANGUAGE plpgsql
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
        OR NEW.parent_row_evaluation_id
            IS DISTINCT FROM OLD.parent_row_evaluation_id
        OR NEW.content_revision_id IS DISTINCT FROM OLD.content_revision_id
        OR NEW.revision_number IS DISTINCT FROM OLD.revision_number
        OR NEW.trigger IS DISTINCT FROM OLD.trigger
        OR NEW.contributes_to_batch_verdict
            IS DISTINCT FROM OLD.contributes_to_batch_verdict
        OR NEW.profile_version IS DISTINCT FROM OLD.profile_version
        OR NEW.rule_version IS DISTINCT FROM OLD.rule_version
        OR NEW.prompt_version IS DISTINCT FROM OLD.prompt_version
        OR NEW.rubric_version IS DISTINCT FROM OLD.rubric_version
        OR NEW.model_capability_profile_version
            IS DISTINCT FROM OLD.model_capability_profile_version
        OR NEW.model_fingerprint IS DISTINCT FROM OLD.model_fingerprint
        OR NEW.calibration_profile_version
            IS DISTINCT FROM OLD.calibration_profile_version
        OR NEW.recommendation_policy_version
            IS DISTINCT FROM OLD.recommendation_policy_version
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

    IF OLD.status IN ('COMPLETED', 'CANCELLED') THEN
        RAISE EXCEPTION 'terminal push row evaluation is immutable'
            USING ERRCODE = '23514';
    END IF;

    IF OLD.status = 'FAILED' THEN
        IF NEW.status <> 'QUEUED'
            OR NEW.failure_code IS NOT NULL
            OR NEW.completed_at IS NOT NULL
            OR NEW.attempt_count <> OLD.attempt_count
            OR (
                to_jsonb(NEW) - ARRAY[
                    'status', 'failure_code', 'completed_at', 'version'
                ]
                IS DISTINCT FROM
                to_jsonb(OLD) - ARRAY[
                    'status', 'failure_code', 'completed_at', 'version'
                ]
            )
        THEN
            RAISE EXCEPTION
                'terminal push row evaluation is immutable unless fenced technical retry requeues FAILED'
                USING ERRCODE = '23514';
        END IF;

        SELECT EXISTS (
            SELECT 1
              FROM push_row_evaluation_jobs job
              JOIN push_row_evaluation_commands command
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
        AND (
            old_status_rank IS NULL
            OR new_status_rank IS NULL
            OR new_status_rank <= old_status_rank
        )
    THEN
        RAISE EXCEPTION 'invalid push row evaluation status transition'
            USING ERRCODE = '23514';
    END IF;

    RETURN NEW;
END
$guard_row_evaluation$;

CREATE TRIGGER trg_push_row_evaluations_terminal_immutable
    BEFORE UPDATE OR DELETE ON push_row_evaluations
    FOR EACH ROW
    EXECUTE FUNCTION guard_terminal_push_row_evaluation();

REVOKE ALL ON TABLE
    push_row_evaluation_commands,
    push_row_evaluation_jobs
FROM PUBLIC;

REVOKE ALL ON FUNCTION
    default_push_row_evaluation_revision_metadata()
FROM PUBLIC;
REVOKE ALL ON FUNCTION
    guard_push_row_evaluation_job_mutation()
FROM PUBLIC;
REVOKE ALL ON FUNCTION
    guard_terminal_push_row_evaluation()
FROM PUBLIC;

DO $push_row_evaluation_runtime_acl$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_runtime') THEN
        GRANT SELECT, INSERT
            ON TABLE push_row_evaluation_commands
            TO qa_runtime;

        GRANT SELECT, INSERT
            ON TABLE push_row_evaluation_jobs
            TO qa_runtime;

        GRANT UPDATE (
            status,
            last_command_id,
            lease_owner,
            lease_token,
            lease_expires_at,
            available_at,
            attempt_count,
            version,
            failure_code,
            updated_at,
            started_at,
            failed_at,
            completed_at
        )
            ON TABLE push_row_evaluation_jobs
            TO qa_runtime;
    END IF;
END
$push_row_evaluation_runtime_acl$;

COMMENT ON COLUMN push_row_evaluations.request_fingerprint IS
    'Lowercase SHA-256 of the canonical immutable request; legacy batch revisions use their existing evaluation/idempotency fingerprint.';
COMMENT ON COLUMN push_row_evaluations.command_reason IS
    'Privacy-safe SHA-256 reference to a user-supplied reason; raw reason text is never persisted.';
COMMENT ON COLUMN push_row_evaluations.display_metrics_json IS
    'Revision-specific bounded display metrics object; it is not the source run batch projection.';
COMMENT ON COLUMN push_row_evaluations.requires_human_review IS
    'Revision-specific review routing result; it does not mutate the source run batch verdict.';
COMMENT ON TABLE push_row_evaluation_commands IS
    'Append-only exact-idempotency ledger for individual row evaluation creation and technical retry.';
COMMENT ON COLUMN push_row_evaluation_commands.idempotency_key_hash IS
    'Lowercase SHA-256 only; the raw idempotency key is never persisted.';
COMMENT ON COLUMN push_row_evaluation_commands.request_fingerprint IS
    'Lowercase SHA-256 of the canonical command request used to distinguish exact replay from conflict.';
COMMENT ON COLUMN push_row_evaluation_commands.reason IS
    'Privacy-safe SHA-256 reference for CREATE; bounded machine reason for technical retry. Raw user reason text is never persisted.';
COMMENT ON TABLE push_row_evaluation_jobs IS
    'Durable leased and version-fenced work queue for one individual Push row evaluation revision.';
