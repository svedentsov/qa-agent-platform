ALTER TABLE push_row_evaluations
    ADD CONSTRAINT uq_push_row_evaluations_project_id
        UNIQUE (project_id, id);

CREATE TABLE push_user_context_snapshots
(
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL REFERENCES test_case_projects(id)
        ON DELETE RESTRICT,
    subject_key_hash CHAR(64) NOT NULL,
    version INTEGER NOT NULL,
    schema_version VARCHAR(80) NOT NULL,
    payload_json JSONB NOT NULL,
    payload_hash CHAR(64) NOT NULL,
    created_by VARCHAR(160) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    expires_at TIMESTAMPTZ NOT NULL,

    CONSTRAINT uq_push_user_context_project_id
        UNIQUE (project_id, id),
    CONSTRAINT uq_push_user_context_version
        UNIQUE (project_id, subject_key_hash, version),
    CONSTRAINT uq_push_user_context_payload
        UNIQUE (project_id, subject_key_hash, payload_hash),
    CONSTRAINT chk_push_user_context_hashes
        CHECK (
            subject_key_hash ~ '^[0-9a-f]{64}$'
            AND payload_hash ~ '^[0-9a-f]{64}$'
        ),
    CONSTRAINT chk_push_user_context_version
        CHECK (version > 0),
    CONSTRAINT chk_push_user_context_schema
        CHECK (
            schema_version = 'push-user-context-v1'
            AND jsonb_typeof(payload_json) = 'object'
            AND payload_json ->> 'schemaVersion'
                = 'push-user-context-v1'
        ),
    CONSTRAINT chk_push_user_context_expiry
        CHECK (created_at < expires_at)
);

CREATE INDEX idx_push_user_context_subject
    ON push_user_context_snapshots(
        project_id,
        subject_key_hash,
        version DESC
    );
CREATE INDEX idx_push_user_context_expiry
    ON push_user_context_snapshots(expires_at, id);

CREATE TRIGGER trg_push_user_context_snapshots_immutable
    BEFORE UPDATE OR DELETE ON push_user_context_snapshots
    FOR EACH ROW
    EXECUTE FUNCTION reject_pushquality_append_only_mutation();

CREATE TABLE push_personalization_actions
(
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL REFERENCES test_case_projects(id)
        ON DELETE RESTRICT,
    action_ref VARCHAR(160) NOT NULL,
    version INTEGER NOT NULL,
    row_evaluation_id UUID NOT NULL,
    content_hash CHAR(64) NOT NULL,
    schema_version VARCHAR(80) NOT NULL,
    metadata_json JSONB NOT NULL,
    metadata_hash CHAR(64) NOT NULL,
    created_by VARCHAR(160) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),

    CONSTRAINT uq_push_personalization_action_project_id
        UNIQUE (project_id, id),
    CONSTRAINT uq_push_personalization_action_version
        UNIQUE (project_id, action_ref, version),
    CONSTRAINT uq_push_personalization_action_source
        UNIQUE (
            project_id,
            action_ref,
            row_evaluation_id,
            metadata_hash
        ),
    CONSTRAINT fk_push_personalization_action_evaluation
        FOREIGN KEY (project_id, row_evaluation_id)
        REFERENCES push_row_evaluations(project_id, id)
        ON DELETE RESTRICT,
    CONSTRAINT chk_push_personalization_action_ref
        CHECK (
            action_ref ~ '^[A-Za-z0-9][A-Za-z0-9_.:-]{0,159}$'
            AND action_ref <> 'NO_SEND'
        ),
    CONSTRAINT chk_push_personalization_action_version
        CHECK (version > 0),
    CONSTRAINT chk_push_personalization_action_hashes
        CHECK (
            content_hash ~ '^[0-9a-f]{64}$'
            AND metadata_hash ~ '^[0-9a-f]{64}$'
        ),
    CONSTRAINT chk_push_personalization_action_schema
        CHECK (
            schema_version = 'push-personalization-action-v1'
            AND jsonb_typeof(metadata_json) = 'object'
            AND metadata_json ->> 'schemaVersion'
                = 'push-personalization-action-v1'
        )
);

CREATE INDEX idx_push_personalization_action_ref
    ON push_personalization_actions(
        project_id,
        action_ref,
        version DESC
    );

CREATE TRIGGER trg_push_personalization_actions_immutable
    BEFORE UPDATE OR DELETE ON push_personalization_actions
    FOR EACH ROW
    EXECUTE FUNCTION reject_pushquality_append_only_mutation();

