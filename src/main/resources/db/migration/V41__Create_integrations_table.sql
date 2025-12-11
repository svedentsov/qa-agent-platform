CREATE TABLE IF NOT EXISTS integrations
(
    id                 UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    name               VARCHAR(255) NOT NULL,
    type               VARCHAR(50)  NOT NULL, -- JIRA, GITHUB, CONFLUENCE, etc.
    base_url           VARCHAR(1024),
    description        TEXT,

    -- Аутентификация
    auth_method        VARCHAR(50)  NOT NULL, -- BASIC, API_KEY, OAUTH2, NONE
    username           VARCHAR(255),
    encrypted_token    TEXT,                  -- Зашифрованный пароль/токен

    -- Синхронизация и настройки
    sync_frequency     VARCHAR(50),
    max_artifacts      INTEGER,
    sync_start_date    DATE,

    -- Метаданные
    is_active          BOOLEAN      NOT NULL DEFAULT TRUE,
    access_roles       VARCHAR(255),          -- Comma separated roles
    custom_params      JSONB,                 -- Специфичные настройки

    created_at         TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW(),
    updated_at         TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_integrations_type ON integrations (type);