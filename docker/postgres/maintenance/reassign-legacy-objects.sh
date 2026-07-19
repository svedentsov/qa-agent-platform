#!/usr/bin/env bash
set -Eeuo pipefail

: "${POSTGRES_DB:?POSTGRES_DB is required}"
: "${POSTGRES_USER:?POSTGRES_USER is required}"
: "${QA_DB_LEGACY_OWNER:?QA_DB_LEGACY_OWNER is required}"

if [[ ! "$QA_DB_LEGACY_OWNER" =~ ^[A-Za-z_][A-Za-z0-9_]{0,62}$ ]]; then
  echo "QA_DB_LEGACY_OWNER is not a valid PostgreSQL role name" >&2
  exit 2
fi
if [[ "$QA_DB_LEGACY_OWNER" == "qa_runtime" || "$QA_DB_LEGACY_OWNER" == "qa_audit_retention" ]]; then
  echo "Refusing to transfer ownership from a runtime/retention role" >&2
  exit 2
fi

# Run only during the documented maintenance window and only after a verified
# backup. The database owner is restored after application objects move to the
# offline migration role.
psql --set=ON_ERROR_STOP=1 \
     --username "$POSTGRES_USER" \
     --dbname "$POSTGRES_DB" \
     --set=legacy_owner="$QA_DB_LEGACY_OWNER" \
     --set=database_owner="$POSTGRES_USER" <<'SQL'
SELECT format('REASSIGN OWNED BY %I TO qa_migrator', :'legacy_owner')
WHERE EXISTS (SELECT 1 FROM pg_roles WHERE rolname = :'legacy_owner')
  AND :'legacy_owner' <> 'qa_migrator' \gexec

SELECT format('ALTER DATABASE %I OWNER TO %I', current_database(), :'database_owner') \gexec
ALTER SCHEMA public OWNER TO qa_migrator;
SQL

