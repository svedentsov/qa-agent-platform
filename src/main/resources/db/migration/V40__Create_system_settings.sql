-- Таблица для хранения динамических переопределений конфигурации
CREATE TABLE IF NOT EXISTS system_settings
(
    setting_key   VARCHAR(255) PRIMARY KEY, -- Например: 'app.rag.retrieval.hybrid.vector-search.top-k'
    setting_value TEXT NOT NULL,            -- Значение в виде строки
    description   TEXT,
    updated_at    TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW()
);

-- Индекс для быстрого поиска
CREATE INDEX IF NOT EXISTS idx_system_settings_key ON system_settings (setting_key);
