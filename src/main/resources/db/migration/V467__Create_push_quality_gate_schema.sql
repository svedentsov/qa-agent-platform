-- Canonical persistence foundation for the Push Content Offline Quality Gate.
-- Raw recipient identifiers and raw push content are deliberately excluded.

CREATE TABLE push_evaluation_profiles
(
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL REFERENCES test_case_projects(id) ON DELETE RESTRICT,
    name VARCHAR(160) NOT NULL,
    version INTEGER NOT NULL,
    status VARCHAR(24) NOT NULL,
    profile_schema_version VARCHAR(80) NOT NULL,
    platform_profile JSONB NOT NULL,
    brand_policy JSONB NOT NULL,
    rules_json JSONB NOT NULL,
    thresholds_json JSONB NOT NULL,
    model_capability_profile JSONB NOT NULL,
    calibration_policy JSONB NOT NULL,
    config_fingerprint VARCHAR(64) NOT NULL,
    created_by VARCHAR(255) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),

    CONSTRAINT uq_push_evaluation_profiles_version
        UNIQUE (project_id, name, version),
    CONSTRAINT chk_push_evaluation_profiles_version
        CHECK (version > 0),
    CONSTRAINT chk_push_evaluation_profiles_status
        CHECK (status IN ('DRAFT', 'PUBLISHED', 'RETIRED')),
    CONSTRAINT chk_push_evaluation_profiles_json
        CHECK (
            jsonb_typeof(platform_profile) = 'object'
            AND jsonb_typeof(brand_policy) = 'object'
            AND jsonb_typeof(rules_json) = 'object'
            AND jsonb_typeof(thresholds_json) = 'object'
            AND jsonb_typeof(model_capability_profile) = 'object'
            AND jsonb_typeof(calibration_policy) = 'object'
        ),
    CONSTRAINT chk_push_evaluation_profiles_fingerprint
        CHECK (config_fingerprint ~ '^[0-9a-f]{64}$'),
    CONSTRAINT chk_push_evaluation_profiles_timestamps
        CHECK (updated_at >= created_at)
);

CREATE TABLE push_evaluation_runs
(
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL REFERENCES test_case_projects(id) ON DELETE RESTRICT,
    owner_id VARCHAR(255) NOT NULL,
    source_artifact_uri TEXT,
    source_sha256 VARCHAR(64),
    source_state VARCHAR(24) NOT NULL DEFAULT 'AVAILABLE',
    retention_deadline TIMESTAMPTZ,
    preflight_status VARCHAR(24) NOT NULL,
    preflight_summary_json JSONB NOT NULL DEFAULT '{}'::jsonb,
    column_mapping_json JSONB,
    profile_id UUID REFERENCES push_evaluation_profiles(id) ON DELETE RESTRICT,
    profile_version INTEGER,
    status VARCHAR(24) NOT NULL,
    progress NUMERIC(7,6) NOT NULL DEFAULT 0,
    total_rows INTEGER NOT NULL DEFAULT 0,
    processed_rows INTEGER NOT NULL DEFAULT 0,
    partial_failure_count INTEGER NOT NULL DEFAULT 0,
    total_score NUMERIC(6,3),
    verdict VARCHAR(16),
    decision_version BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    uploaded_at TIMESTAMPTZ NOT NULL,
    started_at TIMESTAMPTZ,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    completed_at TIMESTAMPTZ,
    failure_code VARCHAR(80),
    parent_run_id UUID REFERENCES push_evaluation_runs(id) ON DELETE RESTRICT,
    root_run_id UUID REFERENCES push_evaluation_runs(id) ON DELETE RESTRICT,
    run_type VARCHAR(24) NOT NULL,
    changed_origin_row_id UUID,
    base_snapshot_hash VARCHAR(64),
    input_snapshot_hash VARCHAR(64),
    config_fingerprint VARCHAR(64),
    semantic_approval_id UUID,
    parent_decision_version BIGINT,
    review_cutoff TIMESTAMPTZ,
    version BIGINT NOT NULL DEFAULT 0,
    idempotency_key_hash VARCHAR(64),

    CONSTRAINT uq_push_evaluation_runs_idempotency
        UNIQUE (project_id, owner_id, idempotency_key_hash),
    CONSTRAINT chk_push_evaluation_runs_status
        CHECK (status IN (
            'UPLOADED', 'VALIDATING', 'EVALUATING', 'AGGREGATING',
            'COMPLETED', 'FAILED', 'CANCELLED'
        )),
    CONSTRAINT chk_push_evaluation_runs_preflight
        CHECK (preflight_status IN ('PASSED', 'FAILED')),
    CONSTRAINT chk_push_evaluation_runs_type
        CHECK (run_type IN ('INITIAL', 'FULL_RESCORE', 'ROW_CORRECTION')),
    CONSTRAINT chk_push_evaluation_runs_source_state
        CHECK (source_state IN ('AVAILABLE', 'EXPIRED', 'DELETED')),
    CONSTRAINT chk_push_evaluation_runs_progress
        CHECK (progress >= 0 AND progress <= 1),
    CONSTRAINT chk_push_evaluation_runs_counts
        CHECK (
            total_rows >= 0
            AND processed_rows >= 0
            AND processed_rows <= total_rows
            AND partial_failure_count >= 0
            AND partial_failure_count <= processed_rows
        ),
    CONSTRAINT chk_push_evaluation_runs_score
        CHECK (total_score IS NULL OR (total_score >= 0 AND total_score <= 100)),
    CONSTRAINT chk_push_evaluation_runs_verdict
        CHECK (verdict IS NULL OR verdict IN ('PASS', 'REVIEW', 'BLOCK')),
    CONSTRAINT chk_push_evaluation_runs_versions
        CHECK (
            decision_version >= 0
            AND version >= 0
            AND (profile_version IS NULL OR profile_version > 0)
            AND (parent_decision_version IS NULL OR parent_decision_version >= 0)
        ),
    CONSTRAINT chk_push_evaluation_runs_json
        CHECK (
            jsonb_typeof(preflight_summary_json) = 'object'
            AND (column_mapping_json IS NULL OR jsonb_typeof(column_mapping_json) = 'object')
        ),
    CONSTRAINT chk_push_evaluation_runs_hashes
        CHECK (
            (source_sha256 IS NULL OR source_sha256 ~ '^[0-9a-f]{64}$')
            AND (base_snapshot_hash IS NULL OR base_snapshot_hash ~ '^[0-9a-f]{64}$')
            AND (input_snapshot_hash IS NULL OR input_snapshot_hash ~ '^[0-9a-f]{64}$')
            AND (config_fingerprint IS NULL OR config_fingerprint ~ '^[0-9a-f]{64}$')
            AND (idempotency_key_hash IS NULL OR idempotency_key_hash ~ '^[0-9a-f]{64}$')
        ),
    CONSTRAINT chk_push_evaluation_runs_lifecycle
        CHECK (
            uploaded_at >= created_at
            AND updated_at >= created_at
            AND (started_at IS NULL OR started_at >= uploaded_at)
            AND (
                completed_at IS NULL
                OR (started_at IS NOT NULL AND completed_at >= started_at)
                OR (status = 'CANCELLED' AND started_at IS NULL AND completed_at >= uploaded_at)
            )
            AND (
                status = 'UPLOADED'
                OR (status = 'CANCELLED' AND started_at IS NULL)
                OR (
                    started_at IS NOT NULL
                    AND profile_id IS NOT NULL
                    AND profile_version IS NOT NULL
                    AND column_mapping_json IS NOT NULL
                    AND input_snapshot_hash IS NOT NULL
                    AND config_fingerprint IS NOT NULL
                )
            )
            AND (
                status NOT IN ('COMPLETED', 'FAILED', 'CANCELLED')
                OR completed_at IS NOT NULL
            )
        ),
    CONSTRAINT chk_push_evaluation_runs_lineage
        CHECK (
            (run_type = 'INITIAL'
                AND parent_run_id IS NULL
                AND changed_origin_row_id IS NULL
                AND parent_decision_version IS NULL)
            OR
            (run_type = 'FULL_RESCORE'
                AND parent_run_id IS NOT NULL
                AND root_run_id IS NOT NULL
                AND changed_origin_row_id IS NULL
                AND parent_decision_version IS NOT NULL)
            OR
            (run_type = 'ROW_CORRECTION'
                AND parent_run_id IS NOT NULL
                AND root_run_id IS NOT NULL
                AND changed_origin_row_id IS NOT NULL
                AND parent_decision_version IS NOT NULL)
        )
);

