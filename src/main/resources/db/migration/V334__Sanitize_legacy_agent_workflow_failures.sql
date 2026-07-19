-- Older workflow failures persisted Throwable.getMessage() in both the assistant content and
-- workflow trace. Replace only messages produced by that legacy error prefix; user-authored text
-- and internal async-task diagnostics remain untouched.
WITH legacy_failures AS (
    SELECT id,
           content AS legacy_content,
           CASE
               WHEN runtime_status = 'INCOMPLETE'
                   THEN 'Агентский сценарий приостановлен. Повторите запрос, чтобы продолжить.'
               ELSE 'Не удалось завершить агентский сценарий. Повторите попытку позже.'
           END AS safe_content
    FROM chat_messages
    WHERE role = 'ASSISTANT'
      AND runtime_status IN ('FAILED', 'INCOMPLETE')
      AND (
          content LIKE 'Ошибка агентского сценария:%'
          OR content LIKE 'Agent workflow failed:%'
          OR content LIKE 'Agent workflow error:%'
      )
)
UPDATE chat_messages AS message
SET content = legacy.safe_content,
    workflow_trace = CASE
        WHEN message.workflow_trace IS NULL THEN NULL
        ELSE replace(
                message.workflow_trace::text,
                to_jsonb(legacy.legacy_content)::text,
                to_jsonb(legacy.safe_content)::text
             )::jsonb
    END
FROM legacy_failures AS legacy
WHERE message.id = legacy.id;

