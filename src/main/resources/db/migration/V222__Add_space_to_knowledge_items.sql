ALTER TABLE knowledge_pages
    ADD COLUMN IF NOT EXISTS space_id UUID REFERENCES knowledge_spaces(id) ON DELETE SET NULL;

ALTER TABLE file_metadata
    ADD COLUMN IF NOT EXISTS space_id UUID REFERENCES knowledge_spaces(id) ON DELETE SET NULL;

CREATE INDEX IF NOT EXISTS idx_knowledge_pages_space ON knowledge_pages(space_id);
CREATE INDEX IF NOT EXISTS idx_file_metadata_space ON file_metadata(space_id);

UPDATE knowledge_pages kp
SET space_id = (
    SELECT ks.id
    FROM knowledge_spaces ks
    ORDER BY ks.sort_order ASC, ks.created_at ASC
    LIMIT 1
)
WHERE kp.space_id IS NULL;

UPDATE file_metadata fm
SET space_id = COALESCE(
    (SELECT kp.space_id
     FROM knowledge_pages kp
     WHERE kp.source_file_id = fm.id
       AND kp.space_id IS NOT NULL
     ORDER BY kp.updated_at DESC
     LIMIT 1),
    (SELECT ks.id
     FROM knowledge_spaces ks
     ORDER BY ks.sort_order ASC, ks.created_at ASC
     LIMIT 1)
)
WHERE fm.space_id IS NULL;