CREATE UNIQUE INDEX uq_push_evaluation_runs_non_null_idempotency
    ON push_evaluation_runs(project_id, owner_id, idempotency_key_hash)
    WHERE idempotency_key_hash IS NOT NULL;
CREATE INDEX idx_push_evaluation_runs_project_created
    ON push_evaluation_runs(project_id, created_at DESC, id DESC);
CREATE INDEX idx_push_evaluation_runs_worker
    ON push_evaluation_runs(status, updated_at, id)
    WHERE status IN ('VALIDATING', 'EVALUATING', 'AGGREGATING');
CREATE INDEX idx_push_evaluation_runs_retention
    ON push_evaluation_runs(retention_deadline, id)
    WHERE source_state = 'AVAILABLE';

CREATE TABLE push_content_revisions
(
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL REFERENCES test_case_projects(id) ON DELETE RESTRICT,
    origin_row_id UUID NOT NULL,
    parent_content_revision_id UUID REFERENCES push_content_revisions(id) ON DELETE RESTRICT,
    content_hash VARCHAR(64) NOT NULL,
    encrypted_artifact_locator TEXT NOT NULL,
    content_visibility VARCHAR(24) NOT NULL,
    created_by VARCHAR(255) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    retention_deadline TIMESTAMPTZ NOT NULL,

    CONSTRAINT uq_push_content_revisions_lineage
        UNIQUE (project_id, origin_row_id, content_hash),
    CONSTRAINT chk_push_content_revisions_hash
        CHECK (content_hash ~ '^[0-9a-f]{64}$'),
    CONSTRAINT chk_push_content_revisions_locator
        CHECK (
            btrim(encrypted_artifact_locator) <> ''
            AND encrypted_artifact_locator !~* '^(data|file|http|https):'
        ),
    CONSTRAINT chk_push_content_revisions_visibility
        CHECK (content_visibility IN ('AVAILABLE', 'EXPIRED', 'DELETED')),
    CONSTRAINT chk_push_content_revisions_retention
        CHECK (retention_deadline >= created_at)
);

CREATE INDEX idx_push_content_revisions_origin
    ON push_content_revisions(project_id, origin_row_id, created_at DESC);
CREATE INDEX idx_push_content_revisions_retention
    ON push_content_revisions(retention_deadline, id)
    WHERE content_visibility = 'AVAILABLE';

CREATE TABLE push_evaluation_rows
(
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL REFERENCES test_case_projects(id) ON DELETE RESTRICT,
    run_id UUID NOT NULL REFERENCES push_evaluation_runs(id) ON DELETE RESTRICT,
    row_number INTEGER NOT NULL,
    origin_row_id UUID NOT NULL,
    user_id_hmac VARCHAR(64) NOT NULL,
    content_hash VARCHAR(64) NOT NULL,
    initial_row_evaluation_id UUID,
    latest_row_evaluation_id UUID,
    system_verdict VARCHAR(16),
    effective_verdict VARCHAR(16),
    quality_score NUMERIC(6,3),
    max_severity VARCHAR(16),
    cluster_id UUID,
    requires_human_review BOOLEAN NOT NULL DEFAULT FALSE,
    semantic_state VARCHAR(32) NOT NULL DEFAULT 'NOT_REQUESTED',
    review_state VARCHAR(24) NOT NULL DEFAULT 'UNREVIEWED',
    source_state VARCHAR(24) NOT NULL DEFAULT 'AVAILABLE',
    content_visibility VARCHAR(24) NOT NULL DEFAULT 'AVAILABLE',
    display_metrics_json JSONB NOT NULL DEFAULT '{}'::jsonb,
    row_version BIGINT NOT NULL DEFAULT 0,
    review_version BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),

    CONSTRAINT uq_push_evaluation_rows_number
        UNIQUE (run_id, row_number),
    CONSTRAINT uq_push_evaluation_rows_origin
        UNIQUE (run_id, origin_row_id),
    CONSTRAINT chk_push_evaluation_rows_number
        CHECK (row_number > 0),
    CONSTRAINT chk_push_evaluation_rows_hashes
        CHECK (
            user_id_hmac ~ '^[0-9a-f]{64}$'
            AND content_hash ~ '^[0-9a-f]{64}$'
        ),
    CONSTRAINT chk_push_evaluation_rows_verdicts
        CHECK (
            (system_verdict IS NULL OR system_verdict IN ('PASS', 'REVIEW', 'BLOCK'))
            AND (effective_verdict IS NULL OR effective_verdict IN ('PASS', 'REVIEW', 'BLOCK'))
        ),
    CONSTRAINT chk_push_evaluation_rows_score
        CHECK (quality_score IS NULL OR (quality_score >= 0 AND quality_score <= 100)),
    CONSTRAINT chk_push_evaluation_rows_severity
        CHECK (max_severity IS NULL OR max_severity IN ('INFO', 'LOW', 'MEDIUM', 'HIGH', 'CRITICAL')),
    CONSTRAINT chk_push_evaluation_rows_semantic_state
        CHECK (semantic_state IN (
            'NOT_REQUESTED', 'QUEUED', 'RUNNING', 'COMPLETED',
            'PARTIAL', 'ABSTAINED', 'FAILED', 'UNCALIBRATED'
        )),
    CONSTRAINT chk_push_evaluation_rows_review_state
        CHECK (review_state IN ('UNREVIEWED', 'PENDING', 'APPROVED', 'REJECTED', 'OVERRIDDEN')),
    CONSTRAINT chk_push_evaluation_rows_source_state
        CHECK (source_state IN ('AVAILABLE', 'EXPIRED', 'DELETED')),
    CONSTRAINT chk_push_evaluation_rows_content_visibility
        CHECK (content_visibility IN ('AVAILABLE', 'EXPIRED', 'DELETED')),
    CONSTRAINT chk_push_evaluation_rows_json
        CHECK (jsonb_typeof(display_metrics_json) = 'object'),
    CONSTRAINT chk_push_evaluation_rows_versions
        CHECK (row_version >= 0 AND review_version >= 0),
    CONSTRAINT chk_push_evaluation_rows_timestamps
        CHECK (updated_at >= created_at)
);

