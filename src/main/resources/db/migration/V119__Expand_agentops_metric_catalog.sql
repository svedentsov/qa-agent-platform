ALTER TABLE agentops_metric_groups
    ADD COLUMN IF NOT EXISTS display_name_ru VARCHAR(255),
    ADD COLUMN IF NOT EXISTS display_name_en VARCHAR(255),
    ADD COLUMN IF NOT EXISTS parent_group_id UUID REFERENCES agentops_metric_groups(id),
    ADD COLUMN IF NOT EXISTS is_active BOOLEAN NOT NULL DEFAULT TRUE,
    ADD COLUMN IF NOT EXISTS metric_count_cache INTEGER,
    ADD COLUMN IF NOT EXISTS risk_weight NUMERIC(8, 3);

ALTER TABLE agentops_metric_definitions
    ADD COLUMN IF NOT EXISTS short_name VARCHAR(120),
    ADD COLUMN IF NOT EXISTS what_measures TEXT,
    ADD COLUMN IF NOT EXISTS signal_source VARCHAR(255),
    ADD COLUMN IF NOT EXISTS formula TEXT,
    ADD COLUMN IF NOT EXISTS formula_config JSONB NOT NULL DEFAULT '{}'::jsonb,
    ADD COLUMN IF NOT EXISTS normalization VARCHAR(80) NOT NULL DEFAULT 'min_max',
    ADD COLUMN IF NOT EXISTS pass_threshold NUMERIC(18, 6),
    ADD COLUMN IF NOT EXISTS warn_threshold NUMERIC(18, 6),
    ADD COLUMN IF NOT EXISTS fail_threshold NUMERIC(18, 6),
    ADD COLUMN IF NOT EXISTS default_hard_gate BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN IF NOT EXISTS status VARCHAR(40) NOT NULL DEFAULT 'active',
    ADD COLUMN IF NOT EXISTS owner VARCHAR(255),
    ADD COLUMN IF NOT EXISTS tags JSONB NOT NULL DEFAULT '[]'::jsonb,
    ADD COLUMN IF NOT EXISTS domains JSONB NOT NULL DEFAULT '[]'::jsonb,
    ADD COLUMN IF NOT EXISTS profiles JSONB NOT NULL DEFAULT '[]'::jsonb,
    ADD COLUMN IF NOT EXISTS examples JSONB NOT NULL DEFAULT '[]'::jsonb,
    ADD COLUMN IF NOT EXISTS source_confidence NUMERIC(6, 3),
    ADD COLUMN IF NOT EXISTS last_measured_at TIMESTAMPTZ,
    ADD COLUMN IF NOT EXISTS changed_by VARCHAR(255);

UPDATE agentops_metric_groups
SET display_name_en = COALESCE(display_name_en, name),
    display_name_ru = COALESCE(display_name_ru, name),
    is_active = TRUE
WHERE display_name_en IS NULL
   OR display_name_ru IS NULL;

UPDATE agentops_metric_definitions
SET short_name = COALESCE(short_name, name),
    what_measures = COALESCE(what_measures, description),
    signal_source = COALESCE(signal_source, source_type),
    formula = COALESCE(formula, code),
    normalization = COALESCE(normalization, 'min_max'),
    status = CASE WHEN is_active THEN COALESCE(status, 'active') ELSE 'archived' END,
    tags = CASE WHEN tags = '[]'::jsonb THEN jsonb_build_array(code) ELSE tags END,
    owner = COALESCE(owner, 'agentops'),
    changed_by = COALESCE(changed_by, 'system')
WHERE short_name IS NULL
   OR what_measures IS NULL
   OR signal_source IS NULL
   OR formula IS NULL
   OR owner IS NULL
   OR changed_by IS NULL;

CREATE INDEX IF NOT EXISTS idx_agentops_metric_definitions_status
    ON agentops_metric_definitions(status);

CREATE INDEX IF NOT EXISTS idx_agentops_metric_definitions_default_hard_gate
    ON agentops_metric_definitions(default_hard_gate);

CREATE INDEX IF NOT EXISTS idx_agentops_metric_definitions_tags_gin
    ON agentops_metric_definitions USING GIN(tags);

CREATE INDEX IF NOT EXISTS idx_agentops_metric_definitions_domains_gin
    ON agentops_metric_definitions USING GIN(domains);

CREATE INDEX IF NOT EXISTS idx_agentops_metric_definitions_profiles_gin
    ON agentops_metric_definitions USING GIN(profiles);

CREATE TABLE IF NOT EXISTS agentops_metric_scenarios (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    metric_id UUID NOT NULL REFERENCES agentops_metric_definitions(id) ON DELETE CASCADE,
    code VARCHAR(120) NOT NULL,
    name VARCHAR(255) NOT NULL,
    description TEXT,
    input_example JSONB NOT NULL DEFAULT '{}'::jsonb,
    expected_output JSONB NOT NULL DEFAULT '{}'::jsonb,
    sample_score NUMERIC(18, 6),
    sort_order INTEGER NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT ux_agentops_metric_scenarios_metric_code UNIQUE (metric_id, code)
);

CREATE TABLE IF NOT EXISTS agentops_metric_source_links (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    metric_id UUID NOT NULL REFERENCES agentops_metric_definitions(id) ON DELETE CASCADE,
    source_id UUID NOT NULL REFERENCES agentops_signal_sources(id) ON DELETE CASCADE,
    role VARCHAR(80) NOT NULL DEFAULT 'primary',
    confidence NUMERIC(6, 3),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT ux_agentops_metric_source_links_metric_source UNIQUE (metric_id, source_id, role)
);

CREATE TABLE IF NOT EXISTS agentops_metric_domain_links (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    metric_id UUID NOT NULL REFERENCES agentops_metric_definitions(id) ON DELETE CASCADE,
    domain_code VARCHAR(120) NOT NULL,
    domain_name VARCHAR(255) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT ux_agentops_metric_domain_links_metric_domain UNIQUE (metric_id, domain_code)
);

CREATE TABLE IF NOT EXISTS agentops_metric_profile_links (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    metric_id UUID NOT NULL REFERENCES agentops_metric_definitions(id) ON DELETE CASCADE,
    profile_code VARCHAR(120) NOT NULL,
    profile_name VARCHAR(255) NOT NULL,
    weight_hint NUMERIC(8, 3),
    hard_gate_hint BOOLEAN NOT NULL DEFAULT FALSE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT ux_agentops_metric_profile_links_metric_profile UNIQUE (metric_id, profile_code)
);

CREATE TABLE IF NOT EXISTS agentops_metric_threshold_profiles (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    metric_id UUID NOT NULL REFERENCES agentops_metric_definitions(id) ON DELETE CASCADE,
    profile_code VARCHAR(120) NOT NULL,
    pass_threshold NUMERIC(18, 6),
    warn_threshold NUMERIC(18, 6),
    fail_threshold NUMERIC(18, 6),
    hard_gate BOOLEAN NOT NULL DEFAULT FALSE,
    normalization VARCHAR(80),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT ux_agentops_metric_threshold_profiles_metric_profile UNIQUE (metric_id, profile_code)
);
