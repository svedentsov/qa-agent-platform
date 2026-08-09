-- Forward-only schema-aware admission for the optional profile-v3 Tone of
-- Voice family. The V510 function and its historical 19-call/32K-token
-- contract remain byte-for-byte unchanged for compatibility.

SET LOCAL lock_timeout = '2s';
SET LOCAL statement_timeout = '30s';

CREATE FUNCTION reserve_push_semantic_budget_attempt_schema_aware(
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
    run_tone_of_voice_calls INTEGER,
    run_reserved_tokens BIGINT,
    run_actual_input_tokens BIGINT,
    run_actual_output_tokens BIGINT,
    run_telemetry_attempts INTEGER,
    row_reserved_calls INTEGER,
    row_reserved_tokens BIGINT,
    row_verifier_calls INTEGER,
    row_remediation_calls INTEGER,
    row_tone_of_voice_calls INTEGER,
    row_actual_input_tokens BIGINT,
    row_actual_output_tokens BIGINT,
    row_telemetry_attempts INTEGER
)
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, pg_temp
AS $reserve_push_semantic_budget_attempt_schema_aware$
DECLARE
    requested_tokens BIGINT;
    existing_matches BOOLEAN;
    scope_now TIMESTAMPTZ := statement_timestamp();
    active_profile_schema VARCHAR(80);
    row_call_limit INTEGER;
    row_token_limit BIGINT;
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

    -- Use the same advisory-lock key as V510. A mixed-version deployment
    -- therefore cannot race the legacy and schema-aware admission functions.
    PERFORM pg_advisory_xact_lock(hashtextextended(
        'push-semantic-budget:' || p_project_id::TEXT
            || ':' || p_run_id::TEXT,
        510
    ));

    SELECT profile.profile_schema_version
      INTO active_profile_schema
      FROM public.push_evaluation_runs run
      JOIN public.push_evaluation_profiles profile
        ON profile.id = run.profile_id
       AND profile.project_id = run.project_id
     WHERE run.project_id = p_project_id
       AND run.id = p_run_id;

    IF active_profile_schema IS NULL
       OR active_profile_schema NOT IN (
        'push-evaluation-profile-v1',
        'push-evaluation-profile-v2',
        'push-evaluation-profile-v3'
    ) THEN
        RAISE EXCEPTION 'semantic budget profile schema is unsupported'
            USING ERRCODE = '23514';
    END IF;
    IF active_profile_schema = 'push-evaluation-profile-v3' THEN
        row_call_limit := 27;
        row_token_limit := 97536;
    ELSE
        row_call_limit := 19;
        row_token_limit := 32000;
    END IF;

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
           COUNT(reservation.attempt_id) FILTER (
               WHERE reservation.semantic_task_type =
                   'TONE_OF_VOICE_EVALUATE'
           )::INTEGER,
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
           COUNT(reservation.attempt_id) FILTER (
               WHERE reservation.row_evaluation_id = p_row_evaluation_id
                 AND reservation.semantic_task_type =
                     'TONE_OF_VOICE_EVALUATE'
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
           run_tone_of_voice_calls,
           run_reserved_tokens,
           run_actual_input_tokens,
           run_actual_output_tokens,
           run_telemetry_attempts,
           row_reserved_calls,
           row_reserved_tokens,
           row_verifier_calls,
           row_remediation_calls,
           row_tone_of_voice_calls,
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
        WHEN p_semantic_task_type = 'TONE_OF_VOICE_EVALUATE'
             AND active_profile_schema <> 'push-evaluation-profile-v3'
            THEN 'TONE_OF_VOICE_TASK_NOT_ADMITTED'
        WHEN row_reserved_calls >= row_call_limit
            THEN 'ROW_CALL_BUDGET_EXHAUSTED'
        WHEN row_reserved_tokens + requested_tokens > row_token_limit
            THEN 'ROW_TOKEN_BUDGET_EXHAUSTED'
        WHEN p_semantic_task_type = 'FINDING_VERIFY'
             AND row_verifier_calls >= 8
            THEN 'VERIFIER_CALL_BUDGET_EXHAUSTED'
        WHEN p_semantic_task_type = 'REMEDIATION_PLAN'
             AND row_remediation_calls >= 8
            THEN 'REMEDIATION_CALL_BUDGET_EXHAUSTED'
        WHEN p_semantic_task_type = 'TONE_OF_VOICE_EVALUATE'
             AND row_tone_of_voice_calls >= 8
            THEN 'TONE_OF_VOICE_CALL_BUDGET_EXHAUSTED'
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
    IF p_semantic_task_type = 'TONE_OF_VOICE_EVALUATE' THEN
        run_tone_of_voice_calls := run_tone_of_voice_calls + 1;
        row_tone_of_voice_calls := row_tone_of_voice_calls + 1;
    END IF;
    RETURN NEXT;
END
$reserve_push_semantic_budget_attempt_schema_aware$;

REVOKE ALL ON FUNCTION reserve_push_semantic_budget_attempt_schema_aware(
    UUID, UUID, UUID, UUID, UUID, UUID, VARCHAR, INTEGER, INTEGER
) FROM PUBLIC;

-- Chain the owner-only global reconciler so the new SECURITY DEFINER is part
-- of the same exact-role allowlist as every earlier runtime function.
ALTER FUNCTION reconcile_application_security_definer_privileges()
    RENAME TO reconcile_application_security_definer_privileges_v520;

CREATE OR REPLACE FUNCTION reconcile_application_security_definer_privileges()
RETURNS VOID
LANGUAGE plpgsql
SECURITY INVOKER
SET search_path = pg_catalog, public, pg_temp
AS $reconcile_schema_aware_semantic_budget$
DECLARE
    migration_owner OID := current_user::REGROLE::OID;
    migration_owner_name NAME := current_user;
    protected_roles CONSTANT TEXT[] := ARRAY[
        'qa_runtime',
        'qa_audit_query',
        'qa_audit_retention',
        'qa_audit_retention_operator'
    ];
    signature CONSTANT TEXT :=
        'public.reserve_push_semantic_budget_attempt_schema_aware(uuid,uuid,uuid,uuid,uuid,uuid,character varying,integer,integer)';
    resolved_oid OID;
    function_owner OID;
    is_security_definer BOOLEAN;
    is_extension_member BOOLEAN;
    protected_role TEXT;
BEGIN
    IF migration_owner_name = ANY(protected_roles) THEN
        RAISE EXCEPTION
            'V527 must run as the application migration owner, not protected role %',
            migration_owner_name
            USING ERRCODE = '42501';
    END IF;

    PERFORM public.reconcile_application_security_definer_privileges_v520();
    resolved_oid := to_regprocedure(signature)::OID;
    IF resolved_oid IS NULL THEN
        RAISE EXCEPTION 'V527 budget function is missing: %', signature
            USING ERRCODE = '42501';
    END IF;

    SELECT procedure.proowner,
           procedure.prosecdef,
           EXISTS (
               SELECT 1
                 FROM pg_depend dependency
                WHERE dependency.classid = 'pg_proc'::REGCLASS
                  AND dependency.objid = procedure.oid
                  AND dependency.deptype = 'e'
           )
      INTO function_owner, is_security_definer, is_extension_member
      FROM pg_proc procedure
     WHERE procedure.oid = resolved_oid;

    IF function_owner <> migration_owner
       OR NOT is_security_definer
       OR is_extension_member THEN
        RAISE EXCEPTION
            'V527 budget function is not owner-controlled: %', signature
            USING ERRCODE = '42501';
    END IF;

    EXECUTE format(
        'REVOKE ALL ON FUNCTION %s FROM PUBLIC',
        resolved_oid::REGPROCEDURE
    );
    FOREACH protected_role IN ARRAY protected_roles LOOP
        IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = protected_role) THEN
            EXECUTE format(
                'REVOKE ALL ON FUNCTION %s FROM %I',
                resolved_oid::REGPROCEDURE,
                protected_role
            );
            IF protected_role = 'qa_runtime' THEN
                EXECUTE format(
                    'GRANT EXECUTE ON FUNCTION %s TO %I',
                    resolved_oid::REGPROCEDURE,
                    protected_role
                );
            END IF;
            IF has_function_privilege(
                    protected_role,
                    resolved_oid,
                    'EXECUTE'
            ) IS DISTINCT FROM (protected_role = 'qa_runtime') THEN
                RAISE EXCEPTION
                    'Effective V527 EXECUTE mismatch for role % on %',
                    protected_role,
                    signature
                    USING ERRCODE = '42501';
            END IF;
        END IF;
    END LOOP;