CREATE INDEX idx_push_evaluation_rows_project_run
    ON push_evaluation_rows(project_id, run_id, row_number);
CREATE INDEX idx_push_evaluation_rows_filters
    ON push_evaluation_rows(project_id, run_id, effective_verdict, max_severity, review_state, row_number);
CREATE INDEX idx_push_evaluation_rows_origin
    ON push_evaluation_rows(project_id, origin_row_id, run_id);

CREATE TABLE push_row_evaluations
(
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL REFERENCES test_case_projects(id) ON DELETE RESTRICT,
    source_run_id UUID NOT NULL REFERENCES push_evaluation_runs(id) ON DELETE RESTRICT,
    root_run_id UUID NOT NULL REFERENCES push_evaluation_runs(id) ON DELETE RESTRICT,
    source_row_id UUID NOT NULL REFERENCES push_evaluation_rows(id) ON DELETE RESTRICT,
    origin_row_id UUID NOT NULL,
    parent_row_evaluation_id UUID REFERENCES push_row_evaluations(id) ON DELETE RESTRICT,
    content_revision_id UUID NOT NULL REFERENCES push_content_revisions(id) ON DELETE RESTRICT,
    revision_number INTEGER NOT NULL,
    trigger VARCHAR(24) NOT NULL,
    status VARCHAR(24) NOT NULL,
    contributes_to_batch_verdict BOOLEAN NOT NULL,
    system_verdict VARCHAR(16),
    quality_score NUMERIC(6,3),
    max_severity VARCHAR(16),
    semantic_state VARCHAR(32) NOT NULL DEFAULT 'NOT_REQUESTED',
    profile_version INTEGER NOT NULL,
    rule_version VARCHAR(80) NOT NULL,
    prompt_version VARCHAR(80),
    rubric_version VARCHAR(80),
    model_capability_profile_version VARCHAR(80),
    model_fingerprint VARCHAR(64),
    calibration_profile_version VARCHAR(80),
    calibration_status VARCHAR(24) NOT NULL DEFAULT 'NOT_APPLICABLE',
    recommendation_policy_version VARCHAR(80) NOT NULL,
    improvement_plan_json JSONB NOT NULL DEFAULT '{}'::jsonb,
    evaluation_fingerprint VARCHAR(64),
    semantic_cache_policy VARCHAR(16) NOT NULL DEFAULT 'ALLOW_REUSE',
    cache_status VARCHAR(16) NOT NULL DEFAULT 'MISS',
    latest_semantic_execution_id UUID,
    approval_id UUID,
    attempt_count INTEGER NOT NULL DEFAULT 0,
    version BIGINT NOT NULL DEFAULT 0,
    idempotency_key_hash VARCHAR(64) NOT NULL,
    failure_code VARCHAR(80),
    created_by VARCHAR(255) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    started_at TIMESTAMPTZ,
    completed_at TIMESTAMPTZ,

    CONSTRAINT uq_push_row_evaluations_revision
        UNIQUE (root_run_id, origin_row_id, revision_number),
    CONSTRAINT uq_push_row_evaluations_idempotency
        UNIQUE (project_id, idempotency_key_hash),
    CONSTRAINT chk_push_row_evaluations_revision
        CHECK (revision_number > 0),
    CONSTRAINT chk_push_row_evaluations_trigger
        CHECK (trigger IN (
            'BATCH_INITIAL', 'BATCH_CHILD', 'FULL_RESCORE',
            'SAME_CONTENT', 'EDITED_CONTENT'
        )),
    CONSTRAINT chk_push_row_evaluations_status
        CHECK (status IN (
            'QUEUED', 'VALIDATING', 'EVALUATING', 'AGGREGATING',
            'COMPLETED', 'FAILED', 'CANCELLED'
        )),
    CONSTRAINT chk_push_row_evaluations_verdict
        CHECK (system_verdict IS NULL OR system_verdict IN ('PASS', 'REVIEW', 'BLOCK')),
    CONSTRAINT chk_push_row_evaluations_score
        CHECK (quality_score IS NULL OR (quality_score >= 0 AND quality_score <= 100)),
    CONSTRAINT chk_push_row_evaluations_severity
        CHECK (max_severity IS NULL OR max_severity IN ('INFO', 'LOW', 'MEDIUM', 'HIGH', 'CRITICAL')),
    CONSTRAINT chk_push_row_evaluations_semantic_state
        CHECK (semantic_state IN (
            'NOT_REQUESTED', 'QUEUED', 'RUNNING', 'COMPLETED',
            'PARTIAL', 'ABSTAINED', 'FAILED', 'UNCALIBRATED'
        )),
    CONSTRAINT chk_push_row_evaluations_calibration
        CHECK (calibration_status IN (
            'NOT_APPLICABLE', 'CALIBRATED', 'UNCALIBRATED',
            'DEGRADED', 'ADVISORY_ONLY'
        )),
    CONSTRAINT chk_push_row_evaluations_cache
        CHECK (
            semantic_cache_policy IN ('ALLOW_REUSE', 'BYPASS')
            AND cache_status IN ('MISS', 'REUSED', 'BYPASSED')
        ),
    CONSTRAINT chk_push_row_evaluations_hashes
        CHECK (
            idempotency_key_hash ~ '^[0-9a-f]{64}$'
            AND (model_fingerprint IS NULL OR model_fingerprint ~ '^[0-9a-f]{64}$')
            AND (evaluation_fingerprint IS NULL OR evaluation_fingerprint ~ '^[0-9a-f]{64}$')
        ),
    CONSTRAINT chk_push_row_evaluations_json
        CHECK (jsonb_typeof(improvement_plan_json) = 'object'),
    CONSTRAINT chk_push_row_evaluations_counters
        CHECK (profile_version > 0 AND attempt_count >= 0 AND version >= 0),
    CONSTRAINT chk_push_row_evaluations_lifecycle
        CHECK (
            (started_at IS NULL OR started_at >= created_at)
            AND (completed_at IS NULL OR (started_at IS NOT NULL AND completed_at >= started_at))
            AND (
                status NOT IN ('COMPLETED', 'FAILED', 'CANCELLED')
                OR completed_at IS NOT NULL
            )
        )
);

