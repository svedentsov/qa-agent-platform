CREATE TABLE IF NOT EXISTS agentops_signal_contracts (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    code VARCHAR(160) NOT NULL UNIQUE,
    display_name VARCHAR(255) NOT NULL,
    description TEXT,
    source_id UUID REFERENCES agentops_signal_sources(id) ON DELETE SET NULL,
    owner VARCHAR(255),
    domain VARCHAR(120),
    status VARCHAR(40) NOT NULL DEFAULT 'active',
    current_version_id UUID,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    changed_by VARCHAR(255),
    CONSTRAINT chk_agentops_signal_contracts_status
        CHECK (status IN ('draft', 'active', 'deprecated', 'archived'))
);

CREATE INDEX IF NOT EXISTS idx_agentops_signal_contracts_source
    ON agentops_signal_contracts(source_id);

CREATE INDEX IF NOT EXISTS idx_agentops_signal_contracts_status
    ON agentops_signal_contracts(status);

CREATE INDEX IF NOT EXISTS idx_agentops_signal_contracts_domain
    ON agentops_signal_contracts(domain);

CREATE TABLE IF NOT EXISTS agentops_signal_contract_versions (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    contract_id UUID NOT NULL REFERENCES agentops_signal_contracts(id) ON DELETE CASCADE,
    version VARCHAR(50) NOT NULL,
    version_order INTEGER NOT NULL DEFAULT 0,
    lifecycle_status VARCHAR(40) NOT NULL DEFAULT 'draft',
    compatibility_status VARCHAR(40) NOT NULL DEFAULT 'unknown',
    validation_status VARCHAR(40) NOT NULL DEFAULT 'unknown',
    json_schema JSONB NOT NULL DEFAULT '{}'::jsonb,
    schema_hash VARCHAR(128),
    required_count INTEGER NOT NULL DEFAULT 0,
    field_count INTEGER NOT NULL DEFAULT 0,
    breaking_change_count INTEGER NOT NULL DEFAULT 0,
    previous_version_id UUID REFERENCES agentops_signal_contract_versions(id) ON DELETE SET NULL,
    change_summary JSONB NOT NULL DEFAULT '{}'::jsonb,
    published_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    changed_by VARCHAR(255),
    CONSTRAINT ux_agentops_signal_contract_versions_contract_version UNIQUE (contract_id, version),
    CONSTRAINT chk_agentops_signal_contract_versions_lifecycle
        CHECK (lifecycle_status IN ('draft', 'current', 'deprecated', 'archived')),
    CONSTRAINT chk_agentops_signal_contract_versions_compatibility
        CHECK (compatibility_status IN ('compatible', 'warning', 'breaking', 'unknown')),
    CONSTRAINT chk_agentops_signal_contract_versions_validation
        CHECK (validation_status IN ('valid', 'warning', 'error', 'unknown'))
);

ALTER TABLE agentops_signal_contracts
    ADD CONSTRAINT fk_agentops_signal_contracts_current_version
    FOREIGN KEY (current_version_id)
    REFERENCES agentops_signal_contract_versions(id)
    ON DELETE SET NULL;

CREATE INDEX IF NOT EXISTS idx_agentops_signal_contract_versions_contract
    ON agentops_signal_contract_versions(contract_id, version_order DESC);

CREATE INDEX IF NOT EXISTS idx_agentops_signal_contract_versions_status
    ON agentops_signal_contract_versions(lifecycle_status);

CREATE INDEX IF NOT EXISTS idx_agentops_signal_contract_versions_previous
    ON agentops_signal_contract_versions(previous_version_id);

