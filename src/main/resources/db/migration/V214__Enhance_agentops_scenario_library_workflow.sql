-- Scenario Library operational extensions:
-- saved views, editable quality policy metadata, normalized datasets, version history and snapshot storage.

ALTER TABLE IF EXISTS agentops_scenario_package_metadata
    ADD COLUMN IF NOT EXISTS review_sla_hours INTEGER NOT NULL DEFAULT 72,
    ADD COLUMN IF NOT EXISTS stale_after_days INTEGER NOT NULL DEFAULT 14,
    ADD COLUMN IF NOT EXISTS approval_reason_code VARCHAR(120),
    ADD COLUMN IF NOT EXISTS quality_gate_proposal JSONB NOT NULL DEFAULT '{}'::jsonb;

ALTER TABLE IF EXISTS agentops_scenario_package_approval_events
    ADD COLUMN IF NOT EXISTS reason_code VARCHAR(120),
    ADD COLUMN IF NOT EXISTS sla_due_at TIMESTAMPTZ;

CREATE TABLE IF NOT EXISTS agentops_scenario_package_datasets (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    package_id UUID NOT NULL REFERENCES agentops_scenario_packages(id) ON DELETE CASCADE,
    code VARCHAR(180) NOT NULL,
    name VARCHAR(255),
    kind VARCHAR(120),
    role VARCHAR(120),
    version VARCHAR(80),
    status VARCHAR(80),
    records INTEGER,
    source VARCHAR(120) NOT NULL DEFAULT 'metadata',
    metadata JSONB NOT NULL DEFAULT '{}'::jsonb,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT ux_agentops_scenario_package_datasets_package_code UNIQUE (package_id, code)
);

INSERT INTO agentops_scenario_package_datasets (
    package_id,
    code,
    name,
    kind,
    role,
    version,
    status,
    records,
    source,
    metadata
)
SELECT
    metadata.package_id,
    COALESCE(NULLIF(ref.value ->> 'code', ''), CONCAT('dataset-', ref.ordinality)),
    NULLIF(ref.value ->> 'name', ''),
    NULLIF(ref.value ->> 'kind', ''),
    NULLIF(ref.value ->> 'role', ''),
    NULLIF(ref.value ->> 'version', ''),
    NULLIF(ref.value ->> 'status', ''),
    CASE
        WHEN ref.value ? 'records' AND (ref.value ->> 'records') ~ '^[0-9]+$'
            THEN (ref.value ->> 'records')::integer
        ELSE NULL
    END,
    'metadata',
    ref.value
FROM agentops_scenario_package_metadata metadata
CROSS JOIN LATERAL jsonb_array_elements(COALESCE(metadata.dataset_refs, '[]'::jsonb)) WITH ORDINALITY AS ref(value, ordinality)
WHERE jsonb_typeof(COALESCE(metadata.dataset_refs, '[]'::jsonb)) = 'array'
  AND COALESCE(NULLIF(ref.value ->> 'code', ''), '') <> ''
ON CONFLICT (package_id, code) DO UPDATE
SET name = EXCLUDED.name,
    kind = EXCLUDED.kind,
    role = EXCLUDED.role,
    version = EXCLUDED.version,
    status = EXCLUDED.status,
    records = EXCLUDED.records,
    metadata = EXCLUDED.metadata,
    updated_at = NOW();

CREATE TABLE IF NOT EXISTS agentops_scenario_library_saved_views (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    owner VARCHAR(255) NOT NULL,
    name VARCHAR(160) NOT NULL,
    description TEXT,
    filters JSONB NOT NULL DEFAULT '{}'::jsonb,
    shared BOOLEAN NOT NULL DEFAULT FALSE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT ux_agentops_scenario_library_saved_views_owner_name UNIQUE (owner, name)
);

CREATE TABLE IF NOT EXISTS agentops_scenario_package_versions (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    package_id UUID NOT NULL REFERENCES agentops_scenario_packages(id) ON DELETE CASCADE,
    version VARCHAR(80) NOT NULL,
    change_type VARCHAR(80) NOT NULL,
    actor VARCHAR(255),
    summary TEXT,
    metadata JSONB NOT NULL DEFAULT '{}'::jsonb,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS agentops_scenario_package_daily_snapshots (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    package_id UUID NOT NULL REFERENCES agentops_scenario_packages(id) ON DELETE CASCADE,
    snapshot_date DATE NOT NULL,
    scenario_count INTEGER NOT NULL DEFAULT 0,
    coverage NUMERIC(8,2),
    average_score NUMERIC(8,2),
    runs_count INTEGER NOT NULL DEFAULT 0,
    failed_count INTEGER NOT NULL DEFAULT 0,
    flaky_scenario_count INTEGER NOT NULL DEFAULT 0,
    metadata JSONB NOT NULL DEFAULT '{}'::jsonb,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT ux_agentops_scenario_package_daily_snapshots_package_date UNIQUE (package_id, snapshot_date)
);

INSERT INTO agentops_scenario_package_versions (
    package_id,
    version,
    change_type,
    actor,
    summary,
    metadata
)
SELECT
    metadata.package_id,
    COALESCE(metadata.version, 'v1.0.0'),
    'backfill',
    'system',
    'Первичная версия пакета до расширения Scenario Library',
    jsonb_build_object(
        'lifecycleStatus', metadata.lifecycle_status,
        'approvalStatus', metadata.approval_status,
        'qualityGateProfileCode', metadata.quality_gate_profile_code
    )
FROM agentops_scenario_package_metadata metadata
WHERE NOT EXISTS (
    SELECT 1
    FROM agentops_scenario_package_versions versions
    WHERE versions.package_id = metadata.package_id
);

CREATE INDEX IF NOT EXISTS idx_agentops_scenario_packages_domain
    ON agentops_scenario_packages(domain_code);

CREATE INDEX IF NOT EXISTS idx_agentops_scenario_package_metadata_profile
    ON agentops_scenario_package_metadata(quality_gate_profile_code);

CREATE INDEX IF NOT EXISTS idx_agentops_scenario_package_metadata_owner_lower
    ON agentops_scenario_package_metadata(LOWER(owner));

CREATE INDEX IF NOT EXISTS idx_agentops_scenario_package_metadata_attention_policy
    ON agentops_scenario_package_metadata USING GIN (attention_policy);

CREATE INDEX IF NOT EXISTS idx_agentops_scenario_package_datasets_package
    ON agentops_scenario_package_datasets(package_id, role, code);

CREATE INDEX IF NOT EXISTS idx_agentops_scenario_library_saved_views_owner
    ON agentops_scenario_library_saved_views(owner, updated_at DESC);

CREATE INDEX IF NOT EXISTS idx_agentops_scenario_package_versions_package
    ON agentops_scenario_package_versions(package_id, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_agentops_scenario_package_daily_snapshots_package_date
    ON agentops_scenario_package_daily_snapshots(package_id, snapshot_date DESC);
