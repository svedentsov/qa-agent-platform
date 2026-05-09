-- Source-health records must not pretend that missing environment data is production.
-- The service now writes "unknown" unless an explicit environment is provided by the caller/configuration.

ALTER TABLE agentops_source_health_snapshots
    ALTER COLUMN environment SET DEFAULT 'unknown';

ALTER TABLE agentops_signal_quality_events
    ALTER COLUMN environment SET DEFAULT 'unknown';

UPDATE agentops_source_health_snapshots
SET environment = 'unknown'
WHERE environment = 'prod';

UPDATE agentops_signal_quality_events
SET environment = 'unknown'
WHERE environment = 'prod';