CREATE TABLE push_personalization_experiments
(
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL REFERENCES test_case_projects(id)
        ON DELETE RESTRICT,
    experiment_code VARCHAR(80) NOT NULL,
    version INTEGER NOT NULL,
    name VARCHAR(160) NOT NULL,
    schema_version VARCHAR(80) NOT NULL,
    primary_outcome VARCHAR(24) NOT NULL,
    starts_at TIMESTAMPTZ NOT NULL,
    ends_at TIMESTAMPTZ NOT NULL,
    payload_json JSONB NOT NULL,
    payload_hash CHAR(64) NOT NULL,
    created_by VARCHAR(160) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),

    CONSTRAINT uq_push_personalization_experiment_project_id
        UNIQUE (project_id, id),
    CONSTRAINT uq_push_personalization_experiment_version
        UNIQUE (project_id, experiment_code, version),
    CONSTRAINT uq_push_personalization_experiment_payload
        UNIQUE (project_id, experiment_code, payload_hash),
    CONSTRAINT chk_push_personalization_experiment_code
        CHECK (experiment_code ~ '^[A-Z][A-Z0-9_]{0,79}$'),
    CONSTRAINT chk_push_personalization_experiment_version
        CHECK (version > 0),
    CONSTRAINT chk_push_personalization_experiment_schema
        CHECK (
            schema_version = 'push-personalization-experiment-v1'
            AND jsonb_typeof(payload_json) = 'object'
            AND payload_json ->> 'schemaVersion'
                = 'push-personalization-experiment-v1'
        ),
    CONSTRAINT chk_push_personalization_experiment_outcome
        CHECK (primary_outcome IN (
            'OPEN', 'CLICK', 'CONVERSION', 'REVENUE',
            'UNSUBSCRIBE', 'RETENTION'
        )),
    CONSTRAINT chk_push_personalization_experiment_window
        CHECK (starts_at < ends_at),
    CONSTRAINT chk_push_personalization_experiment_hash
        CHECK (payload_hash ~ '^[0-9a-f]{64}$')
);

CREATE INDEX idx_push_personalization_experiment_code
    ON push_personalization_experiments(
        project_id,
        experiment_code,
        version DESC
    );
CREATE INDEX idx_push_personalization_experiment_window
    ON push_personalization_experiments(
        project_id,
        starts_at,
        ends_at
    );

CREATE TRIGGER trg_push_personalization_experiments_immutable
    BEFORE UPDATE OR DELETE ON push_personalization_experiments
    FOR EACH ROW
    EXECUTE FUNCTION reject_pushquality_append_only_mutation();

CREATE TABLE push_personalization_experiment_arms
(
    experiment_id UUID NOT NULL,
    project_id UUID NOT NULL,
    arm_code VARCHAR(80) NOT NULL,
    action_id UUID,
    no_send BOOLEAN NOT NULL,
    allocation_basis_points INTEGER NOT NULL,

    PRIMARY KEY (experiment_id, arm_code),
    CONSTRAINT fk_push_personalization_arm_experiment
        FOREIGN KEY (project_id, experiment_id)
        REFERENCES push_personalization_experiments(project_id, id)
        ON DELETE RESTRICT,
    CONSTRAINT fk_push_personalization_arm_action
        FOREIGN KEY (project_id, action_id)
        REFERENCES push_personalization_actions(project_id, id)
        ON DELETE RESTRICT,
    CONSTRAINT uq_push_personalization_arm_action
        UNIQUE NULLS NOT DISTINCT (experiment_id, action_id),
    CONSTRAINT chk_push_personalization_arm_code
        CHECK (arm_code ~ '^[A-Z][A-Z0-9_]{0,79}$'),
    CONSTRAINT chk_push_personalization_arm_identity
        CHECK (
            (no_send AND action_id IS NULL)
            OR (NOT no_send AND action_id IS NOT NULL)
        ),
    CONSTRAINT chk_push_personalization_arm_allocation
        CHECK (
            allocation_basis_points > 0
            AND allocation_basis_points < 10000
        )
);

CREATE INDEX idx_push_personalization_arm_project
    ON push_personalization_experiment_arms(
        project_id,
        experiment_id,
        arm_code
    );

CREATE TRIGGER trg_push_personalization_experiment_arms_immutable
    BEFORE UPDATE OR DELETE ON push_personalization_experiment_arms
    FOR EACH ROW
    EXECUTE FUNCTION reject_pushquality_append_only_mutation();

