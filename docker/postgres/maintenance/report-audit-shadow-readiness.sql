\set ON_ERROR_STOP on

BEGIN TRANSACTION READ ONLY;
SET LOCAL statement_timeout = '30s';
SET LOCAL lock_timeout = '2s';

WITH parameters AS (
    SELECT
        :'from_utc'::TIMESTAMPTZ AS from_utc,
        :'to_utc'::TIMESTAMPTZ AS to_utc,
        :'grace_seconds'::BIGINT AS grace_seconds
), scoped_expectations AS MATERIALIZED (
    SELECT
        expectation.registered_at,
        expectation.expected_event_type,
        count(event.event_id) AS observed_count,
        count(event.event_id) FILTER (
            WHERE event.event_type = expectation.expected_event_type
        ) AS matching_type_count,
        count(event.event_id) FILTER (
            WHERE event.event_type = expectation.expected_event_type
              AND encode(
                    digest(convert_to(event.canonical_payload, 'UTF8'), 'sha256'),
                    'hex'
                  ) = btrim(event.integrity_hash)
        ) AS exact_count,
        min(event.recorded_at) FILTER (
            WHERE event.event_type = expectation.expected_event_type
        ) AS first_recorded_at
      FROM audit_source_expectations expectation
      CROSS JOIN parameters
 LEFT JOIN audit_events event
        ON event.source_system = expectation.source_system
       AND event.source_record_type = expectation.source_record_type
       AND event.source_record_id = expectation.source_record_id
       AND event.source_sequence = expectation.source_sequence
     WHERE expectation.registered_at >= parameters.from_utc
       AND expectation.registered_at < parameters.to_utc
  GROUP BY expectation.source_system,
           expectation.source_record_type,
           expectation.source_record_id,
           expectation.source_sequence,
           expectation.registered_at,
           expectation.expected_event_type
), classified AS (
    SELECT
        registered_at,
        first_recorded_at,
        CASE
            WHEN registered_at >= parameters.to_utc
                    - make_interval(secs => parameters.grace_seconds::DOUBLE PRECISION) THEN 'PENDING'
            WHEN observed_count = 0 THEN 'MISSING'
            WHEN observed_count > 1 THEN 'DUPLICATE'
            WHEN matching_type_count = 0 THEN 'EVENT_TYPE_MISMATCH'
            WHEN exact_count = 0 THEN 'INTEGRITY_MISMATCH'
            ELSE 'ACTUAL'
        END AS classification
      FROM scoped_expectations
      CROSS JOIN parameters
), coverage AS (
    SELECT
        count(*) FILTER (WHERE classification <> 'PENDING') AS expected_events,
        count(*) FILTER (WHERE classification = 'ACTUAL') AS actual_events,
        count(*) FILTER (WHERE classification = 'MISSING') AS missing_events,
        count(*) FILTER (WHERE classification = 'DUPLICATE') AS duplicate_events,
        count(*) FILTER (
            WHERE classification = 'EVENT_TYPE_MISMATCH'
        ) AS event_type_mismatches,
        count(*) FILTER (
            WHERE classification = 'INTEGRITY_MISMATCH'
        ) AS integrity_mismatches,
        count(*) FILTER (WHERE classification = 'PENDING') AS pending_expectations,
        coalesce(percentile_cont(0.95) WITHIN GROUP (
            ORDER BY greatest(0, extract(EPOCH FROM (first_recorded_at - registered_at)))
        ) FILTER (WHERE classification = 'ACTUAL'), 0) AS p95_projection_lag_seconds,
        coalesce(max(greatest(
            0, extract(EPOCH FROM (first_recorded_at - registered_at))
        )) FILTER (WHERE classification = 'ACTUAL'), 0) AS max_projection_lag_seconds
      FROM classified
), bounded_events AS MATERIALIZED (
    SELECT event.source_system, pg_column_size(event) AS stored_row_bytes
      FROM audit_events event
      CROSS JOIN parameters
     WHERE event.recorded_at >= parameters.from_utc
       AND event.recorded_at < parameters.to_utc
), event_profile AS (
    SELECT
        count(*) AS total_events,
        coalesce(percentile_cont(0.95) WITHIN GROUP (
            ORDER BY stored_row_bytes
        ), 0) AS p95_stored_row_bytes,
        coalesce(max(stored_row_bytes), 0) AS max_stored_row_bytes,
        count(DISTINCT source_system) AS source_count
      FROM bounded_events
)
SELECT jsonb_pretty(jsonb_build_object(
    'evidenceType', 'AUDIT_SHADOW_READINESS_RAW_PROBE',
    'generatedAt', clock_timestamp(),
    'from', parameters.from_utc,
    'to', parameters.to_utc,
    'graceSeconds', parameters.grace_seconds,
    'coverage', jsonb_build_object(
        'expected_events', coverage.expected_events,
        'actual_events', coverage.actual_events,
        'missing_events', coverage.missing_events,
        'duplicate_events', coverage.duplicate_events,
        'event_type_mismatches', coverage.event_type_mismatches,
        'integrity_mismatches', coverage.integrity_mismatches,
        'pending_expectations', coverage.pending_expectations,
        'coverage_ratio', CASE
            WHEN coverage.expected_events = 0 THEN 0
            ELSE round(coverage.actual_events::NUMERIC / coverage.expected_events, 6)
        END,
        'p95_projection_lag_seconds', coverage.p95_projection_lag_seconds,
        'max_projection_lag_seconds', coverage.max_projection_lag_seconds
    ),
    'events', jsonb_build_object(
        'total_events', event_profile.total_events,
        'p95_stored_row_bytes', event_profile.p95_stored_row_bytes,
        'max_stored_row_bytes', event_profile.max_stored_row_bytes,
        'source_count', event_profile.source_count
    ),
    'containsIdentifiers', FALSE
))
  FROM parameters
 CROSS JOIN coverage
 CROSS JOIN event_profile;

COMMIT;
