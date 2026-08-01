-- PCQG-REF-07 durable semantic provider-attempt budget ledger.
-- Reservations are serialized per run inside the database; application-local
-- planning counters remain advisory and cannot authorize a provider call.

SET LOCAL lock_timeout = '2s';
SET LOCAL statement_timeout = '30s';

CREATE TABLE push_semantic_budget_scopes
(
    project_id UUID NOT NULL,
    run_id UUID NOT NULL,
    budget_started_at TIMESTAMPTZ NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,

    CONSTRAINT pk_push_semantic_budget_scopes
        PRIMARY KEY (project_id, run_id),
    CONSTRAINT fk_push_semantic_budget_scope_run
        FOREIGN KEY (project_id, run_id)
        REFERENCES push_evaluation_runs(project_id, id)
        ON DELETE RESTRICT,
    CONSTRAINT chk_push_semantic_budget_scope_time
        CHECK (created_at = budget_started_at)
);

CREATE TABLE push_semantic_budget_reservations
(
    attempt_id UUID PRIMARY KEY,
    project_id UUID NOT NULL,
    run_id UUID NOT NULL,
    row_evaluation_id UUID NOT NULL,
    semantic_batch_id UUID NOT NULL,
    semantic_execution_id UUID NOT NULL,
    semantic_task_type VARCHAR(40) NOT NULL,
    reserved_input_tokens INTEGER NOT NULL,
    reserved_output_tokens INTEGER NOT NULL,
    reserved_tokens BIGINT GENERATED ALWAYS AS (
        reserved_input_tokens::BIGINT + reserved_output_tokens::BIGINT
    ) STORED,
    actual_input_tokens INTEGER,
    actual_output_tokens INTEGER,
    reserved_at TIMESTAMPTZ NOT NULL,
    telemetry_recorded_at TIMESTAMPTZ,

    CONSTRAINT fk_push_semantic_budget_scope
        FOREIGN KEY (project_id, run_id)
        REFERENCES push_semantic_budget_scopes(project_id, run_id)
        ON DELETE RESTRICT,
    CONSTRAINT fk_push_semantic_budget_attempt
        FOREIGN KEY (
            project_id, run_id, semantic_batch_id,
            semantic_execution_id, semantic_task_type, attempt_id
        )
        REFERENCES push_semantic_stage_attempts(
            project_id, run_id, semantic_batch_id,
            semantic_execution_id, semantic_task_type, id
        )
        ON DELETE RESTRICT,
    CONSTRAINT fk_push_semantic_budget_row
        FOREIGN KEY (project_id, run_id, row_evaluation_id)
        REFERENCES push_row_evaluations(project_id, source_run_id, id)
        ON DELETE RESTRICT,
    CONSTRAINT chk_push_semantic_budget_task
        CHECK (semantic_task_type IN (
            'CLAIM_EXTRACT', 'LANGUAGE_RELATION_EVALUATE',
            'TONE_SAFETY_CLASSIFY', 'FINDING_VERIFY', 'REMEDIATION_PLAN'
        )),
    CONSTRAINT chk_push_semantic_budget_reserved_positive
        CHECK (reserved_input_tokens > 0 AND reserved_output_tokens > 0),
    CONSTRAINT chk_push_semantic_budget_usage_complete
        CHECK (
            (actual_input_tokens IS NULL
                AND actual_output_tokens IS NULL
                AND telemetry_recorded_at IS NULL)
            OR
            (actual_input_tokens >= 0
                AND actual_output_tokens >= 0
                AND telemetry_recorded_at IS NOT NULL)
        )
);

CREATE INDEX idx_push_semantic_budget_run
    ON push_semantic_budget_reservations(
        project_id, run_id, reserved_at, attempt_id
    );

CREATE INDEX idx_push_semantic_budget_row
    ON push_semantic_budget_reservations(
        project_id, run_id, row_evaluation_id,
        semantic_task_type, reserved_at, attempt_id
    );

CREATE INDEX idx_push_semantic_budget_pending_telemetry
    ON push_semantic_budget_reservations(attempt_id)
    WHERE telemetry_recorded_at IS NULL;

