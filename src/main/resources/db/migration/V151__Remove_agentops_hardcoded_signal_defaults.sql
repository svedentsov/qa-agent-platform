-- Runtime signal health must be calculated by collectors, not seeded demo values.

ALTER TABLE agentops_raw_signals
    ALTER COLUMN quality_status SET DEFAULT 'unknown';

UPDATE agentops_raw_signals
SET sample_values = '[]'::jsonb,
    quality_status = 'unknown',
    missing_rate = 0,
    freshness_seconds = NULL,
    volume_7d = NULL,
    volume_24h = NULL,
    volume_7d_avg = NULL,
    volume_delta_percent = NULL,
    last_seen_at = NULL,
    updated_at = NOW()
WHERE COALESCE(changed_by, 'migration') = 'migration'
   OR sample_values::text ILIKE '%run_01%'
   OR sample_values::text ILIKE '%eval_01%'
   OR sample_values::text ILIKE '%review_01%'
   OR sample_values::text ILIKE '%pipeline_sample%'
   OR sample_values::text ILIKE '%run_sample%';

DELETE FROM agentops_signal_quality_events
WHERE resolved_at IS NULL
  AND (
      payload::text ILIKE '%run_01%'
      OR payload::text ILIKE '%eval_01%'
      OR payload::text ILIKE '%pipeline_sample%'
      OR payload::text ILIKE '%run_sample%'
      OR payload->>'signalCode' IN ('tool_error_count', 'baseline_diff_score', 'unsupported_claim_count', 'prompt_tokens')
  );
