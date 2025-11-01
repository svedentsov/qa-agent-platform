-- Таблица для хранения версий источников знаний
CREATE TABLE IF NOT EXISTS knowledge_source_versions
(
    id                SERIAL PRIMARY KEY, -- Простой инкрементальный ID для версионирования
    document_id       VARCHAR(1024)            NOT NULL, -- Уникальный ID документа во внешней системе
    source_name       VARCHAR(255)             NOT NULL,
    source_metadata   JSONB, -- Метаданные источника (commit_hash, версия страницы и т.д.)
    ingested_at       TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_ksv_document_id ON knowledge_source_versions (document_id);

-- Модифицируем vector_store для связи с версиями
ALTER TABLE vector_store
ADD COLUMN IF NOT EXISTS version_id INTEGER REFERENCES knowledge_source_versions(id) ON DELETE CASCADE;

CREATE INDEX IF NOT EXISTS idx_vs_version_id ON vector_store (version_id);

-- Создаем представление для доступа только к последним версиям чанков
CREATE OR REPLACE VIEW latest_vector_store AS
SELECT vs.*
FROM vector_store vs
JOIN (
    SELECT
        document_id,
        MAX(id) as max_version_id
    FROM knowledge_source_versions
    GROUP BY document_id
) latest_versions ON vs.version_id = latest_versions.max_version_id;