CREATE OR REPLACE FUNCTION protect_push_semantic_budget_scope()
RETURNS trigger
LANGUAGE plpgsql
AS $protect_push_semantic_budget_scope$
BEGIN
    RAISE EXCEPTION 'semantic budget scope is immutable'
        USING ERRCODE = '55000';
END
$protect_push_semantic_budget_scope$;

CREATE TRIGGER trg_push_semantic_budget_scopes_immutable
    BEFORE UPDATE OR DELETE ON push_semantic_budget_scopes
    FOR EACH ROW
    EXECUTE FUNCTION protect_push_semantic_budget_scope();

CREATE OR REPLACE FUNCTION protect_push_semantic_budget_reservation()
RETURNS trigger
LANGUAGE plpgsql
AS $protect_push_semantic_budget_reservation$
BEGIN
    IF TG_OP = 'DELETE' THEN
        RAISE EXCEPTION 'semantic budget reservation cannot be deleted'
            USING ERRCODE = '55000';
    END IF;

    IF ROW(
        NEW.attempt_id, NEW.project_id, NEW.run_id,
        NEW.row_evaluation_id, NEW.semantic_batch_id,
        NEW.semantic_execution_id, NEW.semantic_task_type,
        NEW.reserved_input_tokens, NEW.reserved_output_tokens,
        NEW.reserved_at
    ) IS DISTINCT FROM ROW(
        OLD.attempt_id, OLD.project_id, OLD.run_id,
        OLD.row_evaluation_id, OLD.semantic_batch_id,
        OLD.semantic_execution_id, OLD.semantic_task_type,
        OLD.reserved_input_tokens, OLD.reserved_output_tokens,
        OLD.reserved_at
    ) THEN
        RAISE EXCEPTION 'semantic budget reservation identity is immutable'
            USING ERRCODE = '55000';
    END IF;

    IF OLD.telemetry_recorded_at IS NOT NULL
       AND ROW(
           NEW.actual_input_tokens,
           NEW.actual_output_tokens,
           NEW.telemetry_recorded_at
       ) IS DISTINCT FROM ROW(
           OLD.actual_input_tokens,
           OLD.actual_output_tokens,
           OLD.telemetry_recorded_at
       ) THEN
        RAISE EXCEPTION 'semantic budget telemetry is immutable'
            USING ERRCODE = '55000';
    END IF;
    RETURN NEW;
END
$protect_push_semantic_budget_reservation$;

CREATE TRIGGER trg_push_semantic_budget_reservations_immutable
    BEFORE UPDATE OR DELETE ON push_semantic_budget_reservations
    FOR EACH ROW
    EXECUTE FUNCTION protect_push_semantic_budget_reservation();

CREATE OR REPLACE FUNCTION reserve_push_semantic_budget_attempt(
    p_project_id UUID,
    p_run_id UUID,
    p_row_evaluation_id UUID,
    p_semantic_batch_id UUID,
    p_semantic_execution_id UUID,
    p_attempt_id UUID,
    p_semantic_task_type VARCHAR,
    p_reserved_input_tokens INTEGER,
    p_reserved_output_tokens INTEGER
)
RETURNS TABLE (
    decision VARCHAR,
    replay BOOLEAN,
    budget_started_at TIMESTAMPTZ,
    run_reserved_calls INTEGER,
    run_reserved_tokens BIGINT,
    run_actual_input_tokens BIGINT,
    run_actual_output_tokens BIGINT,
    run_telemetry_attempts INTEGER,
    row_reserved_calls INTEGER,
    row_reserved_tokens BIGINT,
    row_verifier_calls INTEGER,
    row_remediation_calls INTEGER,
    row_actual_input_tokens BIGINT,
    row_actual_output_tokens BIGINT,
    row_telemetry_attempts INTEGER
)
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, pg_temp
AS $reserve_push_semantic_budget_attempt$
DECLARE
    requested_tokens BIGINT;
    existing_matches BOOLEAN;
    scope_now TIMESTAMPTZ := statement_timestamp();
