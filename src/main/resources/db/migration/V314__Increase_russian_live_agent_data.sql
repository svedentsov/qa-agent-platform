-- Makes the live agent demo dataset more Russian-first without rewriting the already-applied V313 migration.

UPDATE agent_experience_records
SET title = CASE title
        WHEN 'E2E low confidence memory should be omitted'
            THEN 'Запись с низкой уверенностью не должна попадать в поиск'
        WHEN 'E2E stale memory unavailable record'
            THEN 'Устаревшая запись памяти недоступна для обычного поиска'
        WHEN 'Success pattern from trajectory 03700000'
            THEN 'Успешный паттерн из траектории 03700000'
        ELSE title
    END,
    summary = CASE summary
        WHEN 'Low confidence memory should not be returned by active retrieval.'
            THEN 'Запись с низкой уверенностью не должна возвращаться активным поиском.'
        WHEN 'Stale record should be visible as stale and unavailable for normal retrieval.'
            THEN 'Устаревшая запись должна быть видна как устаревшая и не участвовать в обычном поиске.'
        WHEN 'Runtime trajectory completed with reusable execution evidence.'
            THEN 'Runtime-траектория завершилась с переиспользуемыми доказательствами выполнения.'
        ELSE summary
    END,
    updated_at = NOW() - INTERVAL '2 minutes'
WHERE title IN (
        'E2E low confidence memory should be omitted',
        'E2E stale memory unavailable record',
        'Success pattern from trajectory 03700000'
    )
   OR summary IN (
        'Low confidence memory should not be returned by active retrieval.',
        'Stale record should be visible as stale and unavailable for normal retrieval.',
        'Runtime trajectory completed with reusable execution evidence.'
    );

UPDATE agent_experience_records
SET updated_at = NOW()
WHERE id = '31300000-0000-4000-8000-000000000005';

UPDATE agent_skill_candidates
SET title = CASE
        WHEN title = 'Security review skill from agent runtime final answer'
            THEN 'Скил ревью безопасности из финального ответа агента'
        WHEN title LIKE 'Обновить устаревший скил: Security review skill from agent runtime final answer'
            THEN 'Обновить устаревший скил: ревью безопасности из финального ответа агента'
        ELSE title
    END,
    summary = regexp_replace(
        summary,
        'Candidate extracted from a redacted AGENT trajectory with status COMPLETED and ([0-9]+) trace events\. It captures reusable procedure signals for the security-review domain\. Key events: ',
        'Кандидат извлечен из очищенной AGENT-траектории со статусом COMPLETED; событий трассы: \1. Он сохраняет переиспользуемые процедурные сигналы для домена проверки безопасности. Ключевые события: '
    ),
    updated_at = NOW()
WHERE title = 'Security review skill from agent runtime final answer'
   OR title LIKE 'Обновить устаревший скил: Security review skill from agent runtime final answer'
   OR summary LIKE 'Candidate extracted from a redacted AGENT trajectory with status COMPLETED%';

UPDATE agent_skill_proposals
SET title = CASE
        WHEN title = 'Security review skill from agent runtime final answer'
            THEN 'Скил ревью безопасности из финального ответа агента'
        WHEN title LIKE 'Обновить устаревший скил: Security review skill from agent runtime final answer'
            THEN 'Обновить устаревший скил: ревью безопасности из финального ответа агента'
        ELSE title
    END,
    summary = regexp_replace(
        summary,
        'Candidate extracted from a redacted AGENT trajectory with status COMPLETED and ([0-9]+) trace events\. It captures reusable procedure signals for the security-review domain\. Key events: ',
        'Кандидат извлечен из очищенной AGENT-траектории со статусом COMPLETED; событий трассы: \1. Он сохраняет переиспользуемые процедурные сигналы для домена проверки безопасности. Ключевые события: '
    ),
    updated_at = NOW()
WHERE title = 'Security review skill from agent runtime final answer'
   OR title LIKE 'Обновить устаревший скил: Security review skill from agent runtime final answer'
   OR summary LIKE 'Candidate extracted from a redacted AGENT trajectory with status COMPLETED%';

