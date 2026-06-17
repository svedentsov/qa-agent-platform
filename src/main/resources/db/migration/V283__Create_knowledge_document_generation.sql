CREATE TABLE IF NOT EXISTS knowledge_document_generation_runs (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    recipe_key VARCHAR(120) NOT NULL,
    recipe_version INTEGER NOT NULL,
    recipe_snapshot_json JSONB NOT NULL DEFAULT '{}'::jsonb,
    source_type VARCHAR(16) NOT NULL,
    source_id UUID NOT NULL,
    source_title VARCHAR(500),
    options_json JSONB NOT NULL DEFAULT '{}'::jsonb,
    status VARCHAR(32) NOT NULL DEFAULT 'RUNNING',
    quality_status VARCHAR(32) NOT NULL DEFAULT 'REQUIRES_REVIEW',
    total_items INTEGER NOT NULL DEFAULT 0,
    draft_items INTEGER NOT NULL DEFAULT 0,
    approved_items INTEGER NOT NULL DEFAULT 0,
    published_items INTEGER NOT NULL DEFAULT 0,
    failed_items INTEGER NOT NULL DEFAULT 0,
    requested_by VARCHAR(255),
    error_message TEXT,
    started_at TIMESTAMPTZ,
    completed_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT chk_knowledge_document_generation_runs_source_type
        CHECK (source_type IN ('FILE', 'PAGE')),
    CONSTRAINT chk_knowledge_document_generation_runs_status
        CHECK (status IN ('RUNNING', 'NEEDS_REVIEW', 'APPROVED', 'PUBLISHED', 'FAILED', 'CANCELLED')),
    CONSTRAINT chk_knowledge_document_generation_runs_quality
        CHECK (quality_status IN ('PASS', 'PASS_WITH_WARNINGS', 'REQUIRES_REVIEW', 'FAIL'))
);

CREATE INDEX IF NOT EXISTS idx_knowledge_document_generation_runs_source
    ON knowledge_document_generation_runs(source_type, source_id, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_knowledge_document_generation_runs_recipe
    ON knowledge_document_generation_runs(recipe_key, recipe_version, created_at DESC);

CREATE TABLE IF NOT EXISTS knowledge_document_generation_items (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    run_id UUID NOT NULL REFERENCES knowledge_document_generation_runs(id) ON DELETE CASCADE,
    output_key VARCHAR(120) NOT NULL,
    title VARCHAR(500) NOT NULL,
    payload_json JSONB NOT NULL DEFAULT '{}'::jsonb,
    rendered_markdown TEXT NOT NULL DEFAULT '',
    citations_json JSONB NOT NULL DEFAULT '[]'::jsonb,
    validation_results_json JSONB NOT NULL DEFAULT '[]'::jsonb,
    review_status VARCHAR(32) NOT NULL DEFAULT 'DRAFT',
    quality_status VARCHAR(32) NOT NULL DEFAULT 'REQUIRES_REVIEW',
    target_knowledge_page_id UUID,
    error_message TEXT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_knowledge_document_generation_items_run_output
        UNIQUE (run_id, output_key),
    CONSTRAINT chk_knowledge_document_generation_items_review
        CHECK (review_status IN ('DRAFT', 'CHANGES_REQUESTED', 'APPROVED', 'PUBLISHED')),
    CONSTRAINT chk_knowledge_document_generation_items_quality
        CHECK (quality_status IN ('PASS', 'PASS_WITH_WARNINGS', 'REQUIRES_REVIEW', 'FAIL'))
);

CREATE INDEX IF NOT EXISTS idx_knowledge_document_generation_items_run
    ON knowledge_document_generation_items(run_id, output_key);

CREATE TABLE IF NOT EXISTS knowledge_document_generation_events (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    run_id UUID NOT NULL REFERENCES knowledge_document_generation_runs(id) ON DELETE CASCADE,
    item_id UUID REFERENCES knowledge_document_generation_items(id) ON DELETE CASCADE,
    event_type VARCHAR(120) NOT NULL,
    message TEXT NOT NULL,
    payload_json JSONB NOT NULL DEFAULT '{}'::jsonb,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_knowledge_document_generation_events_run
    ON knowledge_document_generation_events(run_id, created_at ASC);
