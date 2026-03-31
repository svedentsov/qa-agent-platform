-- Миграция для создания таблиц матрицы трассировки требований
-- Таблица требований (создаём если не существует)
CREATE TABLE IF NOT EXISTS requirements
(
    id
    UUID
    PRIMARY
    KEY
    DEFAULT
    gen_random_uuid
(
),
    project_id UUID NOT NULL REFERENCES test_case_projects
(
    id
) ON DELETE CASCADE,
    title VARCHAR
(
    500
) NOT NULL,
    description TEXT,
    type VARCHAR
(
    50
) NOT NULL DEFAULT 'FUNCTIONAL',
    priority VARCHAR
(
    20
) NOT NULL DEFAULT 'MEDIUM',
    source_type VARCHAR
(
    30
),
    source_id UUID,
    source_reference VARCHAR
(
    1000
),
    confidence FLOAT DEFAULT 0.7,
    status VARCHAR
(
    20
) NOT NULL DEFAULT 'NEW',
    metadata TEXT,
    created_by VARCHAR
(
    255
),
    created_at TIMESTAMPTZ DEFAULT NOW
(
),
    updated_by VARCHAR
(
    255
),
    updated_at TIMESTAMPTZ DEFAULT NOW
(
),
    approved_by VARCHAR
(
    255
),
    approved_at TIMESTAMPTZ
    );

-- Добавляем недостающие колонки в requirements если их нет
DO
$$
BEGIN
    IF
NOT EXISTS (SELECT 1 FROM information_schema.columns WHERE table_name = 'requirements' AND column_name = 'type') THEN
ALTER TABLE requirements
    ADD COLUMN type VARCHAR(50) NOT NULL DEFAULT 'FUNCTIONAL';
END IF;
    IF
NOT EXISTS (SELECT 1 FROM information_schema.columns WHERE table_name = 'requirements' AND column_name = 'priority') THEN
ALTER TABLE requirements
    ADD COLUMN priority VARCHAR(20) NOT NULL DEFAULT 'MEDIUM';
END IF;
    IF
NOT EXISTS (SELECT 1 FROM information_schema.columns WHERE table_name = 'requirements' AND column_name = 'source_type') THEN
ALTER TABLE requirements
    ADD COLUMN source_type VARCHAR(30);
END IF;
    IF
NOT EXISTS (SELECT 1 FROM information_schema.columns WHERE table_name = 'requirements' AND column_name = 'source_id') THEN
ALTER TABLE requirements
    ADD COLUMN source_id UUID;
END IF;
    IF
NOT EXISTS (SELECT 1 FROM information_schema.columns WHERE table_name = 'requirements' AND column_name = 'source_reference') THEN
ALTER TABLE requirements
    ADD COLUMN source_reference VARCHAR(1000);
END IF;
    IF
NOT EXISTS (SELECT 1 FROM information_schema.columns WHERE table_name = 'requirements' AND column_name = 'confidence') THEN
ALTER TABLE requirements
    ADD COLUMN confidence FLOAT DEFAULT 0.7;
END IF;
    IF
NOT EXISTS (SELECT 1 FROM information_schema.columns WHERE table_name = 'requirements' AND column_name = 'status') THEN
ALTER TABLE requirements
    ADD COLUMN status VARCHAR(20) NOT NULL DEFAULT 'NEW';
END IF;
    IF
NOT EXISTS (SELECT 1 FROM information_schema.columns WHERE table_name = 'requirements' AND column_name = 'metadata') THEN
ALTER TABLE requirements
    ADD COLUMN metadata TEXT;
END IF;
    IF
NOT EXISTS (SELECT 1 FROM information_schema.columns WHERE table_name = 'requirements' AND column_name = 'approved_by') THEN
ALTER TABLE requirements
    ADD COLUMN approved_by VARCHAR(255);
END IF;
    IF
NOT EXISTS (SELECT 1 FROM information_schema.columns WHERE table_name = 'requirements' AND column_name = 'approved_at') THEN
ALTER TABLE requirements
    ADD COLUMN approved_at TIMESTAMPTZ;
END IF;
END $$;