CREATE TABLE IF NOT EXISTS agentops_signal_contract_fields (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    version_id UUID NOT NULL REFERENCES agentops_signal_contract_versions(id) ON DELETE CASCADE,
    field_path VARCHAR(320) NOT NULL,
    field_name VARCHAR(160) NOT NULL,
    parent_path VARCHAR(320),
    json_type VARCHAR(80) NOT NULL,
    format VARCHAR(80),
    is_required BOOLEAN NOT NULL DEFAULT FALSE,
    nullable BOOLEAN NOT NULL DEFAULT FALSE,
    enum_values JSONB NOT NULL DEFAULT '[]'::jsonb,
    description TEXT,
    source_signal_id UUID REFERENCES agentops_raw_signals(id) ON DELETE SET NULL,
    source_signal_code VARCHAR(160),
    sort_order INTEGER NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT ux_agentops_signal_contract_fields_version_path UNIQUE (version_id, field_path)
);

CREATE INDEX IF NOT EXISTS idx_agentops_signal_contract_fields_version
    ON agentops_signal_contract_fields(version_id, sort_order);

CREATE INDEX IF NOT EXISTS idx_agentops_signal_contract_fields_path
    ON agentops_signal_contract_fields(field_path);

CREATE INDEX IF NOT EXISTS idx_agentops_signal_contract_fields_signal
    ON agentops_signal_contract_fields(source_signal_id);

CREATE TABLE IF NOT EXISTS agentops_signal_contract_consumers (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    contract_id UUID NOT NULL REFERENCES agentops_signal_contracts(id) ON DELETE CASCADE,
    version_id UUID NOT NULL REFERENCES agentops_signal_contract_versions(id) ON DELETE CASCADE,
    consumer_type VARCHAR(80) NOT NULL,
    consumer_id UUID,
    consumer_code VARCHAR(160) NOT NULL,
    consumer_name VARCHAR(255),
    relation_role VARCHAR(80) NOT NULL DEFAULT 'uses',
    impact_level VARCHAR(40) NOT NULL DEFAULT 'low',
    requires_update BOOLEAN NOT NULL DEFAULT FALSE,
    details JSONB NOT NULL DEFAULT '{}'::jsonb,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT ux_agentops_signal_contract_consumers_scope UNIQUE (contract_id, version_id, consumer_type, consumer_code, relation_role)
);

CREATE INDEX IF NOT EXISTS idx_agentops_signal_contract_consumers_contract
    ON agentops_signal_contract_consumers(contract_id);

CREATE INDEX IF NOT EXISTS idx_agentops_signal_contract_consumers_version
    ON agentops_signal_contract_consumers(version_id);

CREATE INDEX IF NOT EXISTS idx_agentops_signal_contract_consumers_type
    ON agentops_signal_contract_consumers(consumer_type);

CREATE INDEX IF NOT EXISTS idx_agentops_signal_contract_consumers_update
    ON agentops_signal_contract_consumers(requires_update);

CREATE TABLE IF NOT EXISTS agentops_signal_contract_validation_runs (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    contract_id UUID NOT NULL REFERENCES agentops_signal_contracts(id) ON DELETE CASCADE,
    version_id UUID NOT NULL REFERENCES agentops_signal_contract_versions(id) ON DELETE CASCADE,
    run_scope VARCHAR(80) NOT NULL DEFAULT 'payload',
    status VARCHAR(40) NOT NULL DEFAULT 'passed',
    error_count INTEGER NOT NULL DEFAULT 0,
    warning_count INTEGER NOT NULL DEFAULT 0,
    sample_size INTEGER NOT NULL DEFAULT 0,
    started_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    completed_at TIMESTAMPTZ,
    created_by VARCHAR(255),
    context JSONB NOT NULL DEFAULT '{}'::jsonb,
    CONSTRAINT chk_agentops_signal_contract_validation_runs_status
        CHECK (status IN ('passed', 'warning', 'failed'))
);

CREATE INDEX IF NOT EXISTS idx_agentops_signal_contract_validation_runs_version
    ON agentops_signal_contract_validation_runs(version_id, completed_at DESC);

CREATE INDEX IF NOT EXISTS idx_agentops_signal_contract_validation_runs_contract
    ON agentops_signal_contract_validation_runs(contract_id, completed_at DESC);

