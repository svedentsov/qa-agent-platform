-- A provider exception could previously be embedded in the rationale of a CONTROLLED_STOP and
-- then persisted as the assistant answer. Redact only that generated provider-failure signature;
-- user messages and internal async-task diagnostics remain available to operators.
WITH constants AS (
    SELECT 'Агентский режим активен, но среда выполнения не смогла выбрать безопасный инструментальный сценарий для этого хода: '::text AS prefix,
           ' Выберите конкретного агента, добавьте проектный контекст или задайте прямой вопрос в чат.'::text AS suffix
),
legacy_provider_failures AS (
    SELECT id,
           content AS legacy_content,
           split_part(
                   substring(content FROM char_length(constants.prefix) + 1),
                   constants.suffix,
                   1
           ) AS legacy_rationale,
           'Не удалось получить ответ от модели. Повторите попытку позже.' AS safe_content,
           'Провайдер планировщика модели завершился ошибкой; действие не выполнялось.' AS safe_rationale
    FROM chat_messages
    CROSS JOIN constants
    WHERE role = 'ASSISTANT'
      AND (runtime_status IS NULL OR runtime_status IN ('CONTROLLED_STOP', 'PROVIDER_ERROR'))
      AND content LIKE constants.prefix || '%'
      AND content LIKE '%Планировщик модели не вернул безопасное действие:%'
)
UPDATE chat_messages AS message
SET content = legacy.safe_content,
    runtime_status = 'PROVIDER_ERROR',
    workflow_trace = CASE
        WHEN message.workflow_trace IS NULL THEN NULL
        ELSE replace(
                replace(
                    message.workflow_trace::text,
                    to_jsonb(legacy.legacy_content)::text,
                    to_jsonb(legacy.safe_content)::text
                ),
                to_jsonb(legacy.legacy_rationale)::text,
                to_jsonb(legacy.safe_rationale)::text
             )::jsonb
    END
FROM legacy_provider_failures AS legacy
WHERE message.id = legacy.id;
