-- Project-scoped evaluator quality, annotation and governance model.
-- Searchable state stays typed; JSONB is reserved for immutable snapshots.

CREATE TABLE push_evaluator_quality_policy_versions
(
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL REFERENCES test_case_projects(id) ON DELETE RESTRICT,
    evaluator_code VARCHAR(120) NOT NULL,
    version_number BIGINT NOT NULL,
    status VARCHAR(16) NOT NULL,
    task_type VARCHAR(16) NOT NULL,
    risk_mode VARCHAR(24) NOT NULL,
    primary_metric VARCHAR(80) NOT NULL,
    policy_json JSONB NOT NULL,
    content_hash CHAR(64) NOT NULL,
    author_id VARCHAR(255) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    published_at TIMESTAMPTZ,
    retired_at TIMESTAMPTZ,

    CONSTRAINT uq_push_evaluator_quality_policy_version
        UNIQUE (project_id, evaluator_code, version_number),
    CONSTRAINT uq_push_evaluator_quality_policy_scope
        UNIQUE (id, project_id, evaluator_code),
    CONSTRAINT ck_push_evaluator_quality_policy_values CHECK (
        evaluator_code ~ '^[A-Z][A-Z0-9_]{1,119}$'
        AND version_number > 0
        AND status IN ('DRAFT', 'PUBLISHED', 'RETIRED')
        AND task_type IN ('BINARY', 'MULTICLASS', 'SCORE', 'HYBRID')
        AND risk_mode IN ('BALANCED', 'FN_SENSITIVE', 'FP_SENSITIVE')
        AND primary_metric ~ '^[A-Z][A-Z0-9_]{1,79}$'
        AND jsonb_typeof(policy_json) = 'object'
        AND content_hash ~ '^[0-9a-f]{64}$'
        AND btrim(author_id) <> ''
        AND (
            status = 'DRAFT'
            AND published_at IS NULL
            AND retired_at IS NULL
            OR status = 'PUBLISHED'
            AND published_at IS NOT NULL
            AND retired_at IS NULL
            OR status = 'RETIRED'
            AND published_at IS NOT NULL
            AND retired_at IS NOT NULL
            AND retired_at >= published_at
        )
    )
);

CREATE UNIQUE INDEX uq_push_evaluator_quality_policy_active
    ON push_evaluator_quality_policy_versions(project_id, evaluator_code)
    WHERE status = 'PUBLISHED';

CREATE TABLE push_quality_annotation_batches
(
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL REFERENCES test_case_projects(id) ON DELETE RESTRICT,
    evaluator_code VARCHAR(120) NOT NULL,
    policy_version_id UUID NOT NULL,
    source_type VARCHAR(32) NOT NULL,
    status VARCHAR(32) NOT NULL,
    sampling_frame_snapshot JSONB,
    sampling_frame_hash CHAR(64),
    selected_sample_manifest JSONB,
    selected_sample_hash CHAR(64),
    sampling_design_digest CHAR(64),
    target_size INTEGER,
    selected_size INTEGER NOT NULL DEFAULT 0,
    adjudicated_size INTEGER NOT NULL DEFAULT 0,
    remaining_labels INTEGER,
    retention_policy_version VARCHAR(80) NOT NULL,
    published_dataset_id UUID,
    published_revision_id UUID,
    aggregate_revision BIGINT NOT NULL DEFAULT 1,
    created_by VARCHAR(255) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,

    CONSTRAINT uq_push_quality_annotation_batch_scope
        UNIQUE (id, project_id, evaluator_code),
    CONSTRAINT fk_push_quality_annotation_batch_policy
        FOREIGN KEY (policy_version_id, project_id, evaluator_code)
        REFERENCES push_evaluator_quality_policy_versions(
            id, project_id, evaluator_code
        ) ON DELETE RESTRICT,
    CONSTRAINT fk_push_quality_annotation_batch_revision
        FOREIGN KEY (published_revision_id, project_id, published_dataset_id)
        REFERENCES push_quality_dataset_revisions(id, project_id, dataset_id)
        ON DELETE RESTRICT,
    CONSTRAINT ck_push_quality_annotation_batch_values CHECK (
        evaluator_code ~ '^[A-Z][A-Z0-9_]{1,119}$'
        AND source_type = 'PRODUCTION_MONITORING'
        AND status IN (
            'DRAFT', 'FRAME_FROZEN', 'SCREENING', 'SAMPLING',
            'LABELING', 'ADJUDICATING', 'READY_TO_PUBLISH',
            'PUBLISHED', 'CANCELLED'
        )
        AND aggregate_revision > 0
        AND selected_size >= 0
        AND adjudicated_size BETWEEN 0 AND selected_size
        AND (target_size IS NULL OR target_size > 0)
        AND (remaining_labels IS NULL OR remaining_labels >= 0)
        AND btrim(retention_policy_version) <> ''
        AND btrim(created_by) <> ''
        AND updated_at >= created_at
        AND (
            sampling_frame_snapshot IS NULL
            OR jsonb_typeof(sampling_frame_snapshot) = 'object'
        )
        AND (
            selected_sample_manifest IS NULL
            OR jsonb_typeof(selected_sample_manifest) = 'object'
        )
        AND ((sampling_frame_hash IS NULL)
            = (sampling_frame_snapshot IS NULL))
        AND ((selected_sample_hash IS NULL)
            = (selected_sample_manifest IS NULL))
        AND (sampling_frame_hash IS NULL
            OR sampling_frame_hash ~ '^[0-9a-f]{64}$')
        AND (selected_sample_hash IS NULL
            OR selected_sample_hash ~ '^[0-9a-f]{64}$')
        AND (sampling_design_digest IS NULL
            OR sampling_design_digest ~ '^[0-9a-f]{64}$')
        AND (
            status <> 'PUBLISHED'
            OR published_revision_id IS NOT NULL
        )
    )
);

CREATE INDEX ix_push_quality_annotation_batches_queue
    ON push_quality_annotation_batches(
        project_id, status, updated_at, id
    );

