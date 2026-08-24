-- Durable control plane for one independent Golden corpus shared by every
-- active production LLM evaluator. Raw push text is never stored here: source
-- rows keep only encrypted artifact locators and collision-resistant hashes.

CREATE TABLE push_quality_golden_programs
(
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL REFERENCES test_case_projects(id) ON DELETE RESTRICT,
    profile_publication_id UUID NOT NULL,
    profile_id UUID NOT NULL,
    profile_version BIGINT NOT NULL,
    execution_plan_digest CHAR(64) NOT NULL,
    active_catalog_digest CHAR(64) NOT NULL,
    expected_evaluator_count INTEGER NOT NULL,
    status VARCHAR(32) NOT NULL DEFAULT 'DRAFT',
    registry_hash CHAR(64),
    initial_target_per_evaluator INTEGER NOT NULL DEFAULT 120,
    target_increment INTEGER NOT NULL DEFAULT 60,
    maximum_target_per_evaluator INTEGER NOT NULL DEFAULT 600,
    minimum_oracle_positive INTEGER NOT NULL DEFAULT 60,
    minimum_oracle_negative INTEGER NOT NULL DEFAULT 60,
    minimum_slice_size INTEGER NOT NULL DEFAULT 20,
    minimum_agreement_alpha NUMERIC(8, 6) NOT NULL DEFAULT 0.800000,
    maximum_agreement_ci_half_width NUMERIC(8, 6) NOT NULL DEFAULT 0.050000,
    source_cutoff_at TIMESTAMPTZ,
    source_manifest JSONB,
    source_manifest_hash CHAR(64),
    source_item_count INTEGER,
    overlap_status VARCHAR(24) NOT NULL DEFAULT 'PENDING',
    exact_overlap_count INTEGER NOT NULL DEFAULT 0,
    normalized_overlap_count INTEGER NOT NULL DEFAULT 0,
    pending_near_duplicate_count INTEGER NOT NULL DEFAULT 0,
    contamination_status VARCHAR(24) NOT NULL DEFAULT 'UNKNOWN',
    contamination_evidence JSONB,
    contamination_evidence_hash CHAR(64),
    published_dataset_id UUID,
    published_revision_id UUID,
    golden_snapshot_hash CHAR(64),
    aggregate_revision BIGINT NOT NULL DEFAULT 1,
    created_by VARCHAR(255) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    updated_by VARCHAR(255) NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,
    published_at TIMESTAMPTZ,

    CONSTRAINT uq_push_quality_golden_program_scope
        UNIQUE (id, project_id),
    CONSTRAINT fk_push_quality_golden_program_publication
        FOREIGN KEY (
            profile_publication_id, project_id, execution_plan_digest
        ) REFERENCES push_evaluator_profile_publications(
            id, project_id, execution_plan_digest
        ) ON DELETE RESTRICT,
    CONSTRAINT fk_push_quality_golden_program_revision
        FOREIGN KEY (published_revision_id, project_id, published_dataset_id)
        REFERENCES push_quality_dataset_revisions(id, project_id, dataset_id)
        ON DELETE RESTRICT,
    CONSTRAINT ck_push_quality_golden_program_values CHECK (
        profile_version > 0
        AND execution_plan_digest ~ '^[0-9a-f]{64}$'
        AND active_catalog_digest ~ '^[0-9a-f]{64}$'
        AND expected_evaluator_count > 0
        AND status IN (
            'DRAFT', 'REGISTRY_FROZEN', 'CORPUS_FROZEN', 'LABELING',
            'READY_TO_PUBLISH', 'PUBLISHED', 'CANCELLED'
        )
        AND (registry_hash IS NULL OR registry_hash ~ '^[0-9a-f]{64}$')
        AND initial_target_per_evaluator >= 120
        AND target_increment > 0
        AND maximum_target_per_evaluator >= initial_target_per_evaluator
        AND minimum_oracle_positive >= 1
        AND minimum_oracle_negative >= 1
        AND minimum_slice_size >= 1
        AND minimum_agreement_alpha > 0
        AND minimum_agreement_alpha <= 1
        AND maximum_agreement_ci_half_width > 0
        AND maximum_agreement_ci_half_width < 1
        AND overlap_status IN ('PENDING', 'PASS', 'FAIL')
        AND exact_overlap_count >= 0
        AND normalized_overlap_count >= 0
        AND pending_near_duplicate_count >= 0
        AND contamination_status IN ('UNKNOWN', 'CLEAN', 'CONTAMINATED')
        AND (source_manifest IS NULL OR jsonb_typeof(source_manifest) = 'object')
        AND (source_manifest_hash IS NULL
            OR source_manifest_hash ~ '^[0-9a-f]{64}$')
        AND (source_item_count IS NULL OR source_item_count > 0)
        AND (contamination_evidence IS NULL
            OR jsonb_typeof(contamination_evidence) = 'object')
        AND ((contamination_evidence IS NULL)
            = (contamination_evidence_hash IS NULL))
        AND (contamination_evidence_hash IS NULL
            OR contamination_evidence_hash ~ '^[0-9a-f]{64}$')
        AND (golden_snapshot_hash IS NULL
            OR golden_snapshot_hash ~ '^[0-9a-f]{64}$')
        AND aggregate_revision > 0
        AND btrim(created_by) <> ''
        AND btrim(updated_by) <> ''
        AND updated_at >= created_at
        AND ((published_dataset_id IS NULL)
            = (published_revision_id IS NULL))
        AND (
            status = 'PUBLISHED'
            AND published_dataset_id IS NOT NULL
            AND golden_snapshot_hash IS NOT NULL
            AND published_at IS NOT NULL
            OR status <> 'PUBLISHED'
            AND published_dataset_id IS NULL
            AND published_revision_id IS NULL
            AND published_at IS NULL
        )
    )
);

CREATE INDEX ix_push_quality_golden_programs_project
    ON push_quality_golden_programs(project_id, updated_at DESC, id);

