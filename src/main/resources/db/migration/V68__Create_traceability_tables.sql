-- =====================================================
-- Таблицы для функциональности "Отслеживание" (Traceability)
-- Позволяют отслеживать связи между тест-кейсами, документами,
-- требованиями и другими сущностями
-- =====================================================

-- -----------------------------------------------------
-- Реестр документов (Document Registry)
-- Единый реестр всех документов из различных источников
-- -----------------------------------------------------
CREATE TABLE IF NOT EXISTS document_registry
(
    id
    UUID
    PRIMARY
    KEY
    DEFAULT
    gen_random_uuid
(
),
    -- Идентификация
    external_id VARCHAR
(
    255
), -- ID во внешней системе (Confluence page ID, Jira key, etc.)
    document_type VARCHAR
(
    50
) NOT NULL, -- ANALYTICS, REQUIREMENT, DESIGN, API_SPEC, TECHNICAL_SPEC, USER_STORY, BUG_REPORT, CHANGE_REQUEST

    -- Содержимое
    title VARCHAR
(
    512
) NOT NULL,
    content TEXT, -- Краткое содержание или саммари
    content_hash VARCHAR
(
    64
), -- Хеш для отслеживания изменений

    -- Источник
    source_system VARCHAR
(
    50
), -- CONFLUENCE, JIRA, GIT, MANUAL, KNOWLEDGE_BASE
    source_url VARCHAR
(
    1024
), -- URL для перехода к оригиналу

    -- Метаданные
    metadata JSONB, -- Дополнительные метаданные {author, version, labels, etc.}
    tags TEXT[], -- Теги для классификации

    -- Версионирование
    version INT NOT NULL DEFAULT 1,
    parent_id UUID REFERENCES document_registry
(
    id
) ON DELETE SET NULL, -- Для версий документа

    -- Статус
    status VARCHAR
(
    50
) NOT NULL DEFAULT 'ACTIVE', -- ACTIVE, ARCHIVED, DEPRECATED, DRAFT

    -- Аудит
    created_by VARCHAR
(
    255
) NOT NULL,
    created_at TIMESTAMP
  WITH TIME ZONE NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMP
  WITH TIME ZONE NOT NULL DEFAULT NOW()
    );

-- Индексы для document_registry
CREATE INDEX IF NOT EXISTS idx_document_registry_type ON document_registry (document_type);
CREATE INDEX IF NOT EXISTS idx_document_registry_external ON document_registry (external_id);
CREATE INDEX IF NOT EXISTS idx_document_registry_source ON document_registry (source_system);
CREATE INDEX IF NOT EXISTS idx_document_registry_status ON document_registry (status);
CREATE INDEX IF NOT EXISTS idx_document_registry_parent ON document_registry (parent_id);

-- Полнотекстовый поиск по документам
CREATE INDEX IF NOT EXISTS idx_document_registry_fts ON document_registry USING gin(to_tsvector('russian', coalesce(title, '') || ' ' || coalesce(content, '')));

-- -----------------------------------------------------
-- Универсальная таблица связей (Traceability Links)
-- Связи между любыми сущностями системы
-- -----------------------------------------------------
CREATE TABLE IF NOT EXISTS traceability_links
(
    id
    UUID
    PRIMARY
    KEY
    DEFAULT
    gen_random_uuid
(
),

    -- Source entity (от кого связь)
    source_entity_type VARCHAR
(
    50
) NOT NULL, -- TEST_CASE, KNOWLEDGE_PAGE, DOCUMENT, REQUIREMENT, JIRA_TASK
    source_entity_id UUID NOT NULL,

    -- Target entity (к кому связь)
    target_entity_type VARCHAR
(
    50
) NOT NULL,
    target_entity_id UUID NOT NULL,

    -- Тип связи
    link_type VARCHAR
(
    50
) NOT NULL, -- DERIVED_FROM, VALIDATES, REFERENCES, IMPLEMENTS, TESTED_BY, etc.

    -- Метаданные связи
    strength FLOAT DEFAULT 1.0, -- Сила связи (0.0 - 1.0) для ML-ранжирования
    confidence FLOAT DEFAULT 1.0, -- Уверенность в связи (для AI-generated связей)
    is_manual BOOLEAN NOT NULL DEFAULT FALSE, -- Ручная или автоматическая связь

    -- Контекст связи
    context JSONB, -- Дополнительный контекст {reason, evidence, snippet}

    -- Версионирование (для истории изменений связей)
    version INT NOT NULL DEFAULT 1,
    valid_from TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW(),
    valid_to TIMESTAMP WITH TIME ZONE, -- NULL = активная связь, NOT NULL = историческая

    -- Аудит
    created_by VARCHAR
(
    255
) NOT NULL,
    created_at TIMESTAMP
  WITH TIME ZONE NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMP
  WITH TIME ZONE NOT NULL DEFAULT NOW()
);