CREATE TABLE push_quality_annotation_units
(
    id UUID PRIMARY KEY,
    batch_id UUID NOT NULL,
    project_id UUID NOT NULL,
    evaluator_code VARCHAR(120) NOT NULL,
    source_run_id UUID NOT NULL REFERENCES push_evaluation_runs(id) ON DELETE RESTRICT,
    source_row_id UUID NOT NULL,
    source_row_number INTEGER NOT NULL,
    ordinal INTEGER NOT NULL,
    frozen_input_hash CHAR(64) NOT NULL,
    stratum VARCHAR(120) NOT NULL,
    inclusion_probability NUMERIC(20, 16) NOT NULL,
    sampling_unit_id VARCHAR(200) NOT NULL,
    cluster_id VARCHAR(200) NOT NULL,
    sampling_stage INTEGER NOT NULL,
    assignment_state VARCHAR(24) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,

    CONSTRAINT uq_push_quality_annotation_unit_batch_ordinal
        UNIQUE (batch_id, ordinal),
    CONSTRAINT uq_push_quality_annotation_unit_source
        UNIQUE (batch_id, source_run_id, source_row_id),
    CONSTRAINT uq_push_quality_annotation_unit_scope
        UNIQUE (id, batch_id, project_id, evaluator_code),
    CONSTRAINT fk_push_quality_annotation_unit_batch
        FOREIGN KEY (batch_id, project_id, evaluator_code)
        REFERENCES push_quality_annotation_batches(
            id, project_id, evaluator_code
        ) ON DELETE RESTRICT,
    CONSTRAINT ck_push_quality_annotation_unit_values CHECK (
        source_row_number > 0
        AND ordinal > 0
        AND frozen_input_hash ~ '^[0-9a-f]{64}$'
        AND btrim(stratum) <> ''
        AND inclusion_probability > 0
        AND inclusion_probability <= 1
        AND btrim(sampling_unit_id) <> ''
        AND btrim(cluster_id) <> ''
        AND sampling_stage > 0
        AND assignment_state IN (
            'AVAILABLE', 'CLAIMED', 'DOUBLE_SUBMITTED',
            'DISAGREEMENT', 'ADJUDICATED'
        )
    )
);

CREATE INDEX ix_push_quality_annotation_units_assignment
    ON push_quality_annotation_units(
        batch_id, assignment_state, stratum, ordinal
    );

CREATE TABLE push_quality_annotation_assignments
(
    id UUID PRIMARY KEY,
    unit_id UUID NOT NULL,
    batch_id UUID NOT NULL,
    project_id UUID NOT NULL,
    evaluator_code VARCHAR(120) NOT NULL,
    actor_id VARCHAR(255) NOT NULL,
    assignment_role VARCHAR(24) NOT NULL,
    status VARCHAR(24) NOT NULL,
    lease_token_hash CHAR(64),
    aggregate_revision BIGINT NOT NULL DEFAULT 1,
    claimed_at TIMESTAMPTZ,
    lease_expires_at TIMESTAMPTZ,
    submitted_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,

    CONSTRAINT uq_push_quality_annotation_assignment_role
        UNIQUE (unit_id, assignment_role),
    CONSTRAINT uq_push_quality_annotation_assignment_actor
        UNIQUE (unit_id, actor_id),
    CONSTRAINT uq_push_quality_annotation_assignment_scope
        UNIQUE (id, unit_id, batch_id, project_id, evaluator_code),
    CONSTRAINT fk_push_quality_annotation_assignment_unit
        FOREIGN KEY (unit_id, batch_id, project_id, evaluator_code)
        REFERENCES push_quality_annotation_units(
            id, batch_id, project_id, evaluator_code
        ) ON DELETE RESTRICT,
    CONSTRAINT ck_push_quality_annotation_assignment_values CHECK (
        btrim(actor_id) <> ''
        AND assignment_role IN (
            'REVIEWER_A', 'REVIEWER_B', 'ADJUDICATOR'
        )
        AND status IN ('AVAILABLE', 'CLAIMED', 'SUBMITTED', 'EXPIRED')
        AND aggregate_revision > 0
        AND (lease_token_hash IS NULL
            OR lease_token_hash ~ '^[0-9a-f]{64}$')
        AND updated_at >= created_at
        AND (
            status = 'AVAILABLE'
            AND claimed_at IS NULL
            AND submitted_at IS NULL
            OR status = 'CLAIMED'
            AND claimed_at IS NOT NULL
            AND lease_expires_at IS NOT NULL
            AND submitted_at IS NULL
            OR status = 'SUBMITTED'
            AND claimed_at IS NOT NULL
            AND submitted_at IS NOT NULL
            OR status = 'EXPIRED'
            AND claimed_at IS NOT NULL
            AND submitted_at IS NULL
        )
    )
);

CREATE INDEX ix_push_quality_annotation_assignments_actor_queue
    ON push_quality_annotation_assignments(
        project_id, actor_id, status, lease_expires_at, id
    );

CREATE TABLE push_quality_annotation_votes
(
    id UUID PRIMARY KEY,
    assignment_id UUID NOT NULL,
    unit_id UUID NOT NULL,
    batch_id UUID NOT NULL,
    project_id UUID NOT NULL,
    evaluator_code VARCHAR(120) NOT NULL,
    reviewer_id VARCHAR(255) NOT NULL,
    reviewer_role VARCHAR(24) NOT NULL,
    vote_revision INTEGER NOT NULL,
    label VARCHAR(80) NOT NULL,
    rationale VARCHAR(2000),
    correction_of UUID,
    submitted_at TIMESTAMPTZ NOT NULL,

    CONSTRAINT uq_push_quality_annotation_vote_revision
        UNIQUE (unit_id, reviewer_id, vote_revision),
    CONSTRAINT uq_push_quality_annotation_vote_assignment
        UNIQUE (assignment_id, vote_revision),
    CONSTRAINT uq_push_quality_annotation_vote_scope
        UNIQUE (id, unit_id, reviewer_id),
    CONSTRAINT fk_push_quality_annotation_vote_assignment
        FOREIGN KEY (
            assignment_id, unit_id, batch_id, project_id, evaluator_code
        ) REFERENCES push_quality_annotation_assignments(
            id, unit_id, batch_id, project_id, evaluator_code
        ) ON DELETE RESTRICT,
    CONSTRAINT fk_push_quality_annotation_vote_correction
        FOREIGN KEY (correction_of, unit_id, reviewer_id)
        REFERENCES push_quality_annotation_votes(id, unit_id, reviewer_id)
        ON DELETE RESTRICT,
    CONSTRAINT ck_push_quality_annotation_vote_values CHECK (
        btrim(reviewer_id) <> ''
        AND reviewer_role IN (
            'REVIEWER_A', 'REVIEWER_B', 'ADJUDICATOR'
        )
        AND vote_revision > 0
        AND label ~ '^[A-Z][A-Z0-9_]{0,79}$'
        AND (rationale IS NULL OR btrim(rationale) <> '')
        AND (
            vote_revision = 1 AND correction_of IS NULL
            OR vote_revision > 1 AND correction_of IS NOT NULL
        )
    )
);

CREATE INDEX ix_push_quality_annotation_votes_batch
    ON push_quality_annotation_votes(
        batch_id, unit_id, reviewer_role, vote_revision DESC
    );