CREATE TABLE IF NOT EXISTS agentops_signal_contract_validation_results (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    run_id UUID NOT NULL REFERENCES agentops_signal_contract_validation_runs(id) ON DELETE CASCADE,
    severity VARCHAR(40) NOT NULL,
    field_path VARCHAR(320),
    message TEXT NOT NULL,
    expected_value JSONB NOT NULL DEFAULT 'null'::jsonb,
    actual_value JSONB NOT NULL DEFAULT 'null'::jsonb,
    sample_ref VARCHAR(255),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT chk_agentops_signal_contract_validation_results_severity
        CHECK (severity IN ('error', 'warning'))
);

CREATE INDEX IF NOT EXISTS idx_agentops_signal_contract_validation_results_run
    ON agentops_signal_contract_validation_results(run_id, severity);

CREATE INDEX IF NOT EXISTS idx_agentops_signal_contract_validation_results_field
    ON agentops_signal_contract_validation_results(field_path);

INSERT INTO agentops_signal_contracts (
    code, display_name, description, source_id, owner, domain, status, changed_by
)
SELECT
    source.code || '_event',
    source.name || ' Event',
    COALESCE(source.description, source.name || ' signal event contract.'),
    source.id,
    source.owner,
    source.source_type,
    CASE WHEN source.is_active THEN 'active' ELSE 'deprecated' END,
    'agentops-signal-contract-seed'
FROM agentops_signal_sources source
ON CONFLICT (code) DO UPDATE SET
    display_name = EXCLUDED.display_name,
    description = EXCLUDED.description,
    source_id = EXCLUDED.source_id,
    owner = EXCLUDED.owner,
    domain = EXCLUDED.domain,
    status = EXCLUDED.status,
    changed_by = EXCLUDED.changed_by,
    updated_at = NOW();

INSERT INTO agentops_signal_contract_versions (
    contract_id, version, version_order, lifecycle_status, compatibility_status,
    validation_status, json_schema, schema_hash, change_summary, published_at, changed_by
)
SELECT
    contract.id,
    COALESCE(NULLIF(source.schema_version, ''), 'v1.0.0'),
    1,
    'current',
    'compatible',
    'valid',
    '{}'::jsonb,
    md5(contract.code || ':' || COALESCE(source.schema_version, 'v1.0.0')),
    '{"seededFrom":"agentops_signal_sources","added":0,"changed":0,"removed":0}'::jsonb,
    NOW(),
    'agentops-signal-contract-seed'
FROM agentops_signal_contracts contract
JOIN agentops_signal_sources source ON source.id = contract.source_id
ON CONFLICT (contract_id, version) DO UPDATE SET
    lifecycle_status = EXCLUDED.lifecycle_status,
    compatibility_status = EXCLUDED.compatibility_status,
    validation_status = EXCLUDED.validation_status,
    schema_hash = EXCLUDED.schema_hash,
    change_summary = EXCLUDED.change_summary,
    published_at = COALESCE(agentops_signal_contract_versions.published_at, EXCLUDED.published_at),
    changed_by = EXCLUDED.changed_by,
    updated_at = NOW();

UPDATE agentops_signal_contracts contract
SET current_version_id = version.id,
    updated_at = NOW()
FROM agentops_signal_contract_versions version
WHERE version.contract_id = contract.id
  AND version.lifecycle_status = 'current';

WITH base_fields(field_path, field_name, json_type, format, is_required, description, sort_order) AS (
    VALUES
    ('event_id', 'event_id', 'string', NULL, TRUE, 'Unique event identifier.', 10),
    ('timestamp', 'timestamp', 'string', 'date-time', TRUE, 'Event timestamp in UTC.', 20),
    ('run_id', 'run_id', 'string', NULL, FALSE, 'AgentOps run identifier.', 30),
    ('trace_id', 'trace_id', 'string', NULL, FALSE, 'Distributed trace identifier.', 40),
    ('span_id', 'span_id', 'string', NULL, FALSE, 'Span identifier within the trace.', 50)
)
INSERT INTO agentops_signal_contract_fields (
    version_id, field_path, field_name, json_type, format, is_required,
    description, source_signal_id, source_signal_code, sort_order
)
SELECT
    version.id,
    base_fields.field_path,
    base_fields.field_name,
    base_fields.json_type,
    base_fields.format,
    base_fields.is_required,
    base_fields.description,
    NULL,
    NULL,
    base_fields.sort_order
