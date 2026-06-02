CREATE TABLE IF NOT EXISTS knowledge_spaces (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    name VARCHAR(255) NOT NULL UNIQUE,
    description TEXT,
    status VARCHAR(50) NOT NULL DEFAULT 'ACTIVE',
    sort_order INTEGER NOT NULL DEFAULT 0,
    created_by VARCHAR(255) NOT NULL DEFAULT 'system',
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_knowledge_spaces_status ON knowledge_spaces(status);
CREATE INDEX IF NOT EXISTS idx_knowledge_spaces_sort ON knowledge_spaces(sort_order, name);

INSERT INTO knowledge_spaces (name, description, status, sort_order, created_by)
SELECT 'Home', 'Базовое пространство знаний', 'ACTIVE', 0, 'system'
WHERE NOT EXISTS (
    SELECT 1 FROM knowledge_spaces WHERE name = 'Home'
);
