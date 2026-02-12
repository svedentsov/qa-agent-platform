-- =====================================================
-- Таблицы для управления тест-кейсами (Test Case Management)
-- Этап 1: Модель данных для workflow генерации тест-кейсов
-- =====================================================

-- -----------------------------------------------------
-- Проекты/модули для группировки тест-кейсов
-- -----------------------------------------------------
CREATE TABLE IF NOT EXISTS test_case_projects
(
    id
    UUID
    PRIMARY
    KEY
    DEFAULT
    gen_random_uuid
(
),
    name VARCHAR
(
    255
) NOT NULL,
    description TEXT,
    confluence_url VARCHAR
(
    1024
), -- опциональная связь с Confluence
    jira_project_key VARCHAR
(
    50
), -- для будущей интеграции с Jira
    status VARCHAR
(
    50
) NOT NULL DEFAULT 'ACTIVE', -- ACTIVE, ARCHIVED
    created_by VARCHAR
(
    255
) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMP
                         WITH TIME ZONE NOT NULL DEFAULT NOW()
    );

CREATE INDEX IF NOT EXISTS idx_test_case_projects_status ON test_case_projects (status);

-- -----------------------------------------------------
-- Источники требований (Confluence, ручной ввод)
-- -----------------------------------------------------
CREATE TABLE IF NOT EXISTS test_case_sources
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
    source_type VARCHAR
(
    50
) NOT NULL, -- CONFLUENCE, MANUAL, FILE
    confluence_url VARCHAR
(
    1024
), -- для типа CONFLUENCE
    confluence_page_id VARCHAR
(
    255
), -- ID страницы в Confluence
    title VARCHAR
(
    512
) NOT NULL,
    content TEXT, -- исходный текст/требования
    content_hash VARCHAR
(
    64
), -- для отслеживания изменений
    extracted_at TIMESTAMP
  WITH TIME ZONE NOT NULL DEFAULT NOW(),
    created_by VARCHAR
(
    255
) NOT NULL,
    created_at TIMESTAMP
  WITH TIME ZONE NOT NULL DEFAULT NOW()
    );

CREATE INDEX IF NOT EXISTS idx_test_case_sources_project ON test_case_sources (project_id);
CREATE INDEX IF NOT EXISTS idx_test_case_sources_type ON test_case_sources (source_type);

-- -----------------------------------------------------
-- Черновики чек-листов (результат этапа 1 - генерация)
-- -----------------------------------------------------
CREATE TABLE IF NOT EXISTS test_case_checklist_drafts
(
    id
    UUID
    PRIMARY
    KEY
    DEFAULT
    gen_random_uuid
(
),
    source_id UUID NOT NULL REFERENCES test_case_sources
(
    id
) ON DELETE CASCADE,
    project_id UUID NOT NULL REFERENCES test_case_projects
(
    id
)
  ON DELETE CASCADE,
    status VARCHAR
(
    50
) NOT NULL DEFAULT 'DRAFT', -- DRAFT, REVIEWING, APPROVED, REJECTED
    draft_items JSONB NOT NULL, -- массив пунктов чек-листа
    generated_by_agent VARCHAR
(
    100
) NOT NULL, -- имя агента-генератора
    human_reviewed BOOLEAN NOT NULL DEFAULT FALSE,
    reviewed_by VARCHAR
(
    255
),
    reviewed_at TIMESTAMP WITH TIME ZONE,
    review_comments TEXT,
    created_at TIMESTAMP
  WITH TIME ZONE NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMP
  WITH TIME ZONE NOT NULL DEFAULT NOW()
    );

CREATE INDEX IF NOT EXISTS idx_checklist_drafts_status ON test_case_checklist_drafts (status);
CREATE INDEX IF NOT EXISTS idx_checklist_drafts_project ON test_case_checklist_drafts (project_id);

-- -----------------------------------------------------
-- Тест-кейсы (финальные и в процессе создания)
-- -----------------------------------------------------
CREATE TABLE IF NOT EXISTS test_cases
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
    source_id UUID NOT NULL REFERENCES test_case_sources
(
    id
)
  ON DELETE CASCADE,
    checklist_draft_id UUID REFERENCES test_case_checklist_drafts
(
    id
), -- связь с черновиком

-- Основные поля тест-кейса
    title VARCHAR
(
    512
) NOT NULL,
    description TEXT, -- детальное описание
    type VARCHAR
(
    50
) NOT NULL, -- POSITIVE, NEGATIVE, EDGE_CASE
    priority VARCHAR
