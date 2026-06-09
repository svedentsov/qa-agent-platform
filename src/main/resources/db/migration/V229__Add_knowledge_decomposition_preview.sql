ALTER TABLE knowledge_decomposition_runs
    ADD COLUMN IF NOT EXISTS run_mode VARCHAR(40) NOT NULL DEFAULT 'PERSIST',
    ADD COLUMN IF NOT EXISTS preview_only BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN IF NOT EXISTS generate_drafts BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN IF NOT EXISTS quality_status VARCHAR(40),
    ADD COLUMN IF NOT EXISTS quality_score DOUBLE PRECISION,
    ADD COLUMN IF NOT EXISTS token_input BIGINT NOT NULL DEFAULT 0,
    ADD COLUMN IF NOT EXISTS token_output BIGINT NOT NULL DEFAULT 0,
    ADD COLUMN IF NOT EXISTS llm_cost_estimate NUMERIC(14, 6),
    ADD COLUMN IF NOT EXISTS cancelled_at TIMESTAMP WITH TIME ZONE,
    ADD COLUMN IF NOT EXISTS approved_by VARCHAR(255),
    ADD COLUMN IF NOT EXISTS approved_at TIMESTAMP WITH TIME ZONE;

ALTER TABLE knowledge_decomposition_runs
    DROP CONSTRAINT IF EXISTS chk_knowledge_decomposition_runs_run_mode,
    DROP CONSTRAINT IF EXISTS chk_knowledge_decomposition_runs_quality_status,
    DROP CONSTRAINT IF EXISTS chk_knowledge_decomposition_runs_quality_score;

ALTER TABLE knowledge_decomposition_runs
    ADD CONSTRAINT chk_knowledge_decomposition_runs_run_mode
        CHECK (run_mode IN ('PREVIEW', 'PERSIST', 'REGENERATE', 'GENERATE_DRAFTS', 'REVIEW_ONLY')),
    ADD CONSTRAINT chk_knowledge_decomposition_runs_quality_status
        CHECK (
            quality_status IS NULL
            OR quality_status IN ('PASS', 'PASS_WITH_WARNINGS', 'REQUIRES_REVIEW', 'FAIL')
        ),
    ADD CONSTRAINT chk_knowledge_decomposition_runs_quality_score
        CHECK (
            quality_score IS NULL
            OR (quality_score >= 0.0 AND quality_score <= 1.0)
        );

CREATE TABLE IF NOT EXISTS knowledge_analysis_fragments (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    run_id UUID NOT NULL REFERENCES knowledge_decomposition_runs(id) ON DELETE CASCADE,
    knowledge_page_id UUID REFERENCES knowledge_pages(id) ON DELETE SET NULL,
    source_page_id UUID REFERENCES knowledge_pages(id) ON DELETE SET NULL,
    source_file_id UUID,
    fragment_id VARCHAR(255) NOT NULL,
    fragment_type VARCHAR(80) NOT NULL,
    title VARCHAR(500) NOT NULL,
    content TEXT NOT NULL,
    source_path TEXT,
    source_order INTEGER,
    source_snippet TEXT,
    content_hash VARCHAR(128),
    test_model_source BOOLEAN NOT NULL DEFAULT TRUE,
    priority VARCHAR(40),
    confidence DOUBLE PRECISION,
    testability_score DOUBLE PRECISION,
    risk_score DOUBLE PRECISION,
    review_status VARCHAR(40) NOT NULL DEFAULT 'PENDING',
    metadata_json JSONB NOT NULL DEFAULT '{}'::jsonb,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uq_knowledge_analysis_fragments_run_fragment UNIQUE(run_id, fragment_id),
    CONSTRAINT chk_knowledge_analysis_fragments_type
        CHECK (fragment_type IN (
            'OVERVIEW',
            'FEATURE_GOAL',
            'BUSINESS_RULE',
            'WORKFLOW',
            'INTEGRATION_FLOW',
            'INTEGRATION_EVENT',
            'API_CONTRACT',
            'CONFIGURATION',
            'DATA_CONTRACT',
            'TEST_DATA',
            'DEPENDENCY',
            'NON_FUNCTIONAL_REQUIREMENT',
            'OPEN_QUESTION',
            'REFERENCE',
            'REQUIREMENT'
        )),
    CONSTRAINT chk_knowledge_analysis_fragments_review_status
        CHECK (review_status IN ('PENDING', 'ACCEPTED', 'REJECTED', 'NEEDS_CHANGES')),
    CONSTRAINT chk_knowledge_analysis_fragments_confidence
        CHECK (confidence IS NULL OR (confidence >= 0.0 AND confidence <= 1.0)),
    CONSTRAINT chk_knowledge_analysis_fragments_testability
        CHECK (testability_score IS NULL OR (testability_score >= 0.0 AND testability_score <= 1.0)),
    CONSTRAINT chk_knowledge_analysis_fragments_risk
        CHECK (risk_score IS NULL OR (risk_score >= 0.0 AND risk_score <= 1.0))
);

CREATE TABLE IF NOT EXISTS knowledge_analysis_fragment_relations (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    run_id UUID NOT NULL REFERENCES knowledge_decomposition_runs(id) ON DELETE CASCADE,
    source_fragment_id UUID NOT NULL REFERENCES knowledge_analysis_fragments(id) ON DELETE CASCADE,
    target_fragment_id UUID NOT NULL REFERENCES knowledge_analysis_fragments(id) ON DELETE CASCADE,
    relation_type VARCHAR(80) NOT NULL,
    confidence DOUBLE PRECISION,
    reason TEXT,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT chk_knowledge_analysis_fragment_relations_type
        CHECK (relation_type IN (
            'DEPENDS_ON',
            'REFINES',
            'IMPLEMENTS',
            'PRODUCES_EVENT',
            'CONSUMES_EVENT',
            'USES_CONFIGURATION',
            'CALLS_API',
            'USES_TEST_DATA',
            'CONFLICTS_WITH',
            'DUPLICATES',
            'RELATED_TO'
        )),
    CONSTRAINT chk_knowledge_analysis_fragment_relations_confidence
        CHECK (confidence IS NULL OR (confidence >= 0.0 AND confidence <= 1.0))
);

CREATE TABLE IF NOT EXISTS knowledge_decomposition_run_events (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    run_id UUID NOT NULL REFERENCES knowledge_decomposition_runs(id) ON DELETE CASCADE,
    stage VARCHAR(100) NOT NULL,
    status VARCHAR(40) NOT NULL,
    message TEXT,
    payload_json JSONB NOT NULL DEFAULT '{}'::jsonb,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_knowledge_analysis_fragments_run
    ON knowledge_analysis_fragments(run_id, source_order ASC);

CREATE INDEX IF NOT EXISTS idx_knowledge_analysis_fragments_source_page
    ON knowledge_analysis_fragments(source_page_id)
    WHERE source_page_id IS NOT NULL;

CREATE INDEX IF NOT EXISTS idx_knowledge_analysis_fragments_type
    ON knowledge_analysis_fragments(fragment_type);

CREATE INDEX IF NOT EXISTS idx_knowledge_analysis_fragment_relations_run
    ON knowledge_analysis_fragment_relations(run_id);

CREATE INDEX IF NOT EXISTS idx_knowledge_decomposition_run_events_run_created
    ON knowledge_decomposition_run_events(run_id, created_at ASC);

COMMENT ON TABLE knowledge_analysis_fragments IS 'Typed analytics fragments extracted by decomposition preview and persisted runs.';
COMMENT ON TABLE knowledge_decomposition_run_events IS 'Timeline events for knowledge decomposition runs.';
