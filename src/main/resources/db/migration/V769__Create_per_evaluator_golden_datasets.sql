-- Replace the shared-corpus Golden target with one independently controlled
-- dataset aggregate per evaluator code and anchor evaluator version.  V757-
-- V761 remain readable characterization evidence; no legacy row is promoted.

ALTER TABLE push_quality_golden_programs
    ADD COLUMN workflow_model VARCHAR(32) NOT NULL DEFAULT 'LEGACY_COMMON',
    ADD COLUMN legacy_writes_locked_at TIMESTAMPTZ,
    ADD CONSTRAINT ck_push_quality_golden_program_model_v769 CHECK (
        workflow_model IN ('LEGACY_COMMON', 'PER_EVALUATOR_V1')
    );

UPDATE push_quality_golden_programs
   SET legacy_writes_locked_at = clock_timestamp()
 WHERE workflow_model = 'LEGACY_COMMON';

COMMENT ON COLUMN push_quality_golden_programs.workflow_model IS
    'LEGACY_COMMON rows are historical characterization only. PER_EVALUATOR_V1 is an envelope whose evaluator plans each own an isolated Golden dataset.';

COMMENT ON COLUMN push_quality_golden_programs.legacy_writes_locked_at IS
    'Non-null only for common-workflow rows that existed before V769; these historical rows are immutable and cannot receive real Golden data.';

CREATE TABLE push_quality_golden_datasets
(
    id UUID PRIMARY KEY,
    program_id UUID NOT NULL,
    evaluator_plan_id UUID NOT NULL,
    project_id UUID NOT NULL,
    evaluator_code VARCHAR(120) NOT NULL,
    anchor_evaluator_version_id UUID NOT NULL,
    anchor_evaluator_version_number INTEGER NOT NULL,
    oracle_contract_schema_version VARCHAR(80) NOT NULL,
    oracle_contract JSONB NOT NULL,
    oracle_contract_hash CHAR(64) NOT NULL,
    compatibility_policy_schema_version VARCHAR(80) NOT NULL,
    compatibility_policy JSONB NOT NULL,
    compatibility_policy_hash CHAR(64) NOT NULL,
    status VARCHAR(32) NOT NULL DEFAULT 'DRAFT',
    registry_snapshot JSONB,
    registry_hash CHAR(64),
    source_cutoff_at TIMESTAMPTZ,
    source_manifest JSONB,
    source_manifest_hash CHAR(64),
    source_item_count INTEGER NOT NULL DEFAULT 0,
    exact_overlap_count INTEGER NOT NULL DEFAULT 0,
    normalized_overlap_count INTEGER NOT NULL DEFAULT 0,
    semantic_overlap_count INTEGER NOT NULL DEFAULT 0,
    template_overlap_count INTEGER NOT NULL DEFAULT 0,
    pending_overlap_count INTEGER NOT NULL DEFAULT 0,
    overlap_status VARCHAR(24) NOT NULL DEFAULT 'PENDING',
    current_wave_number INTEGER NOT NULL DEFAULT 0,
    required_target INTEGER NOT NULL,
    maximum_target INTEGER NOT NULL,
    labeled_count INTEGER NOT NULL DEFAULT 0,
    oracle_positive_count INTEGER NOT NULL DEFAULT 0,
    oracle_negative_count INTEGER NOT NULL DEFAULT 0,
    minimum_slice_count INTEGER NOT NULL DEFAULT 0,
    agreement_alpha_lower NUMERIC(12, 10),
    agreement_ci_half_width NUMERIC(12, 10),
    readiness_snapshot JSONB,
    readiness_hash CHAR(64),
    contamination_status VARCHAR(24) NOT NULL DEFAULT 'UNKNOWN',
    latest_attestation_id UUID,
    published_dataset_id UUID,
    published_revision_id UUID,
    published_release_hash CHAR(64),
    aggregate_revision BIGINT NOT NULL DEFAULT 1,
    request_fingerprint CHAR(64) NOT NULL,
    idempotency_key_hash CHAR(64) NOT NULL,
    created_by VARCHAR(255) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    updated_by VARCHAR(255) NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,
    published_at TIMESTAMPTZ,

    CONSTRAINT uq_push_quality_golden_dataset_scope_v769
        UNIQUE (id, project_id, evaluator_code),
    CONSTRAINT uq_push_quality_golden_dataset_plan_v769
        UNIQUE (evaluator_plan_id),
    CONSTRAINT fk_push_quality_golden_dataset_program_v769
        FOREIGN KEY (program_id, project_id)
        REFERENCES push_quality_golden_programs(id, project_id)
        ON DELETE RESTRICT,
    CONSTRAINT fk_push_quality_golden_dataset_plan_v769
        FOREIGN KEY (
            evaluator_plan_id, program_id, project_id, evaluator_code
        ) REFERENCES push_quality_golden_evaluator_plans(
            id, program_id, project_id, evaluator_code
        ) ON DELETE RESTRICT,
    CONSTRAINT fk_push_quality_golden_dataset_anchor_v769
        FOREIGN KEY (anchor_evaluator_version_id, evaluator_code)
        REFERENCES push_evaluator_template_versions(id, evaluator_code)
        ON DELETE RESTRICT,
    CONSTRAINT fk_push_quality_golden_dataset_revision_v769
        FOREIGN KEY (published_revision_id, project_id, published_dataset_id)
        REFERENCES push_quality_dataset_revisions(id, project_id, dataset_id)
        ON DELETE RESTRICT,
    CONSTRAINT ck_push_quality_golden_dataset_values_v769 CHECK (
        evaluator_code ~ '^[A-Z][A-Z0-9_]{1,119}$'
        AND anchor_evaluator_version_number > 0
        AND oracle_contract_schema_version
            = 'push-quality-golden-oracle-contract-v1'
        AND jsonb_typeof(oracle_contract) = 'object'
        AND oracle_contract ->> 'evaluatorCode' = evaluator_code
        AND oracle_contract ->> 'anchorEvaluatorVersionId'
            = anchor_evaluator_version_id::TEXT
        AND (oracle_contract ->> 'anchorEvaluatorVersion')::INTEGER
            = anchor_evaluator_version_number
        AND oracle_contract_hash ~ '^[0-9a-f]{64}$'
        AND oracle_contract_hash = encode(digest(
            convert_to(oracle_contract::TEXT, 'UTF8'), 'sha256'
        ), 'hex')
        AND compatibility_policy_schema_version
            = 'push-quality-golden-compatibility-policy-v1'
        AND jsonb_typeof(compatibility_policy) = 'object'
        AND compatibility_policy_hash ~ '^[0-9a-f]{64}$'
        AND compatibility_policy_hash = encode(digest(
            convert_to(compatibility_policy::TEXT, 'UTF8'), 'sha256'
        ), 'hex')
        AND status IN (
            'DRAFT', 'REGISTRY_FROZEN', 'CORPUS_IMPORTED',
            'CORPUS_FROZEN', 'LABELING', 'INSUFFICIENT_EVIDENCE',
            'READY_TO_PUBLISH', 'PUBLISHED', 'BLOCKED', 'CANCELLED',
            'SUPERSEDED'
        )
        AND (registry_snapshot IS NULL
            OR jsonb_typeof(registry_snapshot) = 'object')
        AND ((registry_snapshot IS NULL) = (registry_hash IS NULL))
        AND (registry_hash IS NULL OR registry_hash ~ '^[0-9a-f]{64}$')
        AND (registry_snapshot IS NULL OR registry_hash = encode(digest(
            convert_to(registry_snapshot::TEXT, 'UTF8'), 'sha256'
        ), 'hex'))
        AND (source_manifest IS NULL
            OR jsonb_typeof(source_manifest) = 'object')
        AND ((source_manifest IS NULL) = (source_manifest_hash IS NULL))
        AND (source_manifest_hash IS NULL
            OR source_manifest_hash ~ '^[0-9a-f]{64}$')
        AND (source_manifest IS NULL OR source_manifest_hash = encode(digest(
            convert_to(source_manifest::TEXT, 'UTF8'), 'sha256'
        ), 'hex'))
        AND source_item_count >= 0
        AND exact_overlap_count >= 0
        AND normalized_overlap_count >= 0
        AND semantic_overlap_count >= 0
        AND template_overlap_count >= 0
        AND pending_overlap_count >= 0
        AND overlap_status IN ('PENDING', 'PASS', 'FAIL')
        AND current_wave_number >= 0
        AND required_target >= 120
        AND maximum_target >= required_target
        AND labeled_count >= 0
        AND oracle_positive_count >= 0
        AND oracle_negative_count >= 0
        AND minimum_slice_count >= 0
        AND (agreement_alpha_lower IS NULL
            OR agreement_alpha_lower BETWEEN -1 AND 1)
        AND (agreement_ci_half_width IS NULL
            OR agreement_ci_half_width BETWEEN 0 AND 1)
        AND (readiness_snapshot IS NULL
            OR jsonb_typeof(readiness_snapshot) = 'object')
        AND ((readiness_snapshot IS NULL) = (readiness_hash IS NULL))
        AND (readiness_hash IS NULL OR readiness_hash ~ '^[0-9a-f]{64}$')
        AND (readiness_snapshot IS NULL OR readiness_hash = encode(digest(
            convert_to(readiness_snapshot::TEXT, 'UTF8'), 'sha256'
        ), 'hex'))
        AND contamination_status IN ('UNKNOWN', 'CLEAN', 'CONTAMINATED')
        AND ((published_dataset_id IS NULL)
            = (published_revision_id IS NULL))
        AND (published_release_hash IS NULL
            OR published_release_hash ~ '^[0-9a-f]{64}$')
        AND aggregate_revision > 0
        AND request_fingerprint ~ '^[0-9a-f]{64}$'
        AND idempotency_key_hash ~ '^[0-9a-f]{64}$'
        AND btrim(created_by) <> ''
        AND btrim(updated_by) <> ''
        AND updated_at >= created_at
        AND (
            status = 'PUBLISHED'
            AND contamination_status = 'CLEAN'
            AND published_dataset_id IS NOT NULL
            AND published_release_hash IS NOT NULL
            AND published_at IS NOT NULL
            OR status <> 'PUBLISHED'
            AND published_at IS NULL
        )
    )
);

CREATE UNIQUE INDEX uq_push_quality_golden_dataset_active_v769
    ON push_quality_golden_datasets(project_id, evaluator_code)
    WHERE status NOT IN ('CANCELLED', 'SUPERSEDED');
CREATE UNIQUE INDEX uq_push_quality_golden_dataset_idempotency_v769
    ON push_quality_golden_datasets(
        project_id, created_by, idempotency_key_hash
    );
CREATE INDEX ix_push_quality_golden_dataset_program_v769
    ON push_quality_golden_datasets(
        project_id, program_id, status, evaluator_code
    );

CREATE TABLE push_quality_golden_dataset_participants
(
    id UUID PRIMARY KEY,
    golden_dataset_id UUID NOT NULL,
    project_id UUID NOT NULL,
    evaluator_code VARCHAR(120) NOT NULL,
    membership_id UUID NOT NULL,
    participant_user_id UUID NOT NULL,
    participant_role VARCHAR(24) NOT NULL,
    assigned_by UUID NOT NULL REFERENCES iam_users(id) ON DELETE RESTRICT,
    assignment_reason VARCHAR(500) NOT NULL,
    assigned_at TIMESTAMPTZ NOT NULL,
    revoked_at TIMESTAMPTZ,
    revoked_by UUID REFERENCES iam_users(id) ON DELETE RESTRICT,
    revocation_reason VARCHAR(500),
    aggregate_revision BIGINT NOT NULL DEFAULT 1,

    CONSTRAINT uq_push_quality_golden_ds_part_scope_v769
        UNIQUE (
            id, golden_dataset_id, project_id,
            evaluator_code, participant_user_id
        ),
    CONSTRAINT fk_push_quality_golden_ds_part_dataset_v769
        FOREIGN KEY (golden_dataset_id, project_id, evaluator_code)
        REFERENCES push_quality_golden_datasets(id, project_id, evaluator_code)
        ON DELETE RESTRICT,
    CONSTRAINT fk_push_quality_golden_ds_part_member_v769
        FOREIGN KEY (membership_id, project_id, participant_user_id)
        REFERENCES project_memberships(id, project_id, user_id)
        ON DELETE RESTRICT,
    CONSTRAINT ck_push_quality_golden_ds_part_values_v769 CHECK (
        participant_role IN (
            'REVIEWER_A', 'REVIEWER_B', 'ADJUDICATOR', 'QA_LEAD',
            'CURATOR'
        )
        AND btrim(assignment_reason) <> ''
        AND aggregate_revision IN (1, 2)
        AND (
            revoked_at IS NULL
            AND revoked_by IS NULL
            AND revocation_reason IS NULL
            AND aggregate_revision = 1
            OR revoked_at IS NOT NULL
            AND revoked_by IS NOT NULL
            AND btrim(revocation_reason) <> ''
            AND revoked_at >= assigned_at
            AND aggregate_revision = 2
        )
    )
);

CREATE UNIQUE INDEX uq_push_quality_golden_ds_part_role_v769
    ON push_quality_golden_dataset_participants(
        golden_dataset_id, participant_role
    ) WHERE revoked_at IS NULL;
CREATE UNIQUE INDEX uq_push_quality_golden_ds_part_user_v769
    ON push_quality_golden_dataset_participants(
        golden_dataset_id, participant_user_id
    ) WHERE revoked_at IS NULL;

CREATE TABLE push_quality_golden_dataset_imports
(
    id UUID PRIMARY KEY,
    golden_dataset_id UUID NOT NULL,
    project_id UUID NOT NULL,
    evaluator_code VARCHAR(120) NOT NULL,
    artifact_name VARCHAR(255) NOT NULL,
    artifact_sha256 CHAR(64) NOT NULL,
    artifact_size_bytes BIGINT NOT NULL,
    encrypted_artifact_locator TEXT NOT NULL,
    source_created_at TIMESTAMPTZ NOT NULL,
    row_count INTEGER NOT NULL,
    import_manifest JSONB NOT NULL,
    import_manifest_hash CHAR(64) NOT NULL,
    request_fingerprint CHAR(64) NOT NULL,
    idempotency_key_hash CHAR(64) NOT NULL,
    imported_by VARCHAR(255) NOT NULL,
    imported_by_user_id UUID NOT NULL REFERENCES iam_users(id) ON DELETE RESTRICT,
    correlation_id UUID NOT NULL,
    imported_at TIMESTAMPTZ NOT NULL,

    CONSTRAINT uq_push_quality_golden_ds_import_scope_v769
        UNIQUE (id, golden_dataset_id, project_id, evaluator_code),
    CONSTRAINT uq_push_quality_golden_ds_import_artifact_v769
        UNIQUE (golden_dataset_id, artifact_sha256),
    CONSTRAINT uq_push_quality_golden_ds_import_command_v769
        UNIQUE (golden_dataset_id, imported_by, idempotency_key_hash),
    CONSTRAINT fk_push_quality_golden_ds_import_dataset_v769
        FOREIGN KEY (golden_dataset_id, project_id, evaluator_code)
        REFERENCES push_quality_golden_datasets(id, project_id, evaluator_code)
        ON DELETE RESTRICT,
    CONSTRAINT ck_push_quality_golden_ds_import_values_v769 CHECK (
        btrim(artifact_name) <> ''
        AND artifact_sha256 ~ '^[0-9a-f]{64}$'
        AND artifact_size_bytes > 0
        AND encrypted_artifact_locator = concat(
            'pushquality://projects/', project_id::TEXT,
            '/golden-datasets/', golden_dataset_id::TEXT,
            '/imports/', id::TEXT
        )
        AND row_count > 0
        AND jsonb_typeof(import_manifest) = 'object'
        AND import_manifest_hash ~ '^[0-9a-f]{64}$'
        AND import_manifest_hash = encode(digest(
            convert_to(import_manifest::TEXT, 'UTF8'), 'sha256'
        ), 'hex')
        AND request_fingerprint ~ '^[0-9a-f]{64}$'
        AND idempotency_key_hash ~ '^[0-9a-f]{64}$'
        AND btrim(imported_by) <> ''
    )
);

