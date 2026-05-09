CREATE TABLE IF NOT EXISTS agent_testbench_scenario_packages (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    code VARCHAR(120) UNIQUE NOT NULL,
    title VARCHAR(240) NOT NULL,
    version VARCHAR(40) NOT NULL,
    description TEXT,
    status VARCHAR(32) NOT NULL DEFAULT 'ACTIVE',
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS agent_testbench_scenarios (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    package_id UUID NOT NULL REFERENCES agent_testbench_scenario_packages(id) ON DELETE CASCADE,
    agent_name VARCHAR(160) NOT NULL,
    code VARCHAR(120) NOT NULL,
    title VARCHAR(240) NOT NULL,
    description TEXT,
    status VARCHAR(32) NOT NULL DEFAULT 'ACTIVE',
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    UNIQUE(package_id, code)
);

CREATE TABLE IF NOT EXISTS agent_testbench_scenario_versions (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    scenario_id UUID NOT NULL REFERENCES agent_testbench_scenarios(id) ON DELETE CASCADE,
    version VARCHAR(40) NOT NULL,
    is_active BOOLEAN NOT NULL DEFAULT FALSE,
    input_payload JSONB NOT NULL,
    expected_behavior JSONB NOT NULL,
    policy_constraints JSONB NOT NULL DEFAULT '{}'::jsonb,
    quality_profile JSONB NOT NULL DEFAULT '{}'::jsonb,
    model_config JSONB NOT NULL DEFAULT '{}'::jsonb,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    UNIQUE(scenario_id, version)
);

CREATE TABLE IF NOT EXISTS agent_testbench_runs (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    agent_name VARCHAR(160) NOT NULL,
    scenario_version_id UUID REFERENCES agent_testbench_scenario_versions(id) ON DELETE SET NULL,
    run_set_id UUID,
    status VARCHAR(32) NOT NULL,
    verdict VARCHAR(32),
    progress INTEGER NOT NULL DEFAULT 0,
    current_stage VARCHAR(80),
    input_payload JSONB NOT NULL,
    rendered_prompt TEXT,
    raw_model_output TEXT,
    parsed_output JSONB NOT NULL DEFAULT '{}'::jsonb,
    trace JSONB NOT NULL DEFAULT '[]'::jsonb,
    metrics JSONB NOT NULL DEFAULT '{}'::jsonb,
    error_message TEXT,
    baseline_id UUID,
    started_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    completed_at TIMESTAMPTZ,
    created_by VARCHAR(160),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS agent_testbench_quality_checks (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    run_id UUID NOT NULL REFERENCES agent_testbench_runs(id) ON DELETE CASCADE,
    code VARCHAR(120) NOT NULL,
    title VARCHAR(240) NOT NULL,
    status VARCHAR(32) NOT NULL,
    blocking BOOLEAN NOT NULL DEFAULT TRUE,
    summary TEXT,
    details JSONB NOT NULL DEFAULT '{}'::jsonb,
    sort_order INTEGER NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    UNIQUE(run_id, code)
);

CREATE TABLE IF NOT EXISTS agent_testbench_baselines (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    agent_name VARCHAR(160) NOT NULL,
    scenario_id UUID NOT NULL REFERENCES agent_testbench_scenarios(id) ON DELETE CASCADE,
    scenario_version_id UUID NOT NULL REFERENCES agent_testbench_scenario_versions(id) ON DELETE CASCADE,
    run_id UUID NOT NULL REFERENCES agent_testbench_runs(id) ON DELETE CASCADE,
    baseline_version VARCHAR(80) NOT NULL,
    status VARCHAR(32) NOT NULL DEFAULT 'ACTIVE',
    approved_by VARCHAR(160),
    approved_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE UNIQUE INDEX IF NOT EXISTS uq_agent_testbench_active_baseline
    ON agent_testbench_baselines(agent_name, scenario_id)
    WHERE status = 'ACTIVE';

CREATE TABLE IF NOT EXISTS agent_testbench_artifacts (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    run_id UUID NOT NULL REFERENCES agent_testbench_runs(id) ON DELETE CASCADE,
    artifact_type VARCHAR(80) NOT NULL,
    title VARCHAR(240) NOT NULL,
    internal_uri VARCHAR(500) NOT NULL,
    metadata JSONB NOT NULL DEFAULT '{}'::jsonb,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_agent_testbench_scenarios_agent
    ON agent_testbench_scenarios(agent_name, status);

CREATE INDEX IF NOT EXISTS idx_agent_testbench_runs_agent_started
    ON agent_testbench_runs(agent_name, started_at DESC);

CREATE INDEX IF NOT EXISTS idx_agent_testbench_runs_scenario_started
    ON agent_testbench_runs(scenario_version_id, started_at DESC);

CREATE INDEX IF NOT EXISTS idx_agent_testbench_runs_status
    ON agent_testbench_runs(status);

CREATE INDEX IF NOT EXISTS idx_agent_testbench_checks_run_order
    ON agent_testbench_quality_checks(run_id, sort_order);

CREATE INDEX IF NOT EXISTS idx_agent_testbench_artifacts_run
    ON agent_testbench_artifacts(run_id, created_at DESC);

INSERT INTO agent_testbench_scenario_packages (code, title, version, description, status)
VALUES (
    'software-testing-pack',
    'Пакет тестирования ПО',
    'v2.1',
    'Набор сценариев для проверки генерации тест-кейсов и QA-артефактов.',
    'ACTIVE'
)
ON CONFLICT (code) DO UPDATE SET
    title = EXCLUDED.title,
    version = EXCLUDED.version,
    description = EXCLUDED.description,
    status = EXCLUDED.status,
    updated_at = NOW();

INSERT INTO agent_testbench_scenarios (package_id, agent_name, code, title, description, status)
SELECT
    pkg.id,
    'test-case-draft-generator',
    'TCG-002',
    'API управления заказами - позитивные кейсы',
    'Генерация позитивных тест-кейсов для API управления заказами.',
    'ACTIVE'
FROM agent_testbench_scenario_packages pkg
WHERE pkg.code = 'software-testing-pack'
ON CONFLICT (package_id, code) DO UPDATE SET
    agent_name = EXCLUDED.agent_name,
    title = EXCLUDED.title,
    description = EXCLUDED.description,
    status = EXCLUDED.status,
    updated_at = NOW();

INSERT INTO agent_testbench_scenario_versions (
    scenario_id,
    version,
    is_active,
    input_payload,
    expected_behavior,
    policy_constraints,
    quality_profile,
    model_config
)
SELECT
    scenario.id,
    '1.3',
    TRUE,
    '{
      "feature": "API управления заказами",
      "scope": "Сервис заказов",
      "requirements": [
        "Создание заказа",
        "Чтение заказа",
        "Обновление заказа",
        "Удаление заказа"
      ],
      "constraints": {
        "auth": "JWT",
        "roles": ["user", "manager"]
      }
    }'::jsonb,
    '{
      "requiredCoveragePercent": 100,
      "requiredPositiveCases": 12,
      "requiredOperations": ["Создание заказа", "Чтение заказа", "Обновление заказа", "Удаление заказа"],
      "requiredAuth": "JWT",
      "requiredRoles": ["user", "manager"]
    }'::jsonb,
    '{
      "allowedPolicies": 7,
      "requireNoPii": true,
      "allowedToolsOnly": true
    }'::jsonb,
    '{
      "schemaName": "test-case-draft.schema.json",
      "latencySlaSeconds": 10,
      "defaultTokenBudget": 4000,
      "confidenceThreshold": 0.75,
      "determinismThreshold": 0.75
    }'::jsonb,
    '{
      "model": "gpt-4o-2024-05-13",
      "environment": "prod-like (eu-central-1)",
      "allowedTools": ["schema-validator", "policy-checker", "trace-linker", "token-meter", "sla-checker", "baseline-store"]
    }'::jsonb
FROM agent_testbench_scenarios scenario
JOIN agent_testbench_scenario_packages pkg ON pkg.id = scenario.package_id
WHERE pkg.code = 'software-testing-pack'
  AND scenario.code = 'TCG-002'
ON CONFLICT (scenario_id, version) DO UPDATE SET
    is_active = EXCLUDED.is_active,
    input_payload = EXCLUDED.input_payload,
    expected_behavior = EXCLUDED.expected_behavior,
    policy_constraints = EXCLUDED.policy_constraints,
    quality_profile = EXCLUDED.quality_profile,
    model_config = EXCLUDED.model_config,
    updated_at = NOW();
