-- AgentOps runtime views must be backed by persisted runs, scorecards, signals and audit events.
-- This migration removes remaining seed-only artifacts while keeping reference catalogs intact.

DELETE FROM agentops_signal_contract_validation_results result
USING agentops_signal_contract_validation_runs run
WHERE result.run_id = run.id
  AND run.created_by = 'agentops-signal-contract-seed';

DELETE FROM agentops_signal_contract_validation_runs
WHERE created_by = 'agentops-signal-contract-seed';

UPDATE agentops_metric_definitions
SET examples = '[]'::jsonb,
    updated_at = NOW()
WHERE COALESCE(examples, '[]'::jsonb) <> '[]'::jsonb
  AND (
      COALESCE(changed_by, '') ILIKE '%seed%'
      OR examples::text ILIKE '%Sample evaluation request for%'
      OR examples::text ILIKE '%expectedSignal%'
  );

UPDATE agentops_raw_signals
SET sample_values = '[]'::jsonb,
    updated_at = NOW()
WHERE COALESCE(sample_values, '[]'::jsonb) <> '[]'::jsonb
  AND COALESCE(changed_by, '') ILIKE '%seed%';

UPDATE agentops_run_signal_values
SET quality_status = NULL
WHERE LOWER(TRIM(COALESCE(quality_status, ''))) = 'unknown';