CREATE TABLE push_quality_golden_dataset_source_items
(
    id UUID PRIMARY KEY,
    import_id UUID NOT NULL,
    golden_dataset_id UUID NOT NULL,
    project_id UUID NOT NULL,
    evaluator_code VARCHAR(120) NOT NULL,
    ordinal INTEGER NOT NULL,
    source_key VARCHAR(240) NOT NULL,
    source_created_at TIMESTAMPTZ NOT NULL,
    encrypted_artifact_locator TEXT NOT NULL,
    content_sha256 CHAR(64) NOT NULL,
    normalized_sha256 CHAR(64) NOT NULL,
    semantic_fingerprint CHAR(64) NOT NULL,
    template_family_fingerprint CHAR(64) NOT NULL,
    slice_codes JSONB NOT NULL,
    eligibility_status VARCHAR(24) NOT NULL DEFAULT 'PENDING',
    exclusion_reason VARCHAR(1000),
    aggregate_revision BIGINT NOT NULL DEFAULT 1,
    created_by VARCHAR(255) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    updated_by VARCHAR(255) NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,

    CONSTRAINT uq_push_quality_golden_ds_source_scope_v769
        UNIQUE (id, golden_dataset_id, project_id, evaluator_code),
    -- Ordinals are local to an immutable import. This permits a dataset to
    -- receive independent replacement/supplemental imports after curator
    -- exclusions without renumbering any earlier evidence.
    CONSTRAINT uq_push_quality_golden_ds_source_ordinal_v769
        UNIQUE (golden_dataset_id, import_id, ordinal),
    CONSTRAINT fk_push_quality_golden_ds_source_import_v769
        FOREIGN KEY (import_id, golden_dataset_id, project_id, evaluator_code)
        REFERENCES push_quality_golden_dataset_imports(
            id, golden_dataset_id, project_id, evaluator_code
        ) ON DELETE RESTRICT,
    CONSTRAINT fk_push_quality_golden_ds_source_dataset_v769
        FOREIGN KEY (golden_dataset_id, project_id, evaluator_code)
        REFERENCES push_quality_golden_datasets(id, project_id, evaluator_code)
        ON DELETE RESTRICT,
    CONSTRAINT ck_push_quality_golden_ds_source_values_v769 CHECK (
        ordinal > 0
        AND btrim(source_key) <> ''
        AND encrypted_artifact_locator = concat(
            'pushquality://projects/', project_id::TEXT,
            '/golden-datasets/', golden_dataset_id::TEXT,
            '/source/', id::TEXT
        )
        AND content_sha256 ~ '^[0-9a-f]{64}$'
        AND normalized_sha256 ~ '^[0-9a-f]{64}$'
        AND semantic_fingerprint ~ '^[0-9a-f]{64}$'
        AND template_family_fingerprint ~ '^[0-9a-f]{64}$'
        AND jsonb_typeof(slice_codes) = 'array'
        AND jsonb_array_length(slice_codes) > 0
        AND eligibility_status IN (
            'PENDING', 'NEAR_REVIEW', 'ELIGIBLE', 'EXCLUDED'
        )
        AND (exclusion_reason IS NULL OR btrim(exclusion_reason) <> '')
        AND (
            eligibility_status = 'EXCLUDED' AND exclusion_reason IS NOT NULL
            OR eligibility_status <> 'EXCLUDED'
        )
        AND aggregate_revision > 0
        AND btrim(created_by) <> ''
        AND btrim(updated_by) <> ''
        AND updated_at >= created_at
    )
);

-- These project-wide unique indexes are the deterministic cross-Golden gate.
-- Rows remain after publication, so the same fingerprints are also rejected
-- against every earlier per-evaluator Golden release.
CREATE UNIQUE INDEX uq_push_quality_golden_ds_source_exact_v769
    ON push_quality_golden_dataset_source_items(project_id, content_sha256);
CREATE UNIQUE INDEX uq_push_quality_golden_ds_source_normalized_v769
    ON push_quality_golden_dataset_source_items(project_id, normalized_sha256);
CREATE UNIQUE INDEX uq_push_quality_golden_ds_source_semantic_v769
    ON push_quality_golden_dataset_source_items(
        project_id, semantic_fingerprint
    );
CREATE UNIQUE INDEX uq_push_quality_golden_ds_source_template_v769
    ON push_quality_golden_dataset_source_items(
        project_id, template_family_fingerprint
    );
CREATE INDEX ix_push_quality_golden_ds_source_status_v769
    ON push_quality_golden_dataset_source_items(
        project_id, golden_dataset_id, eligibility_status, ordinal
    );

CREATE TABLE push_quality_golden_dataset_overlap_candidates
(
    id UUID PRIMARY KEY,
    import_id UUID NOT NULL,
    golden_dataset_id UUID NOT NULL,
    project_id UUID NOT NULL,
    evaluator_code VARCHAR(120) NOT NULL,
    source_item_id UUID NOT NULL,
    match_kind VARCHAR(24) NOT NULL,
    candidate_scope VARCHAR(32) NOT NULL,
    candidate_key VARCHAR(500) NOT NULL,
    candidate_hash CHAR(64) NOT NULL,
    similarity NUMERIC(8, 7) NOT NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'PENDING',
    decision VARCHAR(32),
    review_id UUID,
    aggregate_revision BIGINT NOT NULL DEFAULT 1,
    created_at TIMESTAMPTZ NOT NULL,
    reviewed_at TIMESTAMPTZ,

    CONSTRAINT uq_push_quality_golden_ds_overlap_scope_v769
        UNIQUE (
            id, golden_dataset_id, project_id,
            evaluator_code, source_item_id
        ),
    CONSTRAINT uq_push_quality_golden_ds_overlap_key_v769
        UNIQUE (
            golden_dataset_id, source_item_id,
            match_kind, candidate_scope, candidate_key
        ),
    CONSTRAINT fk_push_quality_golden_ds_overlap_import_v769
        FOREIGN KEY (import_id, golden_dataset_id, project_id, evaluator_code)
        REFERENCES push_quality_golden_dataset_imports(
            id, golden_dataset_id, project_id, evaluator_code
        ) ON DELETE RESTRICT,
    CONSTRAINT fk_push_quality_golden_ds_overlap_source_v769
        FOREIGN KEY (
            source_item_id, golden_dataset_id, project_id, evaluator_code
        ) REFERENCES push_quality_golden_dataset_source_items(
            id, golden_dataset_id, project_id, evaluator_code
        ) ON DELETE RESTRICT,
    CONSTRAINT ck_push_quality_golden_ds_overlap_values_v769 CHECK (
        match_kind IN ('EXACT', 'NORMALIZED', 'NEAR', 'SEMANTIC', 'TEMPLATE')
        AND candidate_scope IN (
            'WORK_SYSTEM', 'EXISTING_DATASET', 'PRODUCTION_RUN',
            'LEGACY_GOLDEN', 'OTHER_GOLDEN_DATASET', 'IMPORT_ARTIFACT'
        )
        AND btrim(candidate_key) <> ''
        AND candidate_hash ~ '^[0-9a-f]{64}$'
        AND similarity BETWEEN 0 AND 1
        AND status IN ('PENDING', 'REVIEWED')
        AND (decision IS NULL OR decision IN (
            'ACCEPT_NOT_DUPLICATE', 'EXCLUDE_DUPLICATE'
        ))
        AND aggregate_revision IN (1, 2)
        AND (
            status = 'PENDING'
            AND decision IS NULL
            AND review_id IS NULL
            AND aggregate_revision = 1
            AND reviewed_at IS NULL
            OR status = 'REVIEWED'
            AND decision IS NOT NULL
            AND review_id IS NOT NULL
            AND aggregate_revision = 2
            AND reviewed_at IS NOT NULL
        )
    )
);

CREATE INDEX ix_push_quality_golden_ds_overlap_queue_v769
    ON push_quality_golden_dataset_overlap_candidates(
        project_id, golden_dataset_id, status, similarity DESC, id
    );

CREATE TABLE push_quality_golden_dataset_overlap_reviews
(
    id UUID PRIMARY KEY,
    candidate_id UUID NOT NULL,
    golden_dataset_id UUID NOT NULL,
    project_id UUID NOT NULL,
    evaluator_code VARCHAR(120) NOT NULL,
    source_item_id UUID NOT NULL,
    decision VARCHAR(32) NOT NULL,
    rationale VARCHAR(2000) NOT NULL,
    review_snapshot JSONB NOT NULL,
    review_hash CHAR(64) NOT NULL,
    reviewer_id UUID NOT NULL REFERENCES iam_users(id) ON DELETE RESTRICT,
    reviewed_at TIMESTAMPTZ NOT NULL,

    CONSTRAINT uq_push_quality_golden_ds_review_candidate_v769
        UNIQUE (candidate_id),
    CONSTRAINT uq_push_quality_golden_ds_review_scope_v769
        UNIQUE (
            id, golden_dataset_id, project_id,
            evaluator_code, source_item_id
        ),
    CONSTRAINT fk_push_quality_golden_ds_review_candidate_v769
        FOREIGN KEY (
            candidate_id, golden_dataset_id, project_id,
            evaluator_code, source_item_id
        ) REFERENCES push_quality_golden_dataset_overlap_candidates(
            id, golden_dataset_id, project_id,
            evaluator_code, source_item_id
        ) ON DELETE RESTRICT,
    CONSTRAINT ck_push_quality_golden_ds_review_values_v769 CHECK (
        decision IN ('ACCEPT_NOT_DUPLICATE', 'EXCLUDE_DUPLICATE')
        AND length(btrim(rationale)) BETWEEN 10 AND 2000
        AND jsonb_typeof(review_snapshot) = 'object'
        AND review_hash ~ '^[0-9a-f]{64}$'
        AND review_hash = encode(digest(
            convert_to(review_snapshot::TEXT, 'UTF8'), 'sha256'
        ), 'hex')
    )
);

ALTER TABLE push_quality_golden_dataset_overlap_candidates
    ADD CONSTRAINT fk_push_quality_golden_ds_overlap_review_v769
        FOREIGN KEY (
            review_id, golden_dataset_id, project_id,
            evaluator_code, source_item_id
        ) REFERENCES push_quality_golden_dataset_overlap_reviews(
            id, golden_dataset_id, project_id,
            evaluator_code, source_item_id
        ) ON DELETE RESTRICT;

CREATE TABLE push_quality_golden_dataset_waves
(
    id UUID PRIMARY KEY,
    golden_dataset_id UUID NOT NULL,
    project_id UUID NOT NULL,
    evaluator_code VARCHAR(120) NOT NULL,
    wave_number INTEGER NOT NULL,
    status VARCHAR(24) NOT NULL DEFAULT 'DRAFT',
    target_size INTEGER NOT NULL,
    selected_size INTEGER NOT NULL DEFAULT 0,
    adjudicated_size INTEGER NOT NULL DEFAULT 0,
    selection_manifest JSONB,
    selection_hash CHAR(64),
    aggregate_revision BIGINT NOT NULL DEFAULT 1,
    request_fingerprint CHAR(64) NOT NULL,
    idempotency_key_hash CHAR(64) NOT NULL,
    created_by VARCHAR(255) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    updated_by VARCHAR(255) NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,

    CONSTRAINT uq_push_quality_golden_ds_wave_scope_v769
        UNIQUE (id, golden_dataset_id, project_id, evaluator_code),
    CONSTRAINT uq_push_quality_golden_ds_wave_number_v769
        UNIQUE (golden_dataset_id, wave_number),
    CONSTRAINT uq_push_quality_golden_ds_wave_command_v769
        UNIQUE (golden_dataset_id, created_by, idempotency_key_hash),
    CONSTRAINT fk_push_quality_golden_ds_wave_dataset_v769
        FOREIGN KEY (golden_dataset_id, project_id, evaluator_code)
        REFERENCES push_quality_golden_datasets(id, project_id, evaluator_code)
        ON DELETE RESTRICT,
    CONSTRAINT ck_push_quality_golden_ds_wave_values_v769 CHECK (
        wave_number > 0
        AND status IN (
            'DRAFT', 'LABELING', 'ADJUDICATING', 'READY',
            'INSUFFICIENT_EVIDENCE', 'CANCELLED'
        )
        AND target_size >= 60
        AND selected_size BETWEEN 0 AND target_size
        AND adjudicated_size BETWEEN 0 AND selected_size
        AND (selection_manifest IS NULL
            OR jsonb_typeof(selection_manifest) = 'object')
        AND ((selection_manifest IS NULL) = (selection_hash IS NULL))
        AND (selection_hash IS NULL OR selection_hash ~ '^[0-9a-f]{64}$')
        AND (selection_manifest IS NULL OR selection_hash = encode(digest(
            convert_to(selection_manifest::TEXT, 'UTF8'), 'sha256'
        ), 'hex'))
        AND aggregate_revision > 0
        AND request_fingerprint ~ '^[0-9a-f]{64}$'
        AND idempotency_key_hash ~ '^[0-9a-f]{64}$'
        AND btrim(created_by) <> ''
        AND btrim(updated_by) <> ''
        AND updated_at >= created_at
    )
);

CREATE UNIQUE INDEX uq_push_quality_golden_ds_wave_active_v769
    ON push_quality_golden_dataset_waves(golden_dataset_id)
    WHERE status IN ('DRAFT', 'LABELING', 'ADJUDICATING');

CREATE TABLE push_quality_golden_dataset_annotation_units
(
    id UUID PRIMARY KEY,
    wave_id UUID NOT NULL,
    golden_dataset_id UUID NOT NULL,
    project_id UUID NOT NULL,
    evaluator_code VARCHAR(120) NOT NULL,
    source_item_id UUID NOT NULL,
    ordinal INTEGER NOT NULL,
    frozen_input_hash CHAR(64) NOT NULL,
    slice_codes JSONB NOT NULL,
    assignment_state VARCHAR(24) NOT NULL DEFAULT 'AVAILABLE',
    created_at TIMESTAMPTZ NOT NULL,

    CONSTRAINT uq_push_quality_golden_ds_unit_scope_v769
        UNIQUE (
            id, wave_id, golden_dataset_id,
            project_id, evaluator_code
        ),
    CONSTRAINT uq_push_quality_golden_ds_unit_wave_ordinal_v769
        UNIQUE (wave_id, ordinal),
    CONSTRAINT uq_push_quality_golden_ds_unit_source_v769
        UNIQUE (golden_dataset_id, source_item_id),
    CONSTRAINT fk_push_quality_golden_ds_unit_wave_v769
        FOREIGN KEY (wave_id, golden_dataset_id, project_id, evaluator_code)
        REFERENCES push_quality_golden_dataset_waves(
            id, golden_dataset_id, project_id, evaluator_code
        ) ON DELETE RESTRICT,
    CONSTRAINT fk_push_quality_golden_ds_unit_source_v769
        FOREIGN KEY (
            source_item_id, golden_dataset_id, project_id, evaluator_code
        ) REFERENCES push_quality_golden_dataset_source_items(
            id, golden_dataset_id, project_id, evaluator_code
        ) ON DELETE RESTRICT,
    CONSTRAINT ck_push_quality_golden_ds_unit_values_v769 CHECK (
        ordinal > 0
        AND frozen_input_hash ~ '^[0-9a-f]{64}$'
        AND jsonb_typeof(slice_codes) = 'array'
        AND jsonb_array_length(slice_codes) > 0
        AND assignment_state IN (
            'AVAILABLE', 'CLAIMED', 'DOUBLE_SUBMITTED',
            'DISAGREEMENT', 'ADJUDICATED'
        )
    )
);

CREATE INDEX ix_push_quality_golden_ds_unit_queue_v769
    ON push_quality_golden_dataset_annotation_units(
        project_id, golden_dataset_id, assignment_state, ordinal
    );

