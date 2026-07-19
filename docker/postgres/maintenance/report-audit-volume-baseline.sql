\set ON_ERROR_STOP on

BEGIN TRANSACTION READ ONLY;
SET LOCAL statement_timeout = '30s';
SET LOCAL lock_timeout = '2s';

WITH parameters AS (
    SELECT
        :'from_utc'::TIMESTAMPTZ AS from_utc,
        :'to_utc'::TIMESTAMPTZ AS to_utc,
        :'bucket_seconds'::INTEGER AS bucket_seconds,
        :'max_sources'::INTEGER AS max_sources,
        :'dataset_kind'::TEXT AS dataset_kind
), bounded AS MATERIALIZED (
    SELECT
        event.source_system,
        event.category,
        event.event_type,
        event.recorded_at,
        pg_column_size(event) AS stored_row_bytes
      FROM audit_events event
      CROSS JOIN parameters
     WHERE event.recorded_at >= parameters.from_utc
       AND event.recorded_at < parameters.to_utc
), source_counts AS (
    SELECT source_system, count(*) AS event_count
      FROM bounded
     GROUP BY source_system
), top_sources AS (
    SELECT source_system, event_count
      FROM source_counts
     ORDER BY event_count DESC, source_system
     LIMIT (SELECT max_sources FROM parameters)
), category_counts AS (
    SELECT category, count(*) AS event_count
      FROM bounded
     GROUP BY category
), event_type_counts AS (
    SELECT event_type, count(*) AS event_count
      FROM bounded
     GROUP BY event_type
), bucket_counts AS (
    SELECT
        floor(extract(EPOCH FROM recorded_at) / parameters.bucket_seconds) AS bucket_number,
        count(*) AS event_count
      FROM bounded
      CROSS JOIN parameters
     GROUP BY bucket_number
), aggregates AS (
    SELECT
        count(*) AS total_events,
        percentile_cont(0.95) WITHIN GROUP (ORDER BY stored_row_bytes) AS p95_stored_row_bytes
      FROM bounded
)
SELECT jsonb_pretty(jsonb_build_object(
    'evidenceType', 'AUDIT_VOLUME_BASELINE',
    'datasetKind', parameters.dataset_kind,
    'synthetic', parameters.dataset_kind = 'SYNTHETIC',
    'productionMeasurement', parameters.dataset_kind = 'PRODUCTION',
    'generatedAt', clock_timestamp(),
    'from', parameters.from_utc,
    'to', parameters.to_utc,
    'windowSeconds', extract(EPOCH FROM parameters.to_utc - parameters.from_utc)::BIGINT,
    'totalEvents', aggregates.total_events,
    'normalizedEventsPerDay', round(
        aggregates.total_events::NUMERIC
            / (extract(EPOCH FROM parameters.to_utc - parameters.from_utc) / 86400.0),
        2
    ),
    'p95StoredRowBytes', coalesce(aggregates.p95_stored_row_bytes, 0),
    'sourceDistribution', coalesce((
        SELECT jsonb_object_agg(source_system, event_count ORDER BY source_system)
          FROM top_sources
    ), '{}'::JSONB),
    'sourceDistributionTruncated',
        (SELECT count(*) FROM source_counts) > parameters.max_sources,
    'categoryDistribution', coalesce((
        SELECT jsonb_object_agg(category, event_count ORDER BY category)
          FROM category_counts
    ), '{}'::JSONB),
    'eventTypeDistribution', coalesce((
        SELECT jsonb_object_agg(event_type, event_count ORDER BY event_type)
          FROM event_type_counts
    ), '{}'::JSONB),
    'bucketSeconds', parameters.bucket_seconds,
    'peakEventsPerBucket', coalesce((SELECT max(event_count) FROM bucket_counts), 0),
    'peakConcurrencyAvailable', FALSE,
    'peakConcurrencyLimitation',
        'Canonical rows retain arrival time, not in-flight writer concurrency; correlate this arrival proxy with runtime telemetry.'
))
  FROM parameters
 CROSS JOIN aggregates;

COMMIT;
