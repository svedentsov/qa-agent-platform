-- Runtime health must be produced by collectors and real runs, not by reference catalog migrations.
-- Keep signal definitions, formulas and UI metadata, but clear values that pretend to be live observations.

UPDATE agentops_raw_signals
SET sample_values = '[]'::jsonb,
    quality_status = 'unknown',
    missing_rate = 0,
    freshness_seconds = NULL,
    volume_7d = NULL,
    volume_24h = NULL,
    volume_7d_avg = NULL,
    duplicate_rate = 0,
    volume_delta_percent = NULL,
    last_seen_at = NULL,
    updated_at = NOW()
WHERE COALESCE(changed_by, 'migration') IN (
    'migration',
    'agentops-signal-metric-mapping',
    'agentops-what-if-profile-seed',
    'agentops-run-inspector-contract'
)
  AND COALESCE(changed_by, '') <> 'source-data-collector';

DELETE FROM agentops_signal_quality_events
WHERE resolved_at IS NULL
  AND (
      (event_type = 'missing_rate_spike' AND payload->>'signalCode' = 'tool_error_count')
      OR (event_type = 'baseline_drift' AND payload->>'signalCode' = 'baseline_diff_score')
      OR (event_type = 'grounding_gap' AND payload->>'signalCode' = 'unsupported_claim_count')
      OR (event_type = 'volume_anomaly' AND payload->>'signalCode' = 'prompt_tokens')
  );
