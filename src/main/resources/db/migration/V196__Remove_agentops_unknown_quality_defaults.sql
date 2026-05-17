ALTER TABLE IF EXISTS agentops_run_signal_values
    ALTER COLUMN quality_status DROP DEFAULT,
    ALTER COLUMN quality_status DROP NOT NULL;

UPDATE agentops_run_signal_values
SET quality_status = NULL
WHERE LOWER(TRIM(quality_status)) = 'unknown';

ALTER TABLE IF EXISTS agentops_raw_signals
    ALTER COLUMN quality_status DROP DEFAULT,
    ALTER COLUMN quality_status DROP NOT NULL;

UPDATE agentops_raw_signals
SET quality_status = NULL
WHERE LOWER(TRIM(quality_status)) = 'unknown';
