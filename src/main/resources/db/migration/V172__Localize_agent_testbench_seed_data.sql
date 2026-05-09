UPDATE agent_testbench_scenario_packages
SET title = 'Пакет тестирования ПО',
    description = 'Набор сценариев для проверки генерации тест-кейсов и QA-артефактов.',
    updated_at = NOW()
WHERE code = 'software-testing-pack';

UPDATE agent_testbench_scenarios
SET title = 'API управления заказами - позитивные кейсы',
    description = 'Генерация позитивных тест-кейсов для API управления заказами.',
    updated_at = NOW()
WHERE code = 'TCG-002'
  AND agent_name = 'test-case-draft-generator';

UPDATE agent_testbench_scenario_versions version
SET input_payload = jsonb_set(version.input_payload, '{feature}', to_jsonb('API управления заказами'::text), true),
    updated_at = NOW()
FROM agent_testbench_scenarios scenario
WHERE scenario.id = version.scenario_id
  AND scenario.code = 'TCG-002'
  AND scenario.agent_name = 'test-case-draft-generator'
  AND version.input_payload ->> 'feature' = 'CRUD API для управления заказами';

UPDATE agent_testbench_runs
SET input_payload = jsonb_set(input_payload, '{feature}', to_jsonb('API управления заказами'::text), true),
    updated_at = NOW()
WHERE input_payload ->> 'feature' = 'CRUD API для управления заказами';

UPDATE agent_testbench_quality_checks
SET title = CASE code
    WHEN 'JSON_SCHEMA' THEN 'Валидность JSON-схемы'
    WHEN 'EXPECTED_BEHAVIOR' THEN 'Соответствие ожидаемому поведению'
    WHEN 'POLICY_COMPLIANCE' THEN 'Соответствие политикам'
    WHEN 'TRACEABILITY' THEN 'Трассируемость'
    WHEN 'LATENCY_SLA' THEN 'Норматив задержки'
    WHEN 'TOKEN_BUDGET' THEN 'Бюджет токенов'
    WHEN 'REPRODUCIBILITY' THEN 'Воспроизводимость'
    WHEN 'RUN_EXECUTION' THEN 'Выполнение прогона'
    ELSE title
END
WHERE code IN (
    'JSON_SCHEMA',
    'EXPECTED_BEHAVIOR',
    'POLICY_COMPLIANCE',
    'TRACEABILITY',
    'LATENCY_SLA',
    'TOKEN_BUDGET',
    'REPRODUCIBILITY',
    'RUN_EXECUTION'
);

UPDATE agent_testbench_artifacts
SET title = CASE artifact_type
    WHEN 'parsed-output' THEN 'Структурированный результат'
    WHEN 'quality-report' THEN 'Отчет проверок качества'
    WHEN 'prompt-snapshot' THEN 'Снимок промпта'
    WHEN 'trace' THEN 'Трассировка выполнения'
    ELSE title
END
WHERE artifact_type IN ('parsed-output', 'quality-report', 'prompt-snapshot', 'trace');

UPDATE agent_testbench_runs
SET error_message = 'Неизвестная ошибка',
    updated_at = NOW()
WHERE error_message = 'Unknown error';