FROM agentops_signal_contract_versions version
JOIN agentops_signal_contracts contract ON contract.id = version.contract_id
JOIN base_fields ON TRUE
ON CONFLICT (version_id, field_path) DO UPDATE SET
    field_name = EXCLUDED.field_name,
    json_type = EXCLUDED.json_type,
    format = EXCLUDED.format,
    is_required = EXCLUDED.is_required,
    description = EXCLUDED.description,
    sort_order = EXCLUDED.sort_order;

INSERT INTO agentops_signal_contract_fields (
    version_id, field_path, field_name, json_type, format, is_required,
    description, source_signal_id, source_signal_code, sort_order
)
SELECT
    version.id,
    raw_signal.code,
    raw_signal.code,
    CASE
        WHEN raw_signal.data_type IN ('integer', 'long') THEN 'integer'
        WHEN raw_signal.data_type IN ('decimal', 'number', 'float', 'double') THEN 'number'
        WHEN raw_signal.data_type IN ('boolean', 'bool') THEN 'boolean'
        WHEN raw_signal.data_type IN ('object', 'array') THEN raw_signal.data_type
        ELSE 'string'
    END,
    NULL,
    raw_signal.is_required,
    raw_signal.description,
    raw_signal.id,
    raw_signal.code,
    100 + ROW_NUMBER() OVER (PARTITION BY version.id ORDER BY raw_signal.code)
FROM agentops_signal_contract_versions version
JOIN agentops_signal_contracts contract ON contract.id = version.contract_id
JOIN agentops_raw_signals raw_signal ON raw_signal.source_id = contract.source_id
ON CONFLICT (version_id, field_path) DO UPDATE SET
    field_name = EXCLUDED.field_name,
    json_type = EXCLUDED.json_type,
    is_required = EXCLUDED.is_required,
    description = EXCLUDED.description,
    source_signal_id = EXCLUDED.source_signal_id,
    source_signal_code = EXCLUDED.source_signal_code,
    sort_order = EXCLUDED.sort_order;

WITH field_schema AS (
    SELECT
        fields.version_id,
        COUNT(*)::integer AS field_count,
        COUNT(*) FILTER (WHERE fields.is_required)::integer AS required_count,
        COALESCE(
            jsonb_agg(fields.field_path ORDER BY fields.sort_order) FILTER (WHERE fields.is_required),
            '[]'::jsonb
        ) AS required_fields,
        jsonb_object_agg(
            fields.field_path,
            jsonb_strip_nulls(jsonb_build_object(
                'type', fields.json_type,
                'format', fields.format,
                'description', fields.description,
                'enum', CASE
                    WHEN jsonb_array_length(fields.enum_values) > 0 THEN fields.enum_values
                    ELSE NULL
                END
            ))
            ORDER BY fields.sort_order
        ) AS properties
    FROM agentops_signal_contract_fields fields
    GROUP BY fields.version_id
)
UPDATE agentops_signal_contract_versions version
SET field_count = field_schema.field_count,
    required_count = field_schema.required_count,
    json_schema = jsonb_build_object(
        '$schema', 'https://json-schema.org/draft/2020-12/schema',
        'title', contract.display_name || ' ' || version.version,
        'type', 'object',
        'required', field_schema.required_fields,
        'properties', field_schema.properties
    ),
    schema_hash = md5(field_schema.properties::text || field_schema.required_fields::text),
    updated_at = NOW()
FROM field_schema
CROSS JOIN agentops_signal_contracts contract
WHERE version.id = field_schema.version_id
  AND contract.id = version.contract_id;