CREATE TABLE push_quality_annotation_screening_slots
(
    id UUID PRIMARY KEY,
    batch_id UUID NOT NULL,
    project_id UUID NOT NULL,
    evaluator_code VARCHAR(120) NOT NULL,
    side VARCHAR(16) NOT NULL,
    evaluator_version_id UUID NOT NULL,
    evaluator_version_number INTEGER NOT NULL,
    artifact_digest CHAR(64) NOT NULL,
    request_fingerprint CHAR(64) NOT NULL,
    idempotency_key_hash CHAR(64) NOT NULL,
    status VARCHAR(24) NOT NULL,
    lease_owner VARCHAR(255),
    lease_expires_at TIMESTAMPTZ,
    fencing_token BIGINT NOT NULL DEFAULT 0,
    aggregate_revision BIGINT NOT NULL DEFAULT 1,
    test_run_id UUID,
    attempt INTEGER NOT NULL DEFAULT 1,
    created_at TIMESTAMPTZ NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,

    CONSTRAINT uq_push_quality_annotation_screening_side
        UNIQUE (batch_id, side),
    CONSTRAINT uq_push_quality_annotation_screening_idempotency
        UNIQUE (project_id, idempotency_key_hash),
    CONSTRAINT fk_push_quality_annotation_screening_batch
        FOREIGN KEY (batch_id, project_id, evaluator_code)
        REFERENCES push_quality_annotation_batches(
            id, project_id, evaluator_code
        ) ON DELETE RESTRICT,
    CONSTRAINT fk_push_quality_annotation_screening_run
        FOREIGN KEY (test_run_id, project_id)
        REFERENCES push_quality_dataset_test_runs(id, project_id)
        ON DELETE RESTRICT,
    CONSTRAINT ck_push_quality_annotation_screening_values CHECK (
        side IN ('BASELINE', 'CANDIDATE')
        AND evaluator_version_number > 0
        AND artifact_digest ~ '^[0-9a-f]{64}$'
        AND request_fingerprint ~ '^[0-9a-f]{64}$'
        AND idempotency_key_hash ~ '^[0-9a-f]{64}$'
        AND status IN (
            'RESERVED', 'QUEUED', 'RUNNING', 'COMPLETED',
            'FAILED', 'CANCELLED'
        )
        AND fencing_token >= 0
        AND aggregate_revision > 0
        AND attempt > 0
        AND updated_at >= created_at
    )
);

CREATE TABLE push_evaluator_quality_observations
(
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL REFERENCES test_case_projects(id) ON DELETE RESTRICT,
    evaluator_code VARCHAR(120) NOT NULL,
    evaluator_version_id UUID NOT NULL,
    evaluator_version_number INTEGER NOT NULL,
    artifact_digest CHAR(64) NOT NULL,
    source_type VARCHAR(24) NOT NULL,
    dataset_id UUID NOT NULL,
    dataset_revision_id UUID NOT NULL,
    test_run_id UUID NOT NULL,
    annotation_batch_id UUID,
    derived_revision INTEGER NOT NULL,
    status VARCHAR(32) NOT NULL,
    manifest_digest CHAR(64) NOT NULL,
    population_fingerprint CHAR(64) NOT NULL,
    slice_fingerprint CHAR(64) NOT NULL,
    config_fingerprint CHAR(64) NOT NULL,
    evidence_digest CHAR(64) NOT NULL,
    technical_status VARCHAR(32) NOT NULL,
    eligible_rows INTEGER NOT NULL,
    evaluated_rows INTEGER NOT NULL,
    decided_rows INTEGER NOT NULL,
    missing_rows INTEGER NOT NULL,
    error_rows INTEGER NOT NULL,
    abstained_rows INTEGER NOT NULL,
    projector_version VARCHAR(80) NOT NULL,
    calculator_version VARCHAR(80) NOT NULL,
    statistical_method_version VARCHAR(80) NOT NULL,
    rng_algorithm_version VARCHAR(80) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,

    CONSTRAINT uq_push_evaluator_quality_observation_natural
        UNIQUE (
            project_id, evaluator_code, evaluator_version_id,
            source_type, dataset_revision_id, evidence_digest,
            projector_version, calculator_version, derived_revision
        ),
    CONSTRAINT uq_push_evaluator_quality_observation_scope
        UNIQUE (id, project_id, evaluator_code),
    CONSTRAINT fk_push_evaluator_quality_observation_revision
        FOREIGN KEY (dataset_revision_id, project_id, dataset_id)
        REFERENCES push_quality_dataset_revisions(id, project_id, dataset_id)
        ON DELETE RESTRICT,
    CONSTRAINT fk_push_evaluator_quality_observation_run
        FOREIGN KEY (test_run_id, project_id, dataset_id, dataset_revision_id)
        REFERENCES push_quality_dataset_test_runs(
            id, project_id, dataset_id, dataset_revision_id
        ) ON DELETE RESTRICT,
    CONSTRAINT fk_push_evaluator_quality_observation_batch
        FOREIGN KEY (annotation_batch_id, project_id, evaluator_code)
        REFERENCES push_quality_annotation_batches(
            id, project_id, evaluator_code
        ) ON DELETE RESTRICT,
    CONSTRAINT ck_push_evaluator_quality_observation_values CHECK (
        evaluator_code ~ '^[A-Z][A-Z0-9_]{1,119}$'
        AND evaluator_version_number > 0
        AND artifact_digest ~ '^[0-9a-f]{64}$'
        AND source_type IN ('GOLDEN', 'PRODUCTION')
        AND derived_revision > 0
        AND status IN ('PROJECTING', 'READY', 'FAILED', 'LINEAGE_INCOMPLETE')
        AND manifest_digest ~ '^[0-9a-f]{64}$'
        AND population_fingerprint ~ '^[0-9a-f]{64}$'
        AND slice_fingerprint ~ '^[0-9a-f]{64}$'
        AND config_fingerprint ~ '^[0-9a-f]{64}$'
        AND evidence_digest ~ '^[0-9a-f]{64}$'
        AND technical_status IN (
            'HEALTHY', 'TECHNICAL_BLOCKED', 'INSUFFICIENT_EVIDENCE'
        )
        AND eligible_rows >= 0
        AND evaluated_rows BETWEEN 0 AND eligible_rows
        AND decided_rows BETWEEN 0 AND eligible_rows
        AND missing_rows >= 0
        AND error_rows >= 0
        AND abstained_rows >= 0
        AND btrim(projector_version) <> ''
        AND btrim(calculator_version) <> ''
        AND btrim(statistical_method_version) <> ''
        AND btrim(rng_algorithm_version) <> ''
        AND (source_type <> 'PRODUCTION' OR annotation_batch_id IS NOT NULL)
    )
);

CREATE INDEX ix_push_evaluator_quality_observations_timeline
    ON push_evaluator_quality_observations(
        project_id, evaluator_code, created_at DESC, id
    );