CREATE TABLE push_quality_golden_evaluator_plans
(
    id UUID PRIMARY KEY,
    program_id UUID NOT NULL,
    project_id UUID NOT NULL,
    evaluator_code VARCHAR(120) NOT NULL,
    evaluator_version_id UUID NOT NULL,
    evaluator_version_number INTEGER NOT NULL,
    content_digest CHAR(64) NOT NULL,
    prompt_digest CHAR(64) NOT NULL,
    profile_binding_snapshot JSONB NOT NULL,
    profile_binding_hash CHAR(64) NOT NULL,
    system_risk_mode VARCHAR(24) NOT NULL,
    qa_risk_mode VARCHAR(24),
    risk_decision_rationale VARCHAR(2000),
    policy_version_id UUID,
    status VARCHAR(32) NOT NULL DEFAULT 'PLANNED',
    initial_target INTEGER NOT NULL DEFAULT 120,
    required_target INTEGER NOT NULL DEFAULT 120,
    maximum_target INTEGER NOT NULL DEFAULT 600,
    labeled_count INTEGER NOT NULL DEFAULT 0,
    oracle_positive_count INTEGER NOT NULL DEFAULT 0,
    oracle_negative_count INTEGER NOT NULL DEFAULT 0,
    minimum_slice_count INTEGER NOT NULL DEFAULT 0,
    agreement_alpha_lower NUMERIC(12, 10),
    agreement_ci_half_width NUMERIC(12, 10),
    readiness_snapshot JSONB,
    readiness_hash CHAR(64),
    annotation_batch_id UUID,
    aggregate_revision BIGINT NOT NULL DEFAULT 1,
    created_by VARCHAR(255) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    updated_by VARCHAR(255) NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,

    CONSTRAINT uq_push_quality_golden_plan_code
        UNIQUE (program_id, evaluator_code),
    CONSTRAINT uq_push_quality_golden_plan_scope
        UNIQUE (id, program_id, project_id, evaluator_code),
    CONSTRAINT fk_push_quality_golden_plan_program
        FOREIGN KEY (program_id, project_id)
        REFERENCES push_quality_golden_programs(id, project_id)
        ON DELETE RESTRICT,
    CONSTRAINT fk_push_quality_golden_plan_version
        FOREIGN KEY (evaluator_version_id, evaluator_code)
        REFERENCES push_evaluator_template_versions(id, evaluator_code)
        ON DELETE RESTRICT,
    CONSTRAINT fk_push_quality_golden_plan_policy
        FOREIGN KEY (policy_version_id, project_id, evaluator_code)
        REFERENCES push_evaluator_quality_policy_versions(
            id, project_id, evaluator_code
        ) ON DELETE RESTRICT,
    CONSTRAINT fk_push_quality_golden_plan_batch
        FOREIGN KEY (annotation_batch_id, project_id, evaluator_code)
        REFERENCES push_quality_annotation_batches(id, project_id, evaluator_code)
        ON DELETE RESTRICT,
    CONSTRAINT ck_push_quality_golden_plan_values CHECK (
        evaluator_code ~ '^[A-Z][A-Z0-9_]{1,119}$'
        AND evaluator_version_number > 0
        AND content_digest ~ '^[0-9a-f]{64}$'
        AND prompt_digest ~ '^[0-9a-f]{64}$'
        AND jsonb_typeof(profile_binding_snapshot) = 'object'
        AND profile_binding_hash ~ '^[0-9a-f]{64}$'
        AND system_risk_mode IN ('BALANCED', 'FN_SENSITIVE', 'FP_SENSITIVE')
        AND (qa_risk_mode IS NULL
            OR qa_risk_mode IN ('BALANCED', 'FN_SENSITIVE', 'FP_SENSITIVE'))
        AND (risk_decision_rationale IS NULL
            OR btrim(risk_decision_rationale) <> '')
        AND status IN (
            'PLANNED', 'LABELING', 'READY',
            'INSUFFICIENT_EVIDENCE', 'BLOCKED'
        )
        AND initial_target >= 120
        AND required_target >= initial_target
        AND maximum_target >= required_target
        AND labeled_count >= 0
        AND oracle_positive_count >= 0
        AND oracle_negative_count >= 0
        AND minimum_slice_count >= 0
        AND (agreement_alpha_lower IS NULL
            OR agreement_alpha_lower BETWEEN -1 AND 1)
        AND (agreement_ci_half_width IS NULL
            OR agreement_ci_half_width > 0
            AND agreement_ci_half_width < 1)
        AND (readiness_snapshot IS NULL
            OR jsonb_typeof(readiness_snapshot) = 'object')
        AND ((readiness_snapshot IS NULL) = (readiness_hash IS NULL))
        AND (readiness_hash IS NULL OR readiness_hash ~ '^[0-9a-f]{64}$')
        AND aggregate_revision > 0
        AND btrim(created_by) <> ''
        AND btrim(updated_by) <> ''
        AND updated_at >= created_at
        AND (
            status <> 'READY'
            OR policy_version_id IS NOT NULL
            AND annotation_batch_id IS NOT NULL
            AND labeled_count >= required_target
            AND oracle_positive_count >= 60
            AND oracle_negative_count >= 60
            AND minimum_slice_count >= 20
            AND agreement_alpha_lower >= 0.800000
            AND agreement_ci_half_width <= 0.050000
            AND readiness_snapshot IS NOT NULL
        )
    )
);

CREATE INDEX ix_push_quality_golden_plans_status
    ON push_quality_golden_evaluator_plans(
        project_id, program_id, status, evaluator_code
    );

CREATE TABLE push_quality_golden_program_participants
(
    id UUID PRIMARY KEY,
    program_id UUID NOT NULL,
    project_id UUID NOT NULL,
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

    CONSTRAINT uq_push_quality_golden_participant_scope
        UNIQUE (id, program_id, project_id, participant_user_id),
    CONSTRAINT fk_push_quality_golden_participant_program
        FOREIGN KEY (program_id, project_id)
        REFERENCES push_quality_golden_programs(id, project_id)
        ON DELETE RESTRICT,
    CONSTRAINT fk_push_quality_golden_participant_membership
        FOREIGN KEY (membership_id, project_id, participant_user_id)
        REFERENCES project_memberships(id, project_id, user_id)
        ON DELETE RESTRICT,
    CONSTRAINT ck_push_quality_golden_participant_values CHECK (
        participant_role IN (
            'REVIEWER_A', 'REVIEWER_B', 'ADJUDICATOR', 'QA_LEAD'
        )
        AND btrim(assignment_reason) <> ''
        AND aggregate_revision > 0
        AND (
            revoked_at IS NULL
            AND revoked_by IS NULL
            AND revocation_reason IS NULL
            AND aggregate_revision = 1
            OR revoked_at IS NOT NULL
            AND revoked_by IS NOT NULL
            AND revocation_reason IS NOT NULL
            AND btrim(revocation_reason) <> ''
            AND revoked_at >= assigned_at
            AND aggregate_revision = 2
        )
    )
);

CREATE UNIQUE INDEX uq_push_quality_golden_participant_role_active
    ON push_quality_golden_program_participants(program_id, participant_role)
    WHERE revoked_at IS NULL;

CREATE UNIQUE INDEX uq_push_quality_golden_participant_user_active
    ON push_quality_golden_program_participants(program_id, participant_user_id)
    WHERE revoked_at IS NULL;