ALTER TABLE push_evaluation_rows
    ADD CONSTRAINT fk_push_evaluation_rows_initial_evaluation
        FOREIGN KEY (initial_row_evaluation_id)
        REFERENCES push_row_evaluations(id) ON DELETE RESTRICT,
    ADD CONSTRAINT fk_push_evaluation_rows_latest_evaluation
        FOREIGN KEY (latest_row_evaluation_id)
        REFERENCES push_row_evaluations(id) ON DELETE RESTRICT;

CREATE INDEX idx_push_row_evaluations_source
    ON push_row_evaluations(project_id, source_run_id, source_row_id, revision_number DESC);
CREATE INDEX idx_push_row_evaluations_lineage
    ON push_row_evaluations(project_id, root_run_id, origin_row_id, revision_number DESC);
CREATE INDEX idx_push_row_evaluations_worker
    ON push_row_evaluations(status, created_at, id)
    WHERE status IN ('QUEUED', 'VALIDATING', 'EVALUATING', 'AGGREGATING');

CREATE TABLE push_row_evaluation_attempts
(
    id UUID PRIMARY KEY,
    row_evaluation_id UUID NOT NULL REFERENCES push_row_evaluations(id) ON DELETE RESTRICT,
    attempt_number INTEGER NOT NULL,
    trigger VARCHAR(24) NOT NULL,
    status VARCHAR(32) NOT NULL,
    cache_status VARCHAR(16) NOT NULL,
    semantic_execution_id UUID,
    failure_code VARCHAR(80),
    started_at TIMESTAMPTZ NOT NULL,
    completed_at TIMESTAMPTZ,

    CONSTRAINT uq_push_row_evaluation_attempts_number
        UNIQUE (row_evaluation_id, attempt_number),
    CONSTRAINT chk_push_row_evaluation_attempts_number
        CHECK (attempt_number > 0),
    CONSTRAINT chk_push_row_evaluation_attempts_trigger
        CHECK (trigger IN ('INITIAL', 'TECHNICAL_RETRY')),
    CONSTRAINT chk_push_row_evaluation_attempts_status
        CHECK (status IN (
            'QUEUED', 'RUNNING', 'COMPLETED', 'ABSTAINED',
            'INVALID_OUTPUT', 'REJECTED_BY_VALIDATOR',
            'RETRYABLE_FAILURE', 'FAILED', 'CANCELLED'
        )),
    CONSTRAINT chk_push_row_evaluation_attempts_cache
        CHECK (cache_status IN ('MISS', 'REUSED', 'BYPASSED')),
    CONSTRAINT chk_push_row_evaluation_attempts_timestamps
        CHECK (completed_at IS NULL OR completed_at >= started_at)
);

CREATE TABLE push_semantic_stage_attempts
(
    id UUID PRIMARY KEY,
    row_evaluation_id UUID NOT NULL REFERENCES push_row_evaluations(id) ON DELETE RESTRICT,
    semantic_batch_id UUID NOT NULL,
    semantic_task_type VARCHAR(40) NOT NULL,
    candidate_ref VARCHAR(160),
    attempt_number INTEGER NOT NULL,
    status VARCHAR(32) NOT NULL,
    model_fingerprint VARCHAR(64) NOT NULL,
    prompt_version VARCHAR(80) NOT NULL,
    rubric_version VARCHAR(80) NOT NULL,
    output_schema_version VARCHAR(80) NOT NULL,
    calibration_profile_version VARCHAR(80) NOT NULL,
    semantic_execution_id UUID NOT NULL,
    failure_reason_code VARCHAR(80),
    input_fingerprint VARCHAR(64) NOT NULL,
    output_fingerprint VARCHAR(64),
    input_tokens INTEGER NOT NULL DEFAULT 0,
    output_tokens INTEGER NOT NULL DEFAULT 0,
    latency_millis BIGINT NOT NULL DEFAULT 0,
    started_at TIMESTAMPTZ NOT NULL,
    completed_at TIMESTAMPTZ,

    CONSTRAINT uq_push_semantic_stage_attempts_number
        UNIQUE (row_evaluation_id, semantic_task_type, candidate_ref, attempt_number),
    CONSTRAINT chk_push_semantic_stage_attempts_task
        CHECK (semantic_task_type IN (
            'CLAIM_EXTRACT', 'LANGUAGE_RELATION_EVALUATE',
            'TONE_SAFETY_CLASSIFY', 'FINDING_VERIFY', 'REMEDIATION_PLAN'
        )),
    CONSTRAINT chk_push_semantic_stage_attempts_candidate
        CHECK (
            (semantic_task_type IN ('FINDING_VERIFY', 'REMEDIATION_PLAN') AND candidate_ref IS NOT NULL)
            OR
            (semantic_task_type NOT IN ('FINDING_VERIFY', 'REMEDIATION_PLAN') AND candidate_ref IS NULL)
        ),
    CONSTRAINT chk_push_semantic_stage_attempts_number
        CHECK (attempt_number > 0),
    CONSTRAINT chk_push_semantic_stage_attempts_status
        CHECK (status IN (
            'QUEUED', 'RUNNING', 'COMPLETED', 'ABSTAINED',
            'INVALID_OUTPUT', 'REJECTED_BY_VALIDATOR',
            'RETRYABLE_FAILURE', 'FAILED'
        )),
    CONSTRAINT chk_push_semantic_stage_attempts_hashes
        CHECK (
            model_fingerprint ~ '^[0-9a-f]{64}$'
            AND input_fingerprint ~ '^[0-9a-f]{64}$'
            AND (output_fingerprint IS NULL OR output_fingerprint ~ '^[0-9a-f]{64}$')
        ),
    CONSTRAINT chk_push_semantic_stage_attempts_counters
        CHECK (
            input_tokens >= 0
            AND output_tokens >= 0
            AND latency_millis >= 0
        ),
    CONSTRAINT chk_push_semantic_stage_attempts_timestamps
        CHECK (completed_at IS NULL OR completed_at >= started_at)
);

CREATE INDEX idx_push_semantic_stage_attempts_batch
    ON push_semantic_stage_attempts(semantic_batch_id, semantic_task_type, status);