CREATE TABLE push_evaluator_quality_metric_facts
(
    id UUID PRIMARY KEY,
    observation_id UUID NOT NULL,
    project_id UUID NOT NULL,
    evaluator_code VARCHAR(120) NOT NULL,
    slice_key VARCHAR(160) NOT NULL DEFAULT 'ALL',
    metric_code VARCHAR(80) NOT NULL,
    direction VARCHAR(24) NOT NULL,
    status VARCHAR(32) NOT NULL,
    metric_value NUMERIC(30, 16),
    numerator NUMERIC(30, 10),
    denominator NUMERIC(30, 10),
    sample_size INTEGER NOT NULL,
    effective_sample_size NUMERIC(30, 10),
    confidence_level NUMERIC(8, 7) NOT NULL,
    ci_lower NUMERIC(30, 16),
    ci_upper NUMERIC(30, 16),
    ci_method VARCHAR(80) NOT NULL,
    weighted BOOLEAN NOT NULL,
    weight_method VARCHAR(80),
    variance_method VARCHAR(80),
    sampling_design_digest CHAR(64),
    reason_code VARCHAR(120),
    unit VARCHAR(32),
    created_at TIMESTAMPTZ NOT NULL,

    CONSTRAINT uq_push_evaluator_quality_metric_fact
        UNIQUE (observation_id, slice_key, metric_code),
    CONSTRAINT fk_push_evaluator_quality_metric_observation
        FOREIGN KEY (observation_id, project_id, evaluator_code)
        REFERENCES push_evaluator_quality_observations(
            id, project_id, evaluator_code
        ) ON DELETE RESTRICT,
    CONSTRAINT ck_push_evaluator_quality_metric_values CHECK (
        btrim(slice_key) <> ''
        AND metric_code ~ '^[A-Z][A-Z0-9_]{1,79}$'
        AND direction IN ('HIGHER_IS_BETTER', 'LOWER_IS_BETTER')
        AND status IN (
            'DEFINED', 'UNDEFINED', 'UNAVAILABLE',
            'INSUFFICIENT_EVIDENCE'
        )
        AND sample_size >= 0
        AND confidence_level > 0 AND confidence_level < 1
        AND (denominator IS NULL OR denominator >= 0)
        AND (effective_sample_size IS NULL OR effective_sample_size >= 0)
        AND btrim(ci_method) <> ''
        AND (ci_lower IS NULL) = (ci_upper IS NULL)
        AND (ci_lower IS NULL OR ci_lower <= ci_upper)
        AND (
            status = 'DEFINED'
            AND metric_value IS NOT NULL
            AND (denominator IS NULL OR denominator <> 0)
            AND reason_code IS NULL
            OR status <> 'DEFINED'
            AND metric_value IS NULL
            AND reason_code IS NOT NULL
        )
        AND (
            weighted
            OR weight_method IS NULL
            AND sampling_design_digest IS NULL
        )
        AND (sampling_design_digest IS NULL
            OR sampling_design_digest ~ '^[0-9a-f]{64}$')
    )
);

CREATE INDEX ix_push_evaluator_quality_metric_query
    ON push_evaluator_quality_metric_facts(
        project_id, evaluator_code, metric_code, observation_id
    );

CREATE TABLE push_evaluator_quality_rate_card_versions
(
    id UUID PRIMARY KEY,
    provider VARCHAR(120) NOT NULL,
    model VARCHAR(200) NOT NULL,
    currency CHAR(3) NOT NULL,
    input_token_rate NUMERIC(30, 12) NOT NULL,
    output_token_rate NUMERIC(30, 12) NOT NULL,
    cached_token_rate NUMERIC(30, 12),
    reasoning_token_rate NUMERIC(30, 12),
    effective_from TIMESTAMPTZ NOT NULL,
    effective_until TIMESTAMPTZ,
    content_hash CHAR(64) NOT NULL,
    created_by VARCHAR(255) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,

    CONSTRAINT uq_push_evaluator_quality_rate_card_version
        UNIQUE (provider, model, currency, effective_from),
    CONSTRAINT ck_push_evaluator_quality_rate_card_values CHECK (
        btrim(provider) <> ''
        AND btrim(model) <> ''
        AND currency ~ '^[A-Z]{3}$'
        AND input_token_rate >= 0
        AND output_token_rate >= 0
        AND (cached_token_rate IS NULL OR cached_token_rate >= 0)
        AND (reasoning_token_rate IS NULL OR reasoning_token_rate >= 0)
        AND (effective_until IS NULL OR effective_until > effective_from)
        AND content_hash ~ '^[0-9a-f]{64}$'
        AND btrim(created_by) <> ''
    )
);

CREATE TABLE push_evaluator_quality_usage_facts
(
    id UUID PRIMARY KEY,
    attempt_id UUID NOT NULL,
    observation_id UUID NOT NULL,
    project_id UUID NOT NULL,
    evaluator_code VARCHAR(120) NOT NULL,
    evaluator_version_id UUID NOT NULL,
    rate_card_version_id UUID,
    attribution_status VARCHAR(24) NOT NULL,
    allocation_method VARCHAR(80),
    allocation_fraction NUMERIC(20, 16),
    input_tokens BIGINT,
    output_tokens BIGINT,
    cached_tokens BIGINT,
    reasoning_tokens BIGINT,
    latency_ms BIGINT,
    attributed_cost NUMERIC(30, 12),
    provider VARCHAR(120),
    model VARCHAR(200),
    currency CHAR(3),
    created_at TIMESTAMPTZ NOT NULL,

    CONSTRAINT uq_push_evaluator_quality_usage_allocation
        UNIQUE (attempt_id, observation_id, evaluator_version_id),
    CONSTRAINT fk_push_evaluator_quality_usage_observation
        FOREIGN KEY (observation_id, project_id, evaluator_code)
        REFERENCES push_evaluator_quality_observations(
            id, project_id, evaluator_code
        ) ON DELETE RESTRICT,
    CONSTRAINT fk_push_evaluator_quality_usage_rate_card
        FOREIGN KEY (rate_card_version_id)
        REFERENCES push_evaluator_quality_rate_card_versions(id)
        ON DELETE RESTRICT,
    CONSTRAINT ck_push_evaluator_quality_usage_values CHECK (
        attribution_status IN (
            'EXACT', 'ALLOCATED', 'PARTIAL',
            'NOT_CONFIGURED', 'UNAVAILABLE'
        )
        AND (allocation_fraction IS NULL
            OR allocation_fraction > 0 AND allocation_fraction <= 1)
        AND (input_tokens IS NULL OR input_tokens >= 0)
        AND (output_tokens IS NULL OR output_tokens >= 0)
        AND (cached_tokens IS NULL OR cached_tokens >= 0)
        AND (reasoning_tokens IS NULL OR reasoning_tokens >= 0)
        AND (latency_ms IS NULL OR latency_ms >= 0)
        AND (attributed_cost IS NULL OR attributed_cost >= 0)
        AND (currency IS NULL OR currency ~ '^[A-Z]{3}$')
        AND (
            attribution_status = 'ALLOCATED'
            AND allocation_method IS NOT NULL
            AND allocation_fraction IS NOT NULL
            OR attribution_status = 'EXACT'
            AND allocation_fraction = 1
            OR attribution_status IN (
                'PARTIAL', 'NOT_CONFIGURED', 'UNAVAILABLE'
            )
        )
        AND (
            attribution_status NOT IN ('EXACT', 'ALLOCATED')
            OR rate_card_version_id IS NOT NULL
        )
    )
);

CREATE INDEX ix_push_evaluator_quality_usage_attempt
    ON push_evaluator_quality_usage_facts(attempt_id, attribution_status);

ALTER TABLE push_quality_dataset_test_run_bindings
    ADD CONSTRAINT uq_push_quality_dataset_test_run_binding_exact
        UNIQUE (run_id, evaluator_code, evaluator_version_id);

