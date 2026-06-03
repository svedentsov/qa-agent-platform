ALTER TABLE knowledge_pages
    ADD COLUMN IF NOT EXISTS requirement_type VARCHAR(40),
    ADD COLUMN IF NOT EXISTS requirement_priority VARCHAR(40),
    ADD COLUMN IF NOT EXISTS classification_confidence DOUBLE PRECISION,
    ADD COLUMN IF NOT EXISTS classification_reason TEXT;

ALTER TABLE knowledge_pages
    DROP CONSTRAINT IF EXISTS chk_knowledge_pages_requirement_type,
    DROP CONSTRAINT IF EXISTS chk_knowledge_pages_requirement_priority,
    DROP CONSTRAINT IF EXISTS chk_knowledge_pages_classification_confidence;

ALTER TABLE knowledge_pages
    ADD CONSTRAINT chk_knowledge_pages_requirement_type
        CHECK (
            requirement_type IS NULL
            OR requirement_type IN (
                'FUNCTIONAL',
                'NON_FUNCTIONAL',
                'BUSINESS_RULE',
                'CONSTRAINT',
                'SECURITY',
                'PERFORMANCE',
                'USABILITY',
                'AVAILABILITY'
            )
        ),
    ADD CONSTRAINT chk_knowledge_pages_requirement_priority
        CHECK (
            requirement_priority IS NULL
            OR requirement_priority IN ('CRITICAL', 'HIGH', 'MEDIUM', 'LOW', 'OPTIONAL')
        ),
    ADD CONSTRAINT chk_knowledge_pages_classification_confidence
        CHECK (
            classification_confidence IS NULL
            OR (classification_confidence >= 0.0 AND classification_confidence <= 1.0)
        );

CREATE INDEX IF NOT EXISTS idx_knowledge_pages_requirement_type
    ON knowledge_pages(requirement_type)
    WHERE requirement_type IS NOT NULL;

CREATE INDEX IF NOT EXISTS idx_knowledge_pages_requirement_priority
    ON knowledge_pages(requirement_priority)
    WHERE requirement_priority IS NOT NULL;

COMMENT ON COLUMN knowledge_pages.requirement_type IS 'Requirement classification for decomposed test-model source pages.';
COMMENT ON COLUMN knowledge_pages.requirement_priority IS 'Requirement priority for decomposed test-model source pages.';
COMMENT ON COLUMN knowledge_pages.classification_confidence IS 'AI confidence for requirement type and priority classification, from 0.0 to 1.0.';
COMMENT ON COLUMN knowledge_pages.classification_reason IS 'Short rationale for requirement classification.';
