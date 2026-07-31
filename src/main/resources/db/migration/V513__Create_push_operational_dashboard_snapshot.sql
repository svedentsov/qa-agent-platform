-- One-statement, one-snapshot read model for the project operational dashboard.
-- The projection returns only privacy-safe aggregate branch payloads. A single
-- statement_timestamp and one MVCC statement snapshot bind every branch.

CREATE OR REPLACE FUNCTION push_operational_dashboard_snapshot_v2(
    p_project_id UUID,
    p_from TIMESTAMPTZ,
    p_to TIMESTAMPTZ
)
RETURNS TABLE (
    read_model_version VARCHAR(80),
    as_of TIMESTAMPTZ,
    branch VARCHAR(40),
    payload JSONB
)
LANGUAGE SQL
STABLE
SECURITY INVOKER
SET search_path = pg_catalog, public
AS $push_operational_dashboard_snapshot_v2$
WITH bounds AS MATERIALIZED (
    SELECT p_project_id AS project_id,
           p_from AS from_time,
           p_to AS to_time,
           statement_timestamp() AS as_of
),
run_scope AS MATERIALIZED (
    SELECT run.*
      FROM push_quality_product_runs_v1 run
      CROSS JOIN bounds
     WHERE run.project_id = bounds.project_id
       AND COALESCE(run.started_at, run.uploaded_at, run.created_at)
           >= bounds.from_time
       AND COALESCE(run.started_at, run.uploaded_at, run.created_at)
           < bounds.to_time
),
run_summary AS (
    SELECT count(*)::BIGINT AS runs_total,
           COALESCE(sum(processed_rows), 0)::BIGINT AS rows_processed,
           count(*) FILTER (WHERE status = 'COMPLETED')::BIGINT
               AS completed_runs,
           count(*) FILTER (WHERE status = 'FAILED')::BIGINT
               AS failed_runs,
           count(*) FILTER (WHERE status = 'CANCELLED')::BIGINT
               AS cancelled_runs,
           count(*) FILTER (
               WHERE status IN ('COMPLETED', 'FAILED', 'CANCELLED')
           )::BIGINT AS terminal_runs,
           count(*) FILTER (
               WHERE started_at IS NULL AND status = 'CANCELLED'
           )::BIGINT AS abandoned_drafts,
           percentile_cont(0.50) WITHIN GROUP (
               ORDER BY extract(EPOCH FROM completed_at - started_at)
           ) FILTER (
               WHERE started_at IS NOT NULL AND completed_at IS NOT NULL
           ) AS run_p50,
           percentile_cont(0.95) WITHIN GROUP (
               ORDER BY extract(EPOCH FROM completed_at - started_at)
           ) FILTER (
               WHERE started_at IS NOT NULL AND completed_at IS NOT NULL
           ) AS run_p95,
           percentile_cont(0.99) WITHIN GROUP (
               ORDER BY extract(EPOCH FROM completed_at - started_at)
           ) FILTER (
               WHERE started_at IS NOT NULL AND completed_at IS NOT NULL
           ) AS run_p99,
           percentile_cont(0.50) WITHIN GROUP (
               ORDER BY extract(EPOCH FROM uploaded_at - created_at)
           ) AS preflight_p50,
           percentile_cont(0.95) WITHIN GROUP (
               ORDER BY extract(EPOCH FROM uploaded_at - created_at)
           ) AS preflight_p95,
           percentile_cont(0.99) WITHIN GROUP (
               ORDER BY extract(EPOCH FROM uploaded_at - created_at)
           ) AS preflight_p99
      FROM run_scope
),
daily_runs AS (
    SELECT date_trunc(
               'day',
               COALESCE(started_at, uploaded_at, created_at)
           ) AS bucket_start,
           count(*)::BIGINT AS runs_started,
           COALESCE(sum(processed_rows), 0)::BIGINT AS rows_processed,
           count(*) FILTER (WHERE status = 'FAILED')::BIGINT
               AS failed_runs,
           count(*) FILTER (WHERE verdict = 'BLOCK')::BIGINT
               AS blocked_runs,
           count(*) FILTER (WHERE run_type = 'ROW_CORRECTION')::BIGINT
               AS corrected_runs
      FROM run_scope
     GROUP BY bucket_start
),
failure_raw AS (
    SELECT COALESCE(run.failure_code, 'UNKNOWN') AS reason
      FROM push_quality_product_runs_v1 run
      CROSS JOIN bounds
     WHERE run.project_id = bounds.project_id
       AND run.status = 'FAILED'
       AND run.completed_at >= bounds.from_time
       AND run.completed_at < bounds.to_time
    UNION ALL
    SELECT COALESCE(evaluation.failure_code, 'UNKNOWN') AS reason
      FROM push_row_evaluations evaluation
      CROSS JOIN bounds
     WHERE evaluation.project_id = bounds.project_id
       AND evaluation.status = 'FAILED'
       AND evaluation.completed_at >= bounds.from_time
       AND evaluation.completed_at < bounds.to_time
),
failure_counts AS (
    SELECT reason, count(*)::BIGINT AS occurrences
      FROM failure_raw
     GROUP BY reason
),
failure_ranked AS (
    SELECT reason,
           occurrences,
           row_number() OVER (
               ORDER BY occurrences DESC, reason
           ) AS rank
      FROM failure_counts
),
failure_reasons AS (
    SELECT CASE WHEN rank <= 10 THEN reason ELSE 'OTHER' END AS category,
           sum(occurrences)::BIGINT AS occurrences
      FROM failure_ranked
     GROUP BY CASE WHEN rank <= 10 THEN reason ELSE 'OTHER' END
),
queue_summary AS (
    SELECT (
               SELECT count(*)
                 FROM push_quality_product_runs_v1 run
                WHERE run.project_id = bounds.project_id
                  AND run.status IN (
                      'VALIDATING', 'EVALUATING', 'AGGREGATING'
                  )
           )::BIGINT AS active_runs,
           (
               SELECT count(*)
                 FROM push_row_evaluation_jobs job
                WHERE job.project_id = bounds.project_id
                  AND job.status IN ('READY', 'RUNNING', 'RETRY_WAIT')
           )::BIGINT AS row_jobs,
           (
               SELECT count(*)
                 FROM push_agentops_publication_outbox publication
                WHERE publication.project_id = bounds.project_id
                  AND publication.status IN (
                      'PENDING', 'CLAIMED', 'RETRY_WAIT'
                  )
           )::BIGINT AS publication_jobs
      FROM bounds
),
semantic_scope AS MATERIALIZED (
    SELECT attempt.*
      FROM push_semantic_stage_attempts attempt
      JOIN push_row_evaluations evaluation
        ON evaluation.id = attempt.row_evaluation_id
      CROSS JOIN bounds
     WHERE evaluation.project_id = bounds.project_id
       AND attempt.started_at >= bounds.from_time
       AND attempt.started_at < bounds.to_time
),
semantic_summary AS (
    SELECT count(*)::BIGINT AS calls,
           COALESCE(sum(input_tokens), 0)::BIGINT AS input_tokens,
           COALESCE(sum(output_tokens), 0)::BIGINT AS output_tokens,
           count(*) FILTER (
               WHERE status IN (
                   'INVALID_OUTPUT',
                   'REJECTED_BY_VALIDATOR',
                   'RETRYABLE_FAILURE',
                   'FAILED'
               )
           )::BIGINT AS failed_calls,
           percentile_cont(0.50) WITHIN GROUP (
               ORDER BY latency_millis / 1000.0
           ) AS latency_p50,
           percentile_cont(0.95) WITHIN GROUP (
               ORDER BY latency_millis / 1000.0
           ) AS latency_p95,
           percentile_cont(0.99) WITHIN GROUP (
               ORDER BY latency_millis / 1000.0
           ) AS latency_p99
      FROM semantic_scope
),
daily_semantic AS (
    SELECT date_trunc('day', started_at) AS bucket_start,
           count(*)::BIGINT AS calls,
           COALESCE(sum(input_tokens + output_tokens), 0)::BIGINT AS tokens
      FROM semantic_scope
     GROUP BY bucket_start
),
evaluation_scope AS MATERIALIZED (
    SELECT evaluation.*
      FROM push_row_evaluations evaluation
      CROSS JOIN bounds
     WHERE evaluation.project_id = bounds.project_id
       AND evaluation.created_at >= bounds.from_time
       AND evaluation.created_at < bounds.to_time
),
cache_summary AS (
    SELECT count(*)::BIGINT AS evaluations,
           count(*) FILTER (WHERE cache_status = 'REUSED')::BIGINT
               AS reused,
           count(*) FILTER (WHERE cache_status = 'MISS')::BIGINT
               AS miss,
           count(*) FILTER (WHERE cache_status = 'BYPASSED')::BIGINT
               AS bypassed
      FROM evaluation_scope
),
daily_cache AS (
    SELECT date_trunc('day', created_at) AS bucket_start,
           cache_status,
           count(*)::BIGINT AS events
      FROM evaluation_scope
     GROUP BY bucket_start, cache_status
),
review_scope AS MATERIALIZED (
    SELECT decision.*
      FROM push_row_review_decisions decision
      CROSS JOIN bounds
     WHERE decision.project_id = bounds.project_id
       AND decision.created_at >= bounds.from_time
       AND decision.created_at < bounds.to_time
),
review_summary AS (
    SELECT (SELECT count(*) FROM review_scope)::BIGINT AS reviews_total,
           (
               SELECT count(*)
                 FROM review_scope
                WHERE new_effective_verdict = 'BLOCK'
           )::BIGINT AS block_reviews,
           (SELECT count(*) FROM evaluation_scope)::BIGINT
               AS row_evaluations,
           (
               SELECT count(*)
                 FROM evaluation_scope
                WHERE trigger IN ('SAME_CONTENT', 'EDITED_CONTENT')
           )::BIGINT AS individual_evaluations,
           (
               SELECT count(*)
                 FROM evaluation_scope
                WHERE status = 'FAILED'
           )::BIGINT AS failed_evaluations,
           (
               SELECT percentile_cont(0.50) WITHIN GROUP (
                          ORDER BY extract(
                              EPOCH FROM completed_at - started_at
                          )
                      )
                 FROM evaluation_scope
                WHERE started_at IS NOT NULL AND completed_at IS NOT NULL
           ) AS row_latency_p50,
           (
               SELECT percentile_cont(0.95) WITHIN GROUP (
                          ORDER BY extract(
                              EPOCH FROM completed_at - started_at
                          )
                      )
                 FROM evaluation_scope
                WHERE started_at IS NOT NULL AND completed_at IS NOT NULL
           ) AS row_latency_p95,
           (
               SELECT percentile_cont(0.99) WITHIN GROUP (
                          ORDER BY extract(
                              EPOCH FROM completed_at - started_at
                          )
                      )
                 FROM evaluation_scope
                WHERE started_at IS NOT NULL AND completed_at IS NOT NULL
           ) AS row_latency_p99
),
review_breakdown AS (
    SELECT action AS category,
           count(*)::BIGINT AS occurrences
      FROM review_scope
     GROUP BY action
),
corrected_scope AS MATERIALIZED (
    SELECT *
      FROM run_scope
     WHERE run_type = 'ROW_CORRECTION'
),
corrected_summary AS (
    SELECT count(*)::BIGINT AS runs,
           count(*) FILTER (WHERE status = 'COMPLETED')::BIGINT
               AS completed,
           count(*) FILTER (WHERE status = 'FAILED')::BIGINT AS failed,
           percentile_cont(0.50) WITHIN GROUP (
               ORDER BY extract(EPOCH FROM completed_at - started_at)
           ) FILTER (
               WHERE started_at IS NOT NULL AND completed_at IS NOT NULL
           ) AS corrected_p50,
           percentile_cont(0.95) WITHIN GROUP (
               ORDER BY extract(EPOCH FROM completed_at - started_at)
           ) FILTER (
               WHERE started_at IS NOT NULL AND completed_at IS NOT NULL
           ) AS corrected_p95,
           percentile_cont(0.99) WITHIN GROUP (
               ORDER BY extract(EPOCH FROM completed_at - started_at)
           ) FILTER (
               WHERE started_at IS NOT NULL AND completed_at IS NOT NULL
           ) AS corrected_p99
      FROM corrected_scope
),
snapshot_stats AS (
    SELECT count(*)::BIGINT AS snapshots,
           count(*) FILTER (
               WHERE snapshot.expires_at <= bounds.as_of
           )::BIGINT AS expired,
           count(DISTINCT snapshot.filter_fingerprint)::BIGINT
               AS filter_combinations
      FROM push_dashboard_snapshots snapshot
      CROSS JOIN bounds
     WHERE snapshot.project_id = bounds.project_id
       AND snapshot.created_at >= bounds.from_time
       AND snapshot.created_at < bounds.to_time
),
observation_stats AS MATERIALIZED (
    SELECT observation.*
      FROM push_project_operational_observations observation
      CROSS JOIN bounds
     WHERE observation.project_id = bounds.project_id
       AND observation.occurred_at >= bounds.from_time
       AND observation.occurred_at < bounds.to_time
),
dashboard_health_summary AS (
    SELECT snapshot_stats.*,
           count(*) FILTER (
               WHERE observation.kind = 'DASHBOARD_QUERY'
           )::BIGINT AS query_total,
           count(*) FILTER (
               WHERE observation.kind = 'DASHBOARD_QUERY'
                 AND observation.status = 'SUCCESS'
           )::BIGINT AS query_success,
           count(*) FILTER (
               WHERE observation.kind = 'DASHBOARD_QUERY'
                 AND observation.status = 'FAILURE'
           )::BIGINT AS query_failure,
           count(*) FILTER (
               WHERE observation.kind = 'DASHBOARD_QUERY'
                 AND observation.status = 'UNAVAILABLE'
           )::BIGINT AS query_unavailable,
           percentile_cont(0.50) WITHIN GROUP (
               ORDER BY observation.duration_millis
           ) FILTER (
               WHERE observation.kind = 'DASHBOARD_QUERY'
           ) / 1000.0 AS query_p50,
           percentile_cont(0.95) WITHIN GROUP (
               ORDER BY observation.duration_millis
           ) FILTER (
               WHERE observation.kind = 'DASHBOARD_QUERY'
           ) / 1000.0 AS query_p95,
           percentile_cont(0.99) WITHIN GROUP (
               ORDER BY observation.duration_millis
           ) FILTER (
               WHERE observation.kind = 'DASHBOARD_QUERY'
           ) / 1000.0 AS query_p99,
           count(*) FILTER (
               WHERE observation.kind = 'DASHBOARD_CACHE'
           )::BIGINT AS cache_total,
           count(*) FILTER (
               WHERE observation.kind = 'DASHBOARD_CACHE'
                 AND observation.category = 'HIT'
           )::BIGINT AS cache_hits
      FROM snapshot_stats
      LEFT JOIN observation_stats observation ON TRUE
     GROUP BY snapshot_stats.snapshots,
              snapshot_stats.expired,
              snapshot_stats.filter_combinations
),
dashboard_health_breakdown AS (
    SELECT kind,
           category,
           count(*)::BIGINT AS event_count
      FROM observation_stats
     WHERE kind IN ('DASHBOARD_CACHE', 'DASHBOARD_STALE')
     GROUP BY kind, category
),
payloads AS (
    SELECT 'RUN_SUMMARY'::VARCHAR(40) AS branch,
           to_jsonb(value) AS payload
      FROM run_summary value
    UNION ALL
    SELECT 'DAILY_RUNS', to_jsonb(value) FROM daily_runs value
    UNION ALL
    SELECT 'FAILURE_REASON', to_jsonb(value) FROM failure_reasons value
    UNION ALL
    SELECT 'QUEUE_SUMMARY', to_jsonb(value) FROM queue_summary value
    UNION ALL
    SELECT 'SEMANTIC_SUMMARY', to_jsonb(value) FROM semantic_summary value
    UNION ALL
    SELECT 'DAILY_SEMANTIC', to_jsonb(value) FROM daily_semantic value
    UNION ALL
    SELECT 'CACHE_SUMMARY', to_jsonb(value) FROM cache_summary value
    UNION ALL
    SELECT 'DAILY_CACHE', to_jsonb(value) FROM daily_cache value
    UNION ALL
    SELECT 'REVIEW_SUMMARY', to_jsonb(value) FROM review_summary value
    UNION ALL
    SELECT 'REVIEW_BREAKDOWN', to_jsonb(value) FROM review_breakdown value
    UNION ALL
    SELECT 'CORRECTED_SUMMARY', to_jsonb(value) FROM corrected_summary value
    UNION ALL
    SELECT 'DASHBOARD_HEALTH_SUMMARY', to_jsonb(value)
      FROM dashboard_health_summary value
    UNION ALL
    SELECT 'DASHBOARD_HEALTH_BREAKDOWN', to_jsonb(value)
      FROM dashboard_health_breakdown value
)
SELECT 'push-project-operational-snapshot-v2'::VARCHAR(80),
       bounds.as_of,
       payloads.branch,
       payloads.payload
  FROM bounds
  CROSS JOIN payloads;
$push_operational_dashboard_snapshot_v2$;

REVOKE ALL ON FUNCTION push_operational_dashboard_snapshot_v2(
    UUID,
    TIMESTAMPTZ,
    TIMESTAMPTZ
) FROM PUBLIC;

DO $push_operational_dashboard_snapshot_acl$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_runtime') THEN
        REVOKE ALL ON FUNCTION push_operational_dashboard_snapshot_v2(
            UUID,
            TIMESTAMPTZ,
            TIMESTAMPTZ
        ) FROM qa_runtime;
        GRANT EXECUTE ON FUNCTION push_operational_dashboard_snapshot_v2(
            UUID,
            TIMESTAMPTZ,
            TIMESTAMPTZ
        ) TO qa_runtime;
    END IF;
END
$push_operational_dashboard_snapshot_acl$;

COMMENT ON FUNCTION push_operational_dashboard_snapshot_v2(
    UUID,
    TIMESTAMPTZ,
    TIMESTAMPTZ
) IS
    'Privacy-safe one-statement operational dashboard snapshot. All aggregate branches share one MVCC snapshot and DB as_of.';