CREATE TABLE push_quality_golden_dataset_assignments
(
    id UUID PRIMARY KEY,
    unit_id UUID NOT NULL,
    wave_id UUID NOT NULL,
    golden_dataset_id UUID NOT NULL,
    project_id UUID NOT NULL,
    evaluator_code VARCHAR(120) NOT NULL,
    participant_id UUID NOT NULL,
    participant_user_id UUID NOT NULL,
    assignment_role VARCHAR(24) NOT NULL,
    status VARCHAR(24) NOT NULL DEFAULT 'AVAILABLE',
    lease_token_hash CHAR(64),
    aggregate_revision BIGINT NOT NULL DEFAULT 1,
    claimed_at TIMESTAMPTZ,
    lease_expires_at TIMESTAMPTZ,
    submitted_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,

    CONSTRAINT uq_push_quality_golden_ds_assign_scope_v769
        UNIQUE (
            id, unit_id, wave_id, golden_dataset_id,
            project_id, evaluator_code, participant_user_id
        ),
    CONSTRAINT uq_push_quality_golden_ds_assign_role_v769
        UNIQUE (unit_id, assignment_role),
    CONSTRAINT uq_push_quality_golden_ds_assign_user_v769
        UNIQUE (unit_id, participant_user_id),
    CONSTRAINT fk_push_quality_golden_ds_assign_unit_v769
        FOREIGN KEY (
            unit_id, wave_id, golden_dataset_id,
            project_id, evaluator_code
        ) REFERENCES push_quality_golden_dataset_annotation_units(
            id, wave_id, golden_dataset_id,
            project_id, evaluator_code
        ) ON DELETE RESTRICT,
    CONSTRAINT fk_push_quality_golden_ds_assign_part_v769
        FOREIGN KEY (
            participant_id, golden_dataset_id, project_id,
            evaluator_code, participant_user_id
        ) REFERENCES push_quality_golden_dataset_participants(
            id, golden_dataset_id, project_id,
            evaluator_code, participant_user_id
        ) ON DELETE RESTRICT,
    CONSTRAINT ck_push_quality_golden_ds_assign_values_v769 CHECK (
        assignment_role IN ('REVIEWER_A', 'REVIEWER_B', 'ADJUDICATOR')
        AND status IN ('AVAILABLE', 'CLAIMED', 'SUBMITTED', 'EXPIRED')
        AND (lease_token_hash IS NULL
            OR lease_token_hash ~ '^[0-9a-f]{64}$')
        AND aggregate_revision > 0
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

CREATE INDEX ix_push_quality_golden_ds_assign_queue_v769
    ON push_quality_golden_dataset_assignments(
        project_id, participant_user_id, status, lease_expires_at, id
    );

CREATE TABLE push_quality_golden_dataset_votes
(
    id UUID PRIMARY KEY,
    assignment_id UUID NOT NULL,
    unit_id UUID NOT NULL,
    wave_id UUID NOT NULL,
    golden_dataset_id UUID NOT NULL,
    project_id UUID NOT NULL,
    evaluator_code VARCHAR(120) NOT NULL,
    reviewer_id UUID NOT NULL,
    reviewer_role VARCHAR(24) NOT NULL,
    vote_revision INTEGER NOT NULL,
    label VARCHAR(16) NOT NULL,
    rationale VARCHAR(2000),
    correction_of UUID,
    submitted_at TIMESTAMPTZ NOT NULL,

    CONSTRAINT uq_push_quality_golden_ds_vote_scope_v769
        UNIQUE (id, unit_id, golden_dataset_id, reviewer_id),
    CONSTRAINT uq_push_quality_golden_ds_vote_unit_v769
        UNIQUE (id, unit_id, golden_dataset_id),
    CONSTRAINT uq_push_quality_golden_ds_vote_revision_v769
        UNIQUE (unit_id, reviewer_id, vote_revision),
    CONSTRAINT uq_push_quality_golden_ds_vote_assignment_v769
        UNIQUE (assignment_id, vote_revision),
    CONSTRAINT fk_push_quality_golden_ds_vote_assign_v769
        FOREIGN KEY (
            assignment_id, unit_id, wave_id, golden_dataset_id,
            project_id, evaluator_code, reviewer_id
        ) REFERENCES push_quality_golden_dataset_assignments(
            id, unit_id, wave_id, golden_dataset_id,
            project_id, evaluator_code, participant_user_id
        ) ON DELETE RESTRICT,
    CONSTRAINT fk_push_quality_golden_ds_vote_correction_v769
        FOREIGN KEY (correction_of, unit_id, golden_dataset_id, reviewer_id)
        REFERENCES push_quality_golden_dataset_votes(
            id, unit_id, golden_dataset_id, reviewer_id
        ) ON DELETE RESTRICT,
    CONSTRAINT ck_push_quality_golden_ds_vote_values_v769 CHECK (
        reviewer_role IN ('REVIEWER_A', 'REVIEWER_B', 'ADJUDICATOR')
        AND vote_revision > 0
        AND label IN ('PASS', 'FAIL')
        AND (rationale IS NULL OR btrim(rationale) <> '')
        AND (
            vote_revision = 1 AND correction_of IS NULL
            OR vote_revision > 1 AND correction_of IS NOT NULL
        )
    )
);

CREATE INDEX ix_push_quality_golden_ds_vote_unit_v769
    ON push_quality_golden_dataset_votes(
        golden_dataset_id, unit_id, reviewer_role, vote_revision DESC
    );

CREATE TABLE push_quality_golden_dataset_oracles
(
    id UUID PRIMARY KEY,
    unit_id UUID NOT NULL,
    wave_id UUID NOT NULL,
    golden_dataset_id UUID NOT NULL,
    project_id UUID NOT NULL,
    evaluator_code VARCHAR(120) NOT NULL,
    final_label VARCHAR(16) NOT NULL,
    reviewer_a_vote_id UUID NOT NULL,
    reviewer_b_vote_id UUID NOT NULL,
    adjudicator_vote_id UUID,
    oracle_snapshot JSONB NOT NULL,
    oracle_hash CHAR(64) NOT NULL,
    finalized_at TIMESTAMPTZ NOT NULL,

    CONSTRAINT uq_push_quality_golden_ds_oracle_unit_v769
        UNIQUE (unit_id),
    CONSTRAINT uq_push_quality_golden_ds_oracle_scope_v769
        UNIQUE (id, unit_id, golden_dataset_id, project_id, evaluator_code),
    CONSTRAINT fk_push_quality_golden_ds_oracle_unit_v769
        FOREIGN KEY (
            unit_id, wave_id, golden_dataset_id,
            project_id, evaluator_code
        ) REFERENCES push_quality_golden_dataset_annotation_units(
            id, wave_id, golden_dataset_id,
            project_id, evaluator_code
        ) ON DELETE RESTRICT,
    CONSTRAINT fk_push_quality_golden_ds_oracle_vote_a_v769
        FOREIGN KEY (reviewer_a_vote_id, unit_id, golden_dataset_id)
        REFERENCES push_quality_golden_dataset_votes(
            id, unit_id, golden_dataset_id
        ) ON DELETE RESTRICT,
    CONSTRAINT fk_push_quality_golden_ds_oracle_vote_b_v769
        FOREIGN KEY (reviewer_b_vote_id, unit_id, golden_dataset_id)
        REFERENCES push_quality_golden_dataset_votes(
            id, unit_id, golden_dataset_id
        ) ON DELETE RESTRICT,
    CONSTRAINT fk_push_quality_golden_ds_oracle_vote_adj_v769
        FOREIGN KEY (adjudicator_vote_id, unit_id, golden_dataset_id)
        REFERENCES push_quality_golden_dataset_votes(
            id, unit_id, golden_dataset_id
        ) ON DELETE RESTRICT,
    CONSTRAINT ck_push_quality_golden_ds_oracle_values_v769 CHECK (
        final_label IN ('PASS', 'FAIL')
        AND reviewer_a_vote_id <> reviewer_b_vote_id
        AND (adjudicator_vote_id IS NULL OR adjudicator_vote_id NOT IN (
            reviewer_a_vote_id, reviewer_b_vote_id
        ))
        AND jsonb_typeof(oracle_snapshot) = 'object'
        AND oracle_snapshot ->> 'evaluatorCode' = evaluator_code
        AND oracle_hash ~ '^[0-9a-f]{64}$'
        AND oracle_hash = encode(digest(
            convert_to(oracle_snapshot::TEXT, 'UTF8'), 'sha256'
        ), 'hex')
    )
);

CREATE TABLE push_quality_golden_dataset_readiness_assessments
(
    id UUID PRIMARY KEY,
    golden_dataset_id UUID NOT NULL,
    project_id UUID NOT NULL,
    evaluator_code VARCHAR(120) NOT NULL,
    wave_id UUID NOT NULL,
    assessment_sequence INTEGER NOT NULL,
    status VARCHAR(32) NOT NULL,
    required_target INTEGER NOT NULL,
    labeled_count INTEGER NOT NULL,
    oracle_positive_count INTEGER NOT NULL,
    oracle_negative_count INTEGER NOT NULL,
    minimum_slice_count INTEGER NOT NULL,
    agreement_alpha NUMERIC(12, 10),
    agreement_alpha_lower NUMERIC(12, 10),
    agreement_ci_half_width NUMERIC(12, 10),
    reason_codes JSONB NOT NULL,
    assessment_snapshot JSONB NOT NULL,
    assessment_hash CHAR(64) NOT NULL,
    request_fingerprint CHAR(64) NOT NULL,
    idempotency_key_hash CHAR(64) NOT NULL,
    assessed_by VARCHAR(255) NOT NULL,
    correlation_id UUID NOT NULL,
    assessed_at TIMESTAMPTZ NOT NULL,

    CONSTRAINT uq_push_quality_golden_ds_ready_scope_v769
        UNIQUE (id, golden_dataset_id, project_id, evaluator_code),
    CONSTRAINT uq_push_quality_golden_ds_ready_sequence_v769
        UNIQUE (golden_dataset_id, assessment_sequence),
    CONSTRAINT uq_push_quality_golden_ds_ready_command_v769
        UNIQUE (golden_dataset_id, assessed_by, idempotency_key_hash),
    CONSTRAINT fk_push_quality_golden_ds_ready_dataset_v769
        FOREIGN KEY (golden_dataset_id, project_id, evaluator_code)
        REFERENCES push_quality_golden_datasets(id, project_id, evaluator_code)
        ON DELETE RESTRICT,
    CONSTRAINT fk_push_quality_golden_ds_ready_wave_v769
        FOREIGN KEY (wave_id, golden_dataset_id, project_id, evaluator_code)
        REFERENCES push_quality_golden_dataset_waves(
            id, golden_dataset_id, project_id, evaluator_code
        ) ON DELETE RESTRICT,
    CONSTRAINT ck_push_quality_golden_ds_ready_values_v769 CHECK (
        assessment_sequence > 0
        AND status IN ('READY', 'INSUFFICIENT_EVIDENCE', 'BLOCKED')
        AND required_target >= 120
        AND labeled_count >= 0
        AND oracle_positive_count >= 0
        AND oracle_negative_count >= 0
        AND minimum_slice_count >= 0
        AND (agreement_alpha IS NULL OR agreement_alpha BETWEEN -1 AND 1)
        AND (agreement_alpha_lower IS NULL
            OR agreement_alpha_lower BETWEEN -1 AND 1)
        AND (agreement_ci_half_width IS NULL
            OR agreement_ci_half_width BETWEEN 0 AND 1)
        AND jsonb_typeof(reason_codes) = 'array'
        AND jsonb_typeof(assessment_snapshot) = 'object'
        AND assessment_hash ~ '^[0-9a-f]{64}$'
        AND assessment_hash = encode(digest(
            convert_to(assessment_snapshot::TEXT, 'UTF8'), 'sha256'
        ), 'hex')
        AND request_fingerprint ~ '^[0-9a-f]{64}$'
        AND idempotency_key_hash ~ '^[0-9a-f]{64}$'
        AND btrim(assessed_by) <> ''
    )
);

CREATE TABLE push_quality_golden_dataset_attestations
(
    id UUID PRIMARY KEY,
    golden_dataset_id UUID NOT NULL,
    project_id UUID NOT NULL,
    evaluator_code VARCHAR(120) NOT NULL,
    event_sequence INTEGER NOT NULL,
    target_status VARCHAR(24) NOT NULL,
    reason_code VARCHAR(160) NOT NULL,
    rationale VARCHAR(2000) NOT NULL,
    evidence JSONB NOT NULL,
    evidence_hash CHAR(64) NOT NULL,
    request_fingerprint CHAR(64) NOT NULL,
    idempotency_key_hash CHAR(64) NOT NULL,
    attested_by UUID NOT NULL REFERENCES iam_users(id) ON DELETE RESTRICT,
    correlation_id UUID NOT NULL,
    occurred_at TIMESTAMPTZ NOT NULL,

    CONSTRAINT uq_push_quality_golden_ds_attest_scope_v769
        UNIQUE (id, golden_dataset_id, project_id, evaluator_code),
    CONSTRAINT uq_push_quality_golden_ds_attest_sequence_v769
        UNIQUE (golden_dataset_id, event_sequence),
    CONSTRAINT uq_push_quality_golden_ds_attest_command_v769
        UNIQUE (golden_dataset_id, attested_by, idempotency_key_hash),
    CONSTRAINT fk_push_quality_golden_ds_attest_dataset_v769
        FOREIGN KEY (golden_dataset_id, project_id, evaluator_code)
        REFERENCES push_quality_golden_datasets(id, project_id, evaluator_code)
        ON DELETE RESTRICT,
    CONSTRAINT ck_push_quality_golden_ds_attest_values_v769 CHECK (
        event_sequence > 0
        AND target_status IN ('CLEAN', 'CONTAMINATED')
        AND reason_code ~ '^[A-Z][A-Z0-9_]{1,159}$'
        AND length(btrim(rationale)) BETWEEN 10 AND 2000
        AND jsonb_typeof(evidence) = 'object'
        AND evidence_hash ~ '^[0-9a-f]{64}$'
        AND evidence_hash = encode(digest(
            convert_to(evidence::TEXT, 'UTF8'), 'sha256'
        ), 'hex')
        AND request_fingerprint ~ '^[0-9a-f]{64}$'
        AND idempotency_key_hash ~ '^[0-9a-f]{64}$'
    )
);

ALTER TABLE push_quality_golden_datasets
    ADD CONSTRAINT fk_push_quality_golden_ds_attestation_v769
        FOREIGN KEY (
            latest_attestation_id, id, project_id, evaluator_code
        ) REFERENCES push_quality_golden_dataset_attestations(
            id, golden_dataset_id, project_id, evaluator_code
        ) ON DELETE RESTRICT;

CREATE TABLE push_quality_golden_oracle_compatibility_decisions
(
    id UUID PRIMARY KEY,
    golden_dataset_id UUID NOT NULL,
    project_id UUID NOT NULL,
    evaluator_code VARCHAR(120) NOT NULL,
    anchor_evaluator_version_id UUID NOT NULL,
    candidate_evaluator_version_id UUID NOT NULL,
    verdict VARCHAR(24) NOT NULL,
    compatibility_snapshot JSONB NOT NULL,
    compatibility_hash CHAR(64) NOT NULL,
    decided_by UUID NOT NULL REFERENCES iam_users(id) ON DELETE RESTRICT,
    decided_at TIMESTAMPTZ NOT NULL,

    CONSTRAINT uq_push_quality_golden_compat_candidate_v769
        UNIQUE (golden_dataset_id, candidate_evaluator_version_id),
    CONSTRAINT fk_push_quality_golden_compat_dataset_v769
        FOREIGN KEY (golden_dataset_id, project_id, evaluator_code)
        REFERENCES push_quality_golden_datasets(id, project_id, evaluator_code)
        ON DELETE RESTRICT,
    CONSTRAINT fk_push_quality_golden_compat_anchor_v769
        FOREIGN KEY (anchor_evaluator_version_id, evaluator_code)
        REFERENCES push_evaluator_template_versions(id, evaluator_code)
        ON DELETE RESTRICT,
    CONSTRAINT fk_push_quality_golden_compat_candidate_ver_v769
        FOREIGN KEY (candidate_evaluator_version_id, evaluator_code)
        REFERENCES push_evaluator_template_versions(id, evaluator_code)
        ON DELETE RESTRICT,
    CONSTRAINT ck_push_quality_golden_compat_values_v769 CHECK (
        candidate_evaluator_version_id <> anchor_evaluator_version_id
        AND verdict IN ('COMPATIBLE', 'INCOMPATIBLE')
        AND jsonb_typeof(compatibility_snapshot) = 'object'
        AND compatibility_hash ~ '^[0-9a-f]{64}$'
        AND compatibility_hash = encode(digest(
            convert_to(compatibility_snapshot::TEXT, 'UTF8'), 'sha256'
        ), 'hex')
    )
);

CREATE TABLE push_quality_golden_dataset_release_candidates
(
    id UUID PRIMARY KEY,
    golden_dataset_id UUID NOT NULL,
    project_id UUID NOT NULL,
    evaluator_code VARCHAR(120) NOT NULL,
    anchor_evaluator_version_id UUID NOT NULL,
    dataset_id UUID NOT NULL,
    revision_id UUID NOT NULL,
    system_recommendation VARCHAR(32) NOT NULL,
    item_count INTEGER NOT NULL,
    revision_content_hash CHAR(64) NOT NULL,
    oracle_manifest_hash CHAR(64) NOT NULL,
    release_snapshot JSONB NOT NULL,
    release_hash CHAR(64) NOT NULL,
    request_fingerprint CHAR(64) NOT NULL,
    idempotency_key_hash CHAR(64) NOT NULL,
    created_by VARCHAR(255) NOT NULL,
    created_by_user_id UUID NOT NULL REFERENCES iam_users(id) ON DELETE RESTRICT,
    correlation_id UUID NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,

    CONSTRAINT uq_push_quality_golden_ds_release_dataset_v769
        UNIQUE (golden_dataset_id),
    CONSTRAINT uq_push_quality_golden_ds_release_scope_v769
        UNIQUE (id, golden_dataset_id, project_id, evaluator_code),
    CONSTRAINT uq_push_quality_golden_ds_release_command_v769
        UNIQUE (golden_dataset_id, created_by, idempotency_key_hash),
    CONSTRAINT fk_push_quality_golden_ds_release_target_v769
        FOREIGN KEY (golden_dataset_id, project_id, evaluator_code)
        REFERENCES push_quality_golden_datasets(id, project_id, evaluator_code)
        ON DELETE RESTRICT,
    CONSTRAINT fk_push_quality_golden_ds_release_anchor_v769
        FOREIGN KEY (anchor_evaluator_version_id, evaluator_code)
        REFERENCES push_evaluator_template_versions(id, evaluator_code)
        ON DELETE RESTRICT,
    CONSTRAINT fk_push_quality_golden_ds_release_dataset_v769
        FOREIGN KEY (dataset_id, project_id)
        REFERENCES push_quality_datasets(id, project_id)
        ON DELETE RESTRICT,
    CONSTRAINT fk_push_quality_golden_ds_release_revision_v769
        FOREIGN KEY (revision_id, project_id, dataset_id)
        REFERENCES push_quality_dataset_revisions(id, project_id, dataset_id)
        ON DELETE RESTRICT,
    CONSTRAINT ck_push_quality_golden_ds_release_values_v769 CHECK (
        system_recommendation = 'READY_TO_PUBLISH'
        AND item_count >= 120
        AND revision_content_hash ~ '^[0-9a-f]{64}$'
        AND oracle_manifest_hash ~ '^[0-9a-f]{64}$'
        AND jsonb_typeof(release_snapshot) = 'object'
        AND release_hash ~ '^[0-9a-f]{64}$'
        AND release_hash = encode(digest(
            convert_to(release_snapshot::TEXT, 'UTF8'), 'sha256'
        ), 'hex')
        AND request_fingerprint ~ '^[0-9a-f]{64}$'
        AND idempotency_key_hash ~ '^[0-9a-f]{64}$'
        AND btrim(created_by) <> ''
    )
);

CREATE TABLE push_quality_golden_dataset_release_decisions
(
    id UUID PRIMARY KEY,
    candidate_id UUID NOT NULL,
    golden_dataset_id UUID NOT NULL,
    project_id UUID NOT NULL,
    evaluator_code VARCHAR(120) NOT NULL,
    qa_lead_user_id UUID NOT NULL REFERENCES iam_users(id) ON DELETE RESTRICT,
    verdict VARCHAR(16) NOT NULL,
    rationale VARCHAR(2000) NOT NULL,
    system_recommendation VARCHAR(32) NOT NULL,
    release_hash CHAR(64) NOT NULL,
    request_fingerprint CHAR(64) NOT NULL,
    idempotency_key_hash CHAR(64) NOT NULL,
    correlation_id UUID NOT NULL,
    decided_at TIMESTAMPTZ NOT NULL,

    CONSTRAINT uq_push_quality_golden_ds_decision_candidate_v769
        UNIQUE (candidate_id),
    CONSTRAINT uq_push_quality_golden_ds_decision_dataset_v769
        UNIQUE (golden_dataset_id),
    CONSTRAINT fk_push_quality_golden_ds_decision_candidate_v769
        FOREIGN KEY (
            candidate_id, golden_dataset_id,
            project_id, evaluator_code
        ) REFERENCES push_quality_golden_dataset_release_candidates(
            id, golden_dataset_id, project_id, evaluator_code
        ) ON DELETE RESTRICT,
    CONSTRAINT ck_push_quality_golden_ds_decision_values_v769 CHECK (
        verdict IN ('APPROVED', 'REJECTED')
        AND length(btrim(rationale)) BETWEEN 10 AND 2000
        AND system_recommendation = 'READY_TO_PUBLISH'
        AND release_hash ~ '^[0-9a-f]{64}$'
        AND request_fingerprint ~ '^[0-9a-f]{64}$'
        AND idempotency_key_hash ~ '^[0-9a-f]{64}$'
    )
);

CREATE TABLE push_quality_golden_dataset_events
(
    id UUID PRIMARY KEY,
    golden_dataset_id UUID NOT NULL,
    project_id UUID NOT NULL,
    evaluator_code VARCHAR(120) NOT NULL,
    aggregate_revision BIGINT NOT NULL,
    event_type VARCHAR(80) NOT NULL,
    from_status VARCHAR(32),
    to_status VARCHAR(32) NOT NULL,
    event_snapshot JSONB NOT NULL,
    event_hash CHAR(64) NOT NULL,
    actor_id VARCHAR(255) NOT NULL,
    correlation_id UUID NOT NULL,
    occurred_at TIMESTAMPTZ NOT NULL,

    CONSTRAINT uq_push_quality_golden_ds_event_revision_v769
        UNIQUE (golden_dataset_id, aggregate_revision),
    CONSTRAINT fk_push_quality_golden_ds_event_dataset_v769
        FOREIGN KEY (golden_dataset_id, project_id, evaluator_code)
        REFERENCES push_quality_golden_datasets(id, project_id, evaluator_code)
        ON DELETE RESTRICT,
    CONSTRAINT ck_push_quality_golden_ds_event_values_v769 CHECK (
        aggregate_revision > 0
        AND event_type ~ '^[A-Z][A-Z0-9_]{1,79}$'
        AND to_status IN (
            'DRAFT', 'REGISTRY_FROZEN', 'CORPUS_IMPORTED',
            'CORPUS_FROZEN', 'LABELING', 'INSUFFICIENT_EVIDENCE',
            'READY_TO_PUBLISH', 'PUBLISHED', 'BLOCKED', 'CANCELLED',
            'SUPERSEDED'
        )
        AND (from_status IS NULL OR from_status IN (
            'DRAFT', 'REGISTRY_FROZEN', 'CORPUS_IMPORTED',
            'CORPUS_FROZEN', 'LABELING', 'INSUFFICIENT_EVIDENCE',
            'READY_TO_PUBLISH', 'PUBLISHED', 'BLOCKED', 'CANCELLED',
            'SUPERSEDED'
        ))
        AND jsonb_typeof(event_snapshot) = 'object'
        AND event_hash ~ '^[0-9a-f]{64}$'
        AND event_hash = encode(digest(
            convert_to(event_snapshot::TEXT, 'UTF8'), 'sha256'
        ), 'hex')
        AND btrim(actor_id) <> ''
    )
);

CREATE INDEX ix_push_quality_golden_ds_events_v769
    ON push_quality_golden_dataset_events(
        project_id, golden_dataset_id, aggregate_revision DESC
    );

CREATE TABLE push_quality_golden_manifests
(
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL REFERENCES test_case_projects(id)
        ON DELETE RESTRICT,
    program_id UUID NOT NULL,
    manifest_schema_version VARCHAR(80) NOT NULL,
    entry_count INTEGER NOT NULL,
    manifest JSONB NOT NULL,
    manifest_hash CHAR(64) NOT NULL,
    created_by VARCHAR(255) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,

    CONSTRAINT uq_push_quality_golden_manifest_program_v769
        UNIQUE (program_id),
    CONSTRAINT uq_push_quality_golden_manifest_scope_v769
        UNIQUE (id, project_id, program_id),
    CONSTRAINT fk_push_quality_golden_manifest_program_v769
        FOREIGN KEY (program_id, project_id)
        REFERENCES push_quality_golden_programs(id, project_id)
        ON DELETE RESTRICT,
    CONSTRAINT ck_push_quality_golden_manifest_values_v769 CHECK (
        manifest_schema_version = 'push-quality-golden-manifest-v1'
        AND entry_count > 0
        AND jsonb_typeof(manifest) = 'object'
        AND manifest_hash ~ '^[0-9a-f]{64}$'
        AND manifest_hash = encode(digest(
            convert_to(manifest::TEXT, 'UTF8'), 'sha256'
        ), 'hex')
        AND btrim(created_by) <> ''
    )
);

CREATE TABLE push_quality_golden_manifest_entries
(
    manifest_id UUID NOT NULL,
    project_id UUID NOT NULL,
    program_id UUID NOT NULL,
    golden_dataset_id UUID NOT NULL,
    evaluator_code VARCHAR(120) NOT NULL,
    anchor_evaluator_version_id UUID NOT NULL,
    dataset_id UUID NOT NULL,
    revision_id UUID NOT NULL,
    source_manifest_hash CHAR(64) NOT NULL,
    oracle_manifest_hash CHAR(64) NOT NULL,
    readiness_hash CHAR(64) NOT NULL,
    attestation_hash CHAR(64) NOT NULL,
    release_hash CHAR(64) NOT NULL,

    PRIMARY KEY (manifest_id, evaluator_code),
    CONSTRAINT uq_push_quality_golden_manifest_ds_v769
        UNIQUE (manifest_id, golden_dataset_id),
    CONSTRAINT uq_push_quality_golden_manifest_revision_v769
        UNIQUE (manifest_id, revision_id),
    CONSTRAINT fk_push_quality_golden_manifest_entry_v769
        FOREIGN KEY (manifest_id, project_id, program_id)
        REFERENCES push_quality_golden_manifests(id, project_id, program_id)
        ON DELETE RESTRICT,
    CONSTRAINT fk_push_quality_golden_manifest_target_v769
        FOREIGN KEY (golden_dataset_id, project_id, evaluator_code)
        REFERENCES push_quality_golden_datasets(id, project_id, evaluator_code)
        ON DELETE RESTRICT,
    CONSTRAINT fk_push_quality_golden_manifest_anchor_v769
        FOREIGN KEY (anchor_evaluator_version_id, evaluator_code)
        REFERENCES push_evaluator_template_versions(id, evaluator_code)
        ON DELETE RESTRICT,
    CONSTRAINT fk_push_quality_golden_manifest_revision_v769
        FOREIGN KEY (revision_id, project_id, dataset_id)
        REFERENCES push_quality_dataset_revisions(id, project_id, dataset_id)
        ON DELETE RESTRICT,
    CONSTRAINT ck_push_quality_golden_manifest_entry_v769 CHECK (
        source_manifest_hash ~ '^[0-9a-f]{64}$'
        AND oracle_manifest_hash ~ '^[0-9a-f]{64}$'
        AND readiness_hash ~ '^[0-9a-f]{64}$'
        AND attestation_hash ~ '^[0-9a-f]{64}$'
        AND release_hash ~ '^[0-9a-f]{64}$'
    )
);

CREATE FUNCTION validate_push_quality_golden_dataset_insert_v769()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    IF NEW.status <> 'DRAFT'
       OR NEW.aggregate_revision <> 1
       OR NEW.registry_hash IS NOT NULL
       OR NEW.source_cutoff_at IS NOT NULL
       OR NEW.source_manifest_hash IS NOT NULL
       OR NEW.source_item_count <> 0
       OR NEW.current_wave_number <> 0
       OR NEW.readiness_hash IS NOT NULL
       OR NEW.latest_attestation_id IS NOT NULL
       OR NEW.published_revision_id IS NOT NULL
       OR NOT EXISTS (
           SELECT 1
             FROM push_quality_golden_programs program
             JOIN push_quality_golden_evaluator_plans plan
               ON plan.program_id = program.id
              AND plan.project_id = program.project_id
            WHERE program.id = NEW.program_id
              AND program.project_id = NEW.project_id
              AND program.workflow_model = 'PER_EVALUATOR_V1'
              AND program.status = 'DRAFT'
              AND plan.id = NEW.evaluator_plan_id
              AND plan.evaluator_code = NEW.evaluator_code
              AND plan.evaluator_version_id
                  = NEW.anchor_evaluator_version_id
              AND plan.evaluator_version_number
                  = NEW.anchor_evaluator_version_number
              AND plan.required_target = NEW.required_target
              AND plan.maximum_target = NEW.maximum_target
       ) THEN
        RAISE EXCEPTION
            'Per-evaluator Golden dataset must start as an empty exact DRAFT'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

CREATE FUNCTION validate_push_quality_golden_ds_participant_v769()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
DECLARE
    anchor_created_by VARCHAR(255);
    participant_username VARCHAR(255);
BEGIN
    IF NOT EXISTS (
        SELECT 1
          FROM push_quality_golden_datasets dataset
         WHERE dataset.id = NEW.golden_dataset_id
           AND dataset.project_id = NEW.project_id
           AND dataset.evaluator_code = NEW.evaluator_code
           AND dataset.status = 'DRAFT'
    ) OR NOT EXISTS (
        SELECT 1
          FROM project_memberships membership
         WHERE membership.id = NEW.membership_id
           AND membership.project_id = NEW.project_id
           AND membership.user_id = NEW.participant_user_id
           AND membership.revoked_at IS NULL
    ) THEN
        RAISE EXCEPTION
            'Golden dataset participant requires an active DRAFT membership'
            USING ERRCODE = '23514';
    END IF;

    SELECT version.created_by, actor.username
      INTO anchor_created_by, participant_username
      FROM push_quality_golden_datasets dataset
      JOIN push_evaluator_template_versions version
        ON version.id = dataset.anchor_evaluator_version_id
       AND version.evaluator_code = dataset.evaluator_code
      JOIN iam_users actor ON actor.id = NEW.participant_user_id
     WHERE dataset.id = NEW.golden_dataset_id
       AND dataset.project_id = NEW.project_id;
    IF anchor_created_by IN (
        NEW.participant_user_id::TEXT, participant_username
    ) THEN
        RAISE EXCEPTION
            'Anchor evaluator author cannot participate in its Golden dataset'
            USING ERRCODE = '23514';
    END IF;

    IF NEW.participant_role = 'CURATOR' THEN
        IF NOT push_quality_golden_curator_allowed_v761(
            NEW.participant_user_id, NEW.project_id
        ) THEN
            RAISE EXCEPTION 'Golden dataset curator permission is missing'
                USING ERRCODE = '23514';
        END IF;
    ELSIF NOT push_quality_golden_role_allowed_v758(
        NEW.participant_user_id, NEW.participant_role
    ) THEN
        RAISE EXCEPTION 'Golden dataset workflow role permission is missing'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

CREATE FUNCTION guard_push_quality_golden_ds_participant_v769()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    IF TG_OP = 'DELETE'
       OR OLD.revoked_at IS NOT NULL
       OR NEW.id IS DISTINCT FROM OLD.id
       OR NEW.golden_dataset_id IS DISTINCT FROM OLD.golden_dataset_id
       OR NEW.project_id IS DISTINCT FROM OLD.project_id
       OR NEW.evaluator_code IS DISTINCT FROM OLD.evaluator_code
       OR NEW.membership_id IS DISTINCT FROM OLD.membership_id
       OR NEW.participant_user_id IS DISTINCT FROM OLD.participant_user_id
       OR NEW.participant_role IS DISTINCT FROM OLD.participant_role
       OR NEW.assigned_by IS DISTINCT FROM OLD.assigned_by
       OR NEW.assignment_reason IS DISTINCT FROM OLD.assignment_reason
       OR NEW.assigned_at IS DISTINCT FROM OLD.assigned_at
       OR NEW.revoked_at IS NULL
       OR NEW.revoked_by IS NULL
       OR NEW.revocation_reason IS NULL
       OR NEW.aggregate_revision <> 2
       OR NOT EXISTS (
           SELECT 1
             FROM push_quality_golden_datasets dataset
            WHERE dataset.id = OLD.golden_dataset_id
              AND dataset.project_id = OLD.project_id
              AND dataset.evaluator_code = OLD.evaluator_code
              AND dataset.status = 'DRAFT'
       ) THEN
        RAISE EXCEPTION
            'Golden dataset participant identity is immutable; only DRAFT revocation is allowed'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

CREATE FUNCTION validate_push_quality_golden_ds_import_v769()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    IF NOT EXISTS (
        SELECT 1
          FROM push_quality_golden_datasets dataset
          JOIN push_quality_golden_dataset_participants curator
            ON curator.golden_dataset_id = dataset.id
           AND curator.project_id = dataset.project_id
           AND curator.evaluator_code = dataset.evaluator_code
           AND curator.participant_role = 'CURATOR'
           AND curator.participant_user_id = NEW.imported_by_user_id
           AND curator.revoked_at IS NULL
         WHERE dataset.id = NEW.golden_dataset_id
           AND dataset.project_id = NEW.project_id
           AND dataset.evaluator_code = NEW.evaluator_code
           AND dataset.status IN (
               'REGISTRY_FROZEN', 'CORPUS_IMPORTED',
               'INSUFFICIENT_EVIDENCE'
           )
           AND dataset.source_cutoff_at IS NOT NULL
           AND NEW.source_created_at > dataset.source_cutoff_at
           AND NEW.row_count <= dataset.maximum_target
           AND NEW.imported_by IN (
               NEW.imported_by_user_id::TEXT,
               (SELECT username FROM iam_users
                 WHERE id = NEW.imported_by_user_id)
           )
    ) THEN
        RAISE EXCEPTION
            'Golden dataset import requires its exact active curator and cutoff'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

CREATE FUNCTION validate_push_quality_golden_ds_source_v769()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
DECLARE
    cutoff TIMESTAMPTZ;
BEGIN
    SELECT dataset.source_cutoff_at INTO cutoff
      FROM push_quality_golden_datasets dataset
     WHERE dataset.id = NEW.golden_dataset_id
       AND dataset.project_id = NEW.project_id
       AND dataset.evaluator_code = NEW.evaluator_code
       AND dataset.status IN (
           'REGISTRY_FROZEN', 'CORPUS_IMPORTED',
           'INSUFFICIENT_EVIDENCE'
       );
    IF cutoff IS NULL OR NEW.source_created_at <= cutoff THEN
        RAISE EXCEPTION
            'Golden dataset source must be newer than its frozen cutoff'
            USING ERRCODE = '23514';
    END IF;

    IF EXISTS (
        SELECT 1
          FROM push_quality_golden_source_items legacy
         WHERE legacy.project_id = NEW.project_id
           AND (
               legacy.content_sha256 = NEW.content_sha256
               OR legacy.normalized_sha256 = NEW.normalized_sha256
           )
    ) OR EXISTS (
        SELECT 1
          FROM push_content_revisions revision
         WHERE revision.project_id = NEW.project_id
           AND revision.created_at <= cutoff
           AND revision.content_hash = NEW.content_sha256
    ) OR EXISTS (
        SELECT 1
          FROM push_quality_dataset_items item
         WHERE item.project_id = NEW.project_id
           AND item.created_at <= cutoff
           AND push_quality_golden_normalized_hash_v760(
               item.push_title, item.push_body,
               item.insight_title, item.insight_description
           ) = NEW.normalized_sha256
    ) THEN
        RAISE EXCEPTION
            'Golden dataset source overlaps historical work or dataset content'
            USING ERRCODE = '23505';
    END IF;
    RETURN NEW;
END;
$$;

CREATE FUNCTION guard_push_quality_golden_ds_source_v769()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    IF NEW.id IS DISTINCT FROM OLD.id
       OR NEW.import_id IS DISTINCT FROM OLD.import_id
       OR NEW.golden_dataset_id IS DISTINCT FROM OLD.golden_dataset_id
       OR NEW.project_id IS DISTINCT FROM OLD.project_id
       OR NEW.evaluator_code IS DISTINCT FROM OLD.evaluator_code
       OR NEW.ordinal IS DISTINCT FROM OLD.ordinal
       OR NEW.source_key IS DISTINCT FROM OLD.source_key
       OR NEW.source_created_at IS DISTINCT FROM OLD.source_created_at
       OR NEW.encrypted_artifact_locator
            IS DISTINCT FROM OLD.encrypted_artifact_locator
       OR NEW.content_sha256 IS DISTINCT FROM OLD.content_sha256
       OR NEW.normalized_sha256 IS DISTINCT FROM OLD.normalized_sha256
       OR NEW.semantic_fingerprint IS DISTINCT FROM OLD.semantic_fingerprint
       OR NEW.template_family_fingerprint
            IS DISTINCT FROM OLD.template_family_fingerprint
       OR NEW.slice_codes IS DISTINCT FROM OLD.slice_codes
       OR NEW.created_by IS DISTINCT FROM OLD.created_by
       OR NEW.created_at IS DISTINCT FROM OLD.created_at
       OR NEW.aggregate_revision <> OLD.aggregate_revision + 1
       OR OLD.eligibility_status NOT IN ('PENDING', 'NEAR_REVIEW')
       OR NEW.eligibility_status NOT IN (
           'NEAR_REVIEW', 'ELIGIBLE', 'EXCLUDED'
       )
       OR OLD.eligibility_status = NEW.eligibility_status
       OR NOT EXISTS (
           SELECT 1
             FROM push_quality_golden_datasets dataset
            WHERE dataset.id = OLD.golden_dataset_id
              AND dataset.project_id = OLD.project_id
              AND dataset.evaluator_code = OLD.evaluator_code
              AND dataset.status IN (
                  'REGISTRY_FROZEN', 'CORPUS_IMPORTED',
                  'INSUFFICIENT_EVIDENCE'
              )
       ) THEN
        RAISE EXCEPTION 'Golden source identity or state transition is invalid'
            USING ERRCODE = '23514';
    END IF;

    IF NEW.eligibility_status = 'NEAR_REVIEW'
       AND NOT EXISTS (
           SELECT 1
             FROM push_quality_golden_dataset_overlap_candidates candidate
            WHERE candidate.source_item_id = NEW.id
              AND candidate.golden_dataset_id = NEW.golden_dataset_id
              AND candidate.status = 'PENDING'
       ) THEN
        RAISE EXCEPTION 'NEAR_REVIEW requires a pending overlap candidate'
            USING ERRCODE = '23514';
    END IF;

    IF NEW.eligibility_status = 'ELIGIBLE'
       AND EXISTS (
           SELECT 1
             FROM push_quality_golden_dataset_overlap_candidates candidate
            WHERE candidate.source_item_id = NEW.id
              AND candidate.golden_dataset_id = NEW.golden_dataset_id
              AND (
                  candidate.status <> 'REVIEWED'
                  OR candidate.decision <> 'ACCEPT_NOT_DUPLICATE'
              )
       ) THEN
        RAISE EXCEPTION
            'ELIGIBLE source requires every overlap to be accepted as distinct'
            USING ERRCODE = '23514';
    END IF;

    IF NEW.eligibility_status = 'EXCLUDED'
       AND OLD.eligibility_status = 'NEAR_REVIEW'
       AND NOT EXISTS (
           SELECT 1
             FROM push_quality_golden_dataset_overlap_candidates candidate
            WHERE candidate.source_item_id = NEW.id
              AND candidate.golden_dataset_id = NEW.golden_dataset_id
              AND candidate.status = 'REVIEWED'
              AND candidate.decision = 'EXCLUDE_DUPLICATE'
       ) THEN
        RAISE EXCEPTION
            'Overlap exclusion requires an exact curator review decision'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

CREATE FUNCTION validate_push_quality_golden_ds_overlap_v769()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    IF NEW.status <> 'PENDING'
       OR NEW.decision IS NOT NULL
       OR NEW.review_id IS NOT NULL
       OR NEW.aggregate_revision <> 1
       OR NEW.reviewed_at IS NOT NULL
       OR NOT EXISTS (
           SELECT 1
             FROM push_quality_golden_dataset_source_items source
             JOIN push_quality_golden_datasets dataset
               ON dataset.id = source.golden_dataset_id
              AND dataset.project_id = source.project_id
              AND dataset.evaluator_code = source.evaluator_code
            WHERE source.id = NEW.source_item_id
              AND source.import_id = NEW.import_id
              AND source.golden_dataset_id = NEW.golden_dataset_id
              AND source.project_id = NEW.project_id
              AND source.evaluator_code = NEW.evaluator_code
              AND source.eligibility_status IN ('PENDING', 'NEAR_REVIEW')
              AND dataset.status IN (
                  'REGISTRY_FROZEN', 'CORPUS_IMPORTED',
                  'INSUFFICIENT_EVIDENCE'
              )
       ) THEN
        RAISE EXCEPTION
            'Overlap candidate requires its exact mutable source item'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

CREATE FUNCTION validate_push_quality_golden_ds_review_v769()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    IF NOT EXISTS (
        SELECT 1
          FROM push_quality_golden_dataset_overlap_candidates candidate
          JOIN push_quality_golden_dataset_participants curator
            ON curator.golden_dataset_id = candidate.golden_dataset_id
           AND curator.project_id = candidate.project_id
           AND curator.evaluator_code = candidate.evaluator_code
           AND curator.participant_role = 'CURATOR'
           AND curator.participant_user_id = NEW.reviewer_id
           AND curator.revoked_at IS NULL
         WHERE candidate.id = NEW.candidate_id
           AND candidate.golden_dataset_id = NEW.golden_dataset_id
           AND candidate.project_id = NEW.project_id
           AND candidate.evaluator_code = NEW.evaluator_code
           AND candidate.source_item_id = NEW.source_item_id
           AND candidate.status = 'PENDING'
           AND NEW.review_snapshot ->> 'candidateId' = candidate.id::TEXT
           AND NEW.review_snapshot ->> 'goldenDatasetId'
               = candidate.golden_dataset_id::TEXT
           AND NEW.review_snapshot ->> 'evaluatorCode'
               = candidate.evaluator_code
           AND NEW.review_snapshot ->> 'decision' = NEW.decision
    ) THEN
        RAISE EXCEPTION
            'Overlap review requires its exact active curator and candidate snapshot'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

CREATE FUNCTION guard_push_quality_golden_ds_overlap_v769()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    IF TG_OP = 'DELETE'
       OR OLD.status <> 'PENDING'
       OR NEW.id IS DISTINCT FROM OLD.id
       OR NEW.import_id IS DISTINCT FROM OLD.import_id
       OR NEW.golden_dataset_id IS DISTINCT FROM OLD.golden_dataset_id
       OR NEW.project_id IS DISTINCT FROM OLD.project_id
       OR NEW.evaluator_code IS DISTINCT FROM OLD.evaluator_code
       OR NEW.source_item_id IS DISTINCT FROM OLD.source_item_id
       OR NEW.match_kind IS DISTINCT FROM OLD.match_kind
       OR NEW.candidate_scope IS DISTINCT FROM OLD.candidate_scope
       OR NEW.candidate_key IS DISTINCT FROM OLD.candidate_key
       OR NEW.candidate_hash IS DISTINCT FROM OLD.candidate_hash
       OR NEW.similarity IS DISTINCT FROM OLD.similarity
       OR NEW.status <> 'REVIEWED'
       OR NEW.aggregate_revision <> 2
       OR NOT EXISTS (
           SELECT 1
             FROM push_quality_golden_dataset_overlap_reviews review
            WHERE review.id = NEW.review_id
              AND review.candidate_id = NEW.id
              AND review.golden_dataset_id = NEW.golden_dataset_id
              AND review.project_id = NEW.project_id
              AND review.evaluator_code = NEW.evaluator_code
              AND review.source_item_id = NEW.source_item_id
              AND review.decision = NEW.decision
              AND review.reviewed_at = NEW.reviewed_at
       ) THEN
        RAISE EXCEPTION
            'Overlap candidate can only be closed by its exact append-only review'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

CREATE FUNCTION validate_push_quality_golden_ds_wave_v769()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
DECLARE
    expected_wave INTEGER;
    expected_target INTEGER;
    labeled_total INTEGER;
    maximum_total INTEGER;
BEGIN
    SELECT dataset.current_wave_number + 1,
           CASE WHEN dataset.current_wave_number = 0
               THEN dataset.required_target ELSE 60 END,
           dataset.labeled_count,
           dataset.maximum_target
      INTO expected_wave, expected_target, labeled_total, maximum_total
      FROM push_quality_golden_datasets dataset
      JOIN iam_users actor
        ON actor.username = NEW.created_by
        OR actor.id::TEXT = NEW.created_by
      JOIN push_quality_golden_dataset_participants curator
        ON curator.golden_dataset_id = dataset.id
       AND curator.project_id = dataset.project_id
       AND curator.evaluator_code = dataset.evaluator_code
       AND curator.participant_role = 'CURATOR'
       AND curator.participant_user_id = actor.id
       AND curator.revoked_at IS NULL
     WHERE dataset.id = NEW.golden_dataset_id
       AND dataset.project_id = NEW.project_id
       AND dataset.evaluator_code = NEW.evaluator_code
       AND dataset.status IN (
           'CORPUS_FROZEN', 'INSUFFICIENT_EVIDENCE'
       );

    IF expected_wave IS NULL
       OR NEW.wave_number <> expected_wave
       OR NEW.target_size <> expected_target
       OR labeled_total + NEW.target_size > maximum_total
       OR NEW.status <> 'DRAFT'
       OR NEW.selected_size <> 0
       OR NEW.adjudicated_size <> 0
       OR NEW.selection_manifest IS NOT NULL
       OR NEW.aggregate_revision <> 1 THEN
        RAISE EXCEPTION
            'Golden wave must start as the next empty DRAFT for its exact dataset'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

CREATE FUNCTION guard_push_quality_golden_ds_wave_v769()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    IF TG_OP = 'DELETE'
       OR OLD.status IN (
           'READY', 'INSUFFICIENT_EVIDENCE', 'CANCELLED'
       )
       OR NEW.id IS DISTINCT FROM OLD.id
       OR NEW.golden_dataset_id IS DISTINCT FROM OLD.golden_dataset_id
       OR NEW.project_id IS DISTINCT FROM OLD.project_id
       OR NEW.evaluator_code IS DISTINCT FROM OLD.evaluator_code
       OR NEW.wave_number IS DISTINCT FROM OLD.wave_number
       OR NEW.target_size IS DISTINCT FROM OLD.target_size
       OR NEW.request_fingerprint IS DISTINCT FROM OLD.request_fingerprint
       OR NEW.idempotency_key_hash IS DISTINCT FROM OLD.idempotency_key_hash
       OR NEW.created_by IS DISTINCT FROM OLD.created_by
       OR NEW.created_at IS DISTINCT FROM OLD.created_at
       OR NEW.aggregate_revision <> OLD.aggregate_revision + 1
       OR NOT (
           OLD.status = 'DRAFT'
               AND NEW.status IN ('LABELING', 'CANCELLED')
           OR OLD.status = 'LABELING'
               AND NEW.status IN (
                   'ADJUDICATING', 'READY',
                   'INSUFFICIENT_EVIDENCE', 'CANCELLED'
               )
           OR OLD.status = 'ADJUDICATING'
               AND NEW.status IN (
                   'READY', 'INSUFFICIENT_EVIDENCE', 'CANCELLED'
               )
       ) THEN
        RAISE EXCEPTION 'Golden wave identity or transition is invalid'
            USING ERRCODE = '23514';
    END IF;

    IF OLD.status = 'DRAFT' AND NEW.status = 'LABELING'
       AND (
           NEW.selection_manifest IS NULL
           OR NEW.selected_size <> NEW.target_size
           OR (SELECT count(*)
                 FROM push_quality_golden_dataset_annotation_units unit
                WHERE unit.wave_id = NEW.id
                  AND unit.golden_dataset_id = NEW.golden_dataset_id)
              <> NEW.selected_size
       ) THEN
        RAISE EXCEPTION
            'Golden wave labeling requires an exact frozen selection'
            USING ERRCODE = '23514';
    END IF;

    IF NEW.status = 'READY'
       AND (
           NEW.adjudicated_size <> NEW.selected_size
           OR (SELECT count(*)
                 FROM push_quality_golden_dataset_oracles oracle
                WHERE oracle.wave_id = NEW.id
                  AND oracle.golden_dataset_id = NEW.golden_dataset_id)
              <> NEW.selected_size
       ) THEN
        RAISE EXCEPTION 'READY Golden wave requires an oracle for every unit'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

CREATE FUNCTION validate_push_quality_golden_ds_unit_v769()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    IF NEW.assignment_state <> 'AVAILABLE'
       OR NOT EXISTS (
           SELECT 1
             FROM push_quality_golden_dataset_waves wave
             JOIN push_quality_golden_dataset_source_items source
               ON source.id = NEW.source_item_id
              AND source.golden_dataset_id = wave.golden_dataset_id
              AND source.project_id = wave.project_id
              AND source.evaluator_code = wave.evaluator_code
            WHERE wave.id = NEW.wave_id
              AND wave.golden_dataset_id = NEW.golden_dataset_id
              AND wave.project_id = NEW.project_id
              AND wave.evaluator_code = NEW.evaluator_code
              AND wave.status = 'DRAFT'
              AND source.eligibility_status = 'ELIGIBLE'
              AND source.content_sha256 = NEW.frozen_input_hash
              AND source.slice_codes = NEW.slice_codes
       ) THEN
        RAISE EXCEPTION
            'Golden annotation unit requires its exact eligible frozen source'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

CREATE FUNCTION guard_push_quality_golden_ds_unit_v769()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    IF TG_OP = 'DELETE'
       OR NEW.id IS DISTINCT FROM OLD.id
       OR NEW.wave_id IS DISTINCT FROM OLD.wave_id
       OR NEW.golden_dataset_id IS DISTINCT FROM OLD.golden_dataset_id
       OR NEW.project_id IS DISTINCT FROM OLD.project_id
       OR NEW.evaluator_code IS DISTINCT FROM OLD.evaluator_code
       OR NEW.source_item_id IS DISTINCT FROM OLD.source_item_id
       OR NEW.ordinal IS DISTINCT FROM OLD.ordinal
       OR NEW.frozen_input_hash IS DISTINCT FROM OLD.frozen_input_hash
       OR NEW.slice_codes IS DISTINCT FROM OLD.slice_codes
       OR NEW.created_at IS DISTINCT FROM OLD.created_at
       OR NOT (
           OLD.assignment_state = 'AVAILABLE'
               AND NEW.assignment_state = 'CLAIMED'
           OR OLD.assignment_state = 'CLAIMED'
               AND NEW.assignment_state IN (
                   'DOUBLE_SUBMITTED', 'DISAGREEMENT'
               )
           OR OLD.assignment_state = 'DOUBLE_SUBMITTED'
               AND NEW.assignment_state IN ('DISAGREEMENT', 'ADJUDICATED')
           OR OLD.assignment_state = 'DISAGREEMENT'
               AND NEW.assignment_state = 'ADJUDICATED'
       ) THEN
        RAISE EXCEPTION 'Golden annotation unit is immutable outside its queue state'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

CREATE FUNCTION validate_push_quality_golden_ds_assignment_v769()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    IF NOT EXISTS (
        SELECT 1
          FROM push_quality_golden_dataset_participants participant
         WHERE participant.id = NEW.participant_id
           AND participant.golden_dataset_id = NEW.golden_dataset_id
           AND participant.project_id = NEW.project_id
           AND participant.evaluator_code = NEW.evaluator_code
           AND participant.participant_user_id = NEW.participant_user_id
           AND participant.participant_role = NEW.assignment_role
           AND participant.revoked_at IS NULL
    ) OR NEW.assignment_role NOT IN (
        'REVIEWER_A', 'REVIEWER_B', 'ADJUDICATOR'
    ) THEN
        RAISE EXCEPTION
            'Golden dataset assignment requires its exact active role'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

CREATE FUNCTION guard_push_quality_golden_ds_assignment_v769()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    IF TG_OP = 'DELETE'
       OR NEW.id IS DISTINCT FROM OLD.id
       OR NEW.unit_id IS DISTINCT FROM OLD.unit_id
       OR NEW.wave_id IS DISTINCT FROM OLD.wave_id
       OR NEW.golden_dataset_id IS DISTINCT FROM OLD.golden_dataset_id
       OR NEW.project_id IS DISTINCT FROM OLD.project_id
       OR NEW.evaluator_code IS DISTINCT FROM OLD.evaluator_code
       OR NEW.participant_id IS DISTINCT FROM OLD.participant_id
       OR NEW.participant_user_id IS DISTINCT FROM OLD.participant_user_id
       OR NEW.assignment_role IS DISTINCT FROM OLD.assignment_role
       OR NEW.created_at IS DISTINCT FROM OLD.created_at
       OR NEW.aggregate_revision <> OLD.aggregate_revision + 1
       OR NOT (
           OLD.status = 'AVAILABLE'
               AND NEW.status = 'CLAIMED'
               AND NEW.lease_token_hash IS NOT NULL
           OR OLD.status = 'CLAIMED'
               AND NEW.status = 'CLAIMED'
               AND NEW.lease_token_hash IS NOT NULL
               AND NEW.claimed_at = NEW.updated_at
               AND NEW.lease_expires_at > NEW.claimed_at
               AND NEW.submitted_at IS NULL
           OR OLD.status = 'CLAIMED'
               AND NEW.status = 'SUBMITTED'
               AND NEW.lease_token_hash = OLD.lease_token_hash
               AND NEW.claimed_at = OLD.claimed_at
               AND NEW.lease_expires_at = OLD.lease_expires_at
               AND NEW.submitted_at <= OLD.lease_expires_at
           OR OLD.status = 'CLAIMED'
               AND NEW.status = 'EXPIRED'
               AND NEW.lease_token_hash = OLD.lease_token_hash
               AND NEW.claimed_at = OLD.claimed_at
               AND NEW.lease_expires_at = OLD.lease_expires_at
               AND NEW.updated_at >= OLD.lease_expires_at
           OR OLD.status = 'EXPIRED'
               AND NEW.status = 'CLAIMED'
               AND NEW.lease_token_hash IS NOT NULL
               AND NEW.claimed_at = NEW.updated_at
               AND NEW.lease_expires_at > NEW.claimed_at
               AND NEW.submitted_at IS NULL
       ) THEN
        RAISE EXCEPTION 'Golden blind assignment identity or lease transition is invalid'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

CREATE FUNCTION validate_push_quality_golden_ds_vote_v769()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    IF NOT EXISTS (
        SELECT 1
          FROM push_quality_golden_dataset_assignments assignment
         WHERE assignment.id = NEW.assignment_id
           AND assignment.unit_id = NEW.unit_id
           AND assignment.wave_id = NEW.wave_id
           AND assignment.golden_dataset_id = NEW.golden_dataset_id
           AND assignment.project_id = NEW.project_id
           AND assignment.evaluator_code = NEW.evaluator_code
           AND assignment.participant_user_id = NEW.reviewer_id
           AND assignment.assignment_role = NEW.reviewer_role
           AND assignment.status = 'SUBMITTED'
    ) THEN
        RAISE EXCEPTION
            'Golden dataset vote requires its exact submitted blind assignment'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

CREATE FUNCTION validate_push_quality_golden_ds_oracle_v769()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
DECLARE
    label_a VARCHAR(16);
    label_b VARCHAR(16);
    label_adjudicator VARCHAR(16);
    role_a VARCHAR(24);
    role_b VARCHAR(24);
    role_adjudicator VARCHAR(24);
BEGIN
    SELECT label, reviewer_role INTO label_a, role_a
      FROM push_quality_golden_dataset_votes
     WHERE id = NEW.reviewer_a_vote_id
       AND unit_id = NEW.unit_id
       AND golden_dataset_id = NEW.golden_dataset_id;
    SELECT label, reviewer_role INTO label_b, role_b
      FROM push_quality_golden_dataset_votes
     WHERE id = NEW.reviewer_b_vote_id
       AND unit_id = NEW.unit_id
       AND golden_dataset_id = NEW.golden_dataset_id;
    IF NEW.adjudicator_vote_id IS NOT NULL THEN
        SELECT label, reviewer_role INTO label_adjudicator, role_adjudicator
          FROM push_quality_golden_dataset_votes
         WHERE id = NEW.adjudicator_vote_id
           AND unit_id = NEW.unit_id
           AND golden_dataset_id = NEW.golden_dataset_id;
    END IF;

    IF role_a <> 'REVIEWER_A'
       OR role_b <> 'REVIEWER_B'
       OR (
           label_a = label_b
           AND (
               NEW.adjudicator_vote_id IS NOT NULL
               OR NEW.final_label <> label_a
           )
       ) OR (
           label_a <> label_b
           AND (
               role_adjudicator <> 'ADJUDICATOR'
               OR NEW.final_label <> label_adjudicator
           )
       ) THEN
        RAISE EXCEPTION
            'Golden dataset oracle requires two votes and exact adjudication'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

CREATE FUNCTION push_quality_golden_ds_oracle_manifest_v769(
    target_golden_dataset_id UUID
)
RETURNS JSONB
LANGUAGE sql
STABLE
AS $$
    SELECT COALESCE(
        jsonb_agg(
            jsonb_build_object(
                'unitId', oracle.unit_id,
                'sourceItemId', unit.source_item_id,
                'ordinal', unit.ordinal,
                'oracleHash', oracle.oracle_hash
            ) ORDER BY unit.ordinal, oracle.unit_id
        ),
        '[]'::JSONB
    )
      FROM push_quality_golden_dataset_oracles oracle
      JOIN push_quality_golden_dataset_annotation_units unit
        ON unit.id = oracle.unit_id
       AND unit.wave_id = oracle.wave_id
       AND unit.golden_dataset_id = oracle.golden_dataset_id
     WHERE oracle.golden_dataset_id = target_golden_dataset_id;
$$;

CREATE FUNCTION validate_push_quality_golden_ds_readiness_v769()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
DECLARE
    expected_sequence INTEGER;
    actual_labeled INTEGER;
    actual_positive INTEGER;
    actual_negative INTEGER;
    actual_minimum_slice INTEGER;
BEGIN
    SELECT COALESCE(max(value.assessment_sequence), 0) + 1
      INTO expected_sequence
      FROM push_quality_golden_dataset_readiness_assessments value
     WHERE value.golden_dataset_id = NEW.golden_dataset_id;
    SELECT count(*)::INTEGER,
           count(*) FILTER (WHERE oracle.final_label = 'PASS')::INTEGER,
           count(*) FILTER (WHERE oracle.final_label = 'FAIL')::INTEGER
      INTO actual_labeled, actual_positive, actual_negative
      FROM push_quality_golden_dataset_oracles oracle
     WHERE oracle.golden_dataset_id = NEW.golden_dataset_id;
    SELECT COALESCE(min(slice_count), 0)::INTEGER
      INTO actual_minimum_slice
      FROM (
          SELECT slice.value, count(*) AS slice_count
            FROM push_quality_golden_dataset_oracles oracle
            JOIN push_quality_golden_dataset_annotation_units unit
              ON unit.id = oracle.unit_id
             AND unit.golden_dataset_id = oracle.golden_dataset_id
      CROSS JOIN LATERAL jsonb_array_elements_text(unit.slice_codes) slice
           WHERE oracle.golden_dataset_id = NEW.golden_dataset_id
           GROUP BY slice.value
      ) counts;

    IF NEW.assessment_sequence <> expected_sequence
       OR NEW.labeled_count <> actual_labeled
       OR NEW.oracle_positive_count <> actual_positive
       OR NEW.oracle_negative_count <> actual_negative
       OR NEW.minimum_slice_count <> actual_minimum_slice
       OR NEW.assessment_snapshot ->> 'goldenDatasetId'
            <> NEW.golden_dataset_id::TEXT
       OR NEW.assessment_snapshot ->> 'evaluatorCode' <> NEW.evaluator_code
       OR NEW.assessment_snapshot ->> 'waveId' <> NEW.wave_id::TEXT
       OR NEW.assessment_snapshot ->> 'status' <> NEW.status
       OR NOT EXISTS (
           SELECT 1
             FROM push_quality_golden_datasets dataset
             JOIN push_quality_golden_dataset_waves wave
               ON wave.id = NEW.wave_id
              AND wave.golden_dataset_id = dataset.id
              AND wave.project_id = dataset.project_id
              AND wave.evaluator_code = dataset.evaluator_code
            WHERE dataset.id = NEW.golden_dataset_id
              AND dataset.project_id = NEW.project_id
              AND dataset.evaluator_code = NEW.evaluator_code
              AND dataset.status = 'LABELING'
              AND dataset.required_target = NEW.required_target
              AND wave.status IN ('READY', 'INSUFFICIENT_EVIDENCE')
       ) THEN
        RAISE EXCEPTION
            'Golden readiness assessment does not match its exact dataset evidence'
            USING ERRCODE = '23514';
    END IF;

    IF NEW.status = 'READY'
       AND (
           NEW.labeled_count < NEW.required_target
           OR NEW.oracle_positive_count < 60
           OR NEW.oracle_negative_count < 60
           OR NEW.minimum_slice_count < 20
           OR NEW.agreement_alpha_lower IS NULL
           OR NEW.agreement_alpha_lower < 0.800000
           OR NEW.agreement_ci_half_width IS NULL
           OR NEW.agreement_ci_half_width > 0.050000
           OR jsonb_array_length(NEW.reason_codes) <> 0
       ) THEN
        RAISE EXCEPTION 'READY Golden assessment does not meet quality policy'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

CREATE FUNCTION validate_push_quality_golden_ds_attestation_v769()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
DECLARE
    expected_sequence INTEGER;
BEGIN
    SELECT COALESCE(max(value.event_sequence), 0) + 1
      INTO expected_sequence
      FROM push_quality_golden_dataset_attestations value
     WHERE value.golden_dataset_id = NEW.golden_dataset_id;

    IF NEW.event_sequence <> expected_sequence
       OR NEW.evidence ->> 'goldenDatasetId'
            <> NEW.golden_dataset_id::TEXT
       OR NEW.evidence ->> 'evaluatorCode' <> NEW.evaluator_code
       OR NOT EXISTS (
           SELECT 1
             FROM push_quality_golden_datasets dataset
             JOIN push_quality_golden_dataset_participants curator
               ON curator.golden_dataset_id = dataset.id
              AND curator.project_id = dataset.project_id
              AND curator.evaluator_code = dataset.evaluator_code
              AND curator.participant_role = 'CURATOR'
              AND curator.participant_user_id = NEW.attested_by
              AND curator.revoked_at IS NULL
            WHERE dataset.id = NEW.golden_dataset_id
              AND dataset.project_id = NEW.project_id
              AND dataset.evaluator_code = NEW.evaluator_code
              AND dataset.status IN (
                  'CORPUS_IMPORTED', 'LABELING',
                  'INSUFFICIENT_EVIDENCE', 'READY_TO_PUBLISH'
              )
       ) THEN
        RAISE EXCEPTION
            'Golden attestation requires its exact curator and dataset snapshot'
            USING ERRCODE = '23514';
    END IF;

    IF NEW.target_status = 'CLEAN'
       AND NOT EXISTS (
           SELECT 1
             FROM push_quality_golden_datasets dataset
            WHERE dataset.id = NEW.golden_dataset_id
              AND dataset.project_id = NEW.project_id
              AND dataset.evaluator_code = NEW.evaluator_code
              AND dataset.source_manifest_hash IS NOT NULL
              AND NEW.evidence ->> 'sourceManifestHash'
                  = dataset.source_manifest_hash
              AND dataset.source_item_count >= dataset.required_target
              AND dataset.overlap_status = 'PASS'
              AND dataset.pending_overlap_count = 0
              AND dataset.exact_overlap_count = 0
              AND dataset.normalized_overlap_count = 0
              AND dataset.semantic_overlap_count = 0
              AND dataset.template_overlap_count = 0
              AND (SELECT count(*)
                     FROM push_quality_golden_dataset_source_items source
                    WHERE source.golden_dataset_id = dataset.id
                      AND source.project_id = dataset.project_id
                      AND source.eligibility_status = 'ELIGIBLE')
                  = dataset.source_item_count
       ) THEN
        RAISE EXCEPTION
            'CLEAN Golden attestation requires complete independent overlap evidence'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

CREATE FUNCTION validate_push_quality_golden_compatibility_v769()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    IF NOT EXISTS (
        SELECT 1
          FROM push_quality_golden_datasets dataset
          JOIN push_quality_golden_dataset_participants lead
            ON lead.golden_dataset_id = dataset.id
           AND lead.project_id = dataset.project_id
           AND lead.evaluator_code = dataset.evaluator_code
           AND lead.participant_role = 'QA_LEAD'
           AND lead.participant_user_id = NEW.decided_by
           AND lead.revoked_at IS NULL
         WHERE dataset.id = NEW.golden_dataset_id
           AND dataset.project_id = NEW.project_id
           AND dataset.evaluator_code = NEW.evaluator_code
           AND dataset.anchor_evaluator_version_id
               = NEW.anchor_evaluator_version_id
           AND dataset.status IN ('READY_TO_PUBLISH', 'PUBLISHED')
           AND NEW.compatibility_snapshot ->> 'goldenDatasetId'
               = dataset.id::TEXT
           AND NEW.compatibility_snapshot ->> 'evaluatorCode'
               = dataset.evaluator_code
           AND NEW.compatibility_snapshot ->> 'verdict' = NEW.verdict
    ) THEN
        RAISE EXCEPTION
            'Golden compatibility decision requires its exact QA lead and anchor'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

CREATE FUNCTION guard_push_quality_golden_dataset_update_v769()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    IF OLD.status IN ('PUBLISHED', 'CANCELLED', 'SUPERSEDED') THEN
        RAISE EXCEPTION 'Terminal Golden dataset is immutable'
            USING ERRCODE = '23514';
    END IF;
    IF NEW.id IS DISTINCT FROM OLD.id
       OR NEW.program_id IS DISTINCT FROM OLD.program_id
       OR NEW.evaluator_plan_id IS DISTINCT FROM OLD.evaluator_plan_id
       OR NEW.project_id IS DISTINCT FROM OLD.project_id
       OR NEW.evaluator_code IS DISTINCT FROM OLD.evaluator_code
       OR NEW.anchor_evaluator_version_id
            IS DISTINCT FROM OLD.anchor_evaluator_version_id
       OR NEW.anchor_evaluator_version_number
            IS DISTINCT FROM OLD.anchor_evaluator_version_number
       OR NEW.oracle_contract IS DISTINCT FROM OLD.oracle_contract
       OR NEW.oracle_contract_hash IS DISTINCT FROM OLD.oracle_contract_hash
       OR NEW.compatibility_policy IS DISTINCT FROM OLD.compatibility_policy
       OR NEW.compatibility_policy_hash
            IS DISTINCT FROM OLD.compatibility_policy_hash
       OR NEW.request_fingerprint IS DISTINCT FROM OLD.request_fingerprint
       OR NEW.idempotency_key_hash IS DISTINCT FROM OLD.idempotency_key_hash
       OR NEW.created_by IS DISTINCT FROM OLD.created_by
       OR NEW.created_at IS DISTINCT FROM OLD.created_at THEN
        RAISE EXCEPTION 'Golden dataset identity and contracts are immutable'
            USING ERRCODE = '23514';
    END IF;
    IF NEW.aggregate_revision <> OLD.aggregate_revision + 1 THEN
        RAISE EXCEPTION 'Golden dataset revision must advance exactly once'
            USING ERRCODE = '40001';
    END IF;
    IF NOT (
        NEW.status = OLD.status
        OR OLD.status = 'DRAFT'
            AND NEW.status IN ('REGISTRY_FROZEN', 'BLOCKED', 'CANCELLED')
        OR OLD.status = 'REGISTRY_FROZEN'
            AND NEW.status IN ('CORPUS_IMPORTED', 'BLOCKED', 'CANCELLED')
        OR OLD.status = 'CORPUS_IMPORTED'
            AND NEW.status IN ('CORPUS_FROZEN', 'BLOCKED', 'CANCELLED')
        OR OLD.status = 'CORPUS_FROZEN'
            AND NEW.status IN ('LABELING', 'BLOCKED', 'CANCELLED')
        OR OLD.status = 'LABELING'
            AND NEW.status IN (
                'INSUFFICIENT_EVIDENCE', 'READY_TO_PUBLISH',
                'BLOCKED', 'CANCELLED'
            )
        OR OLD.status = 'INSUFFICIENT_EVIDENCE'
            AND NEW.status IN ('CORPUS_IMPORTED', 'LABELING', 'BLOCKED',
                'CANCELLED')
        OR OLD.status = 'READY_TO_PUBLISH'
            AND NEW.status IN ('PUBLISHED', 'BLOCKED', 'CANCELLED')
        OR OLD.status = 'BLOCKED'
            AND NEW.status IN ('DRAFT', 'REGISTRY_FROZEN',
                'CORPUS_IMPORTED', 'CORPUS_FROZEN', 'LABELING',
                'CANCELLED')
    ) THEN
        RAISE EXCEPTION 'Invalid independent Golden dataset transition'
            USING ERRCODE = '23514';
    END IF;

    IF OLD.status = 'DRAFT' AND NEW.status = 'REGISTRY_FROZEN'
       AND (
           NEW.source_cutoff_at IS NULL
           OR NEW.registry_hash IS NULL
           OR (SELECT count(*)
                 FROM push_quality_golden_dataset_participants participant
                WHERE participant.golden_dataset_id = NEW.id
                  AND participant.project_id = NEW.project_id
                  AND participant.revoked_at IS NULL) <> 5
           OR (SELECT count(DISTINCT participant_role)
                 FROM push_quality_golden_dataset_participants participant
                WHERE participant.golden_dataset_id = NEW.id
                  AND participant.project_id = NEW.project_id
                  AND participant.revoked_at IS NULL) <> 5
           OR (SELECT count(DISTINCT participant_user_id)
                 FROM push_quality_golden_dataset_participants participant
                WHERE participant.golden_dataset_id = NEW.id
                  AND participant.project_id = NEW.project_id
                  AND participant.revoked_at IS NULL) <> 5
       ) THEN
        RAISE EXCEPTION
            'Golden dataset registry requires five distinct active roles'
            USING ERRCODE = '23514';
    END IF;

    IF NEW.status = 'CORPUS_FROZEN'
       AND (
           OLD.status <> 'CORPUS_IMPORTED'
           OR NEW.source_item_count < NEW.required_target
           OR NEW.source_manifest_hash IS NULL
           OR NEW.overlap_status <> 'PASS'
           OR NEW.pending_overlap_count <> 0
           OR NEW.exact_overlap_count <> 0
           OR NEW.normalized_overlap_count <> 0
           OR NEW.semantic_overlap_count <> 0
           OR NEW.template_overlap_count <> 0
           OR NEW.contamination_status <> 'CLEAN'
           OR NEW.latest_attestation_id IS NULL
           OR (SELECT count(*)
                 FROM push_quality_golden_dataset_source_items source
                WHERE source.golden_dataset_id = NEW.id
                  AND source.project_id = NEW.project_id
                  AND source.eligibility_status = 'ELIGIBLE')
              <> NEW.source_item_count
       ) THEN
        RAISE EXCEPTION
            'Golden dataset corpus is not independently clean and complete'
            USING ERRCODE = '23514';
    END IF;

    IF NEW.status = 'READY_TO_PUBLISH'
       AND (
           NEW.readiness_hash IS NULL
           OR NEW.labeled_count < NEW.required_target
           OR NEW.oracle_positive_count < 60
           OR NEW.oracle_negative_count < 60
           OR NEW.minimum_slice_count < 20
           OR NEW.agreement_alpha_lower IS NULL
           OR NEW.agreement_alpha_lower < 0.800000
           OR NEW.agreement_ci_half_width IS NULL
           OR NEW.agreement_ci_half_width > 0.050000
           OR NOT EXISTS (
               SELECT 1
                 FROM push_quality_golden_dataset_readiness_assessments value
                WHERE value.golden_dataset_id = NEW.id
                  AND value.project_id = NEW.project_id
                  AND value.evaluator_code = NEW.evaluator_code
                  AND value.status = 'READY'
                  AND value.assessment_hash = NEW.readiness_hash
           )
       ) THEN
        RAISE EXCEPTION
            'Golden dataset release requires its own READY evidence'
            USING ERRCODE = '23514';
    END IF;

    IF NEW.status = 'PUBLISHED'
       AND NOT EXISTS (
           SELECT 1
             FROM push_quality_golden_dataset_release_candidates candidate
             JOIN push_quality_golden_dataset_release_decisions decision
               ON decision.candidate_id = candidate.id
              AND decision.golden_dataset_id = candidate.golden_dataset_id
              AND decision.project_id = candidate.project_id
              AND decision.evaluator_code = candidate.evaluator_code
            WHERE candidate.golden_dataset_id = NEW.id
              AND candidate.project_id = NEW.project_id
              AND candidate.evaluator_code = NEW.evaluator_code
              AND candidate.dataset_id = NEW.published_dataset_id
              AND candidate.revision_id = NEW.published_revision_id
              AND candidate.release_hash = NEW.published_release_hash
              AND decision.verdict = 'APPROVED'
              AND decision.release_hash = candidate.release_hash
       ) THEN
        RAISE EXCEPTION
            'Golden dataset publication requires its own exact QA approval'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

CREATE FUNCTION validate_push_quality_golden_ds_release_v769()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
DECLARE
    expected_oracle_manifest_hash CHAR(64);
BEGIN
    expected_oracle_manifest_hash := encode(digest(convert_to(
        push_quality_golden_ds_oracle_manifest_v769(
            NEW.golden_dataset_id
        )::TEXT,
        'UTF8'
    ), 'sha256'), 'hex');
    IF NOT EXISTS (
        SELECT 1
          FROM push_quality_golden_datasets golden
          JOIN push_quality_golden_dataset_participants curator
            ON curator.golden_dataset_id = golden.id
           AND curator.project_id = golden.project_id
           AND curator.evaluator_code = golden.evaluator_code
           AND curator.participant_role = 'CURATOR'
           AND curator.participant_user_id = NEW.created_by_user_id
           AND curator.revoked_at IS NULL
          JOIN push_quality_datasets dataset
            ON dataset.id = NEW.dataset_id
           AND dataset.project_id = NEW.project_id
           AND dataset.purpose = 'HELD_OUT'
          JOIN push_quality_dataset_revisions revision
            ON revision.id = NEW.revision_id
           AND revision.project_id = NEW.project_id
           AND revision.dataset_id = dataset.id
           AND revision.purpose = 'HELD_OUT'
         WHERE golden.id = NEW.golden_dataset_id
           AND golden.project_id = NEW.project_id
           AND golden.evaluator_code = NEW.evaluator_code
           AND golden.anchor_evaluator_version_id
               = NEW.anchor_evaluator_version_id
           AND golden.status = 'READY_TO_PUBLISH'
           AND golden.contamination_status = 'CLEAN'
           AND golden.readiness_hash IS NOT NULL
           AND golden.labeled_count = NEW.item_count
           AND NEW.oracle_manifest_hash = expected_oracle_manifest_hash
           AND revision.item_count = NEW.item_count
           AND revision.content_sha256 = NEW.revision_content_hash
           AND NEW.created_by IN (
               NEW.created_by_user_id::TEXT,
               (SELECT username FROM iam_users
                 WHERE id = NEW.created_by_user_id)
           )
    ) OR (
        SELECT count(*)
          FROM push_quality_dataset_revision_items item
         WHERE item.revision_id = NEW.revision_id
           AND item.project_id = NEW.project_id
           AND item.dataset_id = NEW.dataset_id
    ) <> NEW.item_count OR EXISTS (
        SELECT 1
          FROM push_quality_dataset_revision_items item
     LEFT JOIN push_quality_golden_dataset_annotation_units unit
            ON unit.source_item_id = item.item_id
           AND unit.golden_dataset_id = NEW.golden_dataset_id
           AND unit.project_id = NEW.project_id
           AND unit.evaluator_code = NEW.evaluator_code
     LEFT JOIN push_quality_golden_dataset_oracles oracle
            ON oracle.unit_id = unit.id
           AND oracle.wave_id = unit.wave_id
           AND oracle.golden_dataset_id = unit.golden_dataset_id
         WHERE item.revision_id = NEW.revision_id
           AND item.project_id = NEW.project_id
           AND item.dataset_id = NEW.dataset_id
           AND (
               unit.id IS NULL
               OR oracle.id IS NULL
               OR unit.assignment_state <> 'ADJUDICATED'
               OR item.label_status <> 'ADJUDICATED'
               OR jsonb_typeof(item.oracle_snapshot) <> 'object'
               OR NOT item.oracle_snapshot ? NEW.evaluator_code
               OR (SELECT count(*)
                     FROM jsonb_object_keys(item.oracle_snapshot)) <> 1
               OR item.oracle_snapshot -> NEW.evaluator_code
                    IS DISTINCT FROM oracle.oracle_snapshot
           )
    ) THEN
        RAISE EXCEPTION
            'Golden release must contain one oracle for its exact evaluator only'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

CREATE FUNCTION validate_push_quality_golden_ds_decision_v769()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    IF NOT EXISTS (
        SELECT 1
          FROM push_quality_golden_dataset_release_candidates candidate
          JOIN push_quality_golden_dataset_participants lead
            ON lead.golden_dataset_id = candidate.golden_dataset_id
           AND lead.project_id = candidate.project_id
           AND lead.evaluator_code = candidate.evaluator_code
           AND lead.participant_role = 'QA_LEAD'
           AND lead.participant_user_id = NEW.qa_lead_user_id
           AND lead.revoked_at IS NULL
         WHERE candidate.id = NEW.candidate_id
           AND candidate.golden_dataset_id = NEW.golden_dataset_id
           AND candidate.project_id = NEW.project_id
           AND candidate.evaluator_code = NEW.evaluator_code
           AND candidate.system_recommendation = NEW.system_recommendation
           AND candidate.release_hash = NEW.release_hash
    ) THEN
        RAISE EXCEPTION
            'Golden dataset decision requires its exact QA lead and release hash'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

CREATE FUNCTION reject_common_golden_for_per_evaluator_v769()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
DECLARE
    target_program UUID;
    target_project UUID;
BEGIN
    target_program := NEW.program_id;
    target_project := NEW.project_id;
    IF EXISTS (
        SELECT 1
          FROM push_quality_golden_programs program
         WHERE program.id = target_program
           AND program.project_id = target_project
           AND (
               program.workflow_model = 'PER_EVALUATOR_V1'
               OR program.legacy_writes_locked_at IS NOT NULL
           )
    ) THEN
        RAISE EXCEPTION
            'Shared Golden corpus and release paths are disabled for this program'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

CREATE FUNCTION reject_locked_legacy_golden_program_v769()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    IF OLD.workflow_model = 'LEGACY_COMMON'
       AND OLD.legacy_writes_locked_at IS NOT NULL THEN
        RAISE EXCEPTION
            'Historical LEGACY_COMMON Golden programs are immutable'
            USING ERRCODE = '23514';
    END IF;
    IF TG_OP = 'DELETE' THEN
        RETURN OLD;
    END IF;
    RETURN NEW;
END;
$$;

CREATE FUNCTION validate_push_quality_golden_manifest_v769()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
DECLARE
    expected_entry_count INTEGER;
BEGIN
    SELECT count(*)::INTEGER
      INTO expected_entry_count
      FROM push_quality_golden_evaluator_plans plan
     WHERE plan.program_id = NEW.program_id
       AND plan.project_id = NEW.project_id;

    IF expected_entry_count < 1
       OR NEW.entry_count <> expected_entry_count OR (
        SELECT count(*)
          FROM push_quality_golden_manifest_entries entry
         WHERE entry.manifest_id = NEW.id
           AND entry.project_id = NEW.project_id
           AND entry.program_id = NEW.program_id
    ) <> expected_entry_count OR (
        SELECT count(*)
          FROM push_quality_golden_datasets dataset
         WHERE dataset.program_id = NEW.program_id
           AND dataset.project_id = NEW.project_id
           AND dataset.status = 'PUBLISHED'
    ) <> expected_entry_count OR EXISTS (
        SELECT 1
          FROM push_quality_golden_manifest_entries entry
     LEFT JOIN push_quality_golden_datasets dataset
            ON dataset.id = entry.golden_dataset_id
           AND dataset.project_id = entry.project_id
           AND dataset.evaluator_code = entry.evaluator_code
           AND dataset.program_id = entry.program_id
           AND dataset.status = 'PUBLISHED'
           AND dataset.anchor_evaluator_version_id
               = entry.anchor_evaluator_version_id
           AND dataset.published_dataset_id = entry.dataset_id
           AND dataset.published_revision_id = entry.revision_id
           AND dataset.source_manifest_hash = entry.source_manifest_hash
           AND dataset.readiness_hash = entry.readiness_hash
           AND dataset.published_release_hash = entry.release_hash
         WHERE entry.manifest_id = NEW.id
           AND (
               dataset.id IS NULL
               OR NOT EXISTS (
                   SELECT 1
                     FROM push_quality_golden_dataset_release_candidates candidate
                    WHERE candidate.golden_dataset_id = dataset.id
                      AND candidate.project_id = dataset.project_id
                      AND candidate.evaluator_code = dataset.evaluator_code
                      AND candidate.dataset_id = entry.dataset_id
                      AND candidate.revision_id = entry.revision_id
                      AND candidate.oracle_manifest_hash
                          = entry.oracle_manifest_hash
                      AND candidate.release_hash = entry.release_hash
               )
               OR NOT EXISTS (
                   SELECT 1
                     FROM push_quality_golden_dataset_attestations attestation
                    WHERE attestation.id = dataset.latest_attestation_id
                      AND attestation.golden_dataset_id = dataset.id
                      AND attestation.project_id = dataset.project_id
                      AND attestation.evaluator_code = dataset.evaluator_code
                      AND attestation.target_status = 'CLEAN'
                      AND attestation.evidence_hash = entry.attestation_hash
               )
           )
    ) THEN
        RAISE EXCEPTION
            'Golden summary manifest requires every exact program dataset'
            USING ERRCODE = '23514';
    END IF;
    RETURN NULL;
END;
$$;

CREATE FUNCTION reject_push_quality_golden_ds_mutation_v769()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    RAISE EXCEPTION 'Independent Golden evidence is append-only'
        USING ERRCODE = '23514';
END;
$$;

-- Reconcile the generic dataset guards in this migration as well.  Some
-- long-lived installations legitimately have the early V761 registry/corpus
-- shape without its later common-release tables and triggers.  The legacy
-- lookup is therefore conditional, while the per-evaluator lookup is always
-- mandatory.
CREATE OR REPLACE FUNCTION guard_push_quality_golden_release_dataset_v761()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
DECLARE
    value JSONB;
    protected BOOLEAN := FALSE;
    protected_id UUID;
    protected_column TEXT;
BEGIN
    value := CASE
        WHEN TG_OP = 'DELETE' THEN to_jsonb(OLD)
        ELSE to_jsonb(NEW)
    END;
    IF TG_TABLE_NAME = 'push_quality_datasets' THEN
        protected_id := (value ->> 'id')::UUID;
        protected_column := 'dataset_id';
    ELSIF TG_TABLE_NAME IN (
        'push_quality_dataset_items', 'push_quality_dataset_revisions'
    ) THEN
        protected_id := (value ->> 'dataset_id')::UUID;
        protected_column := 'dataset_id';
    ELSE
        protected_id := (value ->> 'revision_id')::UUID;
        protected_column := 'revision_id';
    END IF;

    IF to_regclass(
        'public.push_quality_golden_release_candidates'
    ) IS NOT NULL THEN
        EXECUTE format(
            'SELECT EXISTS (SELECT 1 FROM public.'
            || 'push_quality_golden_release_candidates candidate '
            || 'WHERE candidate.%I = $1)',
            protected_column
        ) INTO protected USING protected_id;
    END IF;

    IF NOT protected AND protected_column = 'dataset_id' THEN
        SELECT EXISTS (
            SELECT 1
              FROM push_quality_golden_dataset_release_candidates candidate
             WHERE candidate.dataset_id = protected_id
        ) INTO protected;
    ELSIF NOT protected THEN
        SELECT EXISTS (
            SELECT 1
              FROM push_quality_golden_dataset_release_candidates candidate
             WHERE candidate.revision_id = protected_id
        ) INTO protected;
    END IF;
    IF protected THEN
        RAISE EXCEPTION
            'Golden release dataset is immutable after materialization'
            USING ERRCODE = '23514';
    END IF;
    RETURN CASE WHEN TG_OP = 'DELETE' THEN OLD ELSE NEW END;
END;
$$;

DROP TRIGGER IF EXISTS trg_push_quality_golden_release_dataset_v761
    ON push_quality_datasets;
CREATE TRIGGER trg_push_quality_golden_release_dataset_v761
    BEFORE UPDATE OR DELETE ON push_quality_datasets
    FOR EACH ROW EXECUTE FUNCTION
        guard_push_quality_golden_release_dataset_v761();
DROP TRIGGER IF EXISTS trg_push_quality_golden_release_dataset_item_v761
    ON push_quality_dataset_items;
CREATE TRIGGER trg_push_quality_golden_release_dataset_item_v761
    BEFORE INSERT OR UPDATE OR DELETE ON push_quality_dataset_items
    FOR EACH ROW EXECUTE FUNCTION
        guard_push_quality_golden_release_dataset_v761();
DROP TRIGGER IF EXISTS trg_push_quality_golden_release_revision_v761
    ON push_quality_dataset_revisions;
CREATE TRIGGER trg_push_quality_golden_release_revision_v761
    BEFORE INSERT ON push_quality_dataset_revisions
    FOR EACH ROW EXECUTE FUNCTION
        guard_push_quality_golden_release_dataset_v761();
DROP TRIGGER IF EXISTS trg_push_quality_golden_release_revision_item_v761
    ON push_quality_dataset_revision_items;
CREATE TRIGGER trg_push_quality_golden_release_revision_item_v761
    BEFORE INSERT ON push_quality_dataset_revision_items
    FOR EACH ROW EXECUTE FUNCTION
        guard_push_quality_golden_release_dataset_v761();

CREATE TRIGGER trg_push_quality_golden_dataset_insert_v769
    BEFORE INSERT ON push_quality_golden_datasets
    FOR EACH ROW EXECUTE FUNCTION
        validate_push_quality_golden_dataset_insert_v769();
CREATE TRIGGER trg_push_quality_golden_dataset_update_v769
    BEFORE UPDATE ON push_quality_golden_datasets
    FOR EACH ROW EXECUTE FUNCTION
        guard_push_quality_golden_dataset_update_v769();
CREATE TRIGGER trg_push_quality_golden_ds_part_insert_v769
    BEFORE INSERT ON push_quality_golden_dataset_participants
    FOR EACH ROW EXECUTE FUNCTION
        validate_push_quality_golden_ds_participant_v769();
CREATE TRIGGER trg_push_quality_golden_ds_part_update_v769
    BEFORE UPDATE OR DELETE ON push_quality_golden_dataset_participants
    FOR EACH ROW EXECUTE FUNCTION
        guard_push_quality_golden_ds_participant_v769();
CREATE TRIGGER trg_push_quality_golden_ds_import_insert_v769
    BEFORE INSERT ON push_quality_golden_dataset_imports
    FOR EACH ROW EXECUTE FUNCTION
        validate_push_quality_golden_ds_import_v769();
CREATE TRIGGER trg_push_quality_golden_ds_import_immutable_v769
    BEFORE UPDATE OR DELETE ON push_quality_golden_dataset_imports
    FOR EACH ROW EXECUTE FUNCTION
        reject_push_quality_golden_ds_mutation_v769();
CREATE TRIGGER trg_push_quality_golden_ds_source_insert_v769
    BEFORE INSERT ON push_quality_golden_dataset_source_items
    FOR EACH ROW EXECUTE FUNCTION
        validate_push_quality_golden_ds_source_v769();
CREATE TRIGGER trg_push_quality_golden_ds_source_update_v769
    BEFORE UPDATE ON push_quality_golden_dataset_source_items
    FOR EACH ROW EXECUTE FUNCTION
        guard_push_quality_golden_ds_source_v769();
CREATE TRIGGER trg_push_quality_golden_ds_source_delete_v769
    BEFORE DELETE ON push_quality_golden_dataset_source_items
    FOR EACH ROW EXECUTE FUNCTION
        reject_push_quality_golden_ds_mutation_v769();
CREATE TRIGGER trg_push_quality_golden_ds_overlap_insert_v769
    BEFORE INSERT ON push_quality_golden_dataset_overlap_candidates
    FOR EACH ROW EXECUTE FUNCTION
        validate_push_quality_golden_ds_overlap_v769();
CREATE TRIGGER trg_push_quality_golden_ds_overlap_update_v769
    BEFORE UPDATE OR DELETE ON push_quality_golden_dataset_overlap_candidates
    FOR EACH ROW EXECUTE FUNCTION
        guard_push_quality_golden_ds_overlap_v769();
CREATE TRIGGER trg_push_quality_golden_ds_review_insert_v769
    BEFORE INSERT ON push_quality_golden_dataset_overlap_reviews
    FOR EACH ROW EXECUTE FUNCTION
        validate_push_quality_golden_ds_review_v769();
CREATE TRIGGER trg_push_quality_golden_ds_review_immutable_v769
    BEFORE UPDATE OR DELETE ON push_quality_golden_dataset_overlap_reviews
    FOR EACH ROW EXECUTE FUNCTION
        reject_push_quality_golden_ds_mutation_v769();
CREATE TRIGGER trg_push_quality_golden_ds_wave_insert_v769
    BEFORE INSERT ON push_quality_golden_dataset_waves
    FOR EACH ROW EXECUTE FUNCTION
        validate_push_quality_golden_ds_wave_v769();
CREATE TRIGGER trg_push_quality_golden_ds_wave_update_v769
    BEFORE UPDATE OR DELETE ON push_quality_golden_dataset_waves
    FOR EACH ROW EXECUTE FUNCTION
        guard_push_quality_golden_ds_wave_v769();
CREATE TRIGGER trg_push_quality_golden_ds_unit_insert_v769
    BEFORE INSERT ON push_quality_golden_dataset_annotation_units
    FOR EACH ROW EXECUTE FUNCTION
        validate_push_quality_golden_ds_unit_v769();
CREATE TRIGGER trg_push_quality_golden_ds_unit_update_v769
    BEFORE UPDATE OR DELETE ON push_quality_golden_dataset_annotation_units
    FOR EACH ROW EXECUTE FUNCTION
        guard_push_quality_golden_ds_unit_v769();
CREATE TRIGGER trg_push_quality_golden_ds_assignment_insert_v769
    BEFORE INSERT ON push_quality_golden_dataset_assignments
    FOR EACH ROW EXECUTE FUNCTION
        validate_push_quality_golden_ds_assignment_v769();
CREATE TRIGGER trg_push_quality_golden_ds_assignment_update_v769
    BEFORE UPDATE OR DELETE ON push_quality_golden_dataset_assignments
    FOR EACH ROW EXECUTE FUNCTION
        guard_push_quality_golden_ds_assignment_v769();
CREATE TRIGGER trg_push_quality_golden_ds_vote_insert_v769
    BEFORE INSERT ON push_quality_golden_dataset_votes
    FOR EACH ROW EXECUTE FUNCTION
        validate_push_quality_golden_ds_vote_v769();
CREATE TRIGGER trg_push_quality_golden_ds_vote_immutable_v769
    BEFORE UPDATE OR DELETE ON push_quality_golden_dataset_votes
    FOR EACH ROW EXECUTE FUNCTION
        reject_push_quality_golden_ds_mutation_v769();
CREATE TRIGGER trg_push_quality_golden_ds_oracle_insert_v769
    BEFORE INSERT ON push_quality_golden_dataset_oracles
    FOR EACH ROW EXECUTE FUNCTION
        validate_push_quality_golden_ds_oracle_v769();
CREATE TRIGGER trg_push_quality_golden_ds_oracle_immutable_v769
    BEFORE UPDATE OR DELETE ON push_quality_golden_dataset_oracles
    FOR EACH ROW EXECUTE FUNCTION
        reject_push_quality_golden_ds_mutation_v769();
CREATE TRIGGER trg_push_quality_golden_ds_ready_immutable_v769
    BEFORE UPDATE OR DELETE
    ON push_quality_golden_dataset_readiness_assessments
    FOR EACH ROW EXECUTE FUNCTION
        reject_push_quality_golden_ds_mutation_v769();
CREATE TRIGGER trg_push_quality_golden_ds_ready_insert_v769
    BEFORE INSERT ON push_quality_golden_dataset_readiness_assessments
    FOR EACH ROW EXECUTE FUNCTION
        validate_push_quality_golden_ds_readiness_v769();
CREATE TRIGGER trg_push_quality_golden_ds_attest_immutable_v769
    BEFORE UPDATE OR DELETE ON push_quality_golden_dataset_attestations
    FOR EACH ROW EXECUTE FUNCTION
        reject_push_quality_golden_ds_mutation_v769();
CREATE TRIGGER trg_push_quality_golden_ds_attest_insert_v769
    BEFORE INSERT ON push_quality_golden_dataset_attestations
    FOR EACH ROW EXECUTE FUNCTION
        validate_push_quality_golden_ds_attestation_v769();
CREATE TRIGGER trg_push_quality_golden_compat_immutable_v769
    BEFORE UPDATE OR DELETE
    ON push_quality_golden_oracle_compatibility_decisions
    FOR EACH ROW EXECUTE FUNCTION
        reject_push_quality_golden_ds_mutation_v769();
CREATE TRIGGER trg_push_quality_golden_compat_insert_v769
    BEFORE INSERT ON push_quality_golden_oracle_compatibility_decisions
    FOR EACH ROW EXECUTE FUNCTION
        validate_push_quality_golden_compatibility_v769();
CREATE TRIGGER trg_push_quality_golden_ds_release_insert_v769
    BEFORE INSERT ON push_quality_golden_dataset_release_candidates
    FOR EACH ROW EXECUTE FUNCTION
        validate_push_quality_golden_ds_release_v769();
CREATE TRIGGER trg_push_quality_golden_ds_release_immutable_v769
    BEFORE UPDATE OR DELETE
    ON push_quality_golden_dataset_release_candidates
    FOR EACH ROW EXECUTE FUNCTION
        reject_push_quality_golden_ds_mutation_v769();
CREATE TRIGGER trg_push_quality_golden_ds_decision_insert_v769
    BEFORE INSERT ON push_quality_golden_dataset_release_decisions
    FOR EACH ROW EXECUTE FUNCTION
        validate_push_quality_golden_ds_decision_v769();
CREATE TRIGGER trg_push_quality_golden_ds_decision_immutable_v769
    BEFORE UPDATE OR DELETE
    ON push_quality_golden_dataset_release_decisions
    FOR EACH ROW EXECUTE FUNCTION
        reject_push_quality_golden_ds_mutation_v769();
CREATE TRIGGER trg_push_quality_golden_ds_event_immutable_v769
    BEFORE UPDATE OR DELETE ON push_quality_golden_dataset_events
    FOR EACH ROW EXECUTE FUNCTION
        reject_push_quality_golden_ds_mutation_v769();
CREATE TRIGGER trg_push_quality_golden_manifest_immutable_v769
    BEFORE UPDATE OR DELETE ON push_quality_golden_manifests
    FOR EACH ROW EXECUTE FUNCTION
        reject_push_quality_golden_ds_mutation_v769();
CREATE TRIGGER trg_push_quality_golden_manifest_entry_immutable_v769
    BEFORE UPDATE OR DELETE ON push_quality_golden_manifest_entries
    FOR EACH ROW EXECUTE FUNCTION
        reject_push_quality_golden_ds_mutation_v769();
CREATE CONSTRAINT TRIGGER trg_push_quality_golden_manifest_complete_v769
    AFTER INSERT ON push_quality_golden_manifests
    DEFERRABLE INITIALLY DEFERRED
    FOR EACH ROW EXECUTE FUNCTION
        validate_push_quality_golden_manifest_v769();

CREATE TRIGGER trg_push_quality_golden_legacy_import_v769
    BEFORE INSERT ON push_quality_golden_corpus_imports
    FOR EACH ROW EXECUTE FUNCTION
        reject_common_golden_for_per_evaluator_v769();
DO $legacy_release_trigger_v769$
BEGIN
    IF to_regclass(
        'public.push_quality_golden_release_candidates'
    ) IS NOT NULL THEN
        EXECUTE $trigger$
            CREATE TRIGGER trg_push_quality_golden_legacy_release_v769
                BEFORE INSERT ON push_quality_golden_release_candidates
                FOR EACH ROW EXECUTE FUNCTION
                    reject_common_golden_for_per_evaluator_v769()
        $trigger$;
    END IF;
END;
$legacy_release_trigger_v769$;
CREATE TRIGGER trg_push_quality_golden_legacy_program_lock_v769
    BEFORE UPDATE OR DELETE ON push_quality_golden_programs
    FOR EACH ROW EXECUTE FUNCTION
        reject_locked_legacy_golden_program_v769();

CREATE VIEW push_quality_golden_dataset_progress_v1 AS
SELECT dataset.project_id,
       dataset.program_id,
       count(*)::INTEGER AS total,
       count(*) FILTER (WHERE dataset.status = 'PUBLISHED')::INTEGER
           AS published,
       count(*) FILTER (WHERE dataset.status = 'READY_TO_PUBLISH')::INTEGER
           AS ready,
       count(*) FILTER (WHERE dataset.status IN (
           'BLOCKED', 'INSUFFICIENT_EVIDENCE'
       ))::INTEGER AS blocked,
       count(*) FILTER (WHERE dataset.status NOT IN (
           'PUBLISHED', 'READY_TO_PUBLISH',
           'BLOCKED', 'INSUFFICIENT_EVIDENCE'
       ))::INTEGER AS in_progress,
       bool_and(dataset.status = 'PUBLISHED') AS all_published
  FROM push_quality_golden_datasets dataset
 GROUP BY dataset.project_id, dataset.program_id;

REVOKE ALL ON TABLE
    push_quality_golden_datasets,
    push_quality_golden_dataset_participants,
    push_quality_golden_dataset_imports,
    push_quality_golden_dataset_source_items,
    push_quality_golden_dataset_overlap_candidates,
    push_quality_golden_dataset_overlap_reviews,
    push_quality_golden_dataset_waves,
    push_quality_golden_dataset_annotation_units,
    push_quality_golden_dataset_assignments,
    push_quality_golden_dataset_votes,
    push_quality_golden_dataset_oracles,
    push_quality_golden_dataset_readiness_assessments,
    push_quality_golden_dataset_attestations,
    push_quality_golden_oracle_compatibility_decisions,
    push_quality_golden_dataset_release_candidates,
    push_quality_golden_dataset_release_decisions,
    push_quality_golden_dataset_events,
    push_quality_golden_manifests,
    push_quality_golden_manifest_entries,
    push_quality_golden_dataset_progress_v1
FROM PUBLIC;

REVOKE ALL ON FUNCTION
    validate_push_quality_golden_dataset_insert_v769(),
    validate_push_quality_golden_ds_participant_v769(),
    guard_push_quality_golden_ds_participant_v769(),
    validate_push_quality_golden_ds_import_v769(),
    validate_push_quality_golden_ds_source_v769(),
    guard_push_quality_golden_ds_source_v769(),
    validate_push_quality_golden_ds_overlap_v769(),
    validate_push_quality_golden_ds_review_v769(),
    guard_push_quality_golden_ds_overlap_v769(),
    validate_push_quality_golden_ds_wave_v769(),
    guard_push_quality_golden_ds_wave_v769(),
    validate_push_quality_golden_ds_unit_v769(),
    guard_push_quality_golden_ds_unit_v769(),
    validate_push_quality_golden_ds_assignment_v769(),
    guard_push_quality_golden_ds_assignment_v769(),
    validate_push_quality_golden_ds_vote_v769(),
    validate_push_quality_golden_ds_oracle_v769(),
    push_quality_golden_ds_oracle_manifest_v769(UUID),
    validate_push_quality_golden_ds_readiness_v769(),
    validate_push_quality_golden_ds_attestation_v769(),
    validate_push_quality_golden_compatibility_v769(),
    guard_push_quality_golden_dataset_update_v769(),
    validate_push_quality_golden_ds_release_v769(),
    validate_push_quality_golden_ds_decision_v769(),
    reject_common_golden_for_per_evaluator_v769(),
    reject_locked_legacy_golden_program_v769(),
    validate_push_quality_golden_manifest_v769(),
    reject_push_quality_golden_ds_mutation_v769()
FROM PUBLIC;

DO $golden_per_evaluator_v769_runtime_acl$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_runtime') THEN
        -- A supported modular install can carry ALTER DEFAULT PRIVILEGES from
        -- its pre-V467 baseline while a V1-to-head install cannot.  Reset the
        -- complete head ACL before applying the minimum runtime allowlist so
        -- both installation paths are identical and append-only evidence never
        -- inherits UPDATE or DELETE accidentally.
        REVOKE ALL PRIVILEGES ON TABLE
            push_quality_golden_datasets,
            push_quality_golden_dataset_participants,
            push_quality_golden_dataset_source_items,
            push_quality_golden_dataset_overlap_candidates,
            push_quality_golden_dataset_waves,
            push_quality_golden_dataset_annotation_units,
            push_quality_golden_dataset_assignments,
            push_quality_golden_dataset_votes,
            push_quality_golden_dataset_oracles,
            push_quality_golden_dataset_readiness_assessments,
            push_quality_golden_dataset_attestations,
            push_quality_golden_oracle_compatibility_decisions,
            push_quality_golden_dataset_release_candidates,
            push_quality_golden_dataset_release_decisions,
            push_quality_golden_dataset_events,
            push_quality_golden_manifests,
            push_quality_golden_manifest_entries,
            push_quality_golden_dataset_progress_v1,
            push_quality_golden_dataset_imports,
            push_quality_golden_dataset_overlap_reviews
        FROM qa_runtime;
        GRANT SELECT ON TABLE
            push_quality_golden_datasets,
            push_quality_golden_dataset_participants,
            push_quality_golden_dataset_source_items,
            push_quality_golden_dataset_overlap_candidates,
            push_quality_golden_dataset_waves,
            push_quality_golden_dataset_annotation_units,
            push_quality_golden_dataset_assignments,
            push_quality_golden_dataset_votes,
            push_quality_golden_dataset_oracles,
            push_quality_golden_dataset_readiness_assessments,
            push_quality_golden_dataset_attestations,
            push_quality_golden_oracle_compatibility_decisions,
            push_quality_golden_dataset_release_candidates,
            push_quality_golden_dataset_release_decisions,
            push_quality_golden_dataset_events,
            push_quality_golden_manifests,
            push_quality_golden_manifest_entries,
            push_quality_golden_dataset_progress_v1
        TO qa_runtime;
        GRANT SELECT, INSERT ON TABLE
            push_quality_golden_dataset_imports,
            push_quality_golden_dataset_overlap_reviews,
            push_quality_golden_dataset_votes,
            push_quality_golden_dataset_oracles,
            push_quality_golden_dataset_readiness_assessments,
            push_quality_golden_dataset_attestations,
            push_quality_golden_oracle_compatibility_decisions,
            push_quality_golden_dataset_release_candidates,
            push_quality_golden_dataset_release_decisions,
            push_quality_golden_dataset_events,
            push_quality_golden_manifests,
            push_quality_golden_manifest_entries
        TO qa_runtime;
        GRANT SELECT, INSERT, UPDATE ON TABLE
            push_quality_golden_datasets,
            push_quality_golden_dataset_participants,
            push_quality_golden_dataset_source_items,
            push_quality_golden_dataset_overlap_candidates,
            push_quality_golden_dataset_waves,
            push_quality_golden_dataset_annotation_units,
            push_quality_golden_dataset_assignments
        TO qa_runtime;

        -- Re-grant these pre-existing mutable semantic relations at head after
        -- every column has been added.  This preserves their effective access
        -- while eliminating fresh-versus-modular column ACL drift.
        REVOKE ALL PRIVILEGES ON TABLE
            push_semantic_llm_exchanges,
            push_semantic_stage_attempts
        FROM qa_runtime;
        GRANT SELECT, INSERT ON TABLE
            push_semantic_llm_exchanges
        TO qa_runtime;
        GRANT SELECT, INSERT, UPDATE ON TABLE
            push_semantic_stage_attempts
        TO qa_runtime;
    END IF;
END;
$golden_per_evaluator_v769_runtime_acl$;

COMMENT ON TABLE push_quality_golden_datasets IS
    'Independent Golden lifecycle for exactly one evaluator code and immutable anchor evaluator version.';
COMMENT ON TABLE push_quality_golden_dataset_source_items IS
    'Oracle-free inputs with project-wide exact, normalized, semantic and template-family exclusion keys.';
COMMENT ON TABLE push_quality_golden_dataset_oracles IS
    'One evaluator-specific adjudicated oracle per source unit; never exposed by public read APIs.';
COMMENT ON TABLE push_quality_golden_manifests IS
    'Immutable link-and-hash manifest with one entry per frozen evaluator plan. It is not a dataset and contains no inputs, votes or oracle values.';
