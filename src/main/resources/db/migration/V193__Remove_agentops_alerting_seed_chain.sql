-- Alerting routes must be configured by users or integrations, not by a fixed demo channel.
ALTER TABLE agentops_escalation_chains
    ALTER COLUMN primary_channel DROP DEFAULT,
    ALTER COLUMN primary_channel DROP NOT NULL;

DELETE FROM agentops_escalation_chains
WHERE id = '97000000-0000-0000-0000-000000000001'::uuid
  AND code = 'default-evaluation-guardrails'
  AND created_by = 'system'
  AND updated_by = 'system';