(
    50
) NOT NULL DEFAULT 'MEDIUM', -- HIGH, MEDIUM, LOW
    status VARCHAR
(
    50
) NOT NULL DEFAULT 'DRAFT', -- DRAFT, DETAILING, EDITING, PENDING_APPROVAL, APPROVED, ACTIVE, ARCHIVED

-- Шаги и данные
    preconditions TEXT, -- предусловия
    steps JSONB NOT NULL, -- массив шагов ["шаг 1", "шаг 2"]
    expected_result TEXT NOT NULL, -- ожидаемый результат
    test_data JSONB, -- тестовые данные {"field": "value"}

-- Метаданные
    automated BOOLEAN NOT NULL DEFAULT FALSE, -- есть ли автотест
    automated_test_id UUID, -- ссылка на автотест (если есть)
    tags TEXT[], -- теги для поиска

-- Workflow
    created_by VARCHAR
(
    255
) NOT NULL,
    created_at TIMESTAMP
  WITH TIME ZONE NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMP
  WITH TIME ZONE NOT NULL DEFAULT NOW(),
    approved_by VARCHAR
(
    255
),
    approved_at TIMESTAMP
  WITH TIME ZONE,

      -- Векторизация для similarity search
      embedding vector(1536) -- для поиска дубликатов и похожих тестов
    );

CREATE INDEX IF NOT EXISTS idx_test_cases_project ON test_cases (project_id);
CREATE INDEX IF NOT EXISTS idx_test_cases_status ON test_cases (status);
CREATE INDEX IF NOT EXISTS idx_test_cases_type ON test_cases (type);
CREATE INDEX IF NOT EXISTS idx_test_cases_priority ON test_cases (priority);
CREATE INDEX IF NOT EXISTS idx_test_cases_checklist ON test_cases (checklist_draft_id);

-- Индекс для векторного поиска (pgvector)
CREATE INDEX IF NOT EXISTS idx_test_cases_embedding ON test_cases USING ivfflat (embedding vector_cosine_ops);

-- -----------------------------------------------------
-- История ревью и комментариев
-- -----------------------------------------------------
CREATE TABLE IF NOT EXISTS test_case_reviews
(
    id
    UUID
    PRIMARY
    KEY
    DEFAULT
    gen_random_uuid
(
),
    test_case_id UUID NOT NULL REFERENCES test_cases
(
    id
) ON DELETE CASCADE,
    draft_id UUID REFERENCES test_case_checklist_drafts
(
    id
), -- для ревью черновиков
    reviewer VARCHAR
(
    255
) NOT NULL,
    decision VARCHAR
(
    50
) NOT NULL, -- APPROVED, REJECTED, NEEDS_CHANGES
    comments TEXT,
    changes JSONB, -- какие изменения запрошены/сделаны
    created_at TIMESTAMP
  WITH TIME ZONE NOT NULL DEFAULT NOW()
    );

CREATE INDEX IF NOT EXISTS idx_test_case_reviews_case ON test_case_reviews (test_case_id);
CREATE INDEX IF NOT EXISTS idx_test_case_reviews_draft ON test_case_reviews (draft_id);

-- -----------------------------------------------------
-- Workflow состояния (для Human-in-the-Loop pipeline)
-- -----------------------------------------------------
CREATE TABLE IF NOT EXISTS test_case_workflows
(
    id
    UUID
    PRIMARY
    KEY
    DEFAULT
    gen_random_uuid
(
),
    test_case_id UUID REFERENCES test_cases
(
    id
) ON DELETE CASCADE,
    draft_id UUID REFERENCES test_case_checklist_drafts
(
    id
)
  ON DELETE CASCADE,
    pipeline_execution_id UUID REFERENCES pipeline_executions
(
    id
), -- связь с общей таблицей pipeline

    workflow_type VARCHAR
(
    50
) NOT NULL, -- CHECKLIST_GENERATION, DETAILING, FINAL_REVIEW
    current_stage VARCHAR
(
    100
) NOT NULL, -- текущий этап
    stage_status VARCHAR
(
    50
) NOT NULL DEFAULT 'IN_PROGRESS', -- IN_PROGRESS, PAUSED_WAITING_HUMAN, COMPLETED, FAILED

    context_data JSONB, -- данные для восстановления состояния
    assigned_to VARCHAR
(
    255
), -- кто должен выполнить действие
    started_at TIMESTAMP
  WITH TIME ZONE NOT NULL DEFAULT NOW(),
    paused_at TIMESTAMP WITH TIME ZONE,
    completed_at TIMESTAMP WITH TIME ZONE,
    created_at TIMESTAMP
  WITH TIME ZONE NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMP
  WITH TIME ZONE NOT NULL DEFAULT NOW()
    );

