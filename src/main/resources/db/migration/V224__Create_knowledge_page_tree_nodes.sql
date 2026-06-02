CREATE TABLE IF NOT EXISTS knowledge_page_tree_nodes (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    space_id UUID NOT NULL REFERENCES knowledge_spaces(id) ON DELETE CASCADE,
    parent_id UUID REFERENCES knowledge_page_tree_nodes(id) ON DELETE CASCADE,
    item_type VARCHAR(20) NOT NULL,
    item_id UUID,
    title VARCHAR(500),
    sort_order INTEGER NOT NULL DEFAULT 0,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT chk_knowledge_page_tree_item_type
        CHECK (item_type IN ('PAGE', 'FILE', 'FOLDER')),
    CONSTRAINT chk_knowledge_page_tree_item_ref
        CHECK (
            (item_type = 'FOLDER' AND item_id IS NULL)
            OR (item_type <> 'FOLDER' AND item_id IS NOT NULL)
        ),
    CONSTRAINT uq_knowledge_page_tree_item
        UNIQUE (space_id, item_type, item_id)
);

CREATE INDEX IF NOT EXISTS idx_knowledge_page_tree_space_parent_sort
    ON knowledge_page_tree_nodes(space_id, parent_id, sort_order, title);

CREATE INDEX IF NOT EXISTS idx_knowledge_page_tree_item
    ON knowledge_page_tree_nodes(item_type, item_id);

INSERT INTO knowledge_page_tree_nodes (space_id, item_type, item_id, title, sort_order)
SELECT
    kp.space_id,
    'PAGE',
    kp.id,
    kp.title,
    ((ROW_NUMBER() OVER (PARTITION BY kp.space_id ORDER BY kp.updated_at DESC, kp.title ASC)) - 1) * 10
FROM knowledge_pages kp
WHERE kp.space_id IS NOT NULL
ON CONFLICT (space_id, item_type, item_id) DO NOTHING;

INSERT INTO knowledge_page_tree_nodes (space_id, item_type, item_id, title, sort_order)
SELECT
    fm.space_id,
    'FILE',
    fm.id,
    fm.file_name,
    (
        COALESCE((
            SELECT MAX(existing.sort_order)
            FROM knowledge_page_tree_nodes existing
            WHERE existing.space_id = fm.space_id
              AND existing.parent_id IS NULL
        ), -10)
        + (ROW_NUMBER() OVER (PARTITION BY fm.space_id ORDER BY fm.created_at DESC, fm.file_name ASC)) * 10
    )
FROM file_metadata fm
WHERE fm.space_id IS NOT NULL
ON CONFLICT (space_id, item_type, item_id) DO NOTHING;