CREATE TABLE push_evaluation_findings
(
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL REFERENCES test_case_projects(id) ON DELETE RESTRICT,
    run_id UUID NOT NULL REFERENCES push_evaluation_runs(id) ON DELETE RESTRICT,
    row_id UUID NOT NULL REFERENCES push_evaluation_rows(id) ON DELETE RESTRICT,
    row_evaluation_id UUID NOT NULL REFERENCES push_row_evaluations(id) ON DELETE RESTRICT,
    rule_code VARCHAR(100) NOT NULL,
    severity VARCHAR(16) NOT NULL,
    verification_status VARCHAR(32) NOT NULL,
    calibration_status VARCHAR(24) NOT NULL,
    calibrated_reliability NUMERIC(7,6),
    calibration_profile_version VARCHAR(80),
    evidence JSONB NOT NULL,
    details_json JSONB NOT NULL DEFAULT '{}'::jsonb,
    source VARCHAR(24) NOT NULL,
    rule_version VARCHAR(80) NOT NULL,
    remediation_status VARCHAR(32) NOT NULL,
    remediation_reason_code VARCHAR(80),
    remediation_action_code VARCHAR(80),
    remediation_target_fields JSONB NOT NULL DEFAULT '[]'::jsonb,
    remediation_guidance TEXT,
    remediation_constraints_json JSONB NOT NULL DEFAULT '{}'::jsonb,
    requires_external_fact BOOLEAN NOT NULL DEFAULT FALSE,
    remediation_source VARCHAR(32),
    remediation_validation_status VARCHAR(32),
    remediation_definition_version VARCHAR(80),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),

    CONSTRAINT chk_push_evaluation_findings_severity
        CHECK (severity IN ('INFO', 'LOW', 'MEDIUM', 'HIGH', 'CRITICAL')),
    CONSTRAINT chk_push_evaluation_findings_verification
        CHECK (verification_status IN (
            'NOT_REQUIRED', 'UNVERIFIED', 'VERIFIED',
            'REJECTED', 'ABSTAINED', 'MANUAL_REQUIRED'
        )),
    CONSTRAINT chk_push_evaluation_findings_calibration
        CHECK (calibration_status IN (
            'NOT_APPLICABLE', 'CALIBRATED', 'UNCALIBRATED',
            'DEGRADED', 'ADVISORY_ONLY'
        )),
    CONSTRAINT chk_push_evaluation_findings_reliability
        CHECK (
            calibrated_reliability IS NULL
            OR (calibrated_reliability >= 0 AND calibrated_reliability <= 1)
        ),
    CONSTRAINT chk_push_evaluation_findings_source
        CHECK (source IN ('DETERMINISTIC', 'SEMANTIC', 'MANUAL')),
    CONSTRAINT chk_push_evaluation_findings_remediation_status
        CHECK (remediation_status IN (
            'NOT_APPLICABLE', 'AVAILABLE', 'MANUAL_REQUIRED',
            'BLOCKED_BY_EXTERNAL_FACT', 'REJECTED'
        )),
    CONSTRAINT chk_push_evaluation_findings_json
        CHECK (
            jsonb_typeof(evidence) IN ('object', 'array')
            AND jsonb_typeof(details_json) = 'object'
            AND jsonb_typeof(remediation_target_fields) = 'array'
            AND jsonb_typeof(remediation_constraints_json) = 'object'
        )
);

CREATE INDEX idx_push_evaluation_findings_row_evaluation
    ON push_evaluation_findings(project_id, row_evaluation_id, severity, rule_code);
CREATE INDEX idx_push_evaluation_findings_run_filters
    ON push_evaluation_findings(project_id, run_id, severity, source, verification_status);

CREATE TABLE push_row_review_decisions
(
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL REFERENCES test_case_projects(id) ON DELETE RESTRICT,
    row_evaluation_id UUID NOT NULL REFERENCES push_row_evaluations(id) ON DELETE RESTRICT,
    finding_id UUID REFERENCES push_evaluation_findings(id) ON DELETE RESTRICT,
    action VARCHAR(32) NOT NULL,
    reason TEXT NOT NULL,
    previous_effective_verdict VARCHAR(16) NOT NULL,
    new_effective_verdict VARCHAR(16) NOT NULL,
    decision_version BIGINT NOT NULL,
    created_by VARCHAR(255) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),

    CONSTRAINT uq_push_row_review_decisions_version
        UNIQUE (row_evaluation_id, decision_version),
    CONSTRAINT chk_push_row_review_decisions_action
        CHECK (action IN (
            'APPROVE', 'REJECT', 'OVERRIDE_PASS',
            'OVERRIDE_REVIEW', 'OVERRIDE_BLOCK', 'CLEAR_OVERRIDE'
        )),
    CONSTRAINT chk_push_row_review_decisions_reason
        CHECK (btrim(reason) <> '' AND length(reason) <= 2000),
    CONSTRAINT chk_push_row_review_decisions_verdicts
        CHECK (
            previous_effective_verdict IN ('PASS', 'REVIEW', 'BLOCK')
            AND new_effective_verdict IN ('PASS', 'REVIEW', 'BLOCK')
        ),
    CONSTRAINT chk_push_row_review_decisions_version
        CHECK (decision_version > 0)
);

CREATE TABLE push_row_review_projections
(
    row_evaluation_id UUID PRIMARY KEY REFERENCES push_row_evaluations(id) ON DELETE RESTRICT,
    project_id UUID NOT NULL REFERENCES test_case_projects(id) ON DELETE RESTRICT,
    effective_verdict VARCHAR(16) NOT NULL,
    review_state VARCHAR(24) NOT NULL,
    review_version BIGINT NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),

    CONSTRAINT chk_push_row_review_projections_verdict
        CHECK (effective_verdict IN ('PASS', 'REVIEW', 'BLOCK')),
    CONSTRAINT chk_push_row_review_projections_state
        CHECK (review_state IN ('UNREVIEWED', 'PENDING', 'APPROVED', 'REJECTED', 'OVERRIDDEN')),
    CONSTRAINT chk_push_row_review_projections_version
        CHECK (review_version >= 0)
);

CREATE TABLE push_evaluation_clusters
(
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL REFERENCES test_case_projects(id) ON DELETE RESTRICT,
    run_id UUID NOT NULL REFERENCES push_evaluation_runs(id) ON DELETE RESTRICT,
    algorithm_version VARCHAR(80) NOT NULL,
    embedding_version VARCHAR(160),
    threshold_version VARCHAR(80) NOT NULL,
    config_fingerprint VARCHAR(64) NOT NULL,
    cluster_size INTEGER NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),

    CONSTRAINT chk_push_evaluation_clusters_hash
        CHECK (config_fingerprint ~ '^[0-9a-f]{64}$'),
    CONSTRAINT chk_push_evaluation_clusters_size
        CHECK (cluster_size > 0)
);

ALTER TABLE push_evaluation_rows
    ADD CONSTRAINT fk_push_evaluation_rows_cluster
        FOREIGN KEY (cluster_id)
        REFERENCES push_evaluation_clusters(id) ON DELETE RESTRICT;

CREATE INDEX idx_push_evaluation_clusters_run
    ON push_evaluation_clusters(project_id, run_id, cluster_size DESC, id);

