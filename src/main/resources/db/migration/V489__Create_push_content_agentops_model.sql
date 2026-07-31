-- AgentOps governance contract for Push Content Quality Gate.
--
-- The Push Quality domain remains the only score/verdict authority. The
-- AgentOps publisher copies the already persisted canonical score and verdict;
-- it must never ask AgentOps to calculate a competing decision.

DO $push_content_agentops_model$
BEGIN
    -- Push Quality supports a modular Flyway profile that starts at V467 and
    -- intentionally omits the AgentOps foundation. Keep that profile valid;
    -- the full application schema always has these relations.
    IF to_regclass('agentops_metric_definitions') IS NULL
        OR to_regclass('agentops_evaluation_models') IS NULL
        OR to_regclass('agentops_evaluation_model_versions') IS NULL
        OR to_regclass('agentops_evaluation_model_metric_rules') IS NULL THEN
        RETURN;
    END IF;

INSERT INTO agentops_metric_definitions (
    id,
    code,
    name,
    description,
    group_id,
    unit,
    value_type,
    direction,
    default_aggregation,
    source_type,
    short_name,
    what_measures,
    signal_source,
    formula,
    formula_config,
    normalization,
    pass_threshold,
    warn_threshold,
    fail_threshold,
    default_hard_gate,
    status,
    owner,
    tags,
    domains,
    profiles,
    examples,
    source_confidence,
    changed_by,
    is_active
)
VALUES (
    '48900000-0000-0000-0000-000000000001',
    'push_content_canonical_score',
    'Push content canonical score',
    'Canonical 0..100 score copied from a completed Push Quality batch run.',
    '10000000-0000-0000-0000-000000000001',
    'score',
    'decimal',
    'higher_is_better',
    'latest',
    'pushquality_adapter',
    'Push content score',
    'The immutable total score already calculated by PushEvaluationAggregator.',
    'push_evaluation_runs.total_score',
    'canonical_passthrough',
    '{"recalculationAllowed":false,"verdictSource":"push_evaluation_runs.verdict"}'::jsonb,
    'identity',
    80.000000,
    60.000000,
    0.000000,
    FALSE,
    'active',
    'pushquality',
    '["push-content","canonical","adapter-owned"]'::jsonb,
    '["push-content"]'::jsonb,
    '["push-content-v1"]'::jsonb,
    '[]'::jsonb,
    1.000,
    'system',
    FALSE
)
ON CONFLICT (code) DO UPDATE SET
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    group_id = EXCLUDED.group_id,
    unit = EXCLUDED.unit,
    value_type = EXCLUDED.value_type,
    direction = EXCLUDED.direction,
    default_aggregation = EXCLUDED.default_aggregation,
    source_type = EXCLUDED.source_type,
    short_name = EXCLUDED.short_name,
    what_measures = EXCLUDED.what_measures,
    signal_source = EXCLUDED.signal_source,
    formula = EXCLUDED.formula,
    formula_config = EXCLUDED.formula_config,
    normalization = EXCLUDED.normalization,
    pass_threshold = EXCLUDED.pass_threshold,
    warn_threshold = EXCLUDED.warn_threshold,
    fail_threshold = EXCLUDED.fail_threshold,
    default_hard_gate = EXCLUDED.default_hard_gate,
    status = EXCLUDED.status,
    owner = EXCLUDED.owner,
    tags = EXCLUDED.tags,
    domains = EXCLUDED.domains,
    profiles = EXCLUDED.profiles,
    examples = EXCLUDED.examples,
    source_confidence = EXCLUDED.source_confidence,
    changed_by = EXCLUDED.changed_by,
    -- This is an adapter-owned pass-through value, not a globally
    -- collectable metric. Keep it out of the active metric catalog.
    is_active = FALSE,
    updated_at = NOW();