CREATE TABLE push_evaluator_quality_comparisons
(
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL REFERENCES test_case_projects(id) ON DELETE RESTRICT,
    evaluator_code VARCHAR(120) NOT NULL,
    purpose VARCHAR(16) NOT NULL,
    comparison_type VARCHAR(24) NOT NULL,
    baseline_version_id UUID,
    baseline_version_number INTEGER,
    baseline_artifact_digest CHAR(64),
    candidate_version_id UUID NOT NULL,
    candidate_version_number INTEGER NOT NULL,
    candidate_artifact_digest CHAR(64) NOT NULL,
    candidate_author_id VARCHAR(255) NOT NULL,
    policy_version_id UUID NOT NULL,
    status VARCHAR(40) NOT NULL,
    request_fingerprint CHAR(64) NOT NULL,
    idempotency_key_hash CHAR(64) NOT NULL,
    content_hash CHAR(64),
    metric_snapshot_hash CHAR(64),
    recommendation VARCHAR(40),
    recommendation_reasons JSONB,
    baseline_head_revision_at_creation BIGINT NOT NULL,
    aggregate_revision BIGINT NOT NULL DEFAULT 1,
    failure_code VARCHAR(120),
    created_by VARCHAR(255) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,
    ready_at TIMESTAMPTZ,

    CONSTRAINT uq_push_evaluator_quality_comparison_idempotency
        UNIQUE (project_id, created_by, idempotency_key_hash),
    CONSTRAINT uq_push_evaluator_quality_comparison_scope
        UNIQUE (id, project_id, evaluator_code),
    CONSTRAINT fk_push_evaluator_quality_comparison_policy
        FOREIGN KEY (policy_version_id, project_id, evaluator_code)
        REFERENCES push_evaluator_quality_policy_versions(
            id, project_id, evaluator_code
        ) ON DELETE RESTRICT,
    CONSTRAINT ck_push_evaluator_quality_comparison_values CHECK (
        evaluator_code ~ '^[A-Z][A-Z0-9_]{1,119}$'
        AND purpose IN ('APPROVAL', 'EXPLORATORY')
        AND comparison_type IN ('PAIR', 'INITIAL_BASELINE')
        AND candidate_version_number > 0
        AND candidate_artifact_digest ~ '^[0-9a-f]{64}$'
        AND btrim(candidate_author_id) <> ''
        AND status IN (
            'REQUESTED', 'VALIDATING', 'RUN_SLOTS_RESERVED',
            'EVIDENCE_RUNS_QUEUED', 'EVIDENCE_RUNNING',
            'OBSERVATIONS_PROJECTING', 'CALCULATING', 'READY',
            'FAILED', 'CANCELLED', 'STALE'
        )
        AND request_fingerprint ~ '^[0-9a-f]{64}$'
        AND idempotency_key_hash ~ '^[0-9a-f]{64}$'
        AND (content_hash IS NULL OR content_hash ~ '^[0-9a-f]{64}$')
        AND (metric_snapshot_hash IS NULL
            OR metric_snapshot_hash ~ '^[0-9a-f]{64}$')
        AND (recommendation_reasons IS NULL
            OR jsonb_typeof(recommendation_reasons) = 'array')
        AND (recommendation IS NULL OR recommendation IN (
            'INCOMPARABLE', 'LABEL_QUALITY_BLOCKED', 'TECHNICAL_BLOCKED',
            'INSUFFICIENT_EVIDENCE', 'QUALITY_BELOW_FLOOR',
            'REGRESSION_LIKELY', 'INITIAL_BASELINE_READY',
            'IMPROVEMENT_LIKELY', 'NO_MATERIAL_CHANGE',
            'INCONCLUSIVE_OR_MIXED'
        ))
        AND baseline_head_revision_at_creation >= 0
        AND aggregate_revision > 0
        AND btrim(created_by) <> ''
        AND updated_at >= created_at
        AND (
            comparison_type = 'PAIR'
            AND baseline_version_id IS NOT NULL
            AND baseline_version_number > 0
            AND baseline_artifact_digest ~ '^[0-9a-f]{64}$'
            OR comparison_type = 'INITIAL_BASELINE'
            AND baseline_version_id IS NULL
            AND baseline_version_number IS NULL
            AND baseline_artifact_digest IS NULL
        )
        AND (
            status <> 'READY'
            OR content_hash IS NOT NULL
            AND metric_snapshot_hash IS NOT NULL
            AND recommendation IS NOT NULL
            AND ready_at IS NOT NULL
        )
    )
);

CREATE INDEX ix_push_evaluator_quality_comparisons_history
    ON push_evaluator_quality_comparisons(
        project_id, evaluator_code, created_at DESC, id
    );
CREATE INDEX ix_push_evaluator_quality_comparisons_worker
    ON push_evaluator_quality_comparisons(status, updated_at, id)
    WHERE status IN (
        'REQUESTED', 'VALIDATING', 'RUN_SLOTS_RESERVED',
        'EVIDENCE_RUNS_QUEUED', 'EVIDENCE_RUNNING',
        'OBSERVATIONS_PROJECTING', 'CALCULATING'
    );

CREATE TABLE push_evaluator_quality_comparison_slices
(
    id UUID PRIMARY KEY,
    comparison_id UUID NOT NULL,
    project_id UUID NOT NULL,
    evaluator_code VARCHAR(120) NOT NULL,
    source_type VARCHAR(24) NOT NULL,
    dataset_id UUID NOT NULL,
    dataset_revision_id UUID NOT NULL,
    baseline_observation_id UUID,
    candidate_observation_id UUID NOT NULL,
    baseline_test_run_id UUID,
    candidate_test_run_id UUID NOT NULL,
    population_fingerprint CHAR(64) NOT NULL,
    manifest_digest CHAR(64) NOT NULL,
    sampling_design_digest CHAR(64),
    slice_definition_digest CHAR(64) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,

    CONSTRAINT uq_push_evaluator_quality_comparison_slice_source
        UNIQUE (comparison_id, source_type),
    CONSTRAINT uq_push_evaluator_quality_comparison_slice_scope
        UNIQUE (id, comparison_id, project_id, evaluator_code),
    CONSTRAINT fk_push_evaluator_quality_slice_comparison
        FOREIGN KEY (comparison_id, project_id, evaluator_code)
        REFERENCES push_evaluator_quality_comparisons(
            id, project_id, evaluator_code
        ) ON DELETE RESTRICT,
    CONSTRAINT fk_push_evaluator_quality_slice_revision
        FOREIGN KEY (dataset_revision_id, project_id, dataset_id)
        REFERENCES push_quality_dataset_revisions(id, project_id, dataset_id)
        ON DELETE RESTRICT,
    CONSTRAINT fk_push_evaluator_quality_slice_baseline_observation
        FOREIGN KEY (baseline_observation_id, project_id, evaluator_code)
        REFERENCES push_evaluator_quality_observations(
            id, project_id, evaluator_code
        ) ON DELETE RESTRICT,
    CONSTRAINT fk_push_evaluator_quality_slice_candidate_observation
        FOREIGN KEY (candidate_observation_id, project_id, evaluator_code)
        REFERENCES push_evaluator_quality_observations(
            id, project_id, evaluator_code
        ) ON DELETE RESTRICT,
    CONSTRAINT fk_push_evaluator_quality_slice_baseline_run
        FOREIGN KEY (
            baseline_test_run_id, project_id, dataset_id, dataset_revision_id
        ) REFERENCES push_quality_dataset_test_runs(
            id, project_id, dataset_id, dataset_revision_id
        ) ON DELETE RESTRICT,
    CONSTRAINT fk_push_evaluator_quality_slice_candidate_run
        FOREIGN KEY (
            candidate_test_run_id, project_id, dataset_id, dataset_revision_id
        ) REFERENCES push_quality_dataset_test_runs(
            id, project_id, dataset_id, dataset_revision_id
        ) ON DELETE RESTRICT,
    CONSTRAINT ck_push_evaluator_quality_slice_values CHECK (
        source_type IN ('GOLDEN', 'PRODUCTION')
        AND population_fingerprint ~ '^[0-9a-f]{64}$'
        AND manifest_digest ~ '^[0-9a-f]{64}$'
        AND (sampling_design_digest IS NULL
            OR sampling_design_digest ~ '^[0-9a-f]{64}$')
        AND slice_definition_digest ~ '^[0-9a-f]{64}$'
        AND (source_type <> 'PRODUCTION'
            OR sampling_design_digest IS NOT NULL)
        AND ((baseline_observation_id IS NULL)
            = (baseline_test_run_id IS NULL))
    )
);

