-- Таблица для хранения шаблонов запуска пайплайнов (пресетов аргументов)
CREATE TABLE IF NOT EXISTS pipeline_run_templates
(
    id            UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    pipeline_name VARCHAR(255)             NOT NULL,
    template_name VARCHAR(255)             NOT NULL,
    description   TEXT,
    arguments     JSONB                    NOT NULL,
    created_by    VARCHAR(255),
    is_default    BOOLEAN                  NOT NULL DEFAULT FALSE,
    created_at    TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at    TIMESTAMP WITH TIME ZONE NOT NULL,
    UNIQUE (pipeline_name, template_name)
);

CREATE INDEX IF NOT EXISTS idx_prt_pipeline_name ON pipeline_run_templates (pipeline_name);
CREATE INDEX IF NOT EXISTS idx_prt_is_default ON pipeline_run_templates (is_default);
CREATE INDEX IF NOT EXISTS idx_prt_created_at ON pipeline_run_templates (created_at DESC);

-- Комментарии
COMMENT ON TABLE pipeline_run_templates IS 'Шаблоны запуска пайплайнов с пресетами аргументов';
COMMENT ON COLUMN pipeline_run_templates.pipeline_name IS 'Имя пайплайна';
COMMENT ON COLUMN pipeline_run_templates.template_name IS 'Имя шаблона';
COMMENT ON COLUMN pipeline_run_templates.arguments IS 'JSON с аргументами запуска';
COMMENT ON COLUMN pipeline_run_templates.is_default IS 'Является ли шаблоном по умолчанию';