CREATE TABLE push_row_metric_results
(
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL REFERENCES test_case_projects(id) ON DELETE RESTRICT,
    run_id UUID NOT NULL REFERENCES push_evaluation_runs(id) ON DELETE RESTRICT,
    row_id UUID NOT NULL REFERENCES push_evaluation_rows(id) ON DELETE RESTRICT,
    row_evaluation_id UUID NOT NULL REFERENCES push_row_evaluations(id) ON DELETE RESTRICT,
    metric_key VARCHAR(120) NOT NULL,
    metric_definition_version VARCHAR(80) NOT NULL,
    metric_catalog_version VARCHAR(80) NOT NULL,
    status VARCHAR(24) NOT NULL,
    value_type VARCHAR(16) NOT NULL,
    numeric_value NUMERIC,
    boolean_value BOOLEAN,
    text_value VARCHAR(320),
    reason_code VARCHAR(80),
    config_fingerprint VARCHAR(64) NOT NULL,
    population_fingerprint VARCHAR(64),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),

    CONSTRAINT uq_push_row_metric_results_metric
        UNIQUE (row_evaluation_id, metric_key, metric_definition_version),
    CONSTRAINT chk_push_row_metric_results_status
        CHECK (status IN ('AVAILABLE', 'NOT_APPLICABLE', 'MISSING', 'FAILED')),
    CONSTRAINT chk_push_row_metric_results_type
        CHECK (value_type IN ('NUMBER', 'BOOLEAN', 'TEXT')),
    CONSTRAINT chk_push_row_metric_results_value
        CHECK (
            (status = 'AVAILABLE' AND (
                (value_type = 'NUMBER' AND numeric_value IS NOT NULL
                    AND boolean_value IS NULL AND text_value IS NULL)
                OR
                (value_type = 'BOOLEAN' AND numeric_value IS NULL
                    AND boolean_value IS NOT NULL AND text_value IS NULL)
                OR
                (value_type = 'TEXT' AND numeric_value IS NULL
                    AND boolean_value IS NULL AND text_value IS NOT NULL)
            ))
            OR
            (status <> 'AVAILABLE'
                AND numeric_value IS NULL
                AND boolean_value IS NULL
                AND text_value IS NULL
                AND reason_code IS NOT NULL)
        ),
    CONSTRAINT chk_push_row_metric_results_hashes
        CHECK (
            config_fingerprint ~ '^[0-9a-f]{64}$'
            AND (population_fingerprint IS NULL OR population_fingerprint ~ '^[0-9a-f]{64}$')
        )
);

CREATE INDEX idx_push_row_metric_results_query
    ON push_row_metric_results(
        project_id, run_id, metric_key, metric_definition_version, status, row_id
    );

CREATE TABLE push_dashboard_snapshots
(
    id UUID PRIMARY KEY,
    opaque_token_hash VARCHAR(64) NOT NULL UNIQUE,
    project_id UUID NOT NULL REFERENCES test_case_projects(id) ON DELETE RESTRICT,
    run_id UUID NOT NULL REFERENCES push_evaluation_runs(id) ON DELETE RESTRICT,
    decision_version BIGINT NOT NULL,
    review_cutoff TIMESTAMPTZ NOT NULL,
    data_watermark TIMESTAMPTZ NOT NULL,
    config_fingerprint VARCHAR(64) NOT NULL,
    filter_fingerprint VARCHAR(64) NOT NULL,
    metric_catalog_version VARCHAR(80) NOT NULL,
    metric_definition_version VARCHAR(80) NOT NULL,
    etag VARCHAR(96) NOT NULL,
    aggregate_payload JSONB NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    expires_at TIMESTAMPTZ NOT NULL,

    CONSTRAINT uq_push_dashboard_snapshots_identity
        UNIQUE (
            project_id, run_id, decision_version, data_watermark,
            config_fingerprint, filter_fingerprint,
            metric_catalog_version, metric_definition_version
        ),
    CONSTRAINT chk_push_dashboard_snapshots_versions
        CHECK (decision_version >= 0),
    CONSTRAINT chk_push_dashboard_snapshots_hashes
        CHECK (
            opaque_token_hash ~ '^[0-9a-f]{64}$'
            AND config_fingerprint ~ '^[0-9a-f]{64}$'
            AND filter_fingerprint ~ '^[0-9a-f]{64}$'
        ),
    CONSTRAINT chk_push_dashboard_snapshots_payload
        CHECK (jsonb_typeof(aggregate_payload) = 'object'),
    CONSTRAINT chk_push_dashboard_snapshots_timestamps
        CHECK (
            review_cutoff <= data_watermark
            AND created_at <= expires_at
        )
);

CREATE INDEX idx_push_dashboard_snapshots_lookup
    ON push_dashboard_snapshots(project_id, run_id, created_at DESC);
CREATE INDEX idx_push_dashboard_snapshots_expiry
    ON push_dashboard_snapshots(expires_at, id);

CREATE TABLE push_evaluation_state_events
(
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL REFERENCES test_case_projects(id) ON DELETE RESTRICT,
    run_id UUID NOT NULL REFERENCES push_evaluation_runs(id) ON DELETE RESTRICT,
    sequence_number BIGINT NOT NULL,
    previous_status VARCHAR(24),
    new_status VARCHAR(24) NOT NULL,
    reason_code VARCHAR(80),
    actor_id VARCHAR(255) NOT NULL,
    occurred_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    metadata_json JSONB NOT NULL DEFAULT '{}'::jsonb,

    CONSTRAINT uq_push_evaluation_state_events_sequence
        UNIQUE (run_id, sequence_number),
    CONSTRAINT chk_push_evaluation_state_events_sequence
        CHECK (sequence_number > 0),
    CONSTRAINT chk_push_evaluation_state_events_previous
        CHECK (
            previous_status IS NULL
            OR previous_status IN (
                'UPLOADED', 'VALIDATING', 'EVALUATING', 'AGGREGATING',
                'COMPLETED', 'FAILED', 'CANCELLED'
            )
        ),
    CONSTRAINT chk_push_evaluation_state_events_new
        CHECK (new_status IN (
            'UPLOADED', 'VALIDATING', 'EVALUATING', 'AGGREGATING',
            'COMPLETED', 'FAILED', 'CANCELLED'
        )),
    CONSTRAINT chk_push_evaluation_state_events_json
        CHECK (jsonb_typeof(metadata_json) = 'object')
);

CREATE INDEX idx_push_evaluation_state_events_run
    ON push_evaluation_state_events(project_id, run_id, sequence_number);

CREATE TABLE push_evaluation_jobs
(
    run_id UUID PRIMARY KEY REFERENCES push_evaluation_runs(id) ON DELETE RESTRICT,
    project_id UUID NOT NULL REFERENCES test_case_projects(id) ON DELETE RESTRICT,
    status VARCHAR(24) NOT NULL,
    checkpoint_row_number INTEGER NOT NULL DEFAULT 0,
    lease_owner VARCHAR(160),
    lease_token UUID,
    lease_expires_at TIMESTAMPTZ,
    attempt_count INTEGER NOT NULL DEFAULT 0,
    next_attempt_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    failure_code VARCHAR(80),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),

    CONSTRAINT chk_push_evaluation_jobs_status
        CHECK (status IN ('QUEUED', 'CLAIMED', 'RETRY_WAIT', 'COMPLETED', 'FAILED', 'CANCELLED')),
    CONSTRAINT chk_push_evaluation_jobs_counters
        CHECK (checkpoint_row_number >= 0 AND attempt_count >= 0),
    CONSTRAINT chk_push_evaluation_jobs_lease
        CHECK (
            (status = 'CLAIMED'
                AND lease_owner IS NOT NULL
                AND lease_token IS NOT NULL
                AND lease_expires_at IS NOT NULL)
            OR
            (status <> 'CLAIMED')
        ),
    CONSTRAINT chk_push_evaluation_jobs_timestamps
        CHECK (updated_at >= created_at)
);

