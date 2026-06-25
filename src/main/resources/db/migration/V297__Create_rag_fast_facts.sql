CREATE TABLE IF NOT EXISTS rag_fast_facts (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    document_id TEXT NOT NULL,
    source_name TEXT NOT NULL,
    source_type TEXT,
    source_version TEXT,
    entity TEXT NOT NULL,
    entity_normalized TEXT NOT NULL,
    attribute TEXT NOT NULL,
    value TEXT NOT NULL,
    confidence DOUBLE PRECISION NOT NULL DEFAULT 1.0,
    source_span TEXT NOT NULL,
    source_offset_start INTEGER,
    source_offset_end INTEGER,
    metadata JSONB DEFAULT '{}'::jsonb,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_rag_fast_facts_entity_attr
    ON rag_fast_facts(entity_normalized, attribute);

CREATE INDEX IF NOT EXISTS idx_rag_fast_facts_document_id
    ON rag_fast_facts(document_id);

CREATE INDEX IF NOT EXISTS idx_rag_fast_facts_source_type
    ON rag_fast_facts(source_type);

CREATE INDEX IF NOT EXISTS idx_rag_fast_facts_metadata
    ON rag_fast_facts USING GIN(metadata);

COMMENT ON TABLE rag_fast_facts IS 'Pre-extracted factual lookup index for RAG fast-path answers.';
