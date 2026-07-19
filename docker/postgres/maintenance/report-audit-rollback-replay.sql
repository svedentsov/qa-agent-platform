\set ON_ERROR_STOP on
\if :{?replay_outbox_id}
\else
  \echo 'replay_outbox_id is required'
  \quit 3
\endif

BEGIN;
SET TRANSACTION READ ONLY;
SET LOCAL statement_timeout = '30s';
SET LOCAL lock_timeout = '2s';
SET LOCAL idle_in_transaction_session_timeout = '35s';

WITH target AS MATERIALIZED (
    SELECT outbox.outbox_id,
           outbox.event_id,
           outbox.event_type,
           outbox.status,
           outbox.replay_count,
           outbox.last_replayed_at,
           outbox.last_replayed_by
      FROM audit_event_outbox outbox
     WHERE outbox.outbox_id = CAST(:'replay_outbox_id' AS uuid)
),
target_snapshot AS (
    SELECT count(target.outbox_id)::bigint AS target_rows,
           COALESCE(max(target.status), 'ABSENT') AS terminal_status,
           COALESCE(max(target.replay_count), 0)::bigint AS replay_count,
           count(event.event_id)::bigint AS canonical_rows,
           count(event.event_id) FILTER (
               WHERE event.event_type = target.event_type
           )::bigint AS canonical_type_matches,
           count(event.event_id) FILTER (
               WHERE encode(digest(convert_to(event.canonical_payload, 'UTF8'), 'sha256'), 'hex')
                     <> event.integrity_hash
           )::bigint AS canonical_integrity_mismatches,
           COALESCE(bool_or(target.last_replayed_at IS NOT NULL), false) AS replay_timestamp_recorded,
           COALESCE(bool_or(target.last_replayed_by IS NOT NULL), false) AS replay_operator_recorded
      FROM target
      LEFT JOIN audit_events event ON event.event_id = target.event_id
),
database_snapshot AS (
    SELECT (SELECT count(*)::bigint FROM audit_events) AS canonical_events,
           (SELECT count(*)::bigint FROM audit_event_outbox) AS outbox_rows,
           (SELECT COALESCE(sum(replay_count), 0)::bigint FROM audit_event_outbox)
               AS total_replay_count,
           (SELECT count(*)::bigint FROM audit_event_outbox WHERE replay_count > 0)
               AS rows_with_replay,
           (SELECT count(*)::bigint FROM audit_event_outbox WHERE status = 'PUBLISHED')
               AS published_outbox,
           (SELECT count(*)::bigint FROM audit_event_outbox WHERE status = 'QUARANTINED')
               AS quarantined_outbox,
           (SELECT count(*)::bigint
              FROM audit_event_outbox
             WHERE (status IN ('PENDING', 'RETRY') AND available_at <= now())
                OR (status = 'PROCESSING' AND lease_until < now())) AS claimable_outbox,
           (SELECT count(*)::bigint FROM audit_event_outbox WHERE status = 'PROCESSING')
               AS processing_outbox,
           (SELECT count(*)::bigint
              FROM audit_event_outbox outbox
              LEFT JOIN audit_events event ON event.event_id = outbox.event_id
             WHERE outbox.status = 'PUBLISHED' AND event.event_id IS NULL)
               AS published_without_event,
           (SELECT count(*)::bigint
              FROM audit_events event
             WHERE encode(digest(convert_to(event.canonical_payload, 'UTF8'), 'sha256'), 'hex')
                   <> event.integrity_hash) AS integrity_mismatches,
           (SELECT count(*)::bigint
              FROM (
                    SELECT source_system, source_record_type, source_record_id, source_sequence
                      FROM audit_events
                     GROUP BY source_system, source_record_type, source_record_id, source_sequence
                    HAVING count(*) > 1
              ) duplicate_source) AS duplicate_source_identities
)
SELECT jsonb_build_object(
    'evidenceType', 'AUDIT_ROLLBACK_REPLAY_RAW_PROBE',
    'generatedAt', to_char(clock_timestamp() AT TIME ZONE 'UTC', 'YYYY-MM-DD"T"HH24:MI:SS.US"Z"'),
    'target', jsonb_build_object(
        'rows', target_snapshot.target_rows,
        'terminal_status', target_snapshot.terminal_status,
        'replay_count', target_snapshot.replay_count,
        'canonical_rows', target_snapshot.canonical_rows,
        'canonical_type_matches', target_snapshot.canonical_type_matches,
        'canonical_integrity_mismatches', target_snapshot.canonical_integrity_mismatches,
        'replay_timestamp_recorded', target_snapshot.replay_timestamp_recorded,
        'replay_operator_recorded', target_snapshot.replay_operator_recorded
    ),
    'database', jsonb_build_object(
        'canonical_events', database_snapshot.canonical_events,
        'outbox_rows', database_snapshot.outbox_rows,
        'total_replay_count', database_snapshot.total_replay_count,
        'rows_with_replay', database_snapshot.rows_with_replay,
        'published_outbox', database_snapshot.published_outbox,
        'quarantined_outbox', database_snapshot.quarantined_outbox,
        'claimable_outbox', database_snapshot.claimable_outbox,
        'processing_outbox', database_snapshot.processing_outbox,
        'published_without_event', database_snapshot.published_without_event,
        'integrity_mismatches', database_snapshot.integrity_mismatches,
        'duplicate_source_identities', database_snapshot.duplicate_source_identities
    ),
    'containsIdentifiers', false
)::text
  FROM target_snapshot
 CROSS JOIN database_snapshot;

COMMIT;
