-- Low-cardinality operational projections for evaluator-quality dashboards and
-- alerts. These views deliberately expose neither tenant/resource identifiers
-- nor push text, oracle labels, votes, prompts or model payloads.

CREATE VIEW push_evaluator_quality_comparison_state_metrics_v1 AS
SELECT status AS state,
       count(*)::BIGINT AS comparison_count,
       COALESCE(
           max(EXTRACT(EPOCH FROM (clock_timestamp() - updated_at))),
           0
       )::DOUBLE PRECISION AS oldest_state_age_seconds,
       COALESCE(
           avg(EXTRACT(EPOCH FROM (
               COALESCE(ready_at, updated_at) - created_at
           ))),
           0
       )::DOUBLE PRECISION AS average_elapsed_seconds
  FROM push_evaluator_quality_comparisons
 GROUP BY status;

CREATE VIEW push_evaluator_quality_recommendation_metrics_v1 AS
SELECT COALESCE(recommendation, 'PENDING') AS recommendation,
       count(*)::BIGINT AS comparison_count
  FROM push_evaluator_quality_comparisons
 GROUP BY COALESCE(recommendation, 'PENDING');

CREATE VIEW push_evaluator_quality_run_duration_metrics_v1 AS
SELECT slot.source_type,
       slot.side,
       run.status,
       count(*)::BIGINT AS run_count,
       COALESCE(
           avg(EXTRACT(EPOCH FROM (
               COALESCE(run.completed_at, run.updated_at) -
               COALESCE(run.started_at, run.created_at)
           ))),
           0
       )::DOUBLE PRECISION AS average_duration_seconds,
       COALESCE(
           percentile_cont(0.95) WITHIN GROUP (ORDER BY EXTRACT(EPOCH FROM (
               COALESCE(run.completed_at, run.updated_at) -
               COALESCE(run.started_at, run.created_at)
           ))),
           0
       )::DOUBLE PRECISION AS p95_duration_seconds
  FROM push_evaluator_quality_comparison_run_slots slot
  JOIN push_quality_dataset_test_runs run ON run.id = slot.test_run_id
 GROUP BY slot.source_type, slot.side, run.status;

CREATE VIEW push_evaluator_quality_annotation_metrics_v1 AS
SELECT status AS state,
       count(*)::BIGINT AS batch_count,
       COALESCE(sum(selected_size), 0)::BIGINT AS selected_items,
       COALESCE(sum(adjudicated_size), 0)::BIGINT AS adjudicated_items,
       COALESCE(sum(remaining_labels), 0)::BIGINT AS remaining_labels,
       COALESCE(
           max(EXTRACT(EPOCH FROM (clock_timestamp() - updated_at))),
           0
       )::DOUBLE PRECISION AS oldest_state_age_seconds
  FROM push_quality_annotation_batches
 GROUP BY status;

CREATE VIEW push_evaluator_quality_decision_metrics_v1 AS
SELECT verdict,
       decision_subtype,
       count(*)::BIGINT AS decision_count
  FROM push_evaluator_quality_decisions
 GROUP BY verdict, decision_subtype;

CREATE VIEW push_evaluator_quality_alert_candidates_v1 AS
SELECT 'STUCK_COMPARISON'::VARCHAR(80) AS alert_code,
       count(*)::BIGINT AS candidate_count
  FROM push_evaluator_quality_comparisons
 WHERE status IN (
        'REQUESTED', 'VALIDATING', 'RUN_SLOTS_RESERVED',
        'EVIDENCE_RUNS_QUEUED', 'EVIDENCE_RUNNING',
        'OBSERVATIONS_PROJECTING', 'CALCULATING'
    )
   AND updated_at < clock_timestamp() - INTERVAL '15 minutes'
UNION ALL
SELECT 'EXPIRED_SLOT_LEASE', count(*)::BIGINT
  FROM push_evaluator_quality_comparison_run_slots
 WHERE status IN ('RESERVED', 'QUEUED', 'RUNNING')
   AND lease_expires_at IS NOT NULL
   AND lease_expires_at < clock_timestamp()
UNION ALL
SELECT 'READY_WITH_INCOMPLETE_SIDES', count(*)::BIGINT
  FROM push_evaluator_quality_comparisons comparison
 WHERE comparison.status = 'READY'
   AND (
       SELECT count(*)
         FROM push_evaluator_quality_comparison_run_slots slot
        WHERE slot.comparison_id = comparison.id
          AND slot.status = 'COMPLETED'
   ) <> CASE comparison.comparison_type WHEN 'PAIR' THEN 4 ELSE 2 END
UNION ALL
SELECT 'BASELINE_EVENT_WITHOUT_DECISION', count(*)::BIGINT
  FROM push_evaluator_quality_baseline_events
 WHERE event_type IN ('PROMOTED', 'REVOKED')
   AND decision_id IS NULL
UNION ALL
SELECT 'RATE_CARD_UNAVAILABLE', count(*)::BIGINT
  FROM push_evaluator_quality_usage_facts
 WHERE attribution_status IN ('PARTIAL', 'NOT_CONFIGURED', 'UNAVAILABLE')
UNION ALL
SELECT 'TECHNICAL_HARD_BLOCK', count(*)::BIGINT
  FROM push_evaluator_quality_comparisons
 WHERE recommendation = 'TECHNICAL_BLOCKED';

DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_runtime') THEN
        GRANT SELECT ON TABLE
            push_evaluator_quality_comparison_state_metrics_v1,
            push_evaluator_quality_recommendation_metrics_v1,
            push_evaluator_quality_run_duration_metrics_v1,
            push_evaluator_quality_annotation_metrics_v1,
            push_evaluator_quality_decision_metrics_v1,
            push_evaluator_quality_alert_candidates_v1
        TO qa_runtime;
        REVOKE INSERT, UPDATE, DELETE ON TABLE
            push_evaluator_quality_comparison_state_metrics_v1,
            push_evaluator_quality_recommendation_metrics_v1,
            push_evaluator_quality_run_duration_metrics_v1,
            push_evaluator_quality_annotation_metrics_v1,
            push_evaluator_quality_decision_metrics_v1,
            push_evaluator_quality_alert_candidates_v1
        FROM qa_runtime;
    END IF;
END
$$;

COMMENT ON VIEW push_evaluator_quality_comparison_state_metrics_v1 IS
    'Low-cardinality comparison queue depth, age and elapsed-time projection without tenant or evidence identifiers.';
COMMENT ON VIEW push_evaluator_quality_recommendation_metrics_v1 IS
    'System recommendation distribution without push text or oracle labels.';
COMMENT ON VIEW push_evaluator_quality_run_duration_metrics_v1 IS
    'Baseline/candidate evidence-run duration by bounded source, side and status dimensions.';
COMMENT ON VIEW push_evaluator_quality_annotation_metrics_v1 IS
    'Annotation throughput, remaining-label and adjudication-age projection without reviewer identifiers.';
COMMENT ON VIEW push_evaluator_quality_decision_metrics_v1 IS
    'Human decision conversion projection without actor or tenant identifiers.';
COMMENT ON VIEW push_evaluator_quality_alert_candidates_v1 IS
    'Reason-coded evaluator-quality operational alert candidates; rows contain only bounded codes and counts.';