CREATE TABLE push_evaluator_quality_comparison_run_slots
(
    id UUID PRIMARY KEY,
    comparison_id UUID NOT NULL,
    project_id UUID NOT NULL,
    evaluator_code VARCHAR(120) NOT NULL,
    source_type VARCHAR(24) NOT NULL,
    side VARCHAR(16) NOT NULL,
    dataset_id UUID NOT NULL,
    dataset_revision_id UUID NOT NULL,
    evaluator_version_id UUID NOT NULL,
    evaluator_version_number INTEGER NOT NULL,
    artifact_digest CHAR(64) NOT NULL,
    request_fingerprint CHAR(64) NOT NULL,
    idempotency_key_hash CHAR(64) NOT NULL,
    status VARCHAR(24) NOT NULL,
    test_run_id UUID,
    lease_owner VARCHAR(255),
    lease_expires_at TIMESTAMPTZ,
    fencing_token BIGINT NOT NULL DEFAULT 0,
    aggregate_revision BIGINT NOT NULL DEFAULT 1,
    attempt INTEGER NOT NULL DEFAULT 1,
    failure_code VARCHAR(120),
    created_at TIMESTAMPTZ NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,

    CONSTRAINT uq_push_evaluator_quality_run_slot
        UNIQUE (comparison_id, source_type, side),
    CONSTRAINT uq_push_evaluator_quality_run_slot_idempotency
        UNIQUE (project_id, idempotency_key_hash),
    CONSTRAINT fk_push_evaluator_quality_run_slot_comparison
        FOREIGN KEY (comparison_id, project_id, evaluator_code)
        REFERENCES push_evaluator_quality_comparisons(
            id, project_id, evaluator_code
        ) ON DELETE RESTRICT,
    CONSTRAINT fk_push_evaluator_quality_run_slot_revision
        FOREIGN KEY (dataset_revision_id, project_id, dataset_id)
        REFERENCES push_quality_dataset_revisions(id, project_id, dataset_id)
        ON DELETE RESTRICT,
    CONSTRAINT fk_push_evaluator_quality_run_slot_run
        FOREIGN KEY (test_run_id, project_id, dataset_id, dataset_revision_id)
        REFERENCES push_quality_dataset_test_runs(
            id, project_id, dataset_id, dataset_revision_id
        ) ON DELETE RESTRICT,
    CONSTRAINT ck_push_evaluator_quality_run_slot_values CHECK (
        source_type IN ('GOLDEN', 'PRODUCTION')
        AND side IN ('BASELINE', 'CANDIDATE')
        AND evaluator_version_number > 0
        AND artifact_digest ~ '^[0-9a-f]{64}$'
        AND request_fingerprint ~ '^[0-9a-f]{64}$'
        AND idempotency_key_hash ~ '^[0-9a-f]{64}$'
        AND status IN (
            'RESERVED', 'QUEUED', 'RUNNING', 'COMPLETED',
            'FAILED', 'CANCELLED'
        )
        AND fencing_token >= 0
        AND aggregate_revision > 0
        AND attempt > 0
        AND updated_at >= created_at
        AND (status NOT IN ('QUEUED', 'RUNNING', 'COMPLETED')
            OR test_run_id IS NOT NULL)
    )
);

CREATE INDEX ix_push_evaluator_quality_run_slots_worker
    ON push_evaluator_quality_comparison_run_slots(
        status, lease_expires_at, updated_at, id
    ) WHERE status IN ('RESERVED', 'QUEUED', 'RUNNING');

CREATE TABLE push_evaluator_quality_comparison_items
(
    id UUID PRIMARY KEY,
    comparison_id UUID NOT NULL,
    slice_id UUID NOT NULL,
    project_id UUID NOT NULL,
    evaluator_code VARCHAR(120) NOT NULL,
    source_type VARCHAR(24) NOT NULL,
    dataset_revision_id UUID NOT NULL,
    revision_item_id UUID NOT NULL,
    evidence_item_digest CHAR(64) NOT NULL,
    baseline_correct BOOLEAN,
    candidate_correct BOOLEAN NOT NULL,
    transition_code VARCHAR(40),
    evidence_refs JSONB NOT NULL,
    sample_weight NUMERIC(20, 10) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,

    CONSTRAINT uq_push_evaluator_quality_comparison_item
        UNIQUE (slice_id, revision_item_id),
    CONSTRAINT fk_push_evaluator_quality_item_slice
        FOREIGN KEY (slice_id, comparison_id, project_id, evaluator_code)
        REFERENCES push_evaluator_quality_comparison_slices(
            id, comparison_id, project_id, evaluator_code
        ) ON DELETE RESTRICT,
    CONSTRAINT fk_push_evaluator_quality_item_revision_item
        FOREIGN KEY (dataset_revision_id, revision_item_id)
        REFERENCES push_quality_dataset_revision_items(revision_id, item_id)
        ON DELETE RESTRICT,
    CONSTRAINT ck_push_evaluator_quality_comparison_item_values CHECK (
        source_type IN ('GOLDEN', 'PRODUCTION')
        AND evidence_item_digest ~ '^[0-9a-f]{64}$'
        AND (transition_code IS NULL OR transition_code IN (
            'STAYED_CORRECT', 'REGRESSED', 'IMPROVED', 'STAYED_INCORRECT'
        ))
        AND jsonb_typeof(evidence_refs) = 'object'
        AND sample_weight > 0
        AND ((baseline_correct IS NULL) = (transition_code IS NULL))
    )
);