CREATE TABLE push_personalization_decisions
(
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL REFERENCES test_case_projects(id)
        ON DELETE RESTRICT,
    context_snapshot_id UUID NOT NULL,
    experiment_id UUID NOT NULL,
    selected_action_id UUID,
    selected_action_ref VARCHAR(160) NOT NULL,
    selected_arm_code VARCHAR(80) NOT NULL,
    no_send BOOLEAN NOT NULL,
    selection_propensity NUMERIC(18, 12) NOT NULL,
    policy_kind VARCHAR(32) NOT NULL,
    policy_version VARCHAR(240) NOT NULL,
    decision_version VARCHAR(80) NOT NULL,
    actions_json JSONB NOT NULL,
    shuffle_diagnostic_json JSONB NOT NULL,
    idempotency_key_hash CHAR(64) NOT NULL,
    decided_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),

    CONSTRAINT uq_push_personalization_decision_project_id
        UNIQUE (project_id, id),
    CONSTRAINT uq_push_personalization_decision_idempotency
        UNIQUE (project_id, idempotency_key_hash),
    CONSTRAINT fk_push_personalization_decision_context
        FOREIGN KEY (project_id, context_snapshot_id)
        REFERENCES push_user_context_snapshots(project_id, id)
        ON DELETE RESTRICT,
    CONSTRAINT fk_push_personalization_decision_experiment
        FOREIGN KEY (project_id, experiment_id)
        REFERENCES push_personalization_experiments(project_id, id)
        ON DELETE RESTRICT,
    CONSTRAINT fk_push_personalization_decision_action
        FOREIGN KEY (project_id, selected_action_id)
        REFERENCES push_personalization_actions(project_id, id)
        ON DELETE RESTRICT,
    CONSTRAINT chk_push_personalization_decision_identity
        CHECK (
            (
                no_send
                AND selected_action_id IS NULL
                AND selected_action_ref = 'NO_SEND'
            )
            OR (
                NOT no_send
                AND selected_action_id IS NOT NULL
                AND selected_action_ref <> 'NO_SEND'
            )
        ),
    CONSTRAINT chk_push_personalization_decision_arm
        CHECK (selected_arm_code ~ '^[A-Z][A-Z0-9_]{0,79}$'),
    CONSTRAINT chk_push_personalization_decision_propensity
        CHECK (
            selection_propensity > 0
            AND selection_propensity <= 1
        ),
    CONSTRAINT chk_push_personalization_decision_policy
        CHECK (
            policy_kind IN (
                'RANDOMIZED_EXPERIMENT',
                'CONTEXTUAL_BANDIT'
            )
            AND btrim(policy_version) <> ''
            AND decision_version = 'push-personalization-decision-v1'
        ),
    CONSTRAINT chk_push_personalization_decision_json
        CHECK (
            jsonb_typeof(actions_json) = 'array'
            AND jsonb_array_length(actions_json) BETWEEN 1 AND 16
            AND jsonb_typeof(shuffle_diagnostic_json) = 'object'
        ),
    CONSTRAINT chk_push_personalization_decision_hash
        CHECK (idempotency_key_hash ~ '^[0-9a-f]{64}$')
);

CREATE INDEX idx_push_personalization_decision_experiment
    ON push_personalization_decisions(
        project_id,
        experiment_id,
        decided_at,
        id
    );
CREATE INDEX idx_push_personalization_decision_context
    ON push_personalization_decisions(
        project_id,
        context_snapshot_id,
        decided_at DESC
    );

CREATE TRIGGER trg_push_personalization_decisions_immutable
    BEFORE UPDATE OR DELETE ON push_personalization_decisions
    FOR EACH ROW
    EXECUTE FUNCTION reject_pushquality_append_only_mutation();

CREATE TABLE push_personalization_decision_actions
(
    decision_id UUID NOT NULL,
    project_id UUID NOT NULL,
    arm_code VARCHAR(80) NOT NULL,
    action_id UUID,
    action_ref VARCHAR(160) NOT NULL,
    no_send BOOLEAN NOT NULL,
    eligible BOOLEAN NOT NULL,
    relevance_score INTEGER NOT NULL,
    relevance_json JSONB NOT NULL,
    selection_propensity NUMERIC(18, 12) NOT NULL,

    PRIMARY KEY (decision_id, arm_code),
    CONSTRAINT fk_push_personalization_decision_action_parent
        FOREIGN KEY (project_id, decision_id)
        REFERENCES push_personalization_decisions(project_id, id)
        ON DELETE RESTRICT,
    CONSTRAINT fk_push_personalization_decision_action_catalog
        FOREIGN KEY (project_id, action_id)
        REFERENCES push_personalization_actions(project_id, id)
        ON DELETE RESTRICT,
    CONSTRAINT chk_push_personalization_decision_action_identity
        CHECK (
            (
                no_send
                AND action_id IS NULL
                AND action_ref = 'NO_SEND'
            )
            OR (
                NOT no_send
                AND action_id IS NOT NULL
                AND action_ref <> 'NO_SEND'
            )
        ),
    CONSTRAINT chk_push_personalization_decision_action_arm
        CHECK (arm_code ~ '^[A-Z][A-Z0-9_]{0,79}$'),
    CONSTRAINT chk_push_personalization_decision_action_score
        CHECK (relevance_score BETWEEN 0 AND 100),
    CONSTRAINT chk_push_personalization_decision_action_json
        CHECK (jsonb_typeof(relevance_json) = 'object'),
    CONSTRAINT chk_push_personalization_decision_action_propensity
        CHECK (
            selection_propensity >= 0
            AND selection_propensity <= 1
            AND (
                (eligible AND selection_propensity > 0)
                OR (NOT eligible AND selection_propensity = 0)
            )
        )
);

