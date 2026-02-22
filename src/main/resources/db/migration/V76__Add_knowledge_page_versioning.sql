-- V76__Add_knowledge_page_versioning.sql
-- Добавление поддержки версионирования для документов Knowledge Base

-- Добавляем поля для версионирования
ALTER TABLE knowledge_pages ADD COLUMN IF NOT EXISTS version INTEGER DEFAULT 1;
ALTER TABLE knowledge_pages ADD COLUMN IF NOT EXISTS previous_version_id UUID;
ALTER TABLE knowledge_pages ADD COLUMN IF NOT EXISTS collection_id UUID REFERENCES knowledge_collections(id) ON DELETE SET NULL;
ALTER TABLE knowledge_pages ADD COLUMN IF NOT EXISTS change_description TEXT;

-- Индекс для поиска по коллекции
CREATE INDEX IF NOT EXISTS idx_knowledge_pages_collection ON knowledge_pages(collection_id);

-- Индекс для поиска предыдущей версии
CREATE INDEX IF NOT EXISTS idx_knowledge_pages_previous_version ON knowledge_pages(previous_version_id);

-- Добавляем поле для подсчёта покрытия
COMMENT ON COLUMN knowledge_pages.version IS 'Номер версии документа';
COMMENT ON COLUMN knowledge_pages.previous_version_id IS 'ID предыдущей версии документа';
COMMENT ON COLUMN knowledge_pages.change_description IS 'Описание изменений в версии';

-- Таблица для аналитики покрытия
CREATE TABLE IF NOT EXISTS knowledge_coverage_analytics (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    knowledge_page_id UUID REFERENCES knowledge_pages(id) ON DELETE CASCADE UNIQUE,
    collection_id UUID REFERENCES knowledge_collections(id) ON DELETE SET NULL,
    total_sections INTEGER DEFAULT 0,
    covered_sections INTEGER DEFAULT 0,
    coverage_percentage FLOAT DEFAULT 0.0,
    total_test_cases INTEGER DEFAULT 0,
    manual_test_cases INTEGER DEFAULT 0,
    ai_generated_test_cases INTEGER DEFAULT 0,
    risk_score FLOAT DEFAULT 0.0,
    last_analyzed_at TIMESTAMP DEFAULT NOW(),
    created_at TIMESTAMP DEFAULT NOW(),
    updated_at TIMESTAMP DEFAULT NOW()
);

CREATE INDEX idx_kca_knowledge_page ON knowledge_coverage_analytics(knowledge_page_id);
CREATE INDEX idx_kca_collection ON knowledge_coverage_analytics(collection_id);
CREATE INDEX idx_kca_coverage ON knowledge_coverage_analytics(coverage_percentage);
CREATE INDEX idx_kca_risk ON knowledge_coverage_analytics(risk_score);

-- Таблица для истории версий
CREATE TABLE IF NOT EXISTS knowledge_page_versions (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    page_id UUID REFERENCES knowledge_pages(id) ON DELETE CASCADE,
    version INTEGER NOT NULL,
    title VARCHAR(255),
    content TEXT,
    change_description TEXT,
    created_at TIMESTAMP DEFAULT NOW(),
    created_by VARCHAR(255),
    CONSTRAINT uk_page_version UNIQUE (page_id, version)
);

CREATE INDEX idx_kpv_page ON knowledge_page_versions(page_id);
CREATE INDEX idx_kpv_version ON knowledge_page_versions(version);

COMMENT ON TABLE knowledge_coverage_analytics IS 'Аналитика покрытия документов тестами';
COMMENT ON TABLE knowledge_page_versions IS 'История версий документов Knowledge Base';