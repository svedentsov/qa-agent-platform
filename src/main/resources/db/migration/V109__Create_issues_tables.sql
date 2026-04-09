-- ===================================================================
-- Таблицы для модуля управления задачами (Issues)
-- Создает: issues, issue_assignments, issue_comments, issue_links, issue_versions
-- ===================================================================

-- ===================================================================
-- Основная таблица задач
-- ===================================================================
CREATE TABLE IF NOT EXISTS issues
(
    id
    UUID
    PRIMARY
    KEY,
    project_id
    UUID,
    parent_issue_id
    UUID
    REFERENCES
    issues
(
    id
) ON DELETE SET NULL,
    title VARCHAR
(
    500
) NOT NULL,
    description TEXT,
    type VARCHAR
(
    50
) NOT NULL DEFAULT 'ISSUE',
    status VARCHAR
(
    50
) NOT NULL DEFAULT 'OPEN',
    priority VARCHAR
(
    50
) NOT NULL DEFAULT 'MEDIUM',
    resolution VARCHAR
(
    50
),
    assignee_type VARCHAR
(
    50
) NOT NULL DEFAULT 'UNASSIGNED',
    assignee_id UUID,
    agent_type VARCHAR
(
    100
),
    reporter_id UUID,
    due_date TIMESTAMP
  WITH TIME ZONE,
      estimated_hours INTEGER,
      actual_hours INTEGER,
      workflow_state_id UUID,
      progress INTEGER NOT NULL DEFAULT 0,
      created_by VARCHAR (255),
    created_at TIMESTAMP
  WITH TIME ZONE NOT NULL DEFAULT NOW(),
    updated_by VARCHAR
(
    255
),
    updated_at TIMESTAMP WITH TIME ZONE,
    resolved_at TIMESTAMP
  WITH TIME ZONE,
      resolved_by VARCHAR (255),
    closed_at TIMESTAMP
  WITH TIME ZONE,
      closed_by VARCHAR (255),
    search_vector TEXT,
    processing_status VARCHAR
(
    50
),
    processing_started_at TIMESTAMP WITH TIME ZONE,
    processing_completed_at TIMESTAMP
  WITH TIME ZONE,
      subtype VARCHAR (100),
    component VARCHAR
(
    100
),
    severity VARCHAR
(
    50
),
    labels_json TEXT
    );

-- Индексы для issues
CREATE INDEX IF NOT EXISTS idx_issues_project_id ON issues(project_id);
CREATE INDEX IF NOT EXISTS idx_issues_parent_issue_id ON issues(parent_issue_id);
CREATE INDEX IF NOT EXISTS idx_issues_status ON issues(status);
CREATE INDEX IF NOT EXISTS idx_issues_priority ON issues(priority);
CREATE INDEX IF NOT EXISTS idx_issues_assignee_type_assignee_id ON issues(assignee_type, assignee_id);
CREATE INDEX IF NOT EXISTS idx_issues_reporter_id ON issues(reporter_id);
CREATE INDEX IF NOT EXISTS idx_issues_workflow_state_id ON issues(workflow_state_id);
CREATE INDEX IF NOT EXISTS idx_issues_created_at ON issues(created_at);
CREATE INDEX IF NOT EXISTS idx_issues_updated_at ON issues(updated_at);
CREATE INDEX IF NOT EXISTS idx_issues_processing_status ON issues(processing_status);

-- ===================================================================
-- История назначений задач
-- ===================================================================
CREATE TABLE IF NOT EXISTS issue_assignments
(
    id
    UUID
    PRIMARY
    KEY,
    issue_id
    UUID
    NOT
    NULL
    REFERENCES
    issues
(
    id
) ON DELETE CASCADE,
    assignee_type VARCHAR
(
    50
) NOT NULL,
    assignee_id UUID,
    agent_type VARCHAR
(
    100
),
    assigned_by UUID,
    assigned_at TIMESTAMP
  WITH TIME ZONE NOT NULL DEFAULT NOW(),
    accepted_at TIMESTAMP WITH TIME ZONE,
    unassigned_at TIMESTAMP
  WITH TIME ZONE,
      unassigned_by UUID,
      reason VARCHAR (500)
    );

