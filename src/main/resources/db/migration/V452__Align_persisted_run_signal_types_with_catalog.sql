-- The signal registry is the authoritative source for raw/derived classification.
-- Older scorecards persisted total_tokens and token_usage as raw because the
-- run-inspector fallback hard-coded their type. Preserve one value per run/code:
-- remove only the redundant raw copy, then reclassify historical single copies.
DELETE FROM agentops_run_signal_values raw_value
USING agentops_raw_signals catalog
WHERE lower(catalog.code) = lower(raw_value.signal_code)
  AND lower(catalog.signal_type) = 'derived'
  AND lower(raw_value.signal_type) = 'raw'
  AND EXISTS (
      SELECT 1
      FROM agentops_run_signal_values derived_value
      WHERE derived_value.run_id = raw_value.run_id
        AND lower(derived_value.signal_code) = lower(raw_value.signal_code)
        AND lower(derived_value.signal_type) = 'derived'
  );

UPDATE agentops_run_signal_values value
SET signal_type = catalog.signal_type
FROM agentops_raw_signals catalog
WHERE lower(catalog.code) = lower(value.signal_code)
  AND lower(catalog.signal_type) = 'derived'
  AND lower(value.signal_type) = 'raw';
