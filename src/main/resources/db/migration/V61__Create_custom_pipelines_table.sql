-- Таблица для хранения пользовательских пайплайнов
CREATE TABLE IF NOT EXISTS custom_pipelines
(
    id          UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    name        VARCHAR(255)             NOT NULL UNIQUE,
    description TEXT,
    stages      JSONB                    NOT NULL,
    created_by  VARCHAR(255),
    is_template BOOLEAN                  NOT NULL DEFAULT FALSE,
    tags        JSONB,
    created_at  TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at  TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_custom_pipelines_name ON custom_pipelines (name);
CREATE INDEX IF NOT EXISTS idx_custom_pipelines_is_template ON custom_pipelines (is_template);
CREATE INDEX IF NOT EXISTS idx_custom_pipelines_created_by ON custom_pipelines (created_by);
CREATE INDEX IF NOT EXISTS idx_custom_pipelines_created_at ON custom_pipelines (created_at DESC);

-- Комментарии
COMMENT ON TABLE custom_pipelines IS 'Пользовательские пайплайны и шаблоны';
COMMENT ON COLUMN custom_pipelines.stages IS 'JSON массив с конфигурацией этапов';
COMMENT ON COLUMN custom_pipelines.is_template IS 'Является ли шаблоном';
COMMENT ON COLUMN custom_pipelines.tags IS 'JSON массив тегов для категоризации';