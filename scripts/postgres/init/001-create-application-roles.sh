#!/usr/bin/env bash
set -Eeuo pipefail

: "${POSTGRES_DB:?POSTGRES_DB is required}"
: "${POSTGRES_USER:?POSTGRES_USER is required}"

read_secret() {
    local path="$1"
    [[ -f "$path" && ! -L "$path" ]] || {
        printf 'Required secret file is missing or unsafe: %s\n' "$path" >&2
        exit 1
    }
    tr -d '\r\n' <"$path"
}

APP_DB_MIGRATION_PASSWORD="$(read_secret /run/secrets/db-migration-password)"
APP_DB_RUNTIME_PASSWORD="$(read_secret /run/secrets/db-runtime-password)"
APP_DB_AUDIT_QUERY_PASSWORD="$(read_secret /run/secrets/db-audit-query-password)"
APP_DB_AUDIT_RETENTION_PASSWORD="$(read_secret /run/secrets/db-audit-retention-password)"

[[ -n "$APP_DB_MIGRATION_PASSWORD" ]] || exit 1
[[ -n "$APP_DB_RUNTIME_PASSWORD" ]] || exit 1
[[ -n "$APP_DB_AUDIT_QUERY_PASSWORD" ]] || exit 1
[[ -n "$APP_DB_AUDIT_RETENTION_PASSWORD" ]] || exit 1

# This script is executed by the official PostgreSQL image only for a new data
# directory. Passwords are passed to psql as variables and are never printed.
psql --set=ON_ERROR_STOP=1 \
     --username "$POSTGRES_USER" \
     --dbname "$POSTGRES_DB" \
     --set=migration_password="$APP_DB_MIGRATION_PASSWORD" \
     --set=runtime_password="$APP_DB_RUNTIME_PASSWORD" \
     --set=audit_query_password="$APP_DB_AUDIT_QUERY_PASSWORD" \
     --set=audit_retention_password="$APP_DB_AUDIT_RETENTION_PASSWORD" <<'SQL'
SELECT format(
    'CREATE ROLE qa_migrator LOGIN PASSWORD %L NOSUPERUSER NOCREATEDB NOCREATEROLE NOINHERIT NOREPLICATION NOBYPASSRLS',
    :'migration_password'
)
WHERE NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_migrator') \gexec

SELECT format(
    'ALTER ROLE qa_migrator PASSWORD %L NOSUPERUSER NOCREATEDB NOCREATEROLE NOINHERIT NOREPLICATION NOBYPASSRLS',
    :'migration_password'
) \gexec

SELECT format(
    'CREATE ROLE qa_runtime LOGIN PASSWORD %L NOSUPERUSER NOCREATEDB NOCREATEROLE NOINHERIT NOREPLICATION NOBYPASSRLS',
    :'runtime_password'
)
WHERE NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_runtime') \gexec

SELECT format(
    'ALTER ROLE qa_runtime PASSWORD %L NOSUPERUSER NOCREATEDB NOCREATEROLE NOINHERIT NOREPLICATION NOBYPASSRLS',
    :'runtime_password'
) \gexec

SELECT format(
    'CREATE ROLE qa_audit_query LOGIN PASSWORD %L NOSUPERUSER NOCREATEDB NOCREATEROLE NOINHERIT NOREPLICATION NOBYPASSRLS',
    :'audit_query_password'
)
WHERE NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_audit_query') \gexec

SELECT format(
    'ALTER ROLE qa_audit_query PASSWORD %L NOSUPERUSER NOCREATEDB NOCREATEROLE NOINHERIT NOREPLICATION NOBYPASSRLS',
    :'audit_query_password'
) \gexec

SELECT format(
    'CREATE ROLE qa_audit_retention_operator LOGIN PASSWORD %L NOSUPERUSER NOCREATEDB NOCREATEROLE NOINHERIT NOREPLICATION NOBYPASSRLS',
    :'audit_retention_password'
)
WHERE NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_audit_retention_operator') \gexec

SELECT format(
    'ALTER ROLE qa_audit_retention_operator PASSWORD %L NOSUPERUSER NOCREATEDB NOCREATEROLE NOINHERIT NOREPLICATION NOBYPASSRLS',
    :'audit_retention_password'
) \gexec

SELECT 'CREATE ROLE qa_audit_retention NOLOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOINHERIT NOREPLICATION NOBYPASSRLS'
WHERE NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_audit_retention') \gexec

ALTER ROLE qa_audit_retention
    NOLOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOINHERIT NOREPLICATION NOBYPASSRLS;

-- PostgreSQL 16 stores inheritance and SET ROLE as membership options. Keep
-- retention privileges non-inherited and expose them only through an explicit
-- role switch by the dedicated operator login.
GRANT qa_audit_retention TO qa_audit_retention_operator WITH INHERIT FALSE;
GRANT qa_audit_retention TO qa_audit_retention_operator WITH SET TRUE;
GRANT qa_audit_retention TO qa_audit_retention_operator WITH ADMIN FALSE;

CREATE EXTENSION IF NOT EXISTS pgcrypto WITH SCHEMA public;
CREATE EXTENSION IF NOT EXISTS vector WITH SCHEMA public;

REVOKE CREATE ON SCHEMA public FROM PUBLIC;
ALTER SCHEMA public OWNER TO qa_migrator;
GRANT USAGE, CREATE ON SCHEMA public TO qa_migrator;
GRANT USAGE ON SCHEMA public TO qa_runtime, qa_audit_query, qa_audit_retention, qa_audit_retention_operator;

SELECT format(
    'GRANT CONNECT ON DATABASE %I TO qa_migrator, qa_runtime, qa_audit_query, qa_audit_retention_operator',
    current_database()
) \gexec

-- The official image runs init scripts before Flyway on a new database. This
-- convergence block also makes a deliberate re-run safe when the roles were
-- provisioned after V413 had already completed.
DO $retention_privilege_convergence$
BEGIN
    IF to_regclass('public.iam_security_audit_events') IS NOT NULL THEN
        REVOKE ALL ON TABLE iam_security_audit_events FROM qa_audit_retention;
        GRANT SELECT, DELETE ON TABLE iam_security_audit_events TO qa_audit_retention;
    END IF;

    IF to_regprocedure('public.iam_reject_audit_mutation()') IS NOT NULL THEN
        GRANT EXECUTE ON FUNCTION iam_reject_audit_mutation() TO qa_audit_retention;
    END IF;
END;
$retention_privilege_convergence$;
SQL