CREATE INDEX idx_push_evaluation_jobs_claim
    ON push_evaluation_jobs(status, next_attempt_at, lease_expires_at, run_id)
    WHERE status IN ('QUEUED', 'CLAIMED', 'RETRY_WAIT');

CREATE TABLE push_evaluation_exports
(
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL REFERENCES test_case_projects(id) ON DELETE RESTRICT,
    run_id UUID NOT NULL REFERENCES push_evaluation_runs(id) ON DELETE RESTRICT,
    requested_by VARCHAR(255) NOT NULL,
    export_type VARCHAR(24) NOT NULL,
    status VARCHAR(24) NOT NULL,
    selection_fingerprint VARCHAR(64) NOT NULL,
    report_fingerprint VARCHAR(64),
    artifact_locator TEXT,
    artifact_sha256 VARCHAR(64),
    download_token_hash VARCHAR(64),
    idempotency_key_hash VARCHAR(64) NOT NULL,
    failure_code VARCHAR(80),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    completed_at TIMESTAMPTZ,
    expires_at TIMESTAMPTZ,

    CONSTRAINT uq_push_evaluation_exports_idempotency
        UNIQUE (project_id, requested_by, idempotency_key_hash),
    CONSTRAINT chk_push_evaluation_exports_type
        CHECK (export_type IN ('ANNOTATED_CSV', 'CORRECTED_CSV', 'JSON_REPORT')),
    CONSTRAINT chk_push_evaluation_exports_status
        CHECK (status IN ('QUEUED', 'RUNNING', 'COMPLETED', 'FAILED', 'CANCELLED', 'EXPIRED')),
    CONSTRAINT chk_push_evaluation_exports_hashes
        CHECK (
            selection_fingerprint ~ '^[0-9a-f]{64}$'
            AND idempotency_key_hash ~ '^[0-9a-f]{64}$'
            AND (report_fingerprint IS NULL OR report_fingerprint ~ '^[0-9a-f]{64}$')
            AND (artifact_sha256 IS NULL OR artifact_sha256 ~ '^[0-9a-f]{64}$')
            AND (download_token_hash IS NULL OR download_token_hash ~ '^[0-9a-f]{64}$')
        ),
    CONSTRAINT chk_push_evaluation_exports_terminal
        CHECK (
            (status = 'COMPLETED'
                AND completed_at IS NOT NULL
                AND expires_at IS NOT NULL
                AND artifact_locator IS NOT NULL
                AND artifact_sha256 IS NOT NULL
                AND report_fingerprint IS NOT NULL
                AND download_token_hash IS NOT NULL)
            OR status <> 'COMPLETED'
        ),
    CONSTRAINT chk_push_evaluation_exports_timestamps
        CHECK (
            (completed_at IS NULL OR completed_at >= created_at)
            AND (expires_at IS NULL OR (completed_at IS NOT NULL AND expires_at >= completed_at))
        )
);

CREATE INDEX idx_push_evaluation_exports_project
    ON push_evaluation_exports(project_id, run_id, created_at DESC);
CREATE INDEX idx_push_evaluation_exports_expiry
    ON push_evaluation_exports(expires_at, id)
    WHERE status = 'COMPLETED';

CREATE TABLE push_evaluation_export_selections
(
    export_id UUID NOT NULL REFERENCES push_evaluation_exports(id) ON DELETE RESTRICT,
    origin_row_id UUID NOT NULL,
    row_evaluation_id UUID NOT NULL REFERENCES push_row_evaluations(id) ON DELETE RESTRICT,
    content_revision_id UUID NOT NULL REFERENCES push_content_revisions(id) ON DELETE RESTRICT,
    logical_order INTEGER NOT NULL,
    PRIMARY KEY (export_id, origin_row_id),

    CONSTRAINT uq_push_evaluation_export_selections_order
        UNIQUE (export_id, logical_order),
    CONSTRAINT chk_push_evaluation_export_selections_order
        CHECK (logical_order > 0)
);

-- Published profiles and completed evaluation facts are immutable. Mutable drafts,
-- jobs and projections remain updateable through their own optimistic-lock contracts.
CREATE OR REPLACE FUNCTION guard_push_evaluation_profile_mutation()
RETURNS trigger
LANGUAGE plpgsql
AS $$
BEGIN
    IF OLD.status IN ('PUBLISHED', 'RETIRED') THEN
        RAISE EXCEPTION 'published push evaluation profiles are immutable'
            USING ERRCODE = '23514';
    END IF;
    IF TG_OP = 'DELETE' THEN
        RETURN OLD;
    END IF;
    RETURN NEW;
END
$$;

CREATE TRIGGER trg_push_evaluation_profiles_immutable
    BEFORE UPDATE OR DELETE ON push_evaluation_profiles
    FOR EACH ROW
    EXECUTE FUNCTION guard_push_evaluation_profile_mutation();

CREATE OR REPLACE FUNCTION guard_push_evaluation_run_snapshot()
RETURNS trigger
LANGUAGE plpgsql
AS $$
BEGIN
    IF OLD.status <> 'UPLOADED' AND (
        NEW.project_id IS DISTINCT FROM OLD.project_id
        OR NEW.owner_id IS DISTINCT FROM OLD.owner_id
        OR NEW.source_sha256 IS DISTINCT FROM OLD.source_sha256
        OR NEW.column_mapping_json IS DISTINCT FROM OLD.column_mapping_json
        OR NEW.profile_id IS DISTINCT FROM OLD.profile_id
        OR NEW.profile_version IS DISTINCT FROM OLD.profile_version
        OR NEW.input_snapshot_hash IS DISTINCT FROM OLD.input_snapshot_hash
        OR NEW.config_fingerprint IS DISTINCT FROM OLD.config_fingerprint
        OR NEW.semantic_approval_id IS DISTINCT FROM OLD.semantic_approval_id
        OR NEW.parent_run_id IS DISTINCT FROM OLD.parent_run_id
        OR NEW.root_run_id IS DISTINCT FROM OLD.root_run_id
        OR NEW.run_type IS DISTINCT FROM OLD.run_type
        OR NEW.changed_origin_row_id IS DISTINCT FROM OLD.changed_origin_row_id
    ) THEN
        RAISE EXCEPTION 'started push evaluation run snapshot is immutable'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END