CREATE INDEX idx_push_personalization_decision_action_analytics
    ON push_personalization_decision_actions(
        project_id,
        action_ref,
        eligible,
        decision_id
    );

CREATE TRIGGER trg_push_personalization_decision_actions_immutable
    BEFORE UPDATE OR DELETE ON push_personalization_decision_actions
    FOR EACH ROW
    EXECUTE FUNCTION reject_pushquality_append_only_mutation();

CREATE TABLE push_personalization_send_events
(
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL REFERENCES test_case_projects(id)
        ON DELETE RESTRICT,
    decision_id UUID NOT NULL,
    event_type VARCHAR(24) NOT NULL,
    provider_reference_hash CHAR(64),
    idempotency_key_hash CHAR(64) NOT NULL,
    occurred_at TIMESTAMPTZ NOT NULL,
    recorded_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),

    CONSTRAINT uq_push_personalization_send_project_id
        UNIQUE (project_id, id),
    CONSTRAINT uq_push_personalization_send_decision_id
        UNIQUE (project_id, decision_id, id),
    CONSTRAINT uq_push_personalization_send_idempotency
        UNIQUE (project_id, idempotency_key_hash),
    CONSTRAINT fk_push_personalization_send_decision
        FOREIGN KEY (project_id, decision_id)
        REFERENCES push_personalization_decisions(project_id, id)
        ON DELETE RESTRICT,
    CONSTRAINT chk_push_personalization_send_type
        CHECK (event_type IN (
            'DISPATCHED', 'DELIVERED', 'FAILED', 'BOUNCED'
        )),
    CONSTRAINT chk_push_personalization_send_hashes
        CHECK (
            idempotency_key_hash ~ '^[0-9a-f]{64}$'
            AND (
                provider_reference_hash IS NULL
                OR provider_reference_hash ~ '^[0-9a-f]{64}$'
            )
        ),
    CONSTRAINT chk_push_personalization_send_time
        CHECK (occurred_at <= recorded_at + INTERVAL '5 minutes')
);

CREATE INDEX idx_push_personalization_send_decision
    ON push_personalization_send_events(
        project_id,
        decision_id,
        occurred_at,
        id
    );

CREATE TRIGGER trg_push_personalization_send_events_immutable
    BEFORE UPDATE OR DELETE ON push_personalization_send_events
    FOR EACH ROW
    EXECUTE FUNCTION reject_pushquality_append_only_mutation();

CREATE TABLE push_personalization_outcomes
(
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL REFERENCES test_case_projects(id)
        ON DELETE RESTRICT,
    decision_id UUID NOT NULL,
    send_event_id UUID,
    outcome_type VARCHAR(24) NOT NULL,
    outcome_value NUMERIC(24, 8) NOT NULL,
    idempotency_key_hash CHAR(64) NOT NULL,
    occurred_at TIMESTAMPTZ NOT NULL,
    recorded_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),

    CONSTRAINT uq_push_personalization_outcome_project_id
        UNIQUE (project_id, id),
    CONSTRAINT uq_push_personalization_outcome_idempotency
        UNIQUE (project_id, idempotency_key_hash),
    CONSTRAINT fk_push_personalization_outcome_decision
        FOREIGN KEY (project_id, decision_id)
        REFERENCES push_personalization_decisions(project_id, id)
        ON DELETE RESTRICT,
    CONSTRAINT fk_push_personalization_outcome_send
        FOREIGN KEY (project_id, decision_id, send_event_id)
        REFERENCES push_personalization_send_events(
            project_id,
            decision_id,
            id
        )
        ON DELETE RESTRICT,
    CONSTRAINT chk_push_personalization_outcome_type
        CHECK (outcome_type IN (
            'OPEN', 'CLICK', 'CONVERSION', 'REVENUE',
            'UNSUBSCRIBE', 'RETENTION'
        )),
    CONSTRAINT chk_push_personalization_outcome_value
        CHECK (
            outcome_value >= 0
            AND (
                outcome_type = 'REVENUE'
                OR outcome_value <= 1
            )
        ),
    CONSTRAINT chk_push_personalization_outcome_hash
        CHECK (idempotency_key_hash ~ '^[0-9a-f]{64}$'),
    CONSTRAINT chk_push_personalization_outcome_time
        CHECK (occurred_at <= recorded_at + INTERVAL '5 minutes')
);

