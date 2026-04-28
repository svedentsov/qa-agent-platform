-- Убираем демонстрационные значения сигналов: UI и API должны показывать только фактические наблюдения из истории запусков.
UPDATE agentops_raw_signals
SET sample_values = '[]'::jsonb,
    updated_at = NOW()
WHERE sample_values IS NOT NULL
  AND sample_values <> '[]'::jsonb;