END;
$reconcile_schema_aware_semantic_budget$;

REVOKE ALL ON FUNCTION
    reconcile_application_security_definer_privileges_v520()
    FROM PUBLIC;
REVOKE ALL ON FUNCTION
    reconcile_application_security_definer_privileges()
    FROM PUBLIC;

DO $schema_aware_budget_reconcile_acl$
DECLARE
    protected_role TEXT;
BEGIN
    FOREACH protected_role IN ARRAY ARRAY[
        'qa_runtime',
        'qa_audit_query',
        'qa_audit_retention',
        'qa_audit_retention_operator'
    ] LOOP
        IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = protected_role) THEN
            EXECUTE format(
                'REVOKE ALL ON FUNCTION reconcile_application_security_definer_privileges_v520() FROM %I',
                protected_role
            );
            EXECUTE format(
                'REVOKE ALL ON FUNCTION reconcile_application_security_definer_privileges() FROM %I',
                protected_role
            );
        END IF;
    END LOOP;
END
$schema_aware_budget_reconcile_acl$;

SELECT reconcile_application_security_definer_privileges();

COMMENT ON FUNCTION reserve_push_semantic_budget_attempt_schema_aware(
    UUID, UUID, UUID, UUID, UUID, UUID, VARCHAR, INTEGER, INTEGER
) IS 'Schema-aware provider-attempt admission: v1/v2 retain 19/32K; v3 admits at most eight additional Tone of Voice calls within 27/97536.';
