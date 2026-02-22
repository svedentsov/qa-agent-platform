-- V55__Add_integration_collection_link.sql
-- Интеграция управления источниками с внешними интеграциями и базой знаний

-- 1. Добавляем связь интеграций с коллекциями (целевая коллекция для данных интеграции)
ALTER TABLE integrations
    ADD COLUMN IF NOT EXISTS target_collection_id UUID REFERENCES knowledge_collections (id) ON DELETE SET NULL;

CREATE INDEX IF NOT EXISTS idx_integrations_target_collection ON integrations (target_collection_id);

-- 2. Таблица для связи интеграционных источников с коллекциями
CREATE TABLE IF NOT EXISTS knowledge_integration_collections
(
    id                UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    integration_id    UUID                     NOT NULL REFERENCES integrations (id) ON DELETE CASCADE,
    collection_id     UUID                     NOT NULL REFERENCES knowledge_collections (id) ON DELETE CASCADE,
    source_identifier VARCHAR(500),            -- Идентификатор источника (например, "CONFLUENCE:SPACE:PAGE-ID")
    external_url      VARCHAR(1024),           -- URL к внешнему ресурсу
    sync_status       VARCHAR(50)  NOT NULL DEFAULT 'PENDING', -- PENDING, SYNCING, SYNCED, FAILED
    last_synced_at    TIMESTAMP WITH TIME ZONE,
    last_error        TEXT,
    created_at        TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW(),
    updated_at        TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW(),

    -- Уникальность: одна интеграция + источник = одна запись в коллекции
    UNIQUE (integration_id, source_identifier)
);

CREATE INDEX IF NOT EXISTS idx_knowledge_integration_collections_integration ON knowledge_integration_collections (integration_id);
CREATE INDEX IF NOT EXISTS idx_knowledge_integration_collections_collection ON knowledge_integration_collections (collection_id);
CREATE INDEX IF NOT EXISTS idx_knowledge_integration_collections_status ON knowledge_integration_collections (sync_status);

-- 3. Добавляем ссылку на интеграцию в document_jobs для отслеживания источника
ALTER TABLE document_jobs
    ADD COLUMN IF NOT EXISTS integration_id UUID REFERENCES integrations (id) ON DELETE SET NULL;

CREATE INDEX IF NOT EXISTS idx_document_jobs_integration ON document_jobs (integration_id);

-- 4. Добавляем тип источника в document_jobs
ALTER TABLE document_jobs
    ADD COLUMN IF NOT EXISTS source_type VARCHAR(50) DEFAULT 'MANUAL'; -- MANUAL, INTEGRATION, UPLOAD, API

CREATE INDEX IF NOT EXISTS idx_document_jobs_source_type ON document_jobs (source_type);

-- 5. Таблица для хранения состояния синхронизации интеграций
CREATE TABLE IF NOT EXISTS integration_sync_states
(
    id              UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    integration_id  UUID                     NOT NULL REFERENCES integrations (id) ON DELETE CASCADE,
    entity_type     VARCHAR(50)  NOT NULL,   -- PAGE, ISSUE, DOCUMENT и т.д.
    entity_id       VARCHAR(255) NOT NULL,   -- ID сущности во внешней системе
    entity_hash     VARCHAR(64),             -- Хеш контента для отслеживания изменений
    local_page_id   UUID REFERENCES knowledge_pages (id) ON DELETE SET NULL,
    last_synced_at  TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW(),
    sync_action     VARCHAR(50)  NOT NULL DEFAULT 'CREATE', -- CREATE, UPDATE, DELETE, NOOP
    created_at      TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW(),
    updated_at      TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW(),

    UNIQUE (integration_id, entity_type, entity_id)
);

CREATE INDEX IF NOT EXISTS idx_integration_sync_states_integration ON integration_sync_states (integration_id);
CREATE INDEX IF NOT EXISTS idx_integration_sync_states_local_page ON integration_sync_states (local_page_id);
CREATE INDEX IF NOT EXISTS idx_integration_sync_states_synced_at ON integration_sync_states (last_synced_at);

-- 6. Комментарии для документации
COMMENT ON TABLE knowledge_integration_collections IS 'Связь интеграционных источников с коллекциями базы знаний';
COMMENT ON COLUMN knowledge_integration_collections.source_identifier IS 'Уникальный идентификатор источника в формате ТИП:ПРОСТРАНСТВО:ID';
COMMENT ON COLUMN knowledge_integration_collections.sync_status IS 'Статус синхронизации: PENDING, SYNCING, SYNCED, FAILED';

COMMENT ON TABLE integration_sync_states IS 'Состояние синхронизации сущностей из внешних интеграций';
COMMENT ON COLUMN integration_sync_states.entity_hash IS 'SHA-256 хеш контента для определения изменений';