-- Индексы для таблицы requirements (создаём если не существуют)
CREATE INDEX IF NOT EXISTS idx_requirements_project_id ON requirements(project_id);
CREATE INDEX IF NOT EXISTS idx_requirements_status ON requirements(status);
CREATE INDEX IF NOT EXISTS idx_requirements_source ON requirements(source_id, source_type);
CREATE INDEX IF NOT EXISTS idx_requirements_type ON requirements(type);

-- Таблица связей требований с тест-кейсами
CREATE TABLE IF NOT EXISTS requirement_test_case_links
(
    id
    UUID
    PRIMARY
    KEY
    DEFAULT
    gen_random_uuid
(
),
    requirement_id UUID NOT NULL REFERENCES requirements
(
    id
) ON DELETE CASCADE,
    test_case_id UUID NOT NULL REFERENCES test_cases
(
    id
)
  ON DELETE CASCADE,
    link_type VARCHAR
(
    30
) NOT NULL DEFAULT 'RELATED',
    confidence FLOAT DEFAULT 1.0,
    linked_by VARCHAR
(
    20
) NOT NULL DEFAULT 'MANUAL',
    reason TEXT,
    evidence TEXT,
    is_active BOOLEAN NOT NULL DEFAULT TRUE,
    created_by VARCHAR
(
    255
),
    created_at TIMESTAMPTZ DEFAULT NOW
(
),
    updated_at TIMESTAMPTZ DEFAULT NOW
(
)
    );

-- Добавляем недостающие колонки в requirement_test_case_links если их нет
DO
$$
BEGIN
    IF
NOT EXISTS (SELECT 1 FROM information_schema.columns WHERE table_name = 'requirement_test_case_links' AND column_name = 'link_type') THEN
ALTER TABLE requirement_test_case_links
    ADD COLUMN link_type VARCHAR(30) NOT NULL DEFAULT 'RELATED';
END IF;
    IF
NOT EXISTS (SELECT 1 FROM information_schema.columns WHERE table_name = 'requirement_test_case_links' AND column_name = 'confidence') THEN
ALTER TABLE requirement_test_case_links
    ADD COLUMN confidence FLOAT DEFAULT 1.0;
END IF;
    IF
NOT EXISTS (SELECT 1 FROM information_schema.columns WHERE table_name = 'requirement_test_case_links' AND column_name = 'linked_by') THEN
ALTER TABLE requirement_test_case_links
    ADD COLUMN linked_by VARCHAR(20) NOT NULL DEFAULT 'MANUAL';
END IF;
    IF
NOT EXISTS (SELECT 1 FROM information_schema.columns WHERE table_name = 'requirement_test_case_links' AND column_name = 'reason') THEN
ALTER TABLE requirement_test_case_links
    ADD COLUMN reason TEXT;
END IF;
    IF
NOT EXISTS (SELECT 1 FROM information_schema.columns WHERE table_name = 'requirement_test_case_links' AND column_name = 'evidence') THEN
ALTER TABLE requirement_test_case_links
    ADD COLUMN evidence TEXT;
END IF;
    IF
NOT EXISTS (SELECT 1 FROM information_schema.columns WHERE table_name = 'requirement_test_case_links' AND column_name = 'is_active') THEN
ALTER TABLE requirement_test_case_links
    ADD COLUMN is_active BOOLEAN NOT NULL DEFAULT TRUE;
END IF;
END $$;

-- Удаляем старый constraint если существует
DO
$$
BEGIN
    IF
EXISTS (
        SELECT 1 FROM pg_constraint WHERE conname = 'uq_requirement_test_case_active'
    ) THEN
ALTER TABLE requirement_test_case_links DROP CONSTRAINT uq_requirement_test_case_active;
END IF;
END $$;

-- Индексы для таблицы связей (после добавления колонок)
CREATE INDEX IF NOT EXISTS idx_rtl_requirement_id ON requirement_test_case_links(requirement_id);
CREATE INDEX IF NOT EXISTS idx_rtl_test_case_id ON requirement_test_case_links(test_case_id);

-- Создаём индексы для новых колонок только если они существуют
DO
$$
BEGIN
    IF
EXISTS (SELECT 1 FROM information_schema.columns WHERE table_name = 'requirement_test_case_links' AND column_name = 'link_type') THEN
CREATE INDEX IF NOT EXISTS idx_rtl_link_type ON requirement_test_case_links(link_type);
END IF;
    IF