-- Индексы для issue_assignments
CREATE INDEX IF NOT EXISTS idx_issue_assignments_issue_id ON issue_assignments(issue_id);
CREATE INDEX IF NOT EXISTS idx_issue_assignments_assignee_id ON issue_assignments(assignee_id);
CREATE INDEX IF NOT EXISTS idx_issue_assignments_assigned_at ON issue_assignments(assigned_at);

-- ===================================================================
-- Комментарии к задачам
-- ===================================================================
CREATE TABLE IF NOT EXISTS issue_comments
(
    id
    UUID
    PRIMARY
    KEY,
    issue_id
    UUID
    NOT
    NULL
    REFERENCES
    issues
(
    id
) ON DELETE CASCADE,
    parent_comment_id UUID REFERENCES issue_comments
(
    id
)
  ON DELETE SET NULL,
    content TEXT NOT NULL,
    author_id UUID,
    author_type VARCHAR
(
    50
),
    agent_type VARCHAR
(
    100
),
    created_at TIMESTAMP
  WITH TIME ZONE NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMP WITH TIME ZONE,
    deleted_at TIMESTAMP
  WITH TIME ZONE,
      is_deleted BOOLEAN NOT NULL DEFAULT FALSE,
      metadata_json TEXT
      );

-- Индексы для issue_comments
CREATE INDEX IF NOT EXISTS idx_issue_comments_issue_id ON issue_comments(issue_id);
CREATE INDEX IF NOT EXISTS idx_issue_comments_parent_comment_id ON issue_comments(parent_comment_id);
CREATE INDEX IF NOT EXISTS idx_issue_comments_author_id ON issue_comments(author_id);
CREATE INDEX IF NOT EXISTS idx_issue_comments_created_at ON issue_comments(created_at);

-- ===================================================================
-- Связи между задачами
-- ===================================================================
CREATE TABLE IF NOT EXISTS issue_links
(
    id
    UUID
    PRIMARY
    KEY,
    source_issue_id
    UUID
    NOT
    NULL
    REFERENCES
    issues
(
    id
) ON DELETE CASCADE,
    target_issue_id UUID NOT NULL REFERENCES issues
(
    id
)
  ON DELETE CASCADE,
    link_type VARCHAR
(
    50
) NOT NULL,
    created_by UUID,
    created_at TIMESTAMP
  WITH TIME ZONE NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_issue_links_source_target UNIQUE
(
    source_issue_id,
    target_issue_id,
    link_type
)
    );

-- Индексы для issue_links
CREATE INDEX IF NOT EXISTS idx_issue_links_source_issue_id ON issue_links(source_issue_id);
CREATE INDEX IF NOT EXISTS idx_issue_links_target_issue_id ON issue_links(target_issue_id);
CREATE INDEX IF NOT EXISTS idx_issue_links_link_type ON issue_links(link_type);

-- ===================================================================
-- История версий задач
-- ===================================================================
CREATE TABLE IF NOT EXISTS issue_versions
(
    id
    UUID
    PRIMARY
    KEY,
    issue_id
    UUID
    NOT
    NULL
    REFERENCES
    issues
(
    id
) ON DELETE CASCADE,
    version INTEGER NOT NULL,
    field_name VARCHAR
(
    100
) NOT NULL,
    old_value TEXT,
    new_value TEXT,
    change_type VARCHAR
(
    50
),
    changed_by UUID,
    changed_at TIMESTAMP
  WITH TIME ZONE NOT NULL DEFAULT NOW()
    );

-- Индексы для issue_versions
CREATE INDEX IF NOT EXISTS idx_issue_versions_issue_id ON issue_versions(issue_id);
CREATE INDEX IF NOT EXISTS idx_issue_versions_issue_id_version ON issue_versions(issue_id, version);
CREATE INDEX IF NOT EXISTS idx_issue_versions_changed_at ON issue_versions(changed_at);

-- ===================================================================
-- Триггер для автоматического обновления updated_at
-- ===================================================================
CREATE
OR REPLACE FUNCTION update_updated_at_column()
RETURNS TRIGGER AS $$
BEGIN
    NEW.updated_at
= NOW();
RETURN NEW;
END;
$$
LANGUAGE plpgsql;