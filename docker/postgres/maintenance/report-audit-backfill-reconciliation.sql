\set ON_ERROR_STOP on

BEGIN TRANSACTION READ ONLY;
SET LOCAL statement_timeout = '30s';
SET LOCAL lock_timeout = '2s';

WITH parameters AS (
    SELECT
        :'snapshot_upper_occurred_at'::TIMESTAMPTZ AS snapshot_upper_occurred_at,
        :'snapshot_upper_event_id'::UUID AS snapshot_upper_event_id
), bounded_legacy AS MATERIALIZED (
    SELECT source.id
      FROM iam_security_audit_events source
      CROSS JOIN parameters
     WHERE (source.occurred_at, source.id) <= (
               parameters.snapshot_upper_occurred_at,
               parameters.snapshot_upper_event_id
           )
), bounded_canonical AS MATERIALIZED (
    SELECT event.source_record_id, event.source_sequence, event.provenance
      FROM audit_events event
      JOIN bounded_legacy source ON source.id::TEXT = event.source_record_id
     WHERE event.source_system = 'iam'
       AND event.source_record_type = 'iam_security_audit_events'
), bounded_profile AS (
    SELECT
        (SELECT count(*) FROM bounded_legacy) AS legacy_rows,
        count(*) AS canonical_events,
        count(DISTINCT source_record_id) AS canonical_source_rows,
        count(*) FILTER (WHERE provenance = 'BACKFILLED_VERIFIED') AS backfilled_events,
        count(*) FILTER (WHERE provenance = 'NATIVE') AS native_events,
        count(*) FILTER (
            WHERE provenance NOT IN ('BACKFILLED_VERIFIED', 'NATIVE')
        ) AS other_provenance_events
      FROM bounded_canonical
), source_gaps AS (
    SELECT count(*) AS source_rows_without_canonical
      FROM bounded_legacy source
     WHERE NOT EXISTS (
         SELECT 1
           FROM bounded_canonical event
          WHERE event.source_record_id = source.id::TEXT
     )
), duplicate_sources AS (
    SELECT count(*) AS duplicate_source_identities
      FROM (
          SELECT source_system, source_record_type, source_record_id, source_sequence
            FROM audit_events
        GROUP BY source_system, source_record_type, source_record_id, source_sequence
          HAVING count(*) > 1
      ) duplicates
), integrity AS (
    SELECT count(*) AS integrity_mismatches
      FROM audit_events
     WHERE encode(digest(convert_to(canonical_payload, 'UTF8'), 'sha256'), 'hex')
           <> btrim(integrity_hash)
), outbox AS (
    SELECT
        count(*) FILTER (
            WHERE item.status = 'PUBLISHED' AND event.event_id IS NULL
        ) AS published_outbox_without_event,
        count(*) FILTER (
            WHERE (item.status IN ('PENDING', 'RETRY') AND item.available_at <= now())
               OR (item.status = 'PROCESSING' AND item.lease_until < now())
        ) AS claimable_outbox,
        count(*) FILTER (WHERE item.status = 'PROCESSING') AS processing_outbox,
        count(*) FILTER (WHERE item.status = 'QUARANTINED') AS quarantined_outbox
      FROM audit_event_outbox item
 LEFT JOIN audit_events event ON event.event_id = item.event_id
), retention AS (
    SELECT count(*) AS missing_retention_completion_events
      FROM audit_retention_purge_runs receipt
     WHERE NOT EXISTS (
         SELECT 1
           FROM audit_events event
          WHERE event.source_system = 'audit_retention'
            AND event.source_record_type = 'purge_run'
            AND event.source_record_id = receipt.run_id::TEXT
            AND event.source_sequence = 0
     )
), orphans AS (
    SELECT count(*) AS orphan_iam_events
      FROM audit_events event
     WHERE event.source_system = 'iam'
       AND event.source_record_type = 'iam_security_audit_events'
       AND NOT EXISTS (
           SELECT 1
             FROM iam_security_audit_events source
            WHERE source.id::TEXT = event.source_record_id
       )
)
SELECT jsonb_pretty(jsonb_build_object(
    'evidenceType', 'AUDIT_BACKFILL_RECONCILIATION_RAW_PROBE',
    'generatedAt', clock_timestamp(),
    'snapshotBounded', TRUE,
    'reconciliation', jsonb_build_object(
        'legacy_rows', bounded_profile.legacy_rows,
        'canonical_events', bounded_profile.canonical_events,
        'canonical_source_rows', bounded_profile.canonical_source_rows,
        'source_rows_without_canonical', source_gaps.source_rows_without_canonical,
        'backfilled_events', bounded_profile.backfilled_events,
        'native_events', bounded_profile.native_events,
        'other_provenance_events', bounded_profile.other_provenance_events,
        'duplicate_source_identities', duplicate_sources.duplicate_source_identities,
        'integrity_mismatches', integrity.integrity_mismatches,
        'published_outbox_without_event', outbox.published_outbox_without_event,
        'claimable_outbox', outbox.claimable_outbox,
        'processing_outbox', outbox.processing_outbox,
        'quarantined_outbox', outbox.quarantined_outbox,
        'missing_retention_completion_events', retention.missing_retention_completion_events,
        'orphan_iam_events', orphans.orphan_iam_events
    ),
    'containsIdentifiers', FALSE
))
  FROM bounded_profile
 CROSS JOIN source_gaps
 CROSS JOIN duplicate_sources
 CROSS JOIN integrity
 CROSS JOIN outbox
 CROSS JOIN retention
 CROSS JOIN orphans;

COMMIT;