INSERT INTO agentops_signal_contract_consumers (
    contract_id, version_id, consumer_type, consumer_id, consumer_code, consumer_name,
    relation_role, impact_level, details
)
SELECT
    contract.id,
    version.id,
    'metric',
    metric.id,
    metric.code,
    metric.name,
    link.role,
    CASE WHEN BOOL_OR(raw_signal.is_required) THEN 'medium' ELSE 'low' END,
    jsonb_build_object(
        'signalCodes', jsonb_agg(DISTINCT raw_signal.code ORDER BY raw_signal.code),
        'linkedSignalCount', COUNT(DISTINCT raw_signal.code),
        'maxConfidence', MAX(link.confidence)
    )
FROM agentops_signal_contracts contract
JOIN agentops_signal_contract_versions version ON version.id = contract.current_version_id
JOIN agentops_raw_signals raw_signal ON raw_signal.source_id = contract.source_id
JOIN agentops_raw_signal_metric_links link ON link.signal_id = raw_signal.id
JOIN agentops_metric_definitions metric ON metric.id = link.metric_id
GROUP BY contract.id, version.id, metric.id, metric.code, metric.name, link.role
ON CONFLICT (contract_id, version_id, consumer_type, consumer_code, relation_role) DO UPDATE SET
    consumer_name = EXCLUDED.consumer_name,
    impact_level = EXCLUDED.impact_level,
    details = EXCLUDED.details,
    updated_at = NOW();

INSERT INTO agentops_signal_contract_consumers (
    contract_id, version_id, consumer_type, consumer_id, consumer_code, consumer_name,
    relation_role, impact_level, details
)
SELECT DISTINCT
    contract.id,
    version.id,
    'quality_rule',
    quality_rule.id,
    quality_rule.code,
    quality_rule.name,
    'validates',
    CASE WHEN quality_rule.severity = 'critical' THEN 'high' WHEN quality_rule.severity = 'medium' THEN 'medium' ELSE 'low' END,
    jsonb_build_object('signalCode', quality_rule.signal_code, 'severity', quality_rule.severity, 'metricCodes', quality_rule.metric_codes)
FROM agentops_signal_contracts contract
JOIN agentops_signal_contract_versions version ON version.id = contract.current_version_id
JOIN agentops_raw_signals raw_signal ON raw_signal.source_id = contract.source_id
JOIN agentops_signal_quality_rules quality_rule ON quality_rule.signal_code = raw_signal.code
ON CONFLICT (contract_id, version_id, consumer_type, consumer_code, relation_role) DO UPDATE SET
    consumer_name = EXCLUDED.consumer_name,
    impact_level = EXCLUDED.impact_level,
    details = EXCLUDED.details,
    updated_at = NOW();

INSERT INTO agentops_signal_contract_consumers (
    contract_id, version_id, consumer_type, consumer_id, consumer_code, consumer_name,
    relation_role, impact_level, details
)
SELECT
    contract.id,
    version.id,
    'evaluation_profile',
    profile.id,
    profile.code,
    profile.name,
    'uses_rules',
    'medium',
    jsonb_build_object(
        'matchedRuleCodes', jsonb_agg(DISTINCT rule_codes.rule_code ORDER BY rule_codes.rule_code),
        'matchedRuleCount', COUNT(DISTINCT rule_codes.rule_code)
    )
FROM agentops_signal_contracts contract
JOIN agentops_signal_contract_versions version ON version.id = contract.current_version_id
JOIN agentops_raw_signals raw_signal ON raw_signal.source_id = contract.source_id
JOIN agentops_signal_quality_rules quality_rule ON quality_rule.signal_code = raw_signal.code
JOIN agentops_signal_quality_profiles profile ON TRUE
CROSS JOIN LATERAL jsonb_array_elements_text(profile.rule_codes) AS rule_codes(rule_code)
WHERE rule_codes.rule_code = quality_rule.code
GROUP BY contract.id, version.id, profile.id, profile.code, profile.name
ON CONFLICT (contract_id, version_id, consumer_type, consumer_code, relation_role) DO UPDATE SET
    consumer_name = EXCLUDED.consumer_name,
    impact_level = EXCLUDED.impact_level,
    details = EXCLUDED.details,
    updated_at = NOW();