BEGIN
    IF p_project_id IS NULL
       OR p_run_id IS NULL
       OR p_row_evaluation_id IS NULL
       OR p_semantic_batch_id IS NULL
       OR p_semantic_execution_id IS NULL
       OR p_attempt_id IS NULL
       OR p_semantic_task_type IS NULL
       OR p_reserved_input_tokens < 1
       OR p_reserved_output_tokens < 1 THEN
        RAISE EXCEPTION 'semantic budget reservation command is invalid'
            USING ERRCODE = '22023';
    END IF;
    requested_tokens := p_reserved_input_tokens::BIGINT
        + p_reserved_output_tokens::BIGINT;

    -- One lock orders both run-wide and row-local limits. The stable string
    -- includes tenant scope so equal run UUIDs in different projects cannot
    -- contend or share counters.
    PERFORM pg_advisory_xact_lock(hashtextextended(
        'push-semantic-budget:' || p_project_id::TEXT
            || ':' || p_run_id::TEXT,
        510
    ));

    SELECT ROW(
        reservation.project_id,
        reservation.run_id,
        reservation.row_evaluation_id,
        reservation.semantic_batch_id,
        reservation.semantic_execution_id,
        reservation.semantic_task_type,
        reservation.reserved_input_tokens,
        reservation.reserved_output_tokens
    ) = ROW(
        p_project_id,
        p_run_id,
        p_row_evaluation_id,
        p_semantic_batch_id,
        p_semantic_execution_id,
        p_semantic_task_type,
        p_reserved_input_tokens,
        p_reserved_output_tokens
    )
      INTO existing_matches
      FROM public.push_semantic_budget_reservations reservation
     WHERE reservation.attempt_id = p_attempt_id;

    IF existing_matches IS FALSE THEN
        RAISE EXCEPTION 'semantic budget attempt idempotency mismatch'
            USING ERRCODE = '23514';
    END IF;

    IF existing_matches IS NULL THEN
        IF NOT EXISTS (
            SELECT 1
              FROM public.push_semantic_stage_attempts attempt
             WHERE attempt.id = p_attempt_id
               AND attempt.project_id = p_project_id
               AND attempt.run_id = p_run_id
               AND attempt.row_evaluation_id = p_row_evaluation_id
               AND attempt.semantic_batch_id = p_semantic_batch_id
               AND attempt.semantic_execution_id = p_semantic_execution_id
               AND attempt.semantic_task_type = p_semantic_task_type
               AND attempt.status = 'QUEUED'
        ) THEN
            RAISE EXCEPTION 'semantic budget attempt binding is invalid'
                USING ERRCODE = '23514';
        END IF;

        INSERT INTO public.push_semantic_budget_scopes (
            project_id, run_id, budget_started_at, created_at
        ) VALUES (
            p_project_id, p_run_id, scope_now, scope_now
        ) ON CONFLICT (project_id, run_id) DO NOTHING;
    END IF;

    SELECT scope.budget_started_at,
           COUNT(reservation.attempt_id)::INTEGER,
           COALESCE(SUM(reservation.reserved_tokens), 0),
           COALESCE(SUM(reservation.actual_input_tokens), 0),
           COALESCE(SUM(reservation.actual_output_tokens), 0),
           COUNT(reservation.attempt_id) FILTER (
               WHERE reservation.telemetry_recorded_at IS NOT NULL
           )::INTEGER,
           COUNT(reservation.attempt_id) FILTER (
               WHERE reservation.row_evaluation_id = p_row_evaluation_id
           )::INTEGER,
           COALESCE(SUM(reservation.reserved_tokens) FILTER (
               WHERE reservation.row_evaluation_id = p_row_evaluation_id
           ), 0),
           COUNT(reservation.attempt_id) FILTER (
               WHERE reservation.row_evaluation_id = p_row_evaluation_id
                 AND reservation.semantic_task_type = 'FINDING_VERIFY'
           )::INTEGER,
           COUNT(reservation.attempt_id) FILTER (
               WHERE reservation.row_evaluation_id = p_row_evaluation_id
                 AND reservation.semantic_task_type = 'REMEDIATION_PLAN'
           )::INTEGER,
           COALESCE(SUM(reservation.actual_input_tokens) FILTER (
               WHERE reservation.row_evaluation_id = p_row_evaluation_id
           ), 0),
           COALESCE(SUM(reservation.actual_output_tokens) FILTER (
               WHERE reservation.row_evaluation_id = p_row_evaluation_id
           ), 0),
           COUNT(reservation.attempt_id) FILTER (
               WHERE reservation.row_evaluation_id = p_row_evaluation_id
                 AND reservation.telemetry_recorded_at IS NOT NULL
           )::INTEGER
      INTO budget_started_at,
           run_reserved_calls,
           run_reserved_tokens,
           run_actual_input_tokens,
           run_actual_output_tokens,
           run_telemetry_attempts,
           row_reserved_calls,
           row_reserved_tokens,
           row_verifier_calls,
           row_remediation_calls,
           row_actual_input_tokens,
           row_actual_output_tokens,
           row_telemetry_attempts
      FROM public.push_semantic_budget_scopes scope
      LEFT JOIN public.push_semantic_budget_reservations reservation
        ON reservation.project_id = scope.project_id
       AND reservation.run_id = scope.run_id
     WHERE scope.project_id = p_project_id
       AND scope.run_id = p_run_id
     GROUP BY scope.budget_started_at;

    IF existing_matches IS TRUE THEN
        decision := 'ACCEPTED';
        replay := TRUE;
        RETURN NEXT;
        RETURN;
    END IF;

    decision := CASE
        WHEN scope_now > budget_started_at + INTERVAL '2 hours'
            THEN 'WALL_TIME_EXHAUSTED'
        WHEN run_reserved_calls >= 2000
            THEN 'RUN_CALL_BUDGET_EXHAUSTED'
        WHEN run_reserved_tokens + requested_tokens > 5000000
            THEN 'RUN_TOKEN_BUDGET_EXHAUSTED'
        WHEN row_reserved_calls >= 19
            THEN 'ROW_CALL_BUDGET_EXHAUSTED'
        WHEN row_reserved_tokens + requested_tokens > 32000
            THEN 'ROW_TOKEN_BUDGET_EXHAUSTED'
        WHEN p_semantic_task_type = 'FINDING_VERIFY'
             AND row_verifier_calls >= 8
            THEN 'VERIFIER_CALL_BUDGET_EXHAUSTED'
        WHEN p_semantic_task_type = 'REMEDIATION_PLAN'
             AND row_remediation_calls >= 8
            THEN 'REMEDIATION_CALL_BUDGET_EXHAUSTED'
        ELSE 'ACCEPTED'
    END;

    replay := FALSE;
    IF decision <> 'ACCEPTED' THEN
        RETURN NEXT;
        RETURN;
    END IF;

    INSERT INTO public.push_semantic_budget_reservations (
        attempt_id, project_id, run_id, row_evaluation_id,
        semantic_batch_id, semantic_execution_id, semantic_task_type,
        reserved_input_tokens, reserved_output_tokens, reserved_at
    ) VALUES (
        p_attempt_id, p_project_id, p_run_id, p_row_evaluation_id,
        p_semantic_batch_id, p_semantic_execution_id,
        p_semantic_task_type, p_reserved_input_tokens,
        p_reserved_output_tokens, scope_now
    );

    run_reserved_calls := run_reserved_calls + 1;
    run_reserved_tokens := run_reserved_tokens + requested_tokens;
    row_reserved_calls := row_reserved_calls + 1;
    row_reserved_tokens := row_reserved_tokens + requested_tokens;
    IF p_semantic_task_type = 'FINDING_VERIFY' THEN
        row_verifier_calls := row_verifier_calls + 1;
    END IF;
    IF p_semantic_task_type = 'REMEDIATION_PLAN' THEN
        row_remediation_calls := row_remediation_calls + 1;
    END IF;
    RETURN NEXT;