-- Partial unique index для обеспечения уникальности активных связей
CREATE UNIQUE INDEX IF NOT EXISTS idx_traceability_links_unique_active
    ON traceability_links (source_entity_type, source_entity_id, target_entity_type, target_entity_id, link_type)
    WHERE (valid_to IS NULL);

-- Индексы для traceability_links
CREATE INDEX IF NOT EXISTS idx_traceability_source ON traceability_links (source_entity_type, source_entity_id);
CREATE INDEX IF NOT EXISTS idx_traceability_target ON traceability_links (target_entity_type, target_entity_id);
CREATE INDEX IF NOT EXISTS idx_traceability_type ON traceability_links (link_type);
CREATE INDEX IF NOT EXISTS idx_traceability_active ON traceability_links (valid_to) WHERE (valid_to IS NULL);
CREATE INDEX IF NOT EXISTS idx_traceability_strength ON traceability_links (strength DESC);

-- Составной индекс для частых запросов
CREATE INDEX IF NOT EXISTS idx_traceability_source_active ON traceability_links (source_entity_type, source_entity_id)
    WHERE (valid_to IS NULL);
CREATE INDEX IF NOT EXISTS idx_traceability_target_active ON traceability_links (target_entity_type, target_entity_id)
    WHERE (valid_to IS NULL);

-- -----------------------------------------------------
-- История отслеживания (Traceability History)
-- Аудит всех изменений связей
-- -----------------------------------------------------
CREATE TABLE IF NOT EXISTS traceability_history
(
    id
    UUID
    PRIMARY
    KEY
    DEFAULT
    gen_random_uuid
(
),

    -- Связь
    link_id UUID REFERENCES traceability_links
(
    id
) ON DELETE CASCADE,

    -- Событие
    event_type VARCHAR
(
    50
) NOT NULL, -- CREATED, UPDATED, DELETED, RESTORED, VERSIONED
    old_values JSONB, -- Старые значения полей
    new_values JSONB, -- Новые значения полей

    -- Контекст изменения
    change_reason TEXT, -- Причина изменения
    change_source VARCHAR
(
    50
), -- MANUAL, AUTO_MERGE, AI_SUGGESTION, SYSTEM

    -- Аудит
    changed_by VARCHAR
(
    255
) NOT NULL,
    changed_at TIMESTAMP
  WITH TIME ZONE NOT NULL DEFAULT NOW()
    );

-- Индексы для traceability_history
CREATE INDEX IF NOT EXISTS idx_traceability_history_link ON traceability_history (link_id);
CREATE INDEX IF NOT EXISTS idx_traceability_history_event ON traceability_history (event_type);
CREATE INDEX IF NOT EXISTS idx_traceability_history_time ON traceability_history (changed_at DESC);

-- -----------------------------------------------------
-- Расширение таблицы test_cases
-- Добавляем поля для отслеживания
-- -----------------------------------------------------
ALTER TABLE test_cases
    ADD COLUMN IF NOT EXISTS traceability_score FLOAT DEFAULT 0.0;

ALTER TABLE test_cases
    ADD COLUMN IF NOT EXISTS last_trace_sync TIMESTAMP WITH TIME ZONE;

-- -----------------------------------------------------
-- Расширение таблицы knowledge_pages
-- Добавляем связь с реестром документов
-- -----------------------------------------------------
ALTER TABLE knowledge_pages
    ADD COLUMN IF NOT EXISTS document_registry_id UUID REFERENCES document_registry (id);

ALTER TABLE knowledge_pages
    ADD COLUMN IF NOT EXISTS traceability_score FLOAT DEFAULT 0.0;

-- -----------------------------------------------------
-- Представления для удобства
-- -----------------------------------------------------

-- Представление для активных связей тест-кейсов
CREATE OR REPLACE VIEW test_case_traceability AS
SELECT
    tc.id AS test_case_id,
    tc.title AS test_case_title,
    tl.id AS link_id,
    tl.link_type,
    tl.target_entity_type,
    tl.target_entity_id,
    tl.strength,
    tl.confidence,
    tl.is_manual,
    tl.context,
    tl.created_at AS link_created_at,
    dr.title AS document_title,
    dr.source_system,
    dr.source_url
FROM test_cases tc
         JOIN traceability_links tl
              ON tl.source_entity_type = 'TEST_CASE'
                  AND tl.source_entity_id = tc.id
                  AND tl.valid_to IS NULL
         LEFT JOIN document_registry dr
                   ON tl.target_entity_type = 'DOCUMENT'
                       AND tl.target_entity_id = dr.id;

-- Представление для входящих связей (что ссылается на документ)
CREATE OR REPLACE VIEW document_incoming_links AS
SELECT
    dr.id AS document_id,
    dr.title AS document_title,
    tl.id AS link_id,
    tl.link_type,
    tl.source_entity_type,
    tl.source_entity_id,
    tl.strength,
    tl.confidence,
    tl.created_at AS link_created_at,
    tc.title AS test_case_title,
    kp.title AS knowledge_page_title