INSERT INTO agentops_signal_contract_consumers (
    contract_id, version_id, consumer_type, consumer_id, consumer_code, consumer_name,
    relation_role, impact_level, details
)
SELECT
    contract.id,
    version.id,
    'source_health',
    source.id,
    source.code,
    source.name,
    'monitors',
    'low',
    jsonb_build_object('sourceType', source.source_type, 'schemaVersion', source.schema_version)
FROM agentops_signal_contracts contract
JOIN agentops_signal_contract_versions version ON version.id = contract.current_version_id
JOIN agentops_signal_sources source ON source.id = contract.source_id
ON CONFLICT (contract_id, version_id, consumer_type, consumer_code, relation_role) DO UPDATE SET
    consumer_name = EXCLUDED.consumer_name,
    details = EXCLUDED.details,
    updated_at = NOW();

WITH source_event_counts AS (
    SELECT
        contract.id AS contract_id,
        version.id AS version_id,
        COUNT(*) FILTER (WHERE event.severity IN ('high', 'critical'))::integer AS error_count,
        COUNT(*) FILTER (WHERE event.severity NOT IN ('high', 'critical'))::integer AS warning_count,
        COUNT(*)::integer AS sample_size
    FROM agentops_signal_contracts contract
    JOIN agentops_signal_contract_versions version ON version.id = contract.current_version_id
    JOIN agentops_signal_quality_events event ON event.source_id = contract.source_id
    WHERE event.resolved_at IS NULL
    GROUP BY contract.id, version.id
)
INSERT INTO agentops_signal_contract_validation_runs (
    contract_id, version_id, run_scope, status, error_count, warning_count,
    sample_size, started_at, completed_at, created_by, context
)
SELECT
    contract_id,
    version_id,
    'source_health',
    CASE WHEN error_count > 0 THEN 'failed' WHEN warning_count > 0 THEN 'warning' ELSE 'passed' END,
    error_count,
    warning_count,
    sample_size,
    NOW(),
    NOW(),
    'agentops-signal-contract-seed',
    jsonb_build_object('seededFrom', 'agentops_signal_quality_events')
FROM source_event_counts;

INSERT INTO agentops_signal_contract_validation_results (
    run_id, severity, field_path, message, expected_value, actual_value, sample_ref
)
SELECT
    run.id,
    CASE WHEN event.severity IN ('high', 'critical') THEN 'error' ELSE 'warning' END,
    event.payload ->> 'signalCode',
    event.title || COALESCE(': ' || event.description, ''),
    '"healthy"'::jsonb,
    to_jsonb(event.severity),
    event.id::text
FROM agentops_signal_contract_validation_runs run
JOIN agentops_signal_contracts contract ON contract.id = run.contract_id
JOIN agentops_signal_quality_events event ON event.source_id = contract.source_id
WHERE run.created_by = 'agentops-signal-contract-seed'
  AND event.resolved_at IS NULL;

WITH latest_status AS (
    SELECT DISTINCT ON (version.id)
        version.id AS version_id,
        CASE
            WHEN run.error_count > 0 THEN 'error'
            WHEN run.warning_count > 0 THEN 'warning'
            ELSE 'valid'
        END AS validation_status
    FROM agentops_signal_contract_versions version
    LEFT JOIN agentops_signal_contract_validation_runs run ON run.version_id = version.id
    ORDER BY version.id, run.completed_at DESC NULLS LAST
)
UPDATE agentops_signal_contract_versions version
SET validation_status = COALESCE(latest_status.validation_status, 'valid'),
    updated_at = NOW()
FROM latest_status
WHERE latest_status.version_id = version.id;