END
$reserve_push_semantic_budget_attempt$;

CREATE OR REPLACE FUNCTION record_push_semantic_budget_usage(
    p_attempt_id UUID,
    p_input_tokens INTEGER,
    p_output_tokens INTEGER
)
RETURNS TABLE (
    replay BOOLEAN,
    input_tokens INTEGER,
    output_tokens INTEGER,
    recorded_at TIMESTAMPTZ
)
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, pg_temp
AS $record_push_semantic_budget_usage$
DECLARE
    stored_input INTEGER;
    stored_output INTEGER;
    stored_at TIMESTAMPTZ;
BEGIN
    IF p_attempt_id IS NULL
       OR p_input_tokens < 0
       OR p_output_tokens < 0 THEN
        RAISE EXCEPTION 'semantic usage command is invalid'
            USING ERRCODE = '22023';
    END IF;

    SELECT reservation.actual_input_tokens,
           reservation.actual_output_tokens,
           reservation.telemetry_recorded_at
      INTO stored_input, stored_output, stored_at
      FROM public.push_semantic_budget_reservations reservation
     WHERE reservation.attempt_id = p_attempt_id
     FOR UPDATE;

    IF NOT FOUND THEN
        RAISE EXCEPTION 'semantic usage reservation is missing'
            USING ERRCODE = '23503';
    END IF;

    IF stored_at IS NULL THEN
        stored_at := statement_timestamp();
        UPDATE public.push_semantic_budget_reservations reservation
           SET actual_input_tokens = p_input_tokens,
               actual_output_tokens = p_output_tokens,
               telemetry_recorded_at = stored_at
         WHERE reservation.attempt_id = p_attempt_id;
        replay := FALSE;
    ELSIF stored_input = p_input_tokens
          AND stored_output = p_output_tokens THEN
        replay := TRUE;
    ELSE
        RAISE EXCEPTION 'semantic usage idempotency mismatch'
            USING ERRCODE = '23514';
    END IF;

    input_tokens := p_input_tokens;
    output_tokens := p_output_tokens;
    recorded_at := stored_at;
    RETURN NEXT;