EXISTS (SELECT 1 FROM information_schema.columns WHERE table_name = 'requirement_test_case_links' AND column_name = 'is_active') THEN
CREATE INDEX IF NOT EXISTS idx_rtl_is_active ON requirement_test_case_links(is_active);
CREATE UNIQUE INDEX IF NOT EXISTS uq_requirement_test_case_active
    ON requirement_test_case_links(requirement_id, test_case_id)
    WHERE is_active = TRUE;
END IF;
END $$;

-- Комментарии к таблицам
COMMENT
ON TABLE requirements IS 'Требования, извлечённые из документов или созданные вручную';
COMMENT
ON TABLE requirement_test_case_links IS 'Связи между требованиями и тест-кейсами для матрицы трассировки';

-- Комментарии к колонкам requirements
COMMENT
ON COLUMN requirements.type IS 'Тип требования: FUNCTIONAL, NON_FUNCTIONAL, BUSINESS_RULE, CONSTRAINT, SECURITY, PERFORMANCE, USABILITY';
COMMENT
ON COLUMN requirements.priority IS 'Приоритет: CRITICAL, HIGH, MEDIUM, LOW, OPTIONAL';
COMMENT
ON COLUMN requirements.source_type IS 'Тип источника: FILE, KNOWLEDGE_BASE, MANUAL';
COMMENT
ON COLUMN requirements.confidence IS 'Уверенность AI при извлечении (0.0 - 1.0)';
COMMENT
ON COLUMN requirements.status IS 'Статус: NEW, APPROVED, REJECTED';

-- Комментарии к колонкам связей
COMMENT
ON COLUMN requirement_test_case_links.link_type IS 'Тип связи: COVERS, PARTIALLY_COVERS, RELATED';
COMMENT
ON COLUMN requirement_test_case_links.linked_by IS 'Источник связи: AI, MANUAL';
COMMENT
ON COLUMN requirement_test_case_links.confidence IS 'Уверенность AI при сопоставлении (0.0 - 1.0)';
COMMENT
ON COLUMN requirement_test_case_links.evidence IS 'Доказательство связи (цитата из документа)';

-- Триггер для обновления updated_at (функция уже может существовать)
CREATE
OR REPLACE FUNCTION update_updated_at_column()
RETURNS TRIGGER AS $$
BEGIN
    NEW.updated_at
= NOW();
RETURN NEW;
END;
$$
language 'plpgsql';

-- Удаляем триггеры если существуют и создаём заново
DROP TRIGGER IF EXISTS update_requirements_updated_at ON requirements;
DROP TRIGGER IF EXISTS update_rtl_updated_at ON requirement_test_case_links;

CREATE TRIGGER update_requirements_updated_at
    BEFORE UPDATE
    ON requirements
    FOR EACH ROW
    EXECUTE FUNCTION update_updated_at_column();

CREATE TRIGGER update_rtl_updated_at
    BEFORE UPDATE
    ON requirement_test_case_links
    FOR EACH ROW
    EXECUTE FUNCTION update_updated_at_column();

-- Представление для статистики покрытия (создаём или заменяем)
CREATE
OR REPLACE VIEW requirement_coverage_stats AS
SELECT r.project_id,
       COUNT(DISTINCT r.id)                                       AS total_requirements,
       COUNT(DISTINCT CASE WHEN rtl.id IS NOT NULL THEN r.id END) AS covered_requirements,
       COUNT(DISTINCT CASE WHEN rtl.id IS NULL THEN r.id END)     AS uncovered_requirements,
       ROUND(
               COUNT(DISTINCT CASE WHEN rtl.id IS NOT NULL THEN r.id END)::NUMERIC /
        NULLIF(COUNT(DISTINCT r.id), 0) * 100,
               2
       )                                                          AS coverage_percentage
FROM requirements r
         LEFT JOIN requirement_test_case_links rtl ON r.id = rtl.requirement_id AND rtl.is_active = TRUE
WHERE r.status = 'APPROVED'
GROUP BY r.project_id;

COMMENT
ON VIEW requirement_coverage_stats IS 'Статистика покрытия требований по проектам';