UPDATE agent_learning_candidates
SET summary = CASE summary
        WHEN 'E2E черновик обучения без оценки'
            THEN 'Черновик обучения без оценки'
        WHEN 'E2E двойная оценка кандидата'
            THEN 'Проверка защиты от двойной оценки кандидата'
        ELSE summary
    END,
    rationale = CASE rationale
        WHEN 'Черновик нужен для честной проверки запрета Promote до оценки.'
            THEN 'Черновик нужен для честной проверки запрета продвижения до оценки.'
        WHEN 'Кандидат нужен для проверки, что Evaluate не создаёт два конфликтующих запуска.'
            THEN 'Кандидат нужен для проверки, что оценка не создает два конфликтующих запуска.'
        ELSE rationale
    END,
    updated_at = NOW()
WHERE summary IN ('E2E черновик обучения без оценки', 'E2E двойная оценка кандидата')
   OR rationale IN (
        'Черновик нужен для честной проверки запрета Promote до оценки.',
        'Кандидат нужен для проверки, что Evaluate не создаёт два конфликтующих запуска.'
    );

UPDATE agent_diagnoses
SET explanation = replace(
        replace(
            replace(
                replace(
                    replace(
                        replace(explanation,
                            'trajectory signal(s)', 'сигналах траекторий'),
                        'Runtime health signal TASK_FAILURE appears', 'Сигнал здоровья runtime TASK_FAILURE встречается'),
                    'Runtime health signal TOKEN_BLOAT appears', 'Сигнал здоровья runtime TOKEN_BLOAT встречается'),
                'Tool failure or planner repair markers appear in', 'Маркеры сбоя инструмента или ремонта планировщика встречаются в'),
            'Repeated tool/runtime event pattern appears in', 'Повторяющийся паттерн событий tool/runtime встречается в'),
        'signal(s)', 'сигналах'),
    updated_at = NOW()
WHERE explanation LIKE '%trajectory signal(s)%'
   OR explanation LIKE '%Runtime health signal%'
   OR explanation LIKE '%Tool failure or planner repair markers%'
   OR explanation LIKE '%Repeated tool/runtime event pattern%';

UPDATE agent_runtime_task_boards
SET name = CASE
        WHEN name = 'Learning Journey follow-up'
            THEN 'Доска последующих действий обучения'
        WHEN name LIKE 'Agent UI E2E доска %'
            THEN regexp_replace(name, '^Agent UI E2E доска ', 'E2E-доска Agent UI ')
        WHEN name LIKE 'Final broad board %'
            THEN regexp_replace(name, '^Final broad board ', 'Финальная широкая проверка доски ')
        WHEN name LIKE 'Agent result re-entry E2E-056 retest %'
            THEN regexp_replace(name, '^Agent result re-entry E2E-056 retest ', 'Повторный вход результата агента E2E-056, ретест ')
        WHEN name LIKE 'Agent result re-entry E2E-056 %'
            THEN regexp_replace(name, '^Agent result re-entry E2E-056 ', 'Повторный вход результата агента E2E-056 ')
        WHEN name LIKE 'Agent scoped denial %'
            THEN regexp_replace(name, '^Agent scoped denial ', 'Отказ по области агента ')
        WHEN name LIKE 'Agent live auto-block %'
            THEN regexp_replace(name, '^Agent live auto-block ', 'Живая проверка автоблокировки агента ')
        WHEN name LIKE 'Agent live taskboardlive%'
            THEN regexp_replace(name, '^Agent live taskboard', 'Живая доска задач агента ')
        ELSE name
    END,
    updated_at = NOW()
WHERE name IN ('Learning Journey follow-up')
   OR name LIKE 'Agent UI E2E доска %'
   OR name LIKE 'Final broad board %'
   OR name LIKE 'Agent result re-entry E2E-056%'
   OR name LIKE 'Agent scoped denial %'
   OR name LIKE 'Agent live auto-block %'
   OR name LIKE 'Agent live taskboardlive%';

UPDATE agent_runtime_task_boards
SET created_at = NOW(),
    updated_at = NOW()
WHERE id = '31300000-0000-4000-8000-000000000011';

UPDATE agent_runtime_tasks
SET created_at = NOW(),
    updated_at = NOW()
WHERE id = '31300000-0000-4000-8000-000000000012';
