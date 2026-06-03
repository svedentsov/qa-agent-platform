DROP INDEX IF EXISTS idx_knowledge_pages_source_file_id;

ALTER TABLE knowledge_pages
    ADD COLUMN IF NOT EXISTS source_fragment_id VARCHAR(128),
    ADD COLUMN IF NOT EXISTS source_fragment_type VARCHAR(50),
    ADD COLUMN IF NOT EXISTS source_path TEXT,
    ADD COLUMN IF NOT EXISTS source_order INTEGER,
    ADD COLUMN IF NOT EXISTS source_content_hash VARCHAR(128),
    ADD COLUMN IF NOT EXISTS decomposition_run_id UUID,
    ADD COLUMN IF NOT EXISTS test_model_source BOOLEAN DEFAULT FALSE;

ALTER TABLE knowledge_pages
    ALTER COLUMN source_fragment_type DROP NOT NULL,
    ALTER COLUMN test_model_source DROP NOT NULL,
    ALTER COLUMN test_model_source SET DEFAULT FALSE;

CREATE INDEX IF NOT EXISTS idx_knowledge_pages_source_file
    ON knowledge_pages(source_file_id)
    WHERE source_file_id IS NOT NULL;

CREATE INDEX IF NOT EXISTS idx_knowledge_pages_file_fragment_type
    ON knowledge_pages(source_file_id, source_fragment_type, source_order)
    WHERE source_file_id IS NOT NULL;

CREATE INDEX IF NOT EXISTS idx_knowledge_pages_file_content_hash
    ON knowledge_pages(source_file_id, source_content_hash)
    WHERE source_file_id IS NOT NULL AND source_content_hash IS NOT NULL;

CREATE INDEX IF NOT EXISTS idx_knowledge_pages_decomposition_run
    ON knowledge_pages(decomposition_run_id)
    WHERE decomposition_run_id IS NOT NULL;

CREATE TABLE IF NOT EXISTS knowledge_decomposition_runs (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    file_id UUID NOT NULL REFERENCES file_metadata(id) ON DELETE CASCADE,
    space_id UUID REFERENCES knowledge_spaces(id) ON DELETE SET NULL,
    status VARCHAR(32) NOT NULL DEFAULT 'QUEUED',
    requested_by VARCHAR(255),
    total_fragments INTEGER NOT NULL DEFAULT 0,
    created_count INTEGER NOT NULL DEFAULT 0,
    updated_count INTEGER NOT NULL DEFAULT 0,
    skipped_count INTEGER NOT NULL DEFAULT 0,
    error_count INTEGER NOT NULL DEFAULT 0,
    error_message TEXT,
    started_at TIMESTAMP WITH TIME ZONE,
    completed_at TIMESTAMP WITH TIME ZONE,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT chk_knowledge_decomposition_runs_status
        CHECK (status IN ('QUEUED', 'RUNNING', 'COMPLETED', 'FAILED', 'CANCELLED'))
);

ALTER TABLE knowledge_pages
    ADD CONSTRAINT fk_knowledge_pages_decomposition_run
    FOREIGN KEY (decomposition_run_id)
    REFERENCES knowledge_decomposition_runs(id)
    ON DELETE SET NULL;

CREATE INDEX IF NOT EXISTS idx_knowledge_decomposition_runs_file_created
    ON knowledge_decomposition_runs(file_id, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_knowledge_decomposition_runs_status
    ON knowledge_decomposition_runs(status, created_at DESC);

CREATE UNIQUE INDEX IF NOT EXISTS uq_knowledge_pages_file_fragment_id
    ON knowledge_pages(source_file_id, source_fragment_id)
    WHERE source_file_id IS NOT NULL AND source_fragment_id IS NOT NULL;

UPDATE knowledge_pages
SET source_fragment_type = COALESCE(source_fragment_type, 'FULL_FILE'),
    source_fragment_id = COALESCE(source_fragment_id, 'full-file'),
    source_order = COALESCE(source_order, 0),
    test_model_source = COALESCE(test_model_source, FALSE)
WHERE source_file_id IS NOT NULL;

COMMENT ON TABLE knowledge_decomposition_runs IS 'Runs of manual decomposition of large uploaded knowledge files into testable requirement fragments.';
COMMENT ON COLUMN knowledge_pages.source_fragment_type IS 'FULL_FILE for imported source page, REQUIREMENT for generated semantic requirement fragments.';
COMMENT ON COLUMN knowledge_pages.test_model_source IS 'Marks pages that should be preferred as sources for test model generation and traceability.';
