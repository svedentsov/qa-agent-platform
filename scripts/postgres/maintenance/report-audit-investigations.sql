\set ON_ERROR_STOP on

BEGIN TRANSACTION READ ONLY;
SET LOCAL statement_timeout = '30s';
SET LOCAL lock_timeout = '2s';

WITH parameters AS (
    SELECT :'from_utc'::TIMESTAMPTZ AS from_utc, :'to_utc'::TIMESTAMPTZ AS to_utc
), bounded AS MATERIALIZED (
    SELECT event_type, category, outcome, actor_type, actor_id,
           initiator_type, initiator_id, target_type, target_id,
           correlation_id, run_id, source_system
      FROM audit_events event
      CROSS JOIN parameters
     WHERE event.recorded_at >= parameters.from_utc
       AND event.recorded_at < parameters.to_utc
), iam AS (
    SELECT
        count(*) AS event_count,
        count(*) FILTER (WHERE actor_id IS NULL OR actor_id = '') AS missing_actor,
        count(*) FILTER (WHERE target_id IS NULL OR target_id = '') AS missing_target,
        count(*) FILTER (WHERE correlation_id IS NULL OR correlation_id = '') AS missing_correlation,
        count(*) FILTER (WHERE outcome IN ('UNKNOWN', 'PARTIAL')) AS ambiguous_outcome
      FROM bounded
     WHERE event_type LIKE 'access.%' OR event_type LIKE 'auth.%'
), agent AS (
    SELECT
        count(*) AS event_count,
        count(*) FILTER (WHERE actor_type IS DISTINCT FROM 'AGENT') AS non_agent_executor,
        count(*) FILTER (
            WHERE initiator_type IS NULL OR initiator_id IS NULL OR initiator_id = ''
        ) AS missing_initiator,
        count(*) FILTER (WHERE target_id IS NULL OR target_id = '') AS missing_target,
        count(*) FILTER (WHERE correlation_id IS NULL OR correlation_id = '') AS missing_correlation,
        count(*) FILTER (WHERE run_id IS NULL) AS missing_run,
        count(*) FILTER (WHERE outcome IN ('UNKNOWN', 'PARTIAL')) AS ambiguous_terminal
      FROM bounded
     WHERE event_type LIKE 'agent.%'
), system_events AS (
    SELECT
        count(*) AS event_count,
        count(*) FILTER (
            WHERE actor_type IS NULL OR actor_type NOT IN ('HUMAN', 'SYSTEM', 'SERVICE', 'INTEGRATION')
        )
            AS unexpected_actor,
        count(*) FILTER (WHERE correlation_id IS NULL OR correlation_id = '') AS missing_correlation,
        count(*) FILTER (WHERE outcome IN ('UNKNOWN', 'PARTIAL')) AS ambiguous_outcome,
        count(DISTINCT source_system) AS source_count
      FROM bounded
     WHERE event_type LIKE 'system.%' OR event_type LIKE 'integration.%'
)
SELECT jsonb_pretty(jsonb_build_object(
    'evidenceType', 'AUDIT_SCRIPTED_INVESTIGATION_RAW_PROBE',
    'generatedAt', clock_timestamp(),
    'from', parameters.from_utc,
    'to', parameters.to_utc,
    'iam', to_jsonb(iam),
    'agent', to_jsonb(agent),
    'system', to_jsonb(system_events),
    'containsIdentifiers', FALSE
))
  FROM parameters
 CROSS JOIN iam
 CROSS JOIN agent
 CROSS JOIN system_events;

COMMIT;