FROM document_registry dr
         JOIN traceability_links tl
              ON tl.target_entity_type = 'DOCUMENT'
                  AND tl.target_entity_id = dr.id
                  AND tl.valid_to IS NULL
         LEFT JOIN test_cases tc
                   ON tl.source_entity_type = 'TEST_CASE'
                       AND tl.source_entity_id = tc.id
         LEFT JOIN knowledge_pages kp
                   ON tl.source_entity_type = 'KNOWLEDGE_PAGE'
                       AND tl.source_entity_id = kp.id;

-- -----------------------------------------------------
-- Триггеры для обновления updated_at
-- -----------------------------------------------------
CREATE TRIGGER update_document_registry_updated_at
    BEFORE UPDATE
    ON document_registry
    FOR EACH ROW
    EXECUTE FUNCTION update_updated_at_column();

CREATE TRIGGER update_traceability_links_updated_at
    BEFORE UPDATE
    ON traceability_links
    FOR EACH ROW
    EXECUTE FUNCTION update_updated_at_column();

-- -----------------------------------------------------
-- Функция для автоматического создания связей
-- при импорте из Knowledge Page
-- -----------------------------------------------------
CREATE OR REPLACE FUNCTION create_traceability_for_test_case()
    RETURNS TRIGGER AS
$$
DECLARE
    source_knowledge_page_id UUID;
    document_id UUID;
BEGIN
    -- Если есть source_id, проверяем тип источника
    IF NEW.source_id IS NOT NULL THEN
        -- Получаем knowledge_page_id из источника
        SELECT knowledge_page_id INTO source_knowledge_page_id
        FROM test_case_sources
        WHERE id = NEW.source_id;

        -- Если источник - Knowledge Page, создаём связь
        IF source_knowledge_page_id IS NOT NULL THEN
            -- Проверяем, существует ли документ в реестре
            SELECT id INTO document_id
            FROM document_registry
            WHERE external_id = source_knowledge_page_id::text
              AND source_system = 'KNOWLEDGE_BASE';

            -- Если документа нет, создаём
            IF document_id IS NULL THEN
                INSERT INTO document_registry (external_id, document_type, title, source_system, created_by)
                SELECT kp.id::text,
                       'REQUIREMENT',
                       kp.title,
                       'KNOWLEDGE_BASE',
                       COALESCE(NEW.created_by, 'system')
                FROM knowledge_pages kp
                WHERE kp.id = source_knowledge_page_id
                RETURNING id INTO document_id;
            END IF;

            -- Создаём связь DERIVED_FROM (только если активной связи ещё нет)
            INSERT INTO traceability_links (source_entity_type, source_entity_id, target_entity_type, target_entity_id,
                                            link_type, is_manual, created_by)
            SELECT 'TEST_CASE', NEW.id, 'DOCUMENT', document_id, 'DERIVED_FROM', FALSE,
                   COALESCE(NEW.created_by, 'system')
            WHERE NOT EXISTS (
                SELECT 1 FROM traceability_links
                WHERE source_entity_type = 'TEST_CASE'
                  AND source_entity_id = NEW.id
                  AND target_entity_type = 'DOCUMENT'
                  AND target_entity_id = document_id
                  AND link_type = 'DERIVED_FROM'
                  AND valid_to IS NULL
            );
        END IF;
    END IF;

    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

-- Триггер для автоматического создания связей
CREATE TRIGGER trigger_create_traceability_for_test_case
    AFTER INSERT
    ON test_cases
    FOR EACH ROW
    EXECUTE FUNCTION create_traceability_for_test_case();

-- -----------------------------------------------------
-- Комментарии к таблицам
-- -----------------------------------------------------
COMMENT ON TABLE document_registry IS 'Реестр документов из различных источников для отслеживания связей';
COMMENT ON TABLE traceability_links IS 'Универсальная таблица связей между сущностями для отслеживания';
COMMENT ON TABLE traceability_history IS 'История изменений связей для аудита';

COMMENT ON COLUMN traceability_links.source_entity_type IS 'Тип исходной сущности: TEST_CASE, KNOWLEDGE_PAGE, DOCUMENT, REQUIREMENT, JIRA_TASK';
COMMENT ON COLUMN traceability_links.target_entity_type IS 'Тип целевой сущности: TEST_CASE, KNOWLEDGE_PAGE, DOCUMENT, REQUIREMENT, JIRA_TASK';
COMMENT ON COLUMN traceability_links.link_type IS 'Тип связи: DERIVED_FROM, VALIDATES, REFERENCES, IMPLEMENTS, TESTED_BY, COVERED_BY, RELATED_TO, DEPENDS_ON';
COMMENT ON COLUMN traceability_links.strength IS 'Сила связи от 0.0 до 1.0 для ML-ранжирования';
COMMENT ON COLUMN traceability_links.confidence IS 'Уверенность в связи для AI-generated связей';
COMMENT ON COLUMN traceability_links.is_manual IS 'true = связь создана вручную, false = автоматически';