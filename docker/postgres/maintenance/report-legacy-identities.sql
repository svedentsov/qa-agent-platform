-- Produces a session-local, read-only report for textual actor/owner columns.
-- Run as the migration owner while the web application is stopped. The report
-- intentionally leaves UNKNOWN and AMBIGUOUS values unresolved.

DROP TABLE IF EXISTS pg_temp.iam_legacy_identity_backfill_report;

CREATE TEMP TABLE iam_legacy_identity_backfill_report (
    source_relation   TEXT        NOT NULL,
    source_column     TEXT        NOT NULL,
    legacy_value      TEXT        NOT NULL,
    occurrences       BIGINT      NOT NULL,
    resolved_user_id  UUID,
    resolution_method TEXT,
    status            TEXT        NOT NULL DEFAULT 'UNRESOLVED',
    applied_rows      BIGINT      NOT NULL DEFAULT 0,
    scanned_at        TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    PRIMARY KEY (source_relation, source_column, legacy_value)
) ON COMMIT PRESERVE ROWS;

DO $collect_legacy_identities$
DECLARE
    source RECORD;
BEGIN
    FOR source IN
        SELECT table_schema,
               table_name,
               column_name,
               table_schema || '.' || table_name AS source_relation
          FROM information_schema.columns
         WHERE table_schema = 'public'
           AND data_type IN ('character varying', 'character', 'text')
           AND column_name = ANY (ARRAY[
               'created_by', 'updated_by', 'changed_by', 'requested_by',
               'assigned_by', 'reviewed_by', 'approved_by', 'rejected_by',
               'cancelled_by', 'canceled_by', 'resolved_by', 'acknowledged_by',
               'published_by', 'promoted_by', 'rolled_back_by', 'triggered_by',
               'started_by', 'completed_by', 'deleted_by', 'archived_by',
               'actor', 'actor_id', 'owner', 'owner_id', 'reviewer_id'
           ]::TEXT[])
           AND table_name <> 'iam_legacy_identity_mappings'
         ORDER BY table_schema, table_name, ordinal_position
    LOOP
        EXECUTE format(
            'INSERT INTO pg_temp.iam_legacy_identity_backfill_report '
            || '(source_relation, source_column, legacy_value, occurrences) '
            || 'SELECT %L, %L, btrim(%I::text), count(*) '
            || 'FROM %I.%I '
            || 'WHERE %I IS NOT NULL AND btrim(%I::text) <> '''' '
            -- This value is a retention-policy decision reference, not an actor identity.
            || 'AND btrim(%I::text) <> ''DEC-AUD-07_UNAPPROVED_BASELINE'' '
            || 'GROUP BY btrim(%I::text)',
            source.source_relation,
            source.column_name,
            source.column_name,
            source.table_schema,
            source.table_name,
            source.column_name,
            source.column_name,
            source.column_name,
            source.column_name
        );
    END LOOP;
END;
$collect_legacy_identities$;

-- A scoped, explicitly approved alias has the highest precedence. Relation and
-- column-specific aliases beat wildcard aliases deterministically.
WITH selected_mapping AS (
    SELECT DISTINCT ON (r.source_relation, r.source_column, r.legacy_value)
           r.source_relation,
           r.source_column,
           r.legacy_value,
           m.user_id
      FROM pg_temp.iam_legacy_identity_backfill_report r
      JOIN iam_legacy_identity_mappings m
        ON m.normalized_legacy_identity = lower(btrim(r.legacy_value))
       AND m.source_relation IN ('*', r.source_relation)
       AND m.source_column IN ('*', r.source_column)
     ORDER BY r.source_relation,
              r.source_column,
              r.legacy_value,
              (m.source_relation = r.source_relation) DESC,
              (m.source_column = r.source_column) DESC
)
UPDATE pg_temp.iam_legacy_identity_backfill_report r
   SET resolved_user_id = selected_mapping.user_id,
       resolution_method = 'EXPLICIT_MAPPING',
       status = 'RESOLVED'
  FROM selected_mapping
 WHERE r.source_relation = selected_mapping.source_relation
   AND r.source_column = selected_mapping.source_column
   AND r.legacy_value = selected_mapping.legacy_value;

-- Existing stable UUID values are accepted only when the IAM user still exists.
UPDATE pg_temp.iam_legacy_identity_backfill_report r
   SET resolved_user_id = u.id,
       resolution_method = 'IAM_UUID',
       status = 'RESOLVED'
  FROM iam_users u
 WHERE r.status = 'UNRESOLVED'
   AND lower(btrim(r.legacy_value)) = u.id::text;

-- Exact username/email matching is safe only when it identifies one IAM user.
WITH candidate_summary AS (
    SELECT r.source_relation,
           r.source_column,
           r.legacy_value,
           count(DISTINCT u.id) AS candidate_count,
           (array_agg(DISTINCT u.id))[1] AS candidate_user_id,
           bool_or(u.normalized_username = lower(btrim(r.legacy_value))) AS username_match
      FROM pg_temp.iam_legacy_identity_backfill_report r
      JOIN iam_users u
        ON u.normalized_username = lower(btrim(r.legacy_value))
        OR u.normalized_email = lower(btrim(r.legacy_value))
     WHERE r.status = 'UNRESOLVED'
     GROUP BY r.source_relation, r.source_column, r.legacy_value
)
UPDATE pg_temp.iam_legacy_identity_backfill_report r
   SET resolved_user_id = CASE
           WHEN candidate_summary.candidate_count = 1
               THEN candidate_summary.candidate_user_id
           ELSE NULL
       END,
       resolution_method = CASE
           WHEN candidate_summary.candidate_count > 1 THEN 'MULTIPLE_IAM_USERS'
           WHEN candidate_summary.username_match THEN 'NORMALIZED_USERNAME'
           ELSE 'NORMALIZED_EMAIL'
       END,
       status = CASE
           WHEN candidate_summary.candidate_count = 1 THEN 'RESOLVED'
           ELSE 'AMBIGUOUS'
       END
  FROM candidate_summary
 WHERE r.source_relation = candidate_summary.source_relation
   AND r.source_column = candidate_summary.source_column
   AND r.legacy_value = candidate_summary.legacy_value;

SELECT r.source_relation,
       r.source_column,
       r.legacy_value,
       r.occurrences,
       r.status,
       r.resolution_method,
       r.resolved_user_id,
       u.username AS resolved_username,
       r.scanned_at
  FROM pg_temp.iam_legacy_identity_backfill_report r
  LEFT JOIN iam_users u ON u.id = r.resolved_user_id
 ORDER BY CASE r.status WHEN 'UNRESOLVED' THEN 0 WHEN 'AMBIGUOUS' THEN 1 ELSE 2 END,
          r.source_relation,
          r.source_column,
          lower(r.legacy_value);

SELECT status, count(*) AS distinct_values, sum(occurrences) AS affected_rows
  FROM pg_temp.iam_legacy_identity_backfill_report
 GROUP BY status
 ORDER BY status;
