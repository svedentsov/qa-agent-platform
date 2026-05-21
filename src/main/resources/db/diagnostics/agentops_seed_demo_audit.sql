-- Диагностический SQL для проверки живой БД после удаления AgentOps-заглушек.
-- Запросы ничего не меняют: они показывают возможные старые demo/seed/default записи,
-- которые могли сохраниться в конкретном окружении до миграций V187, V193, V196, V200.

SELECT 'agentops_ab_experiments' AS source, id::text AS id, code, created_by, updated_at
FROM agentops_ab_experiments
WHERE code ILIKE '%demo%'
   OR code = 'knowledge-search-prompt-ab'
   OR COALESCE(created_by, '') ILIKE '%seed%'
   OR COALESCE(updated_by, '') ILIKE '%seed%';

SELECT 'agentops_escalation_chains' AS source, id::text AS id, code, created_by, updated_at
FROM agentops_escalation_chains
WHERE code = 'default-evaluation-guardrails'
   OR COALESCE(primary_channel, '') ILIKE '%demo%'
   OR COALESCE(created_by, '') = 'system';

SELECT 'agentops_run_signal_values' AS source, id::text AS id, signal_code AS code, quality_status AS marker, observed_at AS updated_at
FROM agentops_run_signal_values
WHERE LOWER(TRIM(COALESCE(quality_status, ''))) = 'unknown';

SELECT 'agentops_raw_signals' AS source, id::text AS id, code, quality_status AS marker, updated_at
FROM agentops_raw_signals
WHERE LOWER(TRIM(COALESCE(quality_status, ''))) = 'unknown'
   OR COALESCE(formula_config::text, '') = '{}';

SELECT 'agentops_metric_definitions.examples' AS source, id::text AS id, code, changed_by, updated_at
FROM agentops_metric_definitions
WHERE COALESCE(examples, '[]'::jsonb) <> '[]'::jsonb
  AND (
      COALESCE(changed_by, '') ILIKE '%seed%'
      OR examples::text ILIKE '%Sample evaluation request for%'
      OR examples::text ILIKE '%expectedSignal%'
      OR examples::text ILIKE '%Оценить диалог поддержки по метрике%'
  );
