ALTER TABLE IF EXISTS agentops_model_validation_runs
    ALTER COLUMN created_by DROP DEFAULT;

ALTER TABLE IF EXISTS agentops_audit_events
    ALTER COLUMN actor DROP DEFAULT;

ALTER TABLE IF EXISTS agentops_what_if_scenarios
    ALTER COLUMN created_by DROP DEFAULT;

UPDATE agentops_evaluation_models
SET created_by = 'agentops-seed'
WHERE created_by = 'system';

UPDATE agentops_evaluation_model_versions
SET created_by = 'agentops-seed'
WHERE created_by = 'system';

UPDATE agentops_metric_definitions
SET changed_by = 'agentops-seed'
WHERE changed_by = 'system';

UPDATE agentops_model_validation_runs
SET created_by = 'legacy-unattributed'
WHERE created_by = 'system';

UPDATE agentops_audit_events
SET actor = 'legacy-unattributed'
WHERE actor = 'system';

UPDATE agentops_what_if_scenarios
SET created_by = 'legacy-unattributed'
WHERE created_by = 'system';
