-- V75__Extend_knowledge_traceability_for_testcases.sql
-- Расширение системы прослеживаемости для связи документов базы знаний с тест-кейсами

-- Таблица связей между документами знаний и тест-кейсами
CREATE TABLE IF NOT EXISTS knowledge_test_relations (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    knowledge_page_id UUID REFERENCES knowledge_pages(id) ON DELETE CASCADE,
    test_case_id UUID REFERENCES test_cases(id) ON DELETE CASCADE,
    relation_type VARCHAR(50) NOT NULL DEFAULT 'covers',
    confidence_score FLOAT DEFAULT 1.0,
    created_by_ai BOOLEAN DEFAULT FALSE,
    metadata JSONB,
    created_at TIMESTAMP DEFAULT NOW(),
    updated_at TIMESTAMP DEFAULT NOW(),
    CONSTRAINT uk_knowledge_test UNIQUE (knowledge_page_id, test_case_id, relation_type)
);

-- Индексы для оптимизации запросов
CREATE INDEX idx_ktr_knowledge_page ON knowledge_test_relations(knowledge_page_id);
CREATE INDEX idx_ktr_test_case ON knowledge_test_relations(test_case_id);
CREATE INDEX idx_ktr_relation_type ON knowledge_test_relations(relation_type);
CREATE INDEX idx_ktr_created_by_ai ON knowledge_test_relations(created_by_ai) WHERE created_by_ai = TRUE;

-- Таблица метрик покрытия документации тестами
CREATE TABLE IF NOT EXISTS knowledge_coverage_metrics (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    knowledge_page_id UUID REFERENCES knowledge_pages(id) ON DELETE CASCADE UNIQUE,
    test_cases_count INTEGER DEFAULT 0,
    coverage_percentage FLOAT DEFAULT 0.0,
    last_test_case_id UUID REFERENCES test_cases(id),
    last_calculated_at TIMESTAMP DEFAULT NOW(),
    created_at TIMESTAMP DEFAULT NOW(),
    updated_at TIMESTAMP DEFAULT NOW()
);

CREATE INDEX idx_kcm_knowledge_page ON knowledge_coverage_metrics(knowledge_page_id);
CREATE INDEX idx_kcm_coverage_percentage ON knowledge_coverage_metrics(coverage_percentage);

-- Расширение таблицы traceability_links для поддержки связей с документами
DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1
        FROM information_schema.columns
        WHERE table_name = 'traceability_links'
          AND column_name = 'source_entity_type'
    ) THEN
        ALTER TABLE traceability_links ADD COLUMN source_entity_type VARCHAR(50);
    END IF;

    IF NOT EXISTS (
        SELECT 1
        FROM information_schema.columns
        WHERE table_name = 'traceability_links'
          AND column_name = 'source_entity_id'
    ) THEN
        ALTER TABLE traceability_links ADD COLUMN source_entity_id UUID;
    END IF;
END $$;

-- Улучшенная индексация для traceability_links
CREATE INDEX IF NOT EXISTS idx_tl_source_entity ON traceability_links(source_entity_type, source_entity_id);

-- Комментарии для документации
COMMENT ON TABLE knowledge_test_relations IS 'Связи между документами базы знаний и тест-кейсами';
COMMENT ON TABLE knowledge_coverage_metrics IS 'Метрики покрытия документации тест-кейсами';
COMMENT ON COLUMN knowledge_test_relations.relation_type IS 'Тип связи: covers, validates, references, depends_on';
COMMENT ON COLUMN knowledge_test_relations.confidence_score IS 'Уверенность AI в корректности связи (0-1)';
COMMENT ON COLUMN knowledge_test_relations.created_by_ai IS 'Создано ли связь автоматически AI';
