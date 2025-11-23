-- Таблица для хранения пользовательских версий промптов.
-- Если запись существует, она имеет приоритет над файлом в classpath.

CREATE TABLE IF NOT EXISTS stored_prompts
(
    name        VARCHAR(255) PRIMARY KEY,
    content     TEXT                     NOT NULL,
    updated_at  TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW()
);