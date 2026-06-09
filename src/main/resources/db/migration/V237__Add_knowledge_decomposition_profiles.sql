ALTER TABLE knowledge_decomposition_runs
    ADD COLUMN IF NOT EXISTS profile_id UUID,
    ADD COLUMN IF NOT EXISTS profile_version_id UUID;

CREATE TABLE IF NOT EXISTS knowledge_decomposition_profiles (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    name VARCHAR(255) NOT NULL,
    description TEXT,
    domain VARCHAR(100),
    status VARCHAR(40) NOT NULL DEFAULT 'DRAFT',
    published_version_id UUID,
    created_by VARCHAR(255),
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT chk_knowledge_decomposition_profiles_status
        CHECK (status IN ('DRAFT', 'ACTIVE', 'ARCHIVED'))
);

CREATE TABLE IF NOT EXISTS knowledge_decomposition_profile_versions (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    profile_id UUID NOT NULL REFERENCES knowledge_decomposition_profiles(id) ON DELETE CASCADE,
    version INTEGER NOT NULL,
    config_json JSONB NOT NULL DEFAULT '{}'::jsonb,
    status VARCHAR(40) NOT NULL DEFAULT 'DRAFT',
    created_by VARCHAR(255),
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uq_knowledge_decomposition_profile_versions UNIQUE(profile_id, version),
    CONSTRAINT chk_knowledge_decomposition_profile_versions_status
        CHECK (status IN ('DRAFT', 'ACTIVE', 'ARCHIVED'))
);

ALTER TABLE knowledge_decomposition_profiles
    DROP CONSTRAINT IF EXISTS fk_knowledge_decomposition_profiles_published_version;

ALTER TABLE knowledge_decomposition_profiles
    ADD CONSTRAINT fk_knowledge_decomposition_profiles_published_version
        FOREIGN KEY (published_version_id)
        REFERENCES knowledge_decomposition_profile_versions(id)
        ON DELETE SET NULL;

ALTER TABLE knowledge_decomposition_runs
    DROP CONSTRAINT IF EXISTS fk_knowledge_decomposition_runs_profile,
    DROP CONSTRAINT IF EXISTS fk_knowledge_decomposition_runs_profile_version;

ALTER TABLE knowledge_decomposition_runs
    ADD CONSTRAINT fk_knowledge_decomposition_runs_profile
        FOREIGN KEY (profile_id)
        REFERENCES knowledge_decomposition_profiles(id)
        ON DELETE SET NULL,
    ADD CONSTRAINT fk_knowledge_decomposition_runs_profile_version
        FOREIGN KEY (profile_version_id)
        REFERENCES knowledge_decomposition_profile_versions(id)
        ON DELETE SET NULL;

CREATE INDEX IF NOT EXISTS idx_knowledge_decomposition_profiles_status
    ON knowledge_decomposition_profiles(status, updated_at DESC);

CREATE INDEX IF NOT EXISTS idx_knowledge_decomposition_profile_versions_profile
    ON knowledge_decomposition_profile_versions(profile_id, version DESC);

INSERT INTO knowledge_decomposition_profiles (
    id,
    name,
    description,
    domain,
    status,
    created_by
)
VALUES (
    '8e8c29c2-7c70-4d0e-a06a-b9b30ef5ec4f',
    'Готовая к эксплуатации декомпозиция аналитики',
    'Профиль по умолчанию для структурной декомпозиции больших страниц аналитики на тестируемые фрагменты.',
    'Общий',
    'ACTIVE',
    'system'
)
ON CONFLICT (id) DO NOTHING;

INSERT INTO knowledge_decomposition_profile_versions (
    id,
    profile_id,
    version,
    status,
    created_by,
    config_json
)
VALUES (
    'd19b918b-9b8b-4e5b-bb35-f36c658489dd',
    '8e8c29c2-7c70-4d0e-a06a-b9b30ef5ec4f',
    1,
    'ACTIVE',
    'system',
    '{
      "schema": "knowledge-decomposition-profile/v1",
      "granularity": "HYBRID",
      "fragmentTypes": [
        "FEATURE_GOAL",
        "BUSINESS_RULE",
        "WORKFLOW",
        "INTEGRATION_FLOW",
        "INTEGRATION_EVENT",
        "API_CONTRACT",
        "CONFIGURATION",
        "DATA_CONTRACT",
        "TEST_DATA",
        "OPEN_QUESTION",
        "REFERENCE"
      ],
      "structure": {
        "preserveHeadingTree": true,
        "preserveTables": true,
        "preserveCodeBlocks": true,
        "maxSectionChars": 9000,
        "chunkOverlapChars": 1000
      },
      "agents": {
        "documentStructureAnalyst": true,
        "workflowExtractionSpecialist": true,
        "eventContractSpecialist": true,
        "apiContractSpecialist": true,
        "configurationSpecialist": true,
        "openQuestionDetector": true,
        "testabilityScorer": true,
        "riskPriorityScorer": true,
        "sourceCitationVerifier": true,
        "fragmentDeduplicationSpecialist": true,
        "coveragePlanner": true
      },
      "qualityGates": {
        "minCoverageScore": 0.85,
        "minCitationIntegrity": 0.95,
        "maxDuplicateRate": 0.08,
        "minAverageTestability": 0.7,
        "failOnBlockingOpenQuestions": false
      },
      "draftGeneration": {
        "enabled": true,
        "generatePerFragment": true,
        "defaultMaxDraftsPerFragment": 6
      },
      "humanReview": {
        "requiredBeforePersist": true,
        "requiredForLowConfidence": true,
        "lowConfidenceThreshold": 0.65
      },
      "limits": {
        "maxFragments": 200,
        "maxLlmCalls": 80,
        "maxEstimatedCost": 5.0
      }
    }'::jsonb
)
ON CONFLICT (profile_id, version) DO NOTHING;

UPDATE knowledge_decomposition_profiles
SET published_version_id = 'd19b918b-9b8b-4e5b-bb35-f36c658489dd',
    updated_at = CURRENT_TIMESTAMP
WHERE id = '8e8c29c2-7c70-4d0e-a06a-b9b30ef5ec4f'
  AND published_version_id IS NULL;

COMMENT ON TABLE knowledge_decomposition_profiles IS 'Версионируемые профили декомпозиции аналитики базы знаний, готовые к продуктовой эксплуатации.';