END
$record_push_semantic_budget_usage$;

REVOKE ALL ON TABLE
    push_semantic_budget_scopes,
    push_semantic_budget_reservations
FROM PUBLIC;
REVOKE ALL ON FUNCTION protect_push_semantic_budget_scope() FROM PUBLIC;
REVOKE ALL ON FUNCTION protect_push_semantic_budget_reservation() FROM PUBLIC;
REVOKE ALL ON FUNCTION reserve_push_semantic_budget_attempt(
    UUID, UUID, UUID, UUID, UUID, UUID, VARCHAR, INTEGER, INTEGER
) FROM PUBLIC;
REVOKE ALL ON FUNCTION record_push_semantic_budget_usage(
    UUID, INTEGER, INTEGER
) FROM PUBLIC;

DO $push_semantic_budget_acl$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_runtime') THEN
        -- V413 installed broad default privileges for fresh V1 databases.
        -- Revoke them explicitly so fresh and supported modular installs
        -- converge on the same least-privilege contract.
        REVOKE ALL PRIVILEGES ON TABLE
            push_semantic_budget_scopes,
            push_semantic_budget_reservations
        FROM qa_runtime;
        REVOKE ALL PRIVILEGES ON FUNCTION
            protect_push_semantic_budget_scope(),
            protect_push_semantic_budget_reservation(),
            reserve_push_semantic_budget_attempt(
                UUID, UUID, UUID, UUID, UUID, UUID,
                VARCHAR, INTEGER, INTEGER
            ),
            record_push_semantic_budget_usage(UUID, INTEGER, INTEGER)
        FROM qa_runtime;
        GRANT SELECT ON TABLE
            push_semantic_budget_scopes,
            push_semantic_budget_reservations
        TO qa_runtime;
        GRANT EXECUTE ON FUNCTION reserve_push_semantic_budget_attempt(
            UUID, UUID, UUID, UUID, UUID, UUID,
            VARCHAR, INTEGER, INTEGER
        ) TO qa_runtime;
        GRANT EXECUTE ON FUNCTION record_push_semantic_budget_usage(
            UUID, INTEGER, INTEGER
        ) TO qa_runtime;
    END IF;
END
$push_semantic_budget_acl$;