INSERT INTO agentops_evaluation_models (
    id,
    project_id,
    name,
    description,
    status,
    draft_version_id,
    published_version_id,
    created_by,
    applicability_scope,
    response_language,
    profile_kind,
    profile_code,
    domain_code,
    inherits_from_model_id,
    is_base_profile,
    last_changed_by
)
VALUES (
    '48900000-0000-0000-0000-000000000002',
    NULL,
    'push-content-v1',
    'Governance projection of canonical Push Content Quality Gate decisions.',
    'active',
    NULL,
    '48900000-0000-0000-0000-000000000003',
    'system',
    'all_projects',
    'any',
    'evaluation_model',
    'push-content-v1',
    'push-content',
    NULL,
    FALSE,
    'system'
)
ON CONFLICT (id) DO UPDATE SET
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    status = EXCLUDED.status,
    draft_version_id = NULL,
    published_version_id = EXCLUDED.published_version_id,
    applicability_scope = EXCLUDED.applicability_scope,
    response_language = EXCLUDED.response_language,
    profile_kind = EXCLUDED.profile_kind,
    profile_code = EXCLUDED.profile_code,
    domain_code = EXCLUDED.domain_code,
    inherits_from_model_id = EXCLUDED.inherits_from_model_id,
    is_base_profile = EXCLUDED.is_base_profile,
    last_changed_by = EXCLUDED.last_changed_by,
    archived_at = NULL,
    updated_at = NOW();

INSERT INTO agentops_evaluation_model_versions (
    id,
    model_id,
    source_version_id,
    version,
    status,
    formula,
    normalization_config,
    verdict_thresholds,
    profile_policy_settings,
    created_by,
    published_at
)
VALUES (
    '48900000-0000-0000-0000-000000000003',
    '48900000-0000-0000-0000-000000000002',
    NULL,
    '1.0.0',
    'published',
    'weighted_sum',
    '{"mode":"precomputed","scoreSource":"push_evaluation_runs.total_score","verdictSource":"push_evaluation_runs.verdict","recalculationAllowed":false}'::jsonb,
    '{"pass":80,"warn":60,"fail":0}'::jsonb,
    '{"publisher":"pushquality","publication":"completed_batch_only","individualRevisionPublication":false}'::jsonb,
    'system',
    NOW()
)
ON CONFLICT (model_id, version) DO UPDATE SET
    status = EXCLUDED.status,
    formula = EXCLUDED.formula,
    normalization_config = EXCLUDED.normalization_config,
    verdict_thresholds = EXCLUDED.verdict_thresholds,
    profile_policy_settings = EXCLUDED.profile_policy_settings,
    published_at = COALESCE(
        agentops_evaluation_model_versions.published_at,
        EXCLUDED.published_at
    ),
    updated_at = NOW();

INSERT INTO agentops_evaluation_model_metric_rules (
    model_version_id,
    metric_id,
    group_id,
    weight_percent,
    min_value,
    target_value,
    warn_threshold,
    fail_threshold,
    aggregation,
    is_hard_gate,
    is_included,
    is_required,
    required_reason,
    sort_order
)
SELECT
    '48900000-0000-0000-0000-000000000003',
    definitions.id,
    definitions.group_id,
    100.000,
    0.000000,
    100.000000,
    60.000000,
    0.000000,
    'latest',
    FALSE,
    TRUE,
    TRUE,
    'A completed batch must have the canonical Push Quality score.',
    10
FROM agentops_metric_definitions definitions
WHERE definitions.code = 'push_content_canonical_score'
ON CONFLICT (model_version_id, metric_id) DO UPDATE SET
    group_id = EXCLUDED.group_id,
    weight_percent = EXCLUDED.weight_percent,
    min_value = EXCLUDED.min_value,
    target_value = EXCLUDED.target_value,
    warn_threshold = EXCLUDED.warn_threshold,
    fail_threshold = EXCLUDED.fail_threshold,
    aggregation = EXCLUDED.aggregation,
    is_hard_gate = EXCLUDED.is_hard_gate,
    is_included = EXCLUDED.is_included,
    is_required = EXCLUDED.is_required,
    required_reason = EXCLUDED.required_reason,
    sort_order = EXCLUDED.sort_order,
    updated_at = NOW();
END;
$push_content_agentops_model$;
