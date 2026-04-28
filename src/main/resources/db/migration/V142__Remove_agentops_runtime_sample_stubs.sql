-- После расширения реестра сигналов все примеры должны строиться сборщиком из фактических запусков,
-- а не храниться как демонстрационные run_sample/pipeline_sample значения из seed-миграций.
UPDATE agentops_raw_signals
SET sample_values = '[]'::jsonb,
    updated_at = NOW()
WHERE sample_values IS NOT NULL
  AND sample_values <> '[]'::jsonb;

