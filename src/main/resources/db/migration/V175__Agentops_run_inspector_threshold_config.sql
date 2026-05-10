WITH threshold_seed (code, run_inspector_thresholds) AS (
    VALUES
    ('latency_ms',
     '{
        "runInspector": {
          "warning": 800,
          "critical": 1000,
          "comparison": "gte",
          "unit": "мс",
          "label": "Высокое",
          "reason": "Задержка выше настроенного операционного порога."
        }
      }'::jsonb),
    ('total_tokens',
     '{
        "runInspector": {
          "warning": 900,
          "critical": 1200,
          "comparison": "gte",
          "unit": "токены",
          "label": "Высокое",
          "reason": "Общее использование токенов выше бюджета для этого типа запуска."
        }
      }'::jsonb),
    ('total_cost_usd',
     '{
        "runInspector": {
          "warning": 0.02,
          "critical": 0.05,
          "comparison": "gte",
          "unit": "USD",
          "label": "Высокое",
          "reason": "Стоимость запуска выше настроенного порога внимания."
        }
      }'::jsonb),
    ('tool_calls',
     '{
        "runInspector": {
          "durationWarningMs": 500,
          "durationCriticalMs": 1000,
          "comparison": "gte",
          "unit": "мс",
          "label": "Высокое",
          "durationReason": "Длительность вызова инструмента выше настроенного операционного бюджета."
        }
      }'::jsonb),
    ('structured_output',
     '{
        "runInspector": {
          "expectedValue": true,
          "unexpectedSeverity": "high",
          "unit": "логический",
          "label": "Неожиданно",
          "unexpectedReason": "Структурированный вывод не соответствует ожидаемому значению для схемных метрик."
        }
      }'::jsonb)
)
UPDATE agentops_raw_signals
SET quality_thresholds = COALESCE(agentops_raw_signals.quality_thresholds, '{}'::jsonb)
        || threshold_seed.run_inspector_thresholds,
    changed_by = 'agentops-run-inspector-threshold-config',
    updated_at = NOW()
FROM threshold_seed
WHERE agentops_raw_signals.code = threshold_seed.code;
