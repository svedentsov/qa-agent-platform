ALTER TABLE knowledge_pages
    ADD COLUMN IF NOT EXISTS source_file_id UUID REFERENCES file_metadata(id) ON DELETE SET NULL;

CREATE UNIQUE INDEX IF NOT EXISTS idx_knowledge_pages_source_file_id
    ON knowledge_pages(source_file_id)
    WHERE source_file_id IS NOT NULL;

COMMENT ON COLUMN knowledge_pages.source_file_id IS 'ID загруженного файла, из которого была создана редактируемая страница базы знаний.';