CREATE INDEX IF NOT EXISTS idx_test_case_workflows_case ON test_case_workflows (test_case_id);
CREATE INDEX IF NOT EXISTS idx_test_case_workflows_status ON test_case_workflows (stage_status);
CREATE INDEX IF NOT EXISTS idx_test_case_workflows_assigned ON test_case_workflows (assigned_to);

-- -----------------------------------------------------
-- Связи тест-кейсов (графовые отношения)
-- -----------------------------------------------------
CREATE TABLE IF NOT EXISTS test_case_relationships
(
    id
    UUID
    PRIMARY
    KEY
    DEFAULT
    gen_random_uuid
(
),
    source_test_case_id UUID NOT NULL REFERENCES test_cases
(
    id
) ON DELETE CASCADE,
    target_test_case_id UUID NOT NULL REFERENCES test_cases
(
    id
)
  ON DELETE CASCADE,
    relationship_type VARCHAR
(
    50
) NOT NULL, -- DEPENDS_ON, RELATED, DUPLICATE, PARENT_CHILD
    strength FLOAT, -- сила связи (0.0 - 1.0) для ML-предсказаний
    created_at TIMESTAMP
  WITH TIME ZONE NOT NULL DEFAULT NOW(),
    UNIQUE
(
    source_test_case_id,
    target_test_case_id,
    relationship_type
)
    );

CREATE INDEX IF NOT EXISTS idx_test_relationships_source ON test_case_relationships (source_test_case_id);
CREATE INDEX IF NOT EXISTS idx_test_relationships_target ON test_case_relationships (target_test_case_id);
CREATE INDEX IF NOT EXISTS idx_test_relationships_type ON test_case_relationships (relationship_type);

-- -----------------------------------------------------
-- Триггеры для обновления updated_at
-- -----------------------------------------------------
CREATE
OR REPLACE FUNCTION update_updated_at_column()
    RETURNS TRIGGER AS
$$
BEGIN
    NEW.updated_at
= NOW();
RETURN NEW;
END;
$$
LANGUAGE plpgsql;

CREATE TRIGGER update_test_case_projects_updated_at
    BEFORE UPDATE
    ON test_case_projects
    FOR EACH ROW
    EXECUTE FUNCTION update_updated_at_column();

CREATE TRIGGER update_test_case_checklist_drafts_updated_at
    BEFORE UPDATE
    ON test_case_checklist_drafts
    FOR EACH ROW
    EXECUTE FUNCTION update_updated_at_column();

CREATE TRIGGER update_test_cases_updated_at
    BEFORE UPDATE
    ON test_cases
    FOR EACH ROW
    EXECUTE FUNCTION update_updated_at_column();

CREATE TRIGGER update_test_case_workflows_updated_at
    BEFORE UPDATE
    ON test_case_workflows
    FOR EACH ROW
    EXECUTE FUNCTION update_updated_at_column();

-- ----------------------------------------------------
-- Представления для удобства
-- -----------------------------------------------------
CREATE
OR REPLACE VIEW test_cases_with_project AS
SELECT tc.*,
       p.name   as project_name,
       p.status as project_status,
       ts.title as source_title,
       ts.source_type
FROM test_cases tc
         JOIN test_case_projects p ON tc.project_id = p.id
         JOIN test_case_sources ts ON tc.source_id = ts.id;

CREATE
OR REPLACE VIEW test_case_workflow_summary AS
SELECT tw.id,
       tw.test_case_id,
       tw.pipeline_execution_id,
       tw.workflow_type,
       tw.current_stage,
       tw.stage_status,
       tw.context_data,
       tw.assigned_to,
       tw.started_at,
       tw.paused_at,
       tw.completed_at,
       tw.created_at,
       tw.updated_at,
       tc.title  as test_case_title,
       tc.status as test_case_status,
       cd.id     as checklist_draft_id,
       p.name    as project_name
FROM test_case_workflows tw
         LEFT JOIN test_cases tc ON tw.test_case_id = tc.id
         LEFT JOIN test_case_checklist_drafts cd ON tw.draft_id = cd.id
         LEFT JOIN test_case_projects p ON COALESCE(tc.project_id, cd.project_id) = p.id;
