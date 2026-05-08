-- AgentOps recommendations should be created by users or external workflows.
-- Remove previously persisted generic auto-guidance created by dashboard fallback logic.

WITH auto_recommendations AS (
    SELECT id
    FROM agentops_recommendations
    WHERE expected_impact ? 'autoCode'
       OR expected_impact ->> 'source' IN ('agent_metrics_dashboard', 'trends_drift_dashboard')
)
DELETE FROM agentops_audit_events audit
USING auto_recommendations auto
WHERE audit.entity_type = 'recommendation'
  AND audit.entity_id = auto.id;

DELETE FROM agentops_recommendations
WHERE expected_impact ? 'autoCode'
   OR expected_impact ->> 'source' IN ('agent_metrics_dashboard', 'trends_drift_dashboard');