CREATE TABLE push_quality_golden_source_items
(
    id UUID PRIMARY KEY,
    program_id UUID NOT NULL,
    project_id UUID NOT NULL,
    ordinal INTEGER NOT NULL,
    source_key VARCHAR(240) NOT NULL,
    source_created_at TIMESTAMPTZ NOT NULL,
    encrypted_artifact_locator TEXT NOT NULL,
    content_sha256 CHAR(64) NOT NULL,
    normalized_sha256 CHAR(64) NOT NULL,
    slice_codes JSONB NOT NULL,
    eligibility_status VARCHAR(24) NOT NULL DEFAULT 'PENDING',
    exclusion_reason VARCHAR(1000),
    aggregate_revision BIGINT NOT NULL DEFAULT 1,
    created_by VARCHAR(255) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    updated_by VARCHAR(255) NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,

    CONSTRAINT uq_push_quality_golden_source_scope
        UNIQUE (id, program_id, project_id),
    CONSTRAINT uq_push_quality_golden_source_ordinal
        UNIQUE (program_id, ordinal),
    CONSTRAINT uq_push_quality_golden_source_content
        UNIQUE (program_id, content_sha256),
    CONSTRAINT uq_push_quality_golden_source_normalized
        UNIQUE (program_id, normalized_sha256),
    CONSTRAINT fk_push_quality_golden_source_program
        FOREIGN KEY (program_id, project_id)
        REFERENCES push_quality_golden_programs(id, project_id)
        ON DELETE RESTRICT,
    CONSTRAINT ck_push_quality_golden_source_values CHECK (
        ordinal > 0
        AND btrim(source_key) <> ''
        AND btrim(encrypted_artifact_locator) <> ''
        AND content_sha256 ~ '^[0-9a-f]{64}$'
        AND normalized_sha256 ~ '^[0-9a-f]{64}$'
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

CREATE INDEX ix_push_quality_golden_source_status
    ON push_quality_golden_source_items(
        project_id, program_id, eligibility_status, ordinal
    );

CREATE TABLE push_quality_golden_overlap_reviews
(
    id UUID PRIMARY KEY,
    program_id UUID NOT NULL,
    project_id UUID NOT NULL,
    source_item_id UUID NOT NULL,
    candidate_scope VARCHAR(32) NOT NULL,
    candidate_key VARCHAR(500) NOT NULL,
    candidate_hash CHAR(64) NOT NULL,
    similarity NUMERIC(8, 7) NOT NULL,
    decision VARCHAR(32) NOT NULL,
    rationale VARCHAR(2000) NOT NULL,
    review_snapshot JSONB NOT NULL,
    review_hash CHAR(64) NOT NULL,
    reviewer_id VARCHAR(255) NOT NULL,
    reviewed_at TIMESTAMPTZ NOT NULL,

    CONSTRAINT uq_push_quality_golden_overlap_candidate
        UNIQUE (program_id, source_item_id, candidate_scope, candidate_key),
    CONSTRAINT fk_push_quality_golden_overlap_source
        FOREIGN KEY (source_item_id, program_id, project_id)
        REFERENCES push_quality_golden_source_items(id, program_id, project_id)
        ON DELETE RESTRICT,
    CONSTRAINT ck_push_quality_golden_overlap_values CHECK (
        candidate_scope IN (
            'WORK_SYSTEM', 'EXISTING_DATASET', 'PRODUCTION_RUN',
            'OTHER_GOLDEN_CORPUS'
        )
        AND btrim(candidate_key) <> ''
        AND candidate_hash ~ '^[0-9a-f]{64}$'
        AND similarity >= 0 AND similarity <= 1
        AND decision IN ('ACCEPT_NOT_DUPLICATE', 'EXCLUDE_DUPLICATE')
        AND btrim(rationale) <> ''
        AND jsonb_typeof(review_snapshot) = 'object'
        AND review_hash ~ '^[0-9a-f]{64}$'
        AND review_hash = encode(digest(
            convert_to(review_snapshot::TEXT, 'UTF8'), 'sha256'
        ), 'hex')
        AND btrim(reviewer_id) <> ''
    )
);

CREATE TABLE push_quality_golden_program_events
(
    id UUID PRIMARY KEY,
    program_id UUID NOT NULL,
    project_id UUID NOT NULL,
    aggregate_revision BIGINT NOT NULL,
    event_type VARCHAR(80) NOT NULL,
    from_status VARCHAR(32),
    to_status VARCHAR(32) NOT NULL,
    event_snapshot JSONB NOT NULL,
    event_hash CHAR(64) NOT NULL,
    actor_id VARCHAR(255) NOT NULL,
    correlation_id UUID NOT NULL,
    occurred_at TIMESTAMPTZ NOT NULL,

    CONSTRAINT uq_push_quality_golden_event_revision
        UNIQUE (program_id, aggregate_revision),
    CONSTRAINT fk_push_quality_golden_event_program
        FOREIGN KEY (program_id, project_id)
        REFERENCES push_quality_golden_programs(id, project_id)
        ON DELETE RESTRICT,
    CONSTRAINT ck_push_quality_golden_event_values CHECK (
        aggregate_revision > 0
        AND event_type ~ '^[A-Z][A-Z0-9_]{1,79}$'
        AND to_status IN (
            'DRAFT', 'REGISTRY_FROZEN', 'CORPUS_FROZEN', 'LABELING',
            'READY_TO_PUBLISH', 'PUBLISHED', 'CANCELLED'
        )
        AND (from_status IS NULL OR from_status IN (
            'DRAFT', 'REGISTRY_FROZEN', 'CORPUS_FROZEN', 'LABELING',
            'READY_TO_PUBLISH', 'PUBLISHED', 'CANCELLED'
        ))
        AND jsonb_typeof(event_snapshot) = 'object'
        AND event_hash ~ '^[0-9a-f]{64}$'
        AND event_hash = encode(digest(
            convert_to(event_snapshot::TEXT, 'UTF8'), 'sha256'
        ), 'hex')
        AND btrim(actor_id) <> ''
    )
);

CREATE INDEX ix_push_quality_golden_events_program
    ON push_quality_golden_program_events(
        project_id, program_id, aggregate_revision DESC
    );

CREATE FUNCTION validate_push_quality_golden_program_insert()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    IF NEW.status <> 'DRAFT'
       OR NEW.aggregate_revision <> 1
       OR NEW.registry_hash IS NOT NULL
       OR NEW.source_manifest IS NOT NULL
       OR NEW.published_revision_id IS NOT NULL THEN
        RAISE EXCEPTION 'Golden program must start as an empty DRAFT'
            USING ERRCODE = '23514';
    END IF;
    IF NOT EXISTS (
        SELECT 1
          FROM push_evaluator_profile_publications publication
         WHERE publication.id = NEW.profile_publication_id
           AND publication.project_id = NEW.project_id
           AND publication.profile_id = NEW.profile_id
           AND publication.profile_version = NEW.profile_version
           AND publication.execution_plan_digest = NEW.execution_plan_digest
    ) THEN
        RAISE EXCEPTION 'Golden program requires exact profile publication lineage'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

CREATE FUNCTION validate_push_quality_golden_plan_insert()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
DECLARE
    program_status VARCHAR(32);
    publication_id UUID;
    actual_binding JSONB;
BEGIN
    SELECT program.status, program.profile_publication_id
      INTO program_status, publication_id
      FROM push_quality_golden_programs program
     WHERE program.id = NEW.program_id
       AND program.project_id = NEW.project_id;
    IF NOT FOUND OR program_status <> 'DRAFT' THEN
        RAISE EXCEPTION 'Golden evaluator plans can only be added to a DRAFT program'
            USING ERRCODE = '23514';
    END IF;
    IF NEW.status <> 'PLANNED' OR NEW.aggregate_revision <> 1 THEN
        RAISE EXCEPTION 'Golden evaluator plan must start PLANNED'
            USING ERRCODE = '23514';
    END IF;
    IF NOT EXISTS (
        SELECT 1
          FROM push_evaluator_template_versions version
         WHERE version.id = NEW.evaluator_version_id
           AND version.evaluator_code = NEW.evaluator_code
           AND version.version_number = NEW.evaluator_version_number
           AND version.content_digest = NEW.content_digest
           AND version.prompt_digest = NEW.prompt_digest
           AND version.runtime_configuration_json ->> 'mechanism' = 'LLM'
    ) THEN
        RAISE EXCEPTION 'Golden evaluator plan version lineage is invalid'
            USING ERRCODE = '23514';
    END IF;
    SELECT binding INTO actual_binding
      FROM push_evaluator_profile_publications publication
      CROSS JOIN LATERAL jsonb_array_elements(
          publication.evaluator_bindings_json
      ) binding
     WHERE publication.id = publication_id
       AND binding ->> 'evaluatorCode' = NEW.evaluator_code;
    IF actual_binding IS NULL
       OR actual_binding IS DISTINCT FROM NEW.profile_binding_snapshot
       OR actual_binding ->> 'evaluatorVersionId'
            IS DISTINCT FROM NEW.evaluator_version_id::TEXT
       OR NEW.profile_binding_hash <> encode(digest(
            convert_to(NEW.profile_binding_snapshot::TEXT, 'UTF8'), 'sha256'
       ), 'hex') THEN
        RAISE EXCEPTION 'Golden evaluator plan does not match the exact profile binding'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

CREATE FUNCTION guard_push_quality_golden_plan_update()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
DECLARE
    program_status VARCHAR(32);
BEGIN
    SELECT status INTO program_status
      FROM push_quality_golden_programs
     WHERE id = OLD.program_id AND project_id = OLD.project_id;
    IF program_status IN ('READY_TO_PUBLISH', 'PUBLISHED', 'CANCELLED') THEN
        RAISE EXCEPTION 'Golden evaluator plan is frozen by program status'
            USING ERRCODE = '23514';
    END IF;
    IF NEW.id IS DISTINCT FROM OLD.id
       OR NEW.program_id IS DISTINCT FROM OLD.program_id
       OR NEW.project_id IS DISTINCT FROM OLD.project_id
       OR NEW.evaluator_code IS DISTINCT FROM OLD.evaluator_code
       OR NEW.evaluator_version_id IS DISTINCT FROM OLD.evaluator_version_id
       OR NEW.evaluator_version_number IS DISTINCT FROM OLD.evaluator_version_number
       OR NEW.content_digest IS DISTINCT FROM OLD.content_digest
       OR NEW.prompt_digest IS DISTINCT FROM OLD.prompt_digest
       OR NEW.profile_binding_snapshot IS DISTINCT FROM OLD.profile_binding_snapshot
       OR NEW.profile_binding_hash IS DISTINCT FROM OLD.profile_binding_hash
       OR NEW.system_risk_mode IS DISTINCT FROM OLD.system_risk_mode
       OR NEW.initial_target IS DISTINCT FROM OLD.initial_target
       OR NEW.maximum_target IS DISTINCT FROM OLD.maximum_target
       OR NEW.created_by IS DISTINCT FROM OLD.created_by
       OR NEW.created_at IS DISTINCT FROM OLD.created_at THEN
        RAISE EXCEPTION 'Golden evaluator plan identity is immutable'
            USING ERRCODE = '23514';
    END IF;
    IF program_status <> 'DRAFT' AND (
        NEW.qa_risk_mode IS DISTINCT FROM OLD.qa_risk_mode
        OR NEW.risk_decision_rationale IS DISTINCT FROM OLD.risk_decision_rationale
    ) THEN
        RAISE EXCEPTION 'Golden evaluator risk decision is frozen with the registry'
            USING ERRCODE = '23514';
    END IF;
    IF NEW.aggregate_revision <> OLD.aggregate_revision + 1 THEN
        RAISE EXCEPTION 'Golden evaluator plan revision must advance once'
            USING ERRCODE = '40001';
    END IF;
    IF NOT (
        NEW.status = OLD.status
        OR OLD.status = 'PLANNED'
           AND NEW.status IN ('LABELING', 'BLOCKED')
        OR OLD.status = 'LABELING'
           AND NEW.status IN ('READY', 'INSUFFICIENT_EVIDENCE', 'BLOCKED')
        OR OLD.status = 'INSUFFICIENT_EVIDENCE'
           AND NEW.status IN ('LABELING', 'BLOCKED')
        OR OLD.status = 'BLOCKED'
           AND NEW.status = 'PLANNED' AND program_status = 'DRAFT'
    ) THEN
        RAISE EXCEPTION 'Invalid Golden evaluator plan transition'
            USING ERRCODE = '23514';
    END IF;
    IF NEW.status = 'READY' AND NOT EXISTS (
        SELECT 1
          FROM push_quality_annotation_batches batch
         WHERE batch.id = NEW.annotation_batch_id
           AND batch.project_id = NEW.project_id
           AND batch.evaluator_code = NEW.evaluator_code
           AND batch.source_type = 'GOLDEN_HELD_OUT'
           AND batch.status = 'PUBLISHED'
    ) THEN
        RAISE EXCEPTION 'READY Golden evaluator requires its published HELD_OUT annotation batch'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

CREATE FUNCTION validate_push_quality_golden_participant_insert()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    IF NOT EXISTS (
        SELECT 1
          FROM push_quality_golden_programs program
         WHERE program.id = NEW.program_id
           AND program.project_id = NEW.project_id
           AND program.status IN ('DRAFT', 'REGISTRY_FROZEN')
    ) OR NOT EXISTS (
        SELECT 1
          FROM project_memberships membership
          JOIN iam_users participant ON participant.id = membership.user_id
         WHERE membership.id = NEW.membership_id
           AND membership.project_id = NEW.project_id
           AND membership.user_id = NEW.participant_user_id
           AND membership.revoked_at IS NULL
           AND participant.account_type = 'HUMAN'
           AND participant.identity_source = 'LOCAL'
           AND participant.status = 'ACTIVE'
           AND participant.interactive_login_allowed
    ) THEN
        RAISE EXCEPTION 'Golden participant must be an active LOCAL HUMAN project member'
            USING ERRCODE = '23514';
    END IF;
    IF NEW.revoked_at IS NOT NULL OR NEW.aggregate_revision <> 1 THEN
        RAISE EXCEPTION 'Golden participant must start as an active assignment'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

CREATE FUNCTION guard_push_quality_golden_participant_update()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    IF OLD.revoked_at IS NOT NULL
       OR NEW.id IS DISTINCT FROM OLD.id
       OR NEW.program_id IS DISTINCT FROM OLD.program_id
       OR NEW.project_id IS DISTINCT FROM OLD.project_id
       OR NEW.membership_id IS DISTINCT FROM OLD.membership_id
       OR NEW.participant_user_id IS DISTINCT FROM OLD.participant_user_id
       OR NEW.participant_role IS DISTINCT FROM OLD.participant_role
       OR NEW.assigned_by IS DISTINCT FROM OLD.assigned_by
       OR NEW.assignment_reason IS DISTINCT FROM OLD.assignment_reason
       OR NEW.assigned_at IS DISTINCT FROM OLD.assigned_at
       OR NEW.revoked_at IS NULL
       OR NEW.revoked_by IS NULL
       OR NEW.revocation_reason IS NULL
       OR btrim(NEW.revocation_reason) = ''
       OR NEW.aggregate_revision <> OLD.aggregate_revision + 1
       OR NOT EXISTS (
           SELECT 1
             FROM push_quality_golden_programs program
            WHERE program.id = OLD.program_id
              AND program.project_id = OLD.project_id
              AND program.status IN ('DRAFT', 'REGISTRY_FROZEN')
       ) THEN
        RAISE EXCEPTION 'Golden participant update must be a single pre-corpus revoke'
            USING ERRCODE = '40001';
    END IF;
    RETURN NEW;
END;
$$;

CREATE FUNCTION validate_push_quality_golden_source_insert()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    IF NEW.eligibility_status <> 'PENDING'
       OR NEW.aggregate_revision <> 1
       OR NOT EXISTS (
           SELECT 1
             FROM push_quality_golden_programs program
            WHERE program.id = NEW.program_id
              AND program.project_id = NEW.project_id
              AND program.status = 'REGISTRY_FROZEN'
       ) THEN
        RAISE EXCEPTION 'Golden source items start PENDING after registry freeze'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

CREATE FUNCTION guard_push_quality_golden_source_update()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    IF NEW.id IS DISTINCT FROM OLD.id
       OR NEW.program_id IS DISTINCT FROM OLD.program_id
       OR NEW.project_id IS DISTINCT FROM OLD.project_id
       OR NEW.ordinal IS DISTINCT FROM OLD.ordinal
       OR NEW.source_key IS DISTINCT FROM OLD.source_key
       OR NEW.source_created_at IS DISTINCT FROM OLD.source_created_at
       OR NEW.encrypted_artifact_locator IS DISTINCT FROM OLD.encrypted_artifact_locator
       OR NEW.content_sha256 IS DISTINCT FROM OLD.content_sha256
       OR NEW.normalized_sha256 IS DISTINCT FROM OLD.normalized_sha256
       OR NEW.slice_codes IS DISTINCT FROM OLD.slice_codes
       OR NEW.created_by IS DISTINCT FROM OLD.created_by
       OR NEW.created_at IS DISTINCT FROM OLD.created_at
       OR NEW.aggregate_revision <> OLD.aggregate_revision + 1
       OR NOT EXISTS (
           SELECT 1
             FROM push_quality_golden_programs program
            WHERE program.id = OLD.program_id
              AND program.project_id = OLD.project_id
              AND program.status = 'REGISTRY_FROZEN'
       ) THEN
        RAISE EXCEPTION 'Frozen Golden source identity cannot change'
            USING ERRCODE = '40001';
    END IF;
    IF NOT (
        OLD.eligibility_status = 'PENDING'
            AND NEW.eligibility_status IN (
                'PENDING', 'NEAR_REVIEW', 'ELIGIBLE', 'EXCLUDED'
            )
        OR OLD.eligibility_status = 'NEAR_REVIEW'
            AND NEW.eligibility_status IN (
                'NEAR_REVIEW', 'ELIGIBLE', 'EXCLUDED'
            )
    ) THEN
        RAISE EXCEPTION 'Golden source eligibility decision is immutable'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

CREATE FUNCTION validate_push_quality_golden_overlap_review_insert()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    IF NOT EXISTS (
        SELECT 1
          FROM push_quality_golden_source_items source
          JOIN push_quality_golden_programs program
            ON program.id = source.program_id
           AND program.project_id = source.project_id
         WHERE source.id = NEW.source_item_id
           AND source.program_id = NEW.program_id
           AND source.project_id = NEW.project_id
           AND source.eligibility_status = 'NEAR_REVIEW'
           AND program.status = 'REGISTRY_FROZEN'
    ) THEN
        RAISE EXCEPTION 'Overlap review requires a pending near-duplicate source item'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

CREATE FUNCTION guard_push_quality_golden_program_update()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
DECLARE
    actual_catalog_count INTEGER;
    actual_catalog_digest CHAR(64);
    actual_registry_hash CHAR(64);
    actual_source_count INTEGER;
    actual_source_hash CHAR(64);
BEGIN
    IF OLD.status IN ('PUBLISHED', 'CANCELLED') THEN
        RAISE EXCEPTION 'Terminal Golden program is immutable'
            USING ERRCODE = '23514';
    END IF;
    IF NEW.id IS DISTINCT FROM OLD.id
       OR NEW.project_id IS DISTINCT FROM OLD.project_id
       OR NEW.profile_publication_id IS DISTINCT FROM OLD.profile_publication_id
       OR NEW.profile_id IS DISTINCT FROM OLD.profile_id
       OR NEW.profile_version IS DISTINCT FROM OLD.profile_version
       OR NEW.execution_plan_digest IS DISTINCT FROM OLD.execution_plan_digest
       OR NEW.active_catalog_digest IS DISTINCT FROM OLD.active_catalog_digest
       OR NEW.expected_evaluator_count IS DISTINCT FROM OLD.expected_evaluator_count
       OR NEW.initial_target_per_evaluator IS DISTINCT FROM OLD.initial_target_per_evaluator
       OR NEW.target_increment IS DISTINCT FROM OLD.target_increment
       OR NEW.maximum_target_per_evaluator IS DISTINCT FROM OLD.maximum_target_per_evaluator
       OR NEW.minimum_oracle_positive IS DISTINCT FROM OLD.minimum_oracle_positive
       OR NEW.minimum_oracle_negative IS DISTINCT FROM OLD.minimum_oracle_negative
       OR NEW.minimum_slice_size IS DISTINCT FROM OLD.minimum_slice_size
       OR NEW.minimum_agreement_alpha IS DISTINCT FROM OLD.minimum_agreement_alpha
       OR NEW.maximum_agreement_ci_half_width
            IS DISTINCT FROM OLD.maximum_agreement_ci_half_width
       OR NEW.created_by IS DISTINCT FROM OLD.created_by
       OR NEW.created_at IS DISTINCT FROM OLD.created_at THEN
        RAISE EXCEPTION 'Golden program identity and thresholds are immutable'
            USING ERRCODE = '23514';
    END IF;
    IF NEW.aggregate_revision <> OLD.aggregate_revision + 1 THEN
        RAISE EXCEPTION 'Golden program revision must advance once'
            USING ERRCODE = '40001';
    END IF;
    IF NOT (
        NEW.status = OLD.status
        OR OLD.status = 'DRAFT'
           AND NEW.status IN ('REGISTRY_FROZEN', 'CANCELLED')
        OR OLD.status = 'REGISTRY_FROZEN'
           AND NEW.status IN ('CORPUS_FROZEN', 'CANCELLED')
        OR OLD.status = 'CORPUS_FROZEN'
           AND NEW.status IN ('LABELING', 'CANCELLED')
        OR OLD.status = 'LABELING'
           AND NEW.status IN ('READY_TO_PUBLISH', 'CANCELLED')
        OR OLD.status = 'READY_TO_PUBLISH'
           AND NEW.status IN ('PUBLISHED', 'CANCELLED')
    ) THEN
        RAISE EXCEPTION 'Invalid Golden program transition'
            USING ERRCODE = '23514';
    END IF;

    IF OLD.status = 'DRAFT' AND NEW.status = 'REGISTRY_FROZEN' THEN
        SELECT count(*)::INTEGER,
               encode(digest(convert_to(string_agg(
                   definition.evaluator_code || ':'
                   || COALESCE(production.id::TEXT, 'MISSING') || ':'
                   || COALESCE(production.version_number::TEXT, 'MISSING') || ':'
                   || COALESCE(production.content_digest, 'MISSING') || ':'
                   || COALESCE(production.prompt_digest, 'MISSING'),
                   '|' ORDER BY definition.evaluator_code
               ), 'UTF8'), 'sha256'), 'hex')
          INTO actual_catalog_count, actual_catalog_digest
          FROM push_evaluator_template_definitions definition
          JOIN push_evaluator_template_versions current_version
            ON current_version.id = definition.current_version_id
           AND current_version.evaluator_code = definition.evaluator_code
     LEFT JOIN push_evaluator_template_versions production
            ON production.id = definition.production_version_id
           AND production.evaluator_code = definition.evaluator_code
         WHERE definition.lifecycle_state = 'ACTIVE'
           AND current_version.runtime_configuration_json ->> 'mechanism' = 'LLM';

        SELECT encode(digest(convert_to(string_agg(
                   plan.evaluator_code || ':'
                   || plan.evaluator_version_id::TEXT || ':'
                   || plan.evaluator_version_number::TEXT || ':'
                   || plan.content_digest || ':' || plan.prompt_digest || ':'
                   || plan.profile_binding_hash || ':' || plan.qa_risk_mode,
                   '|' ORDER BY plan.evaluator_code
               ), 'UTF8'), 'sha256'), 'hex')
          INTO actual_registry_hash
          FROM push_quality_golden_evaluator_plans plan
         WHERE plan.program_id = NEW.id AND plan.project_id = NEW.project_id;

        IF actual_catalog_count <> NEW.expected_evaluator_count
           OR actual_catalog_digest IS NULL
           OR actual_catalog_digest <> NEW.active_catalog_digest
           OR actual_registry_hash IS NULL
           OR actual_registry_hash <> NEW.registry_hash
           OR (
               SELECT count(*)
                 FROM push_quality_golden_evaluator_plans plan
                WHERE plan.program_id = NEW.id
                  AND plan.project_id = NEW.project_id
           ) <> NEW.expected_evaluator_count
           OR EXISTS (
               SELECT 1
                 FROM push_evaluator_template_definitions definition
                 JOIN push_evaluator_template_versions current_version
                   ON current_version.id = definition.current_version_id
                  AND current_version.evaluator_code = definition.evaluator_code
            LEFT JOIN push_evaluator_template_versions production
                   ON production.id = definition.production_version_id
                  AND production.evaluator_code = definition.evaluator_code
            LEFT JOIN push_quality_golden_evaluator_plans plan
                   ON plan.program_id = NEW.id
                  AND plan.project_id = NEW.project_id
                  AND plan.evaluator_code = definition.evaluator_code
                WHERE definition.lifecycle_state = 'ACTIVE'
                  AND current_version.runtime_configuration_json
                      ->> 'mechanism' = 'LLM'
                  AND (
                      production.id IS NULL
                      OR plan.evaluator_version_id IS DISTINCT FROM production.id
                      OR plan.evaluator_version_number
                          IS DISTINCT FROM production.version_number
                      OR plan.content_digest IS DISTINCT FROM production.content_digest
                      OR plan.prompt_digest IS DISTINCT FROM production.prompt_digest
                      OR plan.qa_risk_mode IS NULL
                      OR plan.initial_target
                          IS DISTINCT FROM NEW.initial_target_per_evaluator
                      OR plan.maximum_target
                          IS DISTINCT FROM NEW.maximum_target_per_evaluator
                      OR NOT EXISTS (
                          SELECT 1
                            FROM push_evaluator_profile_publications publication
                            CROSS JOIN LATERAL jsonb_array_elements(
                                publication.evaluator_bindings_json
                            ) binding
                           WHERE publication.id = NEW.profile_publication_id
                             AND binding IS NOT DISTINCT FROM
                                 plan.profile_binding_snapshot
                             AND binding ->> 'evaluatorCode'
                                 = definition.evaluator_code
                             AND binding ->> 'evaluatorVersionId'
                                 = production.id::TEXT
                      )
                  )
           )
           OR (
               SELECT count(DISTINCT participant.participant_role)
                 FROM push_quality_golden_program_participants participant
                 JOIN project_memberships membership
                   ON membership.id = participant.membership_id
                  AND membership.project_id = participant.project_id
                  AND membership.user_id = participant.participant_user_id
                  AND membership.revoked_at IS NULL
                 JOIN iam_users actor
                   ON actor.id = participant.participant_user_id
                  AND actor.account_type = 'HUMAN'
                  AND actor.identity_source = 'LOCAL'
                  AND actor.status = 'ACTIVE'
                  AND actor.interactive_login_allowed
                WHERE participant.program_id = NEW.id
                  AND participant.project_id = NEW.project_id
                  AND participant.revoked_at IS NULL
           ) <> 4 THEN
            RAISE EXCEPTION 'Golden registry freeze failed: catalog, profile, risk or participants drifted'
                USING ERRCODE = '23514';
        END IF;
    END IF;

    IF OLD.status = 'REGISTRY_FROZEN' AND NEW.status = 'CORPUS_FROZEN' THEN
        SELECT count(*)::INTEGER,
               encode(digest(convert_to(string_agg(
                   source.ordinal::TEXT || ':' || source.content_sha256 || ':'
                   || source.normalized_sha256 || ':' || source.source_key || ':'
                   || source.slice_codes::TEXT,
                   '|' ORDER BY source.ordinal, source.id
               ), 'UTF8'), 'sha256'), 'hex')
          INTO actual_source_count, actual_source_hash
          FROM push_quality_golden_source_items source
         WHERE source.program_id = NEW.id
           AND source.project_id = NEW.project_id
           AND source.eligibility_status = 'ELIGIBLE';
        IF NEW.source_cutoff_at IS NULL
           OR NEW.source_manifest IS NULL
           OR NEW.source_manifest_hash IS NULL
           OR NEW.source_item_count IS NULL
           OR NEW.source_item_count < NEW.initial_target_per_evaluator
           OR actual_source_count <> NEW.source_item_count
           OR actual_source_hash IS NULL
           OR actual_source_hash <> NEW.source_manifest_hash
           OR NEW.overlap_status <> 'PASS'
           OR NEW.exact_overlap_count <> 0
           OR NEW.normalized_overlap_count <> 0
           OR NEW.pending_near_duplicate_count <> 0
           OR NEW.contamination_status <> 'CLEAN'
           OR NEW.contamination_evidence IS NULL
           OR NEW.contamination_evidence_hash <> encode(digest(
               convert_to(NEW.contamination_evidence::TEXT, 'UTF8'), 'sha256'
           ), 'hex')
           OR EXISTS (
               SELECT 1
                 FROM push_quality_golden_source_items source
                WHERE source.program_id = NEW.id
                  AND source.project_id = NEW.project_id
                  AND source.eligibility_status IN ('PENDING', 'NEAR_REVIEW')
           )
           OR EXISTS (
               SELECT 1
                 FROM push_quality_golden_source_items source
                WHERE source.program_id = NEW.id
                  AND source.project_id = NEW.project_id
                  AND source.eligibility_status = 'ELIGIBLE'
                  AND source.source_created_at <= NEW.source_cutoff_at
           ) THEN
            RAISE EXCEPTION 'Golden corpus freeze failed: independence or manifest evidence is incomplete'
                USING ERRCODE = '23514';
        END IF;
    END IF;

    IF OLD.status = 'LABELING' AND NEW.status = 'READY_TO_PUBLISH' THEN
        IF (
            SELECT count(*)
              FROM push_quality_golden_evaluator_plans plan
             WHERE plan.program_id = NEW.id
               AND plan.project_id = NEW.project_id
               AND plan.status = 'READY'
        ) <> NEW.expected_evaluator_count
           OR EXISTS (
               SELECT 1
                 FROM push_quality_golden_evaluator_plans plan
                WHERE plan.program_id = NEW.id
                  AND plan.project_id = NEW.project_id
                  AND (
                      plan.status <> 'READY'
                      OR plan.labeled_count < plan.required_target
                      OR plan.oracle_positive_count
                          < NEW.minimum_oracle_positive
                      OR plan.oracle_negative_count
                          < NEW.minimum_oracle_negative
                      OR plan.minimum_slice_count < NEW.minimum_slice_size
                      OR plan.agreement_alpha_lower
                          < NEW.minimum_agreement_alpha
                      OR plan.agreement_ci_half_width
                          > NEW.maximum_agreement_ci_half_width
                  )
           ) THEN
            RAISE EXCEPTION 'Every Golden evaluator plan must be statistically READY'
                USING ERRCODE = '23514';
        END IF;
    END IF;

    IF OLD.status = 'READY_TO_PUBLISH' AND NEW.status = 'PUBLISHED' THEN
        IF NEW.published_dataset_id IS NULL
           OR NEW.published_revision_id IS NULL
           OR NEW.golden_snapshot_hash IS NULL
           OR NEW.published_at IS NULL
           OR NOT EXISTS (
               SELECT 1
                 FROM push_quality_dataset_revisions revision
                 JOIN push_quality_datasets dataset
                   ON dataset.id = revision.dataset_id
                  AND dataset.project_id = revision.project_id
                WHERE revision.id = NEW.published_revision_id
                  AND revision.project_id = NEW.project_id
                  AND revision.dataset_id = NEW.published_dataset_id
                  AND revision.purpose = 'HELD_OUT'
                  AND revision.contamination_status = 'CLEAN'
                  AND dataset.purpose = 'HELD_OUT'
                  AND revision.item_count = NEW.source_item_count
           )
           OR EXISTS (
               SELECT 1
                 FROM push_quality_dataset_revision_items revision_item
                 CROSS JOIN push_quality_golden_evaluator_plans plan
                WHERE revision_item.revision_id = NEW.published_revision_id
                  AND revision_item.project_id = NEW.project_id
                  AND revision_item.dataset_id = NEW.published_dataset_id
                  AND plan.program_id = NEW.id
                  AND plan.project_id = NEW.project_id
                  AND NOT (
                      revision_item.oracle_snapshot
                          -> 'evaluatorExpectations' ? plan.evaluator_code
                  )
           ) THEN
            RAISE EXCEPTION 'Published Golden revision lacks CLEAN complete all-evaluator oracle lineage'
                USING ERRCODE = '23514';
        END IF;
    END IF;
    RETURN NEW;
END;
$$;

CREATE FUNCTION require_push_quality_golden_program_event()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    IF NOT EXISTS (
        SELECT 1
          FROM push_quality_golden_program_events event
         WHERE event.program_id = NEW.id
           AND event.project_id = NEW.project_id
           AND event.aggregate_revision = NEW.aggregate_revision
           AND event.to_status = NEW.status
           AND event.from_status IS NOT DISTINCT FROM (
               CASE WHEN TG_OP = 'INSERT' THEN NULL ELSE OLD.status END
           )
    ) THEN
        RAISE EXCEPTION 'Golden program revision requires one append-only event'
            USING ERRCODE = '23514';
    END IF;
    RETURN NULL;
END;
$$;

CREATE TRIGGER trg_push_quality_golden_program_insert
    BEFORE INSERT ON push_quality_golden_programs
    FOR EACH ROW EXECUTE FUNCTION validate_push_quality_golden_program_insert();

CREATE TRIGGER trg_push_quality_golden_program_update
    BEFORE UPDATE ON push_quality_golden_programs
    FOR EACH ROW EXECUTE FUNCTION guard_push_quality_golden_program_update();

CREATE CONSTRAINT TRIGGER trg_push_quality_golden_program_event
    AFTER INSERT OR UPDATE ON push_quality_golden_programs
    DEFERRABLE INITIALLY DEFERRED
    FOR EACH ROW EXECUTE FUNCTION require_push_quality_golden_program_event();

CREATE TRIGGER trg_push_quality_golden_plan_insert
    BEFORE INSERT ON push_quality_golden_evaluator_plans
    FOR EACH ROW EXECUTE FUNCTION validate_push_quality_golden_plan_insert();

CREATE TRIGGER trg_push_quality_golden_plan_update
    BEFORE UPDATE ON push_quality_golden_evaluator_plans
    FOR EACH ROW EXECUTE FUNCTION guard_push_quality_golden_plan_update();

CREATE TRIGGER trg_push_quality_golden_plan_delete
    BEFORE DELETE ON push_quality_golden_evaluator_plans
    FOR EACH ROW EXECUTE FUNCTION reject_pushquality_append_only_mutation();

CREATE TRIGGER trg_push_quality_golden_participant_insert
    BEFORE INSERT ON push_quality_golden_program_participants
    FOR EACH ROW EXECUTE FUNCTION validate_push_quality_golden_participant_insert();

CREATE TRIGGER trg_push_quality_golden_participant_update
    BEFORE UPDATE ON push_quality_golden_program_participants
    FOR EACH ROW EXECUTE FUNCTION guard_push_quality_golden_participant_update();

CREATE TRIGGER trg_push_quality_golden_participant_delete
    BEFORE DELETE ON push_quality_golden_program_participants
    FOR EACH ROW EXECUTE FUNCTION reject_pushquality_append_only_mutation();

CREATE TRIGGER trg_push_quality_golden_source_insert
    BEFORE INSERT ON push_quality_golden_source_items
    FOR EACH ROW EXECUTE FUNCTION validate_push_quality_golden_source_insert();

CREATE TRIGGER trg_push_quality_golden_source_update
    BEFORE UPDATE ON push_quality_golden_source_items
    FOR EACH ROW EXECUTE FUNCTION guard_push_quality_golden_source_update();

CREATE TRIGGER trg_push_quality_golden_source_delete
    BEFORE DELETE ON push_quality_golden_source_items
    FOR EACH ROW EXECUTE FUNCTION reject_pushquality_append_only_mutation();

CREATE TRIGGER trg_push_quality_golden_overlap_review_insert
    BEFORE INSERT ON push_quality_golden_overlap_reviews
    FOR EACH ROW EXECUTE FUNCTION validate_push_quality_golden_overlap_review_insert();

CREATE TRIGGER trg_push_quality_golden_overlap_review_append_only
    BEFORE UPDATE OR DELETE ON push_quality_golden_overlap_reviews
    FOR EACH ROW EXECUTE FUNCTION reject_pushquality_append_only_mutation();

CREATE TRIGGER trg_push_quality_golden_event_append_only
    BEFORE UPDATE OR DELETE ON push_quality_golden_program_events
    FOR EACH ROW EXECUTE FUNCTION reject_pushquality_append_only_mutation();

DO $push_quality_golden_permission$
BEGIN
    IF to_regclass('public.iam_permissions') IS NULL THEN
        RETURN;
    END IF;
    INSERT INTO iam_permissions (
        id, code, category, name, description, risk_level, audience,
        grant_policy, direct_grant_allowed, display_order, enabled
    ) VALUES (
        '10000000-0000-0000-0000-000000000757',
        'PUSH_QUALITY_GOLDEN_CURATE', 'PUSH_QUALITY',
        'Подготовка Golden-набора push-проверок',
        'Фиксация состава, независимого корпуса и публикация HELD_OUT Golden-набора после всех жёстких проверок.',
        'CRITICAL', 'HUMAN', 'ASSIGNABLE', TRUE, 840, TRUE
    ) ON CONFLICT (code) DO NOTHING;

    INSERT INTO iam_permission_dependencies (
        permission_id, required_permission_id
    )
    SELECT permission.id, required.id
      FROM (VALUES
          ('PUSH_QUALITY_GOLDEN_CURATE',
           'PUSH_QUALITY_EVALUATION_READ')
      ) AS edge(permission_code, required_code)
      JOIN iam_permissions permission
        ON permission.code = edge.permission_code
      JOIN iam_permissions required
        ON required.code = edge.required_code
    ON CONFLICT DO NOTHING;

    IF to_regclass('public.iam_authorization_state') IS NOT NULL THEN
        UPDATE iam_authorization_state
           SET catalog_version = catalog_version + 1,
               updated_at = now()
         WHERE singleton_id = 1;
    END IF;
END
$push_quality_golden_permission$;

REVOKE ALL ON TABLE
    push_quality_golden_programs,
    push_quality_golden_evaluator_plans,
    push_quality_golden_program_participants,
    push_quality_golden_source_items,
    push_quality_golden_overlap_reviews,
    push_quality_golden_program_events
FROM PUBLIC;

DO $push_quality_golden_runtime_acl$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_runtime') THEN
        RETURN;
    END IF;
    REVOKE ALL ON TABLE
        push_quality_golden_programs,
        push_quality_golden_evaluator_plans,
        push_quality_golden_program_participants,
        push_quality_golden_source_items,
        push_quality_golden_overlap_reviews,
        push_quality_golden_program_events
    FROM qa_runtime;
    GRANT SELECT, INSERT ON TABLE
        push_quality_golden_programs,
        push_quality_golden_evaluator_plans,
        push_quality_golden_program_participants,
        push_quality_golden_source_items,
        push_quality_golden_overlap_reviews,
        push_quality_golden_program_events
    TO qa_runtime;
    GRANT UPDATE (
        status, registry_hash, source_cutoff_at, source_manifest,
        source_manifest_hash, source_item_count, overlap_status,
        exact_overlap_count, normalized_overlap_count,
        pending_near_duplicate_count, contamination_status,
        contamination_evidence, contamination_evidence_hash,
        published_dataset_id, published_revision_id, golden_snapshot_hash,
        aggregate_revision, updated_by, updated_at, published_at
    ) ON TABLE push_quality_golden_programs TO qa_runtime;
    GRANT UPDATE (
        qa_risk_mode, risk_decision_rationale, policy_version_id, status,
        required_target, labeled_count, oracle_positive_count,
        oracle_negative_count, minimum_slice_count, agreement_alpha_lower,
        agreement_ci_half_width, readiness_snapshot, readiness_hash,
        annotation_batch_id, aggregate_revision, updated_by, updated_at
    ) ON TABLE push_quality_golden_evaluator_plans TO qa_runtime;
    GRANT UPDATE (
        revoked_at, revoked_by, revocation_reason, aggregate_revision
    ) ON TABLE push_quality_golden_program_participants TO qa_runtime;
    GRANT UPDATE (
        eligibility_status, exclusion_reason, aggregate_revision,
        updated_by, updated_at
    ) ON TABLE push_quality_golden_source_items TO qa_runtime;
END
$push_quality_golden_runtime_acl$;

REVOKE ALL ON FUNCTION validate_push_quality_golden_program_insert() FROM PUBLIC;
REVOKE ALL ON FUNCTION validate_push_quality_golden_plan_insert() FROM PUBLIC;
REVOKE ALL ON FUNCTION guard_push_quality_golden_plan_update() FROM PUBLIC;
REVOKE ALL ON FUNCTION validate_push_quality_golden_participant_insert() FROM PUBLIC;
REVOKE ALL ON FUNCTION guard_push_quality_golden_participant_update() FROM PUBLIC;
REVOKE ALL ON FUNCTION validate_push_quality_golden_source_insert() FROM PUBLIC;
REVOKE ALL ON FUNCTION guard_push_quality_golden_source_update() FROM PUBLIC;
REVOKE ALL ON FUNCTION validate_push_quality_golden_overlap_review_insert() FROM PUBLIC;
REVOKE ALL ON FUNCTION guard_push_quality_golden_program_update() FROM PUBLIC;
REVOKE ALL ON FUNCTION require_push_quality_golden_program_event() FROM PUBLIC;

DO $push_quality_golden_function_acl$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_runtime') THEN
        REVOKE EXECUTE ON FUNCTION validate_push_quality_golden_program_insert()
            FROM qa_runtime;
        REVOKE EXECUTE ON FUNCTION validate_push_quality_golden_plan_insert()
            FROM qa_runtime;
        REVOKE EXECUTE ON FUNCTION guard_push_quality_golden_plan_update()
            FROM qa_runtime;
        REVOKE EXECUTE ON FUNCTION validate_push_quality_golden_participant_insert()
            FROM qa_runtime;
        REVOKE EXECUTE ON FUNCTION guard_push_quality_golden_participant_update()
            FROM qa_runtime;
        REVOKE EXECUTE ON FUNCTION validate_push_quality_golden_source_insert()
            FROM qa_runtime;
        REVOKE EXECUTE ON FUNCTION guard_push_quality_golden_source_update()
            FROM qa_runtime;
        REVOKE EXECUTE ON FUNCTION validate_push_quality_golden_overlap_review_insert()
            FROM qa_runtime;
        REVOKE EXECUTE ON FUNCTION guard_push_quality_golden_program_update()
            FROM qa_runtime;
        REVOKE EXECUTE ON FUNCTION require_push_quality_golden_program_event()
            FROM qa_runtime;
    END IF;
END
$push_quality_golden_function_acl$;

COMMENT ON TABLE push_quality_golden_programs IS
    'One fail-closed all-LLM Golden corpus program bound to an exact immutable profile publication.';
COMMENT ON TABLE push_quality_golden_evaluator_plans IS
    'Exact production LLM evaluator bindings, human risk decisions and statistical readiness for one shared Golden corpus.';
COMMENT ON TABLE push_quality_golden_program_participants IS
    'Four distinct active LOCAL HUMAN roles: two blind reviewers, adjudicator and QA lead.';
COMMENT ON TABLE push_quality_golden_source_items IS
    'Raw-text-free candidate corpus manifest; encrypted locator plus exact and normalized hashes only.';
COMMENT ON TABLE push_quality_golden_overlap_reviews IS
    'Append-only human dispositions for near-duplicate candidates; exact and normalized duplicates cannot be overridden.';
COMMENT ON TABLE push_quality_golden_program_events IS
    'Append-only evidence journal with exactly one event for every Golden program revision.';
