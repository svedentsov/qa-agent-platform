UPDATE agentops_evaluation_models
SET
    name = 'Прод · Поддержка клиентов',
    description = 'Продуктовая модель оценки поддержки клиентов для анализа влияния сигналов на итоговый балл.',
    updated_at = NOW()
WHERE id = '91000000-0000-0000-0000-000000000001'
   OR name = 'Prod · Customer Support';
