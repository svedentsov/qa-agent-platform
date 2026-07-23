\set ON_ERROR_STOP on

\if :{?retention_days}
\else
\set retention_days 365
\endif

-- Treat operator input as data, never SQL. The first query is safe for arbitrary
-- psql input because :'retention_days' emits a quoted SQL literal. Do not cast
-- until the decimal-only guard has passed.
SELECT :'retention_days' ~ '^[0-9]+$' AS retention_days_is_decimal \gset
\if :retention_days_is_decimal
\else
DO $invalid_retention_days$
BEGIN
    RAISE EXCEPTION
        'IAM audit purge blocked: retention_days must be a decimal integer from 1 to 365'
        USING ERRCODE = '22023';
END;
$invalid_retention_days$;
\endif

SELECT (:'retention_days')::numeric BETWEEN 1 AND 365 AS retention_days_is_in_range \gset
\if :retention_days_is_in_range
\else
DO $invalid_retention_days$
BEGIN
    RAISE EXCEPTION
        'IAM audit purge blocked: retention_days must be a decimal integer from 1 to 365'
        USING ERRCODE = '22023';
END;
$invalid_retention_days$;
\endif

-- Persist only the server-normalized, range-checked value. The destructive
-- statement below never expands raw psql input.
SELECT set_config(
    'qa.iam_audit_retention_days',
    ((:'retention_days')::numeric::integer)::text,
    false
);

-- Fail before opening the destructive transaction when role bootstrap and
-- V413 object grants are out of sync. SET LOCAL ROLE remains the authoritative
-- privilege boundary immediately before DELETE.
DO $retention_preflight$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_audit_retention') THEN
        RAISE EXCEPTION 'IAM audit purge blocked: qa_audit_retention role is missing'
            USING ERRCODE = '42501';
    END IF;

    IF NOT pg_has_role(session_user, 'qa_audit_retention', 'SET') THEN
        RAISE EXCEPTION
            'IAM audit purge blocked: session role % cannot SET ROLE qa_audit_retention; rerun role bootstrap',
            session_user
            USING ERRCODE = '42501';
    END IF;

    IF to_regclass('public.iam_security_audit_events') IS NULL
       OR NOT has_table_privilege(
           'qa_audit_retention', 'public.iam_security_audit_events', 'SELECT'
       )
       OR NOT has_table_privilege(
           'qa_audit_retention', 'public.iam_security_audit_events', 'DELETE'
       ) THEN
        RAISE EXCEPTION
            'IAM audit purge blocked: qa_audit_retention table grants are missing; rerun role bootstrap'
            USING ERRCODE = '42501';
    END IF;

    IF to_regprocedure('public.iam_reject_audit_mutation()') IS NULL
       OR NOT has_function_privilege(
           'qa_audit_retention',
           'public.iam_reject_audit_mutation()',
           'EXECUTE'
       ) THEN
        RAISE EXCEPTION
            'IAM audit purge blocked: qa_audit_retention trigger-function grant is missing; rerun role bootstrap'
            USING ERRCODE = '42501';
    END IF;
END;
$retention_preflight$;

BEGIN;
SET LOCAL lock_timeout = '5s';
SET LOCAL statement_timeout = '15min';
SET LOCAL ROLE qa_audit_retention;

DELETE FROM iam_security_audit_events
 WHERE occurred_at < clock_timestamp() - make_interval(
     days => current_setting('qa.iam_audit_retention_days')::integer
 );

COMMIT;
