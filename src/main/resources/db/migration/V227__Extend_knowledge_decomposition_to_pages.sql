ALTER TABLE knowledge_pages
    ADD COLUMN IF NOT EXISTS source_page_id UUID;

ALTER TABLE knowledge_pages
    DROP CONSTRAINT IF EXISTS fk_knowledge_pages_source_page;

ALTER TABLE knowledge_pages
    ADD CONSTRAINT fk_knowledge_pages_source_page
    FOREIGN KEY (source_page_id)
    REFERENCES knowledge_pages(id)
    ON DELETE SET NULL;

ALTER TABLE knowledge_decomposition_runs
    ADD COLUMN IF NOT EXISTS source_type VARCHAR(32),
    ADD COLUMN IF NOT EXISTS source_id UUID;

UPDATE knowledge_decomposition_runs
SET source_type = COALESCE(source_type, 'FILE'),
    source_id = COALESCE(source_id, file_id)
WHERE source_type IS NULL OR source_id IS NULL;

ALTER TABLE knowledge_decomposition_runs
    ALTER COLUMN file_id DROP NOT NULL,
    ALTER COLUMN source_type SET DEFAULT 'FILE';

ALTER TABLE knowledge_decomposition_runs
    DROP CONSTRAINT IF EXISTS chk_knowledge_decomposition_runs_source_type;

ALTER TABLE knowledge_decomposition_runs
    ADD CONSTRAINT chk_knowledge_decomposition_runs_source_type
    CHECK (source_type IN ('FILE', 'PAGE'));

CREATE INDEX IF NOT EXISTS idx_knowledge_pages_source_page
    ON knowledge_pages(source_page_id)
    WHERE source_page_id IS NOT NULL;

CREATE INDEX IF NOT EXISTS idx_knowledge_pages_page_fragment_type
    ON knowledge_pages(source_page_id, source_fragment_type, source_order)
    WHERE source_page_id IS NOT NULL;

CREATE INDEX IF NOT EXISTS idx_knowledge_pages_page_content_hash
    ON knowledge_pages(source_page_id, source_content_hash)
    WHERE source_page_id IS NOT NULL AND source_content_hash IS NOT NULL;

CREATE UNIQUE INDEX IF NOT EXISTS uq_knowledge_pages_page_fragment_id
    ON knowledge_pages(source_page_id, source_fragment_id)
    WHERE source_page_id IS NOT NULL AND source_fragment_id IS NOT NULL;

CREATE INDEX IF NOT EXISTS idx_knowledge_decomposition_runs_source_created
    ON knowledge_decomposition_runs(source_type, source_id, created_at DESC)
    WHERE source_type IS NOT NULL AND source_id IS NOT NULL;

COMMENT ON COLUMN knowledge_pages.source_page_id IS 'Knowledge page used as the source for generated semantic requirement fragments.';
COMMENT ON COLUMN knowledge_decomposition_runs.source_type IS 'Source type for decomposition runs: FILE or PAGE.';
COMMENT ON COLUMN knowledge_decomposition_runs.source_id IS 'Source id for decomposition runs; equals file_id for FILE runs and knowledge_pages.id for PAGE runs.';
