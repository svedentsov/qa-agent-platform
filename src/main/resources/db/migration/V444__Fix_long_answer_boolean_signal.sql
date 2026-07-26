UPDATE agentops_raw_signals
SET formula_config = '{
        "operator": "threshold_flag",
        "input": "response_length",
        "condition": "gt",
        "threshold": 2000
    }'::jsonb,
    description = 'Флаг ответа длиннее 2000 символов.',
    changed_by = 'long-answer-boolean-contract',
    updated_at = NOW()
WHERE code = 'long_answer';