CREATE INDEX ix_push_evaluator_quality_comparison_items_filter
    ON push_evaluator_quality_comparison_items(
        comparison_id, source_type, transition_code, id
    );

CREATE TABLE push_evaluator_quality_decisions
(
    id UUID PRIMARY KEY,
    comparison_id UUID NOT NULL,
    project_id UUID NOT NULL,
    evaluator_code VARCHAR(120) NOT NULL,
    verdict VARCHAR(24) NOT NULL,
    decision_subtype VARCHAR(24) NOT NULL,
    actor_id VARCHAR(255) NOT NULL,
    rationale VARCHAR(4000),
    recommendation_snapshot VARCHAR(40) NOT NULL,
    comparison_content_hash CHAR(64) NOT NULL,
    aggregate_revision BIGINT NOT NULL,
    baseline_head_revision BIGINT NOT NULL,
    idempotency_key_hash CHAR(64) NOT NULL,
    correlation_id UUID NOT NULL,
    decided_at TIMESTAMPTZ NOT NULL,

    CONSTRAINT uq_push_evaluator_quality_decision_idempotency
        UNIQUE (project_id, actor_id, idempotency_key_hash),
    CONSTRAINT uq_push_evaluator_quality_decision_revision
        UNIQUE (comparison_id, aggregate_revision),
    CONSTRAINT uq_push_evaluator_quality_decision_scope
        UNIQUE (id, project_id, evaluator_code),
    CONSTRAINT fk_push_evaluator_quality_decision_comparison
        FOREIGN KEY (comparison_id, project_id, evaluator_code)
        REFERENCES push_evaluator_quality_comparisons(
            id, project_id, evaluator_code
        ) ON DELETE RESTRICT,
    CONSTRAINT ck_push_evaluator_quality_decision_values CHECK (
        verdict IN ('PENDING', 'APPROVED', 'REJECTED', 'NEEDS_MORE_DATA', 'REVOKED')
        AND decision_subtype IN (
            'STANDARD', 'INITIAL_BASELINE', 'OVERRIDE', 'REVOKE'
        )
        AND btrim(actor_id) <> ''
        AND recommendation_snapshot IN (
            'INCOMPARABLE', 'LABEL_QUALITY_BLOCKED', 'TECHNICAL_BLOCKED',
            'INSUFFICIENT_EVIDENCE', 'QUALITY_BELOW_FLOOR',
            'REGRESSION_LIKELY', 'INITIAL_BASELINE_READY',
            'IMPROVEMENT_LIKELY', 'NO_MATERIAL_CHANGE',
            'INCONCLUSIVE_OR_MIXED'
        )
        AND comparison_content_hash ~ '^[0-9a-f]{64}$'
        AND aggregate_revision > 0
        AND baseline_head_revision >= 0
        AND idempotency_key_hash ~ '^[0-9a-f]{64}$'
        AND ((verdict = 'REVOKED') = (decision_subtype = 'REVOKE'))
        AND (
            verdict NOT IN ('REJECTED', 'NEEDS_MORE_DATA', 'REVOKED')
            AND decision_subtype <> 'OVERRIDE'
            OR rationale IS NOT NULL AND btrim(rationale) <> ''
        )
    )
);

CREATE TABLE push_evaluator_quality_baseline_heads
(
    project_id UUID NOT NULL REFERENCES test_case_projects(id) ON DELETE RESTRICT,
    evaluator_code VARCHAR(120) NOT NULL,
    approved_version_id UUID,
    approved_version_number INTEGER,
    approved_artifact_digest CHAR(64),
    approved_decision_id UUID,
    golden_version_id UUID,
    golden_version_number INTEGER,
    golden_artifact_digest CHAR(64),
    aggregate_revision BIGINT NOT NULL,
    monotonic_sequence BIGINT NOT NULL,
    updated_by VARCHAR(255) NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,

    PRIMARY KEY (project_id, evaluator_code),
    CONSTRAINT fk_push_evaluator_quality_baseline_head_decision
        FOREIGN KEY (approved_decision_id, project_id, evaluator_code)
        REFERENCES push_evaluator_quality_decisions(
            id, project_id, evaluator_code
        ) ON DELETE RESTRICT,
    CONSTRAINT ck_push_evaluator_quality_baseline_head_values CHECK (
        evaluator_code ~ '^[A-Z][A-Z0-9_]{1,119}$'
        AND aggregate_revision >= 0
        AND monotonic_sequence >= 0
        AND btrim(updated_by) <> ''
        AND (
            approved_version_id IS NULL
            AND approved_version_number IS NULL
            AND approved_artifact_digest IS NULL
            AND approved_decision_id IS NULL
            OR approved_version_id IS NOT NULL
            AND approved_version_number > 0
            AND approved_artifact_digest ~ '^[0-9a-f]{64}$'
            AND approved_decision_id IS NOT NULL
        )
        AND (
            golden_version_id IS NULL
            AND golden_version_number IS NULL
            AND golden_artifact_digest IS NULL
            OR golden_version_id IS NOT NULL
            AND golden_version_number > 0
            AND golden_artifact_digest ~ '^[0-9a-f]{64}$'
        )
    )
);

CREATE TABLE push_evaluator_quality_baseline_events
(
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL,
    evaluator_code VARCHAR(120) NOT NULL,
    baseline_kind VARCHAR(24) NOT NULL,
    event_type VARCHAR(16) NOT NULL,
    monotonic_sequence BIGINT NOT NULL,
    aggregate_revision BIGINT NOT NULL,
    evaluator_version_id UUID,
    evaluator_version_number INTEGER,
    artifact_digest CHAR(64),
    comparison_id UUID,
    decision_id UUID,
    evidence_metadata JSONB NOT NULL,
    actor_id VARCHAR(255) NOT NULL,
    rationale VARCHAR(2000),
    idempotency_key_hash CHAR(64) NOT NULL,
    correlation_id UUID NOT NULL,
    occurred_at TIMESTAMPTZ NOT NULL,

    CONSTRAINT uq_push_evaluator_quality_baseline_event_sequence
        UNIQUE (project_id, evaluator_code, monotonic_sequence),
    CONSTRAINT uq_push_evaluator_quality_baseline_event_idempotency
        UNIQUE (project_id, actor_id, idempotency_key_hash),
    CONSTRAINT fk_push_evaluator_quality_baseline_event_head
        FOREIGN KEY (project_id, evaluator_code)
        REFERENCES push_evaluator_quality_baseline_heads(
            project_id, evaluator_code
        ) ON DELETE RESTRICT,
    CONSTRAINT fk_push_evaluator_quality_baseline_event_comparison
        FOREIGN KEY (comparison_id, project_id, evaluator_code)
        REFERENCES push_evaluator_quality_comparisons(
            id, project_id, evaluator_code
        ) ON DELETE RESTRICT,
    CONSTRAINT fk_push_evaluator_quality_baseline_event_decision
        FOREIGN KEY (decision_id, project_id, evaluator_code)
        REFERENCES push_evaluator_quality_decisions(
            id, project_id, evaluator_code
        ) ON DELETE RESTRICT,
    CONSTRAINT ck_push_evaluator_quality_baseline_event_values CHECK (
        baseline_kind IN ('PREVIOUS_APPROVED', 'GOLDEN')
        AND event_type IN ('PROMOTED', 'PINNED', 'UNPINNED', 'REVOKED')
        AND monotonic_sequence > 0
        AND aggregate_revision > 0
        AND jsonb_typeof(evidence_metadata) = 'object'
        AND btrim(actor_id) <> ''
        AND idempotency_key_hash ~ '^[0-9a-f]{64}$'
        AND (
            event_type IN ('UNPINNED', 'REVOKED')
            OR evaluator_version_id IS NOT NULL
            AND evaluator_version_number > 0
            AND artifact_digest ~ '^[0-9a-f]{64}$'
        )
        AND (
            baseline_kind <> 'PREVIOUS_APPROVED'
            OR comparison_id IS NOT NULL AND decision_id IS NOT NULL
        )
    )
);