CREATE INDEX idx_push_personalization_outcome_decision
    ON push_personalization_outcomes(
        project_id,
        decision_id,
        outcome_type,
        occurred_at,
        id
    );

CREATE TRIGGER trg_push_personalization_outcomes_immutable
    BEFORE UPDATE OR DELETE ON push_personalization_outcomes
    FOR EACH ROW
    EXECUTE FUNCTION reject_pushquality_append_only_mutation();

CREATE TABLE push_personalization_bandit_policies
(
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL REFERENCES test_case_projects(id)
        ON DELETE RESTRICT,
    experiment_id UUID NOT NULL,
    version INTEGER NOT NULL,
    schema_version VARCHAR(80) NOT NULL,
    policy_version VARCHAR(160) NOT NULL,
    payload_json JSONB NOT NULL,
    payload_hash CHAR(64) NOT NULL,
    created_by VARCHAR(160) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),

    CONSTRAINT uq_push_personalization_bandit_version
        UNIQUE (project_id, experiment_id, version),
    CONSTRAINT uq_push_personalization_bandit_payload
        UNIQUE (project_id, experiment_id, payload_hash),
    CONSTRAINT fk_push_personalization_bandit_experiment
        FOREIGN KEY (project_id, experiment_id)
        REFERENCES push_personalization_experiments(project_id, id)
        ON DELETE RESTRICT,
    CONSTRAINT chk_push_personalization_bandit_version
        CHECK (version > 0),
    CONSTRAINT chk_push_personalization_bandit_schema
        CHECK (
            schema_version = 'push-contextual-bandit-policy-v1'
            AND jsonb_typeof(payload_json) = 'object'
            AND payload_json ->> 'schemaVersion'
                = 'push-contextual-bandit-policy-v1'
            AND btrim(policy_version) <> ''
        ),
    CONSTRAINT chk_push_personalization_bandit_hash
        CHECK (payload_hash ~ '^[0-9a-f]{64}$')
);

CREATE INDEX idx_push_personalization_bandit_active
    ON push_personalization_bandit_policies(
        project_id,
        experiment_id,
        version DESC
    );

CREATE TRIGGER trg_push_personalization_bandit_policies_immutable
    BEFORE UPDATE OR DELETE ON push_personalization_bandit_policies
    FOR EACH ROW
    EXECUTE FUNCTION reject_pushquality_append_only_mutation();

REVOKE ALL ON TABLE
    push_user_context_snapshots,
    push_personalization_actions,
    push_personalization_experiments,
    push_personalization_experiment_arms,
    push_personalization_decisions,
    push_personalization_decision_actions,
    push_personalization_send_events,
    push_personalization_outcomes,
    push_personalization_bandit_policies
FROM PUBLIC;

DO $push_personalization_acl$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_runtime') THEN
        GRANT SELECT, INSERT ON TABLE
            push_user_context_snapshots,
            push_personalization_actions,
            push_personalization_experiments,
            push_personalization_experiment_arms,
            push_personalization_decisions,
            push_personalization_decision_actions,
            push_personalization_send_events,
            push_personalization_outcomes,
            push_personalization_bandit_policies
        TO qa_runtime;
    END IF;
END
$push_personalization_acl$;

COMMENT ON TABLE push_user_context_snapshots IS
    'Immutable privacy-minimal context: project-scoped subject HMAC and bounded features only; raw identifiers are forbidden.';
COMMENT ON TABLE push_personalization_actions IS
    'Immutable action catalog bound to a completed PASS push row evaluation and content hash.';
COMMENT ON TABLE push_personalization_decisions IS
    'Append-only online decision ledger with exact eligible actions, propensities and no-send selections.';
COMMENT ON TABLE push_personalization_outcomes IS
    'Append-only decision-linked outcome evidence used for lift and offline policy evaluation.';
COMMENT ON TABLE push_personalization_bandit_policies IS
    'Readiness-gated immutable contextual-bandit policies; latest version is active.';