$$;

CREATE TRIGGER trg_push_evaluation_runs_snapshot_immutable
    BEFORE UPDATE ON push_evaluation_runs
    FOR EACH ROW
    EXECUTE FUNCTION guard_push_evaluation_run_snapshot();

CREATE OR REPLACE FUNCTION guard_terminal_push_row_evaluation()
RETURNS trigger
LANGUAGE plpgsql
AS $$
BEGIN
    IF OLD.status IN ('COMPLETED', 'FAILED', 'CANCELLED') THEN
        RAISE EXCEPTION 'terminal push row evaluation is immutable'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END
$$;

CREATE TRIGGER trg_push_row_evaluations_terminal_immutable
    BEFORE UPDATE OR DELETE ON push_row_evaluations
    FOR EACH ROW
    EXECUTE FUNCTION guard_terminal_push_row_evaluation();

CREATE OR REPLACE FUNCTION guard_push_content_revision_mutation()
RETURNS trigger
LANGUAGE plpgsql
AS $$
BEGIN
    IF TG_OP = 'DELETE' THEN
        RAISE EXCEPTION 'push content revisions cannot be deleted directly'
            USING ERRCODE = '23514';
    END IF;
    IF NEW.id IS DISTINCT FROM OLD.id
        OR NEW.project_id IS DISTINCT FROM OLD.project_id
        OR NEW.origin_row_id IS DISTINCT FROM OLD.origin_row_id
        OR NEW.parent_content_revision_id IS DISTINCT FROM OLD.parent_content_revision_id
        OR NEW.content_hash IS DISTINCT FROM OLD.content_hash
        OR NEW.encrypted_artifact_locator IS DISTINCT FROM OLD.encrypted_artifact_locator
        OR NEW.created_by IS DISTINCT FROM OLD.created_by
        OR NEW.created_at IS DISTINCT FROM OLD.created_at
        OR NEW.retention_deadline IS DISTINCT FROM OLD.retention_deadline
        OR NOT (
            OLD.content_visibility = NEW.content_visibility
            OR (OLD.content_visibility = 'AVAILABLE'
                AND NEW.content_visibility IN ('EXPIRED', 'DELETED'))
            OR (OLD.content_visibility = 'EXPIRED' AND NEW.content_visibility = 'DELETED')
        )
    THEN
        RAISE EXCEPTION 'push content revision facts are immutable'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END
$$;

CREATE OR REPLACE FUNCTION reject_pushquality_append_only_mutation()
RETURNS trigger
LANGUAGE plpgsql
AS $$
BEGIN
    RAISE EXCEPTION 'push quality record is append-only'
        USING ERRCODE = '23514';
END
$$;

CREATE TRIGGER trg_push_content_revisions_immutable
    BEFORE UPDATE OR DELETE ON push_content_revisions
    FOR EACH ROW EXECUTE FUNCTION guard_push_content_revision_mutation();
CREATE TRIGGER trg_push_evaluation_findings_append_only
    BEFORE UPDATE OR DELETE ON push_evaluation_findings
    FOR EACH ROW EXECUTE FUNCTION reject_pushquality_append_only_mutation();
CREATE TRIGGER trg_push_row_review_decisions_append_only
    BEFORE UPDATE OR DELETE ON push_row_review_decisions
    FOR EACH ROW EXECUTE FUNCTION reject_pushquality_append_only_mutation();
CREATE TRIGGER trg_push_row_metric_results_append_only
    BEFORE UPDATE OR DELETE ON push_row_metric_results
    FOR EACH ROW EXECUTE FUNCTION reject_pushquality_append_only_mutation();
CREATE TRIGGER trg_push_evaluation_clusters_append_only
    BEFORE UPDATE OR DELETE ON push_evaluation_clusters
    FOR EACH ROW EXECUTE FUNCTION reject_pushquality_append_only_mutation();
CREATE TRIGGER trg_push_dashboard_snapshots_append_only
    BEFORE UPDATE OR DELETE ON push_dashboard_snapshots
    FOR EACH ROW EXECUTE FUNCTION reject_pushquality_append_only_mutation();
CREATE TRIGGER trg_push_evaluation_state_events_append_only
    BEFORE UPDATE OR DELETE ON push_evaluation_state_events
    FOR EACH ROW EXECUTE FUNCTION reject_pushquality_append_only_mutation();
CREATE TRIGGER trg_push_evaluation_export_selections_append_only
    BEFORE UPDATE OR DELETE ON push_evaluation_export_selections
    FOR EACH ROW EXECUTE FUNCTION reject_pushquality_append_only_mutation();

REVOKE ALL ON TABLE
    push_evaluation_profiles,
    push_evaluation_runs,
    push_content_revisions,
    push_evaluation_rows,
    push_row_evaluations,
    push_row_evaluation_attempts,
    push_semantic_stage_attempts,
    push_evaluation_findings,
    push_row_review_decisions,
    push_row_review_projections,
    push_evaluation_clusters,
    push_row_metric_results,
    push_dashboard_snapshots,
    push_evaluation_state_events,
    push_evaluation_jobs,
    push_evaluation_exports,
    push_evaluation_export_selections
FROM PUBLIC;

DO $pushquality_runtime_acl$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_runtime') THEN
        GRANT SELECT, INSERT, UPDATE ON TABLE
            push_evaluation_profiles,
            push_evaluation_runs,
            push_evaluation_rows,
            push_row_evaluations,
            push_row_evaluation_attempts,
            push_semantic_stage_attempts,
            push_row_review_projections,
            push_evaluation_jobs,
            push_evaluation_exports
        TO qa_runtime;

        GRANT SELECT, INSERT ON TABLE
            push_content_revisions,
            push_evaluation_findings,
            push_row_review_decisions,
            push_evaluation_clusters,
            push_row_metric_results,
            push_dashboard_snapshots,
            push_evaluation_state_events,
            push_evaluation_export_selections
        TO qa_runtime;

        GRANT UPDATE (content_visibility)
            ON TABLE push_content_revisions
            TO qa_runtime;
    END IF;
END
$pushquality_runtime_acl$;

COMMENT ON TABLE push_evaluation_runs IS
    'Project-scoped upload/start/evaluation resource; UPLOADED never implies evaluation started.';
COMMENT ON TABLE push_content_revisions IS
    'Private encrypted content locators; contains neither raw push content nor raw recipient identifiers.';
COMMENT ON TABLE push_row_evaluations IS
    'Immutable-after-terminal row evaluation revisions with stable root/origin lineage.';
COMMENT ON TABLE push_semantic_stage_attempts IS
    'Bounded semantic attempt metadata only; full model responses and chain-of-thought are prohibited.';
COMMENT ON TABLE push_row_review_decisions IS
    'Append-only human review decisions overlaying immutable system evaluations.';
COMMENT ON TABLE push_dashboard_snapshots IS
    'Immutable typed aggregate snapshots addressed by a hash of an opaque client token.';