CREATE INDEX ix_push_evaluator_quality_baseline_history
    ON push_evaluator_quality_baseline_events(
        project_id, evaluator_code, monotonic_sequence DESC
    );

CREATE TABLE push_evaluator_quality_outbox
(
    id UUID PRIMARY KEY,
    aggregate_type VARCHAR(80) NOT NULL,
    aggregate_id UUID NOT NULL,
    aggregate_revision BIGINT NOT NULL,
    event_type VARCHAR(120) NOT NULL,
    event_fingerprint CHAR(64) NOT NULL,
    payload JSONB NOT NULL,
    status VARCHAR(16) NOT NULL,
    lease_owner VARCHAR(255),
    lease_expires_at TIMESTAMPTZ,
    fencing_token BIGINT NOT NULL DEFAULT 0,
    attempts INTEGER NOT NULL DEFAULT 0,
    available_at TIMESTAMPTZ NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    delivered_at TIMESTAMPTZ,

    CONSTRAINT uq_push_evaluator_quality_outbox_event
        UNIQUE (aggregate_type, aggregate_id, aggregate_revision, event_type),
    CONSTRAINT uq_push_evaluator_quality_outbox_fingerprint
        UNIQUE (event_fingerprint),
    CONSTRAINT ck_push_evaluator_quality_outbox_values CHECK (
        btrim(aggregate_type) <> ''
        AND aggregate_revision > 0
        AND event_type ~ '^[A-Z][A-Z0-9_]{1,119}$'
        AND event_fingerprint ~ '^[0-9a-f]{64}$'
        AND jsonb_typeof(payload) = 'object'
        AND status IN ('PENDING', 'CLAIMED', 'DELIVERED', 'FAILED')
        AND fencing_token >= 0
        AND attempts >= 0
        AND (status <> 'DELIVERED' OR delivered_at IS NOT NULL)
    )
);

CREATE INDEX ix_push_evaluator_quality_outbox_delivery
    ON push_evaluator_quality_outbox(
        status, available_at, lease_expires_at, id
    ) WHERE status IN ('PENDING', 'CLAIMED', 'FAILED');

CREATE TABLE push_evaluator_quality_audit_events
(
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL REFERENCES test_case_projects(id) ON DELETE RESTRICT,
    evaluator_code VARCHAR(120),
    aggregate_type VARCHAR(80) NOT NULL,
    aggregate_id UUID NOT NULL,
    action_code VARCHAR(120) NOT NULL,
    actor_id VARCHAR(255) NOT NULL,
    correlation_id UUID NOT NULL,
    safe_metadata JSONB NOT NULL,
    occurred_at TIMESTAMPTZ NOT NULL,

    CONSTRAINT ck_push_evaluator_quality_audit_values CHECK (
        (evaluator_code IS NULL
            OR evaluator_code ~ '^[A-Z][A-Z0-9_]{1,119}$')
        AND btrim(aggregate_type) <> ''
        AND action_code ~ '^[A-Z][A-Z0-9_]{1,119}$'
        AND btrim(actor_id) <> ''
        AND jsonb_typeof(safe_metadata) = 'object'
    )
);

CREATE INDEX ix_push_evaluator_quality_audit_scope
    ON push_evaluator_quality_audit_events(
        project_id, evaluator_code, occurred_at DESC, id
    );

DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_runtime') THEN
        GRANT SELECT, INSERT, UPDATE ON TABLE
            push_evaluator_quality_policy_versions,
            push_quality_annotation_batches,
            push_quality_annotation_units,
            push_quality_annotation_assignments,
            push_quality_annotation_screening_slots,
            push_evaluator_quality_comparisons,
            push_evaluator_quality_comparison_run_slots,
            push_evaluator_quality_baseline_heads,
            push_evaluator_quality_outbox
        TO qa_runtime;
        GRANT SELECT, INSERT ON TABLE
            push_quality_annotation_votes,
            push_evaluator_quality_observations,
            push_evaluator_quality_metric_facts,
            push_evaluator_quality_rate_card_versions,
            push_evaluator_quality_usage_facts,
            push_evaluator_quality_comparison_slices,
            push_evaluator_quality_comparison_items,
            push_evaluator_quality_decisions,
            push_evaluator_quality_baseline_events,
            push_evaluator_quality_audit_events
        TO qa_runtime;
        REVOKE UPDATE ON TABLE
            push_quality_annotation_votes,
            push_evaluator_quality_observations,
            push_evaluator_quality_metric_facts,
            push_evaluator_quality_rate_card_versions,
            push_evaluator_quality_usage_facts,
            push_evaluator_quality_comparison_slices,
            push_evaluator_quality_comparison_items,
            push_evaluator_quality_decisions,
            push_evaluator_quality_baseline_events,
            push_evaluator_quality_audit_events
        FROM qa_runtime;
        REVOKE DELETE ON TABLE
            push_evaluator_quality_policy_versions,
            push_quality_annotation_batches,
            push_quality_annotation_units,
            push_quality_annotation_assignments,
            push_quality_annotation_votes,
            push_quality_annotation_screening_slots,
            push_evaluator_quality_observations,
            push_evaluator_quality_metric_facts,
            push_evaluator_quality_rate_card_versions,
            push_evaluator_quality_usage_facts,
            push_evaluator_quality_comparisons,
            push_evaluator_quality_comparison_slices,
            push_evaluator_quality_comparison_run_slots,
            push_evaluator_quality_comparison_items,
            push_evaluator_quality_decisions,
            push_evaluator_quality_baseline_heads,
            push_evaluator_quality_baseline_events,
            push_evaluator_quality_outbox,
            push_evaluator_quality_audit_events
        FROM qa_runtime;
    END IF;
END
$$;

COMMENT ON TABLE push_evaluator_quality_observations IS
    'Immutable derived evidence point; not a mutable copy of execution history.';
COMMENT ON TABLE push_quality_annotation_votes IS
    'Append-only blind reviewer/adjudicator votes. Corrections link to prior votes.';
COMMENT ON TABLE push_evaluator_quality_comparison_items IS
    'Paired derived correctness and evidence references; oracle labels are not copied.';
