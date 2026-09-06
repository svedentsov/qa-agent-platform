-- Add a vendor-neutral, explicitly machine-operated authority branch to the
-- independent per-evaluator Golden lifecycle.  Existing HUMAN_INDEPENDENT
-- datasets and every V757-V770 human eligibility rule remain unchanged.
-- AI principals are non-interactive IAM SERVICE identities with dedicated
-- project-scoped grants; they never receive human IAM permissions or project
-- memberships.

ALTER TABLE push_quality_golden_datasets
    ADD COLUMN authority_model VARCHAR(24) NOT NULL
        DEFAULT 'HUMAN_INDEPENDENT',
    ADD COLUMN authority_manifest JSONB,
    ADD COLUMN authority_manifest_hash CHAR(64),
    ADD CONSTRAINT ck_push_quality_golden_ds_authority_v771 CHECK (
        authority_model IN ('HUMAN_INDEPENDENT', 'AI_OPERATED')
        AND (authority_manifest IS NULL
            OR jsonb_typeof(authority_manifest) = 'object')
        AND ((authority_manifest IS NULL)
            = (authority_manifest_hash IS NULL))
        AND (authority_manifest_hash IS NULL
            OR authority_manifest_hash ~ '^[0-9a-f]{64}$')
        AND (authority_manifest IS NULL
            OR authority_manifest_hash = encode(digest(
                convert_to(authority_manifest::TEXT, 'UTF8'), 'sha256'
            ), 'hex'))
        AND (authority_model <> 'HUMAN_INDEPENDENT'
            OR authority_manifest IS NULL)
    );

COMMENT ON COLUMN push_quality_golden_datasets.authority_model IS
    'HUMAN_INDEPENDENT preserves the original human-only workflow. AI_OPERATED is an explicitly machine-annotated workflow and must never be presented as human-reviewed.';
COMMENT ON COLUMN push_quality_golden_datasets.authority_manifest IS
    'Frozen, hash-bound AI principal roster and declared provider/model provenance. It contains no chain-of-thought.';

CREATE TABLE push_quality_golden_ai_principal_grants
(
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL REFERENCES test_case_projects(id)
        ON DELETE RESTRICT,
    principal_user_id UUID NOT NULL REFERENCES iam_users(id)
        ON DELETE RESTRICT,
    workflow_role VARCHAR(24) NOT NULL,
    provider VARCHAR(120) NOT NULL,
    model VARCHAR(240) NOT NULL,
    agent_profile_hash CHAR(64) NOT NULL,
    instruction_hash CHAR(64) NOT NULL,
    granted_by_user_id UUID NOT NULL REFERENCES iam_users(id)
        ON DELETE RESTRICT,
    grant_reason VARCHAR(500) NOT NULL,
    granted_at TIMESTAMPTZ NOT NULL,
    revoked_at TIMESTAMPTZ,
    revoked_by_user_id UUID REFERENCES iam_users(id) ON DELETE RESTRICT,
    revocation_reason VARCHAR(500),
    revision BIGINT NOT NULL DEFAULT 1,

    CONSTRAINT uq_push_quality_golden_ai_grant_scope_v771
        UNIQUE (id, project_id, principal_user_id, workflow_role),
    CONSTRAINT ck_push_quality_golden_ai_grant_values_v771 CHECK (
        workflow_role IN (
            'CURATOR', 'REVIEWER_A', 'REVIEWER_B', 'ADJUDICATOR',
            'QA_LEAD'
        )
        AND length(btrim(provider)) BETWEEN 1 AND 120
        AND length(btrim(model)) BETWEEN 1 AND 240
        AND agent_profile_hash ~ '^[0-9a-f]{64}$'
        AND instruction_hash ~ '^[0-9a-f]{64}$'
        AND length(btrim(grant_reason)) BETWEEN 10 AND 500
        AND revision IN (1, 2)
        AND (
            revoked_at IS NULL
            AND revoked_by_user_id IS NULL
            AND revocation_reason IS NULL
            AND revision = 1
            OR revoked_at IS NOT NULL
            AND revoked_by_user_id IS NOT NULL
            AND length(btrim(revocation_reason)) BETWEEN 10 AND 500
            AND revoked_at >= granted_at
            AND revision = 2
        )
    )
);

CREATE UNIQUE INDEX uq_push_quality_golden_ai_grant_role_v771
    ON push_quality_golden_ai_principal_grants(project_id, workflow_role)
    WHERE revoked_at IS NULL;
CREATE UNIQUE INDEX uq_push_quality_golden_ai_grant_principal_v771
    ON push_quality_golden_ai_principal_grants(project_id, principal_user_id)
    WHERE revoked_at IS NULL;

CREATE FUNCTION validate_push_quality_golden_ai_grant_v771()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    IF NEW.revoked_at IS NOT NULL
       OR NEW.revoked_by_user_id IS NOT NULL
       OR NEW.revocation_reason IS NOT NULL
       OR NEW.revision <> 1
       OR NOT EXISTS (
           SELECT 1
             FROM iam_users principal
            WHERE principal.id = NEW.principal_user_id
              AND principal.account_type = 'SERVICE'
              AND principal.identity_source = 'SERVICE'
              AND principal.status = 'ACTIVE'
              AND NOT principal.interactive_login_allowed
       ) OR EXISTS (
           SELECT 1
             FROM iam_user_roles role_grant
            WHERE role_grant.user_id = NEW.principal_user_id
       ) OR EXISTS (
           SELECT 1
             FROM iam_user_permissions permission_grant
            WHERE permission_grant.user_id = NEW.principal_user_id
       ) OR EXISTS (
           SELECT 1
             FROM project_memberships membership
            WHERE membership.user_id = NEW.principal_user_id
       ) OR NOT push_quality_golden_curator_allowed_v761(
           NEW.granted_by_user_id, NEW.project_id
       ) THEN
        RAISE EXCEPTION
            'AI Golden principal grant requires an active non-interactive SERVICE identity and an authorized human delegator'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

CREATE FUNCTION guard_push_quality_golden_ai_grant_v771()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    IF TG_OP = 'DELETE'
       OR OLD.revoked_at IS NOT NULL
       OR NEW.id IS DISTINCT FROM OLD.id
       OR NEW.project_id IS DISTINCT FROM OLD.project_id
       OR NEW.principal_user_id IS DISTINCT FROM OLD.principal_user_id
       OR NEW.workflow_role IS DISTINCT FROM OLD.workflow_role
       OR NEW.provider IS DISTINCT FROM OLD.provider
       OR NEW.model IS DISTINCT FROM OLD.model
       OR NEW.agent_profile_hash IS DISTINCT FROM OLD.agent_profile_hash
       OR NEW.instruction_hash IS DISTINCT FROM OLD.instruction_hash
       OR NEW.granted_by_user_id IS DISTINCT FROM OLD.granted_by_user_id
       OR NEW.grant_reason IS DISTINCT FROM OLD.grant_reason
       OR NEW.granted_at IS DISTINCT FROM OLD.granted_at
       OR NEW.revoked_at IS NULL
       OR NEW.revoked_by_user_id IS NULL
       OR NEW.revocation_reason IS NULL
       OR NEW.revision <> 2
       OR NOT push_quality_golden_curator_allowed_v761(
           NEW.revoked_by_user_id, NEW.project_id
       ) OR EXISTS (
           SELECT 1
             FROM push_quality_golden_dataset_participants participant
            WHERE participant.ai_principal_grant_id = OLD.id
              AND participant.project_id = OLD.project_id
              AND participant.revoked_at IS NULL
       ) THEN
        RAISE EXCEPTION
            'AI Golden principal grant is append-only and permits one authorized revocation'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_push_quality_golden_ai_grant_insert_v771
    BEFORE INSERT ON push_quality_golden_ai_principal_grants
    FOR EACH ROW EXECUTE FUNCTION
        validate_push_quality_golden_ai_grant_v771();
CREATE TRIGGER trg_push_quality_golden_ai_grant_guard_v771
    BEFORE UPDATE OR DELETE ON push_quality_golden_ai_principal_grants
    FOR EACH ROW EXECUTE FUNCTION
        guard_push_quality_golden_ai_grant_v771();

CREATE FUNCTION guard_push_quality_golden_ai_identity_v771()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    IF EXISTS (
        SELECT 1
          FROM push_quality_golden_ai_principal_grants grant_row
         WHERE grant_row.principal_user_id = OLD.id
           AND grant_row.revoked_at IS NULL
    ) AND (
        NEW.account_type <> 'SERVICE'
        OR NEW.identity_source <> 'SERVICE'
        OR NEW.status <> 'ACTIVE'
        OR NEW.interactive_login_allowed
    ) THEN
        RAISE EXCEPTION
            'Active AI Golden principal must remain an active non-interactive SERVICE identity'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

CREATE FUNCTION reject_push_quality_golden_ai_human_grant_v771()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    IF EXISTS (
        SELECT 1
          FROM push_quality_golden_ai_principal_grants grant_row
         WHERE grant_row.principal_user_id = NEW.user_id
           AND grant_row.revoked_at IS NULL
    ) THEN
        RAISE EXCEPTION
            'AI Golden principals use dedicated grants and cannot receive human roles or permissions'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_push_quality_golden_ai_identity_guard_v771
    BEFORE UPDATE OF
        account_type, identity_source, status, interactive_login_allowed
    ON iam_users
    FOR EACH ROW EXECUTE FUNCTION
        guard_push_quality_golden_ai_identity_v771();
CREATE TRIGGER trg_push_quality_golden_ai_role_reject_v771
    BEFORE INSERT OR UPDATE ON iam_user_roles
    FOR EACH ROW EXECUTE FUNCTION
        reject_push_quality_golden_ai_human_grant_v771();
CREATE TRIGGER trg_push_quality_golden_ai_permission_reject_v771
    BEFORE INSERT OR UPDATE ON iam_user_permissions
    FOR EACH ROW EXECUTE FUNCTION
        reject_push_quality_golden_ai_human_grant_v771();

ALTER TABLE push_quality_golden_dataset_participants
    ALTER COLUMN membership_id DROP NOT NULL,
    ADD COLUMN principal_type VARCHAR(16) NOT NULL DEFAULT 'HUMAN',
    ADD COLUMN ai_principal_grant_id UUID,
    ADD CONSTRAINT fk_push_quality_golden_ds_part_ai_grant_v771
        FOREIGN KEY (
            ai_principal_grant_id, project_id, participant_user_id,
            participant_role
        ) REFERENCES push_quality_golden_ai_principal_grants(
            id, project_id, principal_user_id, workflow_role
        ) ON DELETE RESTRICT,
    ADD CONSTRAINT ck_push_quality_golden_ds_part_principal_v771 CHECK (
        principal_type IN ('HUMAN', 'AI_AGENT')
        AND (
            principal_type = 'HUMAN'
            AND membership_id IS NOT NULL
            AND ai_principal_grant_id IS NULL
            OR principal_type = 'AI_AGENT'
            AND membership_id IS NULL
            AND ai_principal_grant_id IS NOT NULL
        )
    );

CREATE FUNCTION validate_push_quality_golden_ds_participant_v771()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
DECLARE
    anchor_created_by VARCHAR(255);
    participant_username VARCHAR(255);
    dataset_authority VARCHAR(24);
BEGIN
    SELECT dataset.authority_model, version.created_by, actor.username
      INTO dataset_authority, anchor_created_by, participant_username
      FROM push_quality_golden_datasets dataset
      JOIN push_evaluator_template_versions version
        ON version.id = dataset.anchor_evaluator_version_id
       AND version.evaluator_code = dataset.evaluator_code
      JOIN iam_users actor ON actor.id = NEW.participant_user_id
     WHERE dataset.id = NEW.golden_dataset_id
       AND dataset.project_id = NEW.project_id
       AND dataset.evaluator_code = NEW.evaluator_code
       AND dataset.status = 'DRAFT';

    IF dataset_authority IS NULL
       OR anchor_created_by IN (
           NEW.participant_user_id::TEXT, participant_username
       ) OR NOT push_quality_golden_curator_allowed_v761(
           NEW.assigned_by, NEW.project_id
       ) THEN
        RAISE EXCEPTION
            'Golden dataset participant requires an active DRAFT, an independent principal and an authorized human delegator'
            USING ERRCODE = '23514';
    END IF;

    IF NEW.principal_type = 'HUMAN' THEN
        IF dataset_authority <> 'HUMAN_INDEPENDENT'
           OR NEW.ai_principal_grant_id IS NOT NULL
           OR NOT EXISTS (
               SELECT 1
                 FROM project_memberships membership
                WHERE membership.id = NEW.membership_id
                  AND membership.project_id = NEW.project_id
                  AND membership.user_id = NEW.participant_user_id
                  AND membership.revoked_at IS NULL
           ) OR (
               NEW.participant_role = 'CURATOR'
               AND NOT push_quality_golden_curator_allowed_v761(
                   NEW.participant_user_id, NEW.project_id
               )
           ) OR (
               NEW.participant_role <> 'CURATOR'
               AND NOT push_quality_golden_role_allowed_v758(
                   NEW.participant_user_id, NEW.participant_role
               )
           ) THEN
            RAISE EXCEPTION
                'HUMAN_INDEPENDENT Golden participant must satisfy the original human membership and permission rules'
                USING ERRCODE = '23514';
        END IF;
    ELSIF NEW.principal_type = 'AI_AGENT' THEN
        IF dataset_authority <> 'AI_OPERATED'
           OR NEW.membership_id IS NOT NULL
           OR NOT EXISTS (
               SELECT 1
                 FROM push_quality_golden_ai_principal_grants grant_row
                 JOIN iam_users principal
                   ON principal.id = grant_row.principal_user_id
                  AND principal.account_type = 'SERVICE'
                  AND principal.identity_source = 'SERVICE'
                  AND principal.status = 'ACTIVE'
                  AND NOT principal.interactive_login_allowed
                WHERE grant_row.id = NEW.ai_principal_grant_id
                  AND grant_row.project_id = NEW.project_id
                  AND grant_row.principal_user_id
                      = NEW.participant_user_id
                  AND grant_row.workflow_role = NEW.participant_role
                  AND grant_row.revoked_at IS NULL
           ) THEN
            RAISE EXCEPTION
                'AI_OPERATED Golden participant requires its exact active AI principal grant'
                USING ERRCODE = '23514';
        END IF;
    ELSE
        RAISE EXCEPTION 'Unknown Golden principal type'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

DROP TRIGGER trg_push_quality_golden_ds_part_insert_v769
    ON push_quality_golden_dataset_participants;
CREATE TRIGGER trg_push_quality_golden_ds_part_insert_v771
    BEFORE INSERT ON push_quality_golden_dataset_participants
    FOR EACH ROW EXECUTE FUNCTION
        validate_push_quality_golden_ds_participant_v771();

CREATE FUNCTION guard_push_quality_golden_ds_participant_v771()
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
       OR NEW.principal_type IS DISTINCT FROM OLD.principal_type
       OR NEW.ai_principal_grant_id
            IS DISTINCT FROM OLD.ai_principal_grant_id
       OR NEW.revoked_at IS NULL
       OR NEW.revoked_by IS NULL
       OR NEW.revocation_reason IS NULL
       OR NEW.aggregate_revision <> 2
       OR NOT push_quality_golden_curator_allowed_v761(
           NEW.revoked_by, NEW.project_id
       ) OR NOT EXISTS (
           SELECT 1
             FROM push_quality_golden_datasets dataset
            WHERE dataset.id = OLD.golden_dataset_id
              AND dataset.project_id = OLD.project_id
              AND dataset.evaluator_code = OLD.evaluator_code
              AND dataset.status = 'DRAFT'
       ) THEN
        RAISE EXCEPTION
            'Golden dataset participant identity is immutable; only authorized DRAFT revocation is allowed'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

DROP TRIGGER trg_push_quality_golden_ds_part_update_v769
    ON push_quality_golden_dataset_participants;
CREATE TRIGGER trg_push_quality_golden_ds_part_update_v771
    BEFORE UPDATE OR DELETE ON push_quality_golden_dataset_participants
    FOR EACH ROW EXECUTE FUNCTION
        guard_push_quality_golden_ds_participant_v771();

CREATE FUNCTION push_quality_golden_ai_authority_manifest_v771(
    target_golden_dataset_id UUID
)
RETURNS JSONB
LANGUAGE sql
STABLE
AS $$
    SELECT jsonb_build_object(
        'schemaVersion', 'push-quality-golden-ai-authority-v1',
        'goldenDatasetId', dataset.id::TEXT,
        'evaluatorCode', dataset.evaluator_code,
        'authorityModel', 'AI_OPERATED',
        'assuranceModel', 'INDEPENDENT_CONTROL',
        'attestationStrength', 'DECLARED',
        'principals', COALESCE((
            SELECT jsonb_agg(jsonb_build_object(
                'grantId', participant.ai_principal_grant_id::TEXT,
                'principalUserId', participant.participant_user_id::TEXT,
                'role', participant.participant_role,
                'provider', grant_row.provider,
                'model', grant_row.model,
                'agentProfileHash', grant_row.agent_profile_hash,
                'instructionHash', grant_row.instruction_hash
            ) ORDER BY participant.participant_role)
              FROM push_quality_golden_dataset_participants participant
              JOIN push_quality_golden_ai_principal_grants grant_row
                ON grant_row.id = participant.ai_principal_grant_id
               AND grant_row.project_id = participant.project_id
               AND grant_row.principal_user_id
                   = participant.participant_user_id
               AND grant_row.workflow_role = participant.participant_role
               AND grant_row.revoked_at IS NULL
             WHERE participant.golden_dataset_id = dataset.id
               AND participant.project_id = dataset.project_id
               AND participant.principal_type = 'AI_AGENT'
               AND participant.revoked_at IS NULL
        ), '[]'::JSONB)
    )
      FROM push_quality_golden_datasets dataset
     WHERE dataset.id = target_golden_dataset_id
       AND dataset.authority_model = 'AI_OPERATED';
$$;

CREATE FUNCTION validate_push_quality_golden_ds_authority_v771()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
DECLARE
    expected_manifest JSONB;
BEGIN
    IF NEW.authority_model IS DISTINCT FROM OLD.authority_model THEN
        IF OLD.status <> 'DRAFT'
           OR NEW.status <> 'DRAFT'
           OR OLD.authority_model <> 'HUMAN_INDEPENDENT'
           OR NEW.authority_model <> 'AI_OPERATED'
           OR NEW.authority_manifest IS NOT NULL THEN
            RAISE EXCEPTION
                'Golden authority can only move forward from HUMAN_INDEPENDENT to an unconfigured AI_OPERATED DRAFT'
                USING ERRCODE = '23514';
        END IF;
    ELSIF NEW.authority_manifest IS DISTINCT FROM OLD.authority_manifest
       OR NEW.authority_manifest_hash
            IS DISTINCT FROM OLD.authority_manifest_hash THEN
        IF OLD.status <> 'DRAFT'
           OR NEW.status <> 'REGISTRY_FROZEN'
           OR NEW.authority_model <> 'AI_OPERATED'
           OR OLD.authority_manifest IS NOT NULL THEN
            RAISE EXCEPTION
                'AI Golden authority manifest is frozen exactly once with the registry'
                USING ERRCODE = '23514';
        END IF;
    END IF;

    IF NEW.authority_model = 'AI_OPERATED'
       AND NEW.status = 'REGISTRY_FROZEN'
       AND OLD.status = 'DRAFT' THEN
        expected_manifest :=
            push_quality_golden_ai_authority_manifest_v771(NEW.id);
        IF NEW.authority_manifest IS DISTINCT FROM expected_manifest
           OR (SELECT count(*)
                 FROM push_quality_golden_dataset_participants participant
                WHERE participant.golden_dataset_id = NEW.id
                  AND participant.project_id = NEW.project_id
                  AND participant.principal_type = 'AI_AGENT'
                  AND participant.revoked_at IS NULL) <> 5
           OR (SELECT count(DISTINCT participant.participant_role)
                 FROM push_quality_golden_dataset_participants participant
                WHERE participant.golden_dataset_id = NEW.id
                  AND participant.project_id = NEW.project_id
                  AND participant.principal_type = 'AI_AGENT'
                  AND participant.revoked_at IS NULL) <> 5
           OR (SELECT count(DISTINCT participant.participant_user_id)
                 FROM push_quality_golden_dataset_participants participant
                WHERE participant.golden_dataset_id = NEW.id
                  AND participant.project_id = NEW.project_id
                  AND participant.principal_type = 'AI_AGENT'
                  AND participant.revoked_at IS NULL) <> 5
           OR EXISTS (
               SELECT 1
                 FROM push_quality_golden_dataset_participants participant
                WHERE participant.golden_dataset_id = NEW.id
                  AND participant.project_id = NEW.project_id
                  AND participant.revoked_at IS NULL
                  AND participant.principal_type <> 'AI_AGENT'
           ) THEN
            RAISE EXCEPTION
                'AI_OPERATED Golden registry requires five distinct active AI_AGENT roles and its exact authority manifest'
                USING ERRCODE = '23514';
        END IF;
    ELSIF NEW.authority_model = 'HUMAN_INDEPENDENT'
       AND NEW.status = 'REGISTRY_FROZEN'
       AND OLD.status = 'DRAFT'
       AND EXISTS (
           SELECT 1
             FROM push_quality_golden_dataset_participants participant
            WHERE participant.golden_dataset_id = NEW.id
              AND participant.project_id = NEW.project_id
              AND participant.revoked_at IS NULL
              AND participant.principal_type <> 'HUMAN'
       ) THEN
        RAISE EXCEPTION
            'HUMAN_INDEPENDENT Golden registry cannot contain AI principals'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_push_quality_golden_ds_authority_v771
    BEFORE UPDATE ON push_quality_golden_datasets
    FOR EACH ROW EXECUTE FUNCTION
        validate_push_quality_golden_ds_authority_v771();

CREATE TABLE push_quality_golden_ai_execution_receipts
(
    id UUID PRIMARY KEY,
    golden_dataset_id UUID NOT NULL,
    project_id UUID NOT NULL,
    evaluator_code VARCHAR(120) NOT NULL,
    principal_grant_id UUID NOT NULL,
    principal_user_id UUID NOT NULL,
    workflow_role VARCHAR(24) NOT NULL,
    operation_type VARCHAR(48) NOT NULL,
    subject_id UUID NOT NULL,
    provider VARCHAR(120) NOT NULL,
    model VARCHAR(240) NOT NULL,
    agent_profile_hash CHAR(64) NOT NULL,
    instruction_hash CHAR(64) NOT NULL,
    input_hash CHAR(64) NOT NULL,
    output_hash CHAR(64) NOT NULL,
    trace_id VARCHAR(255) NOT NULL,
    execution_snapshot JSONB NOT NULL,
    execution_hash CHAR(64) NOT NULL,
    attestation_strength VARCHAR(24) NOT NULL,
    initiated_by_user_id UUID NOT NULL REFERENCES iam_users(id)
        ON DELETE RESTRICT,
    request_fingerprint CHAR(64) NOT NULL,
    idempotency_key_hash CHAR(64) NOT NULL,
    occurred_at TIMESTAMPTZ NOT NULL,

    CONSTRAINT uq_push_quality_golden_ai_exec_scope_v771
        UNIQUE (
            id, golden_dataset_id, project_id, evaluator_code,
            principal_user_id
        ),
    CONSTRAINT uq_push_quality_golden_ai_exec_subject_v771
        UNIQUE (golden_dataset_id, operation_type, subject_id),
    CONSTRAINT uq_push_quality_golden_ai_exec_command_v771
        UNIQUE (
            golden_dataset_id, principal_user_id,
            operation_type, idempotency_key_hash
        ),
    CONSTRAINT fk_push_quality_golden_ai_exec_dataset_v771
        FOREIGN KEY (golden_dataset_id, project_id, evaluator_code)
        REFERENCES push_quality_golden_datasets(
            id, project_id, evaluator_code
        ) ON DELETE RESTRICT,
    CONSTRAINT fk_push_quality_golden_ai_exec_grant_v771
        FOREIGN KEY (
            principal_grant_id, project_id, principal_user_id,
            workflow_role
        ) REFERENCES push_quality_golden_ai_principal_grants(
            id, project_id, principal_user_id, workflow_role
        ) ON DELETE RESTRICT,
    CONSTRAINT ck_push_quality_golden_ai_exec_values_v771 CHECK (
        workflow_role IN (
            'CURATOR', 'REVIEWER_A', 'REVIEWER_B', 'ADJUDICATOR',
            'QA_LEAD'
        )
        AND operation_type IN (
            'IMPORT_CORPUS', 'REVIEW_OVERLAP', 'ATTEST_CORPUS',
            'FREEZE_REGISTRY', 'FREEZE_CORPUS', 'START_WAVE',
            'SUBMIT_VOTE',
            'ADJUDICATE', 'ASSESS_READINESS', 'MATERIALIZE_RELEASE',
            'DECIDE_COMPATIBILITY', 'VERIFY_INDEPENDENT_CONTROL',
            'DECIDE_RELEASE'
        )
        AND (
            workflow_role = 'CURATOR'
            AND operation_type IN (
                'FREEZE_REGISTRY', 'IMPORT_CORPUS', 'REVIEW_OVERLAP',
                'ATTEST_CORPUS', 'FREEZE_CORPUS', 'START_WAVE',
                'ASSESS_READINESS', 'MATERIALIZE_RELEASE'
            )
            OR workflow_role IN ('REVIEWER_A', 'REVIEWER_B')
            AND operation_type = 'SUBMIT_VOTE'
            OR workflow_role = 'ADJUDICATOR'
            AND operation_type = 'ADJUDICATE'
            OR workflow_role = 'QA_LEAD'
            AND operation_type IN (
                'DECIDE_COMPATIBILITY',
                'VERIFY_INDEPENDENT_CONTROL', 'DECIDE_RELEASE'
            )
        )
        AND length(btrim(provider)) BETWEEN 1 AND 120
        AND length(btrim(model)) BETWEEN 1 AND 240
        AND agent_profile_hash ~ '^[0-9a-f]{64}$'
        AND instruction_hash ~ '^[0-9a-f]{64}$'
        AND input_hash ~ '^[0-9a-f]{64}$'
        AND output_hash ~ '^[0-9a-f]{64}$'
        AND length(btrim(trace_id)) BETWEEN 1 AND 255
        AND jsonb_typeof(execution_snapshot) = 'object'
        AND execution_hash ~ '^[0-9a-f]{64}$'
        AND execution_hash = encode(digest(
            convert_to(execution_snapshot::TEXT, 'UTF8'), 'sha256'
        ), 'hex')
        AND attestation_strength IN ('DECLARED', 'RUNTIME_VERIFIED')
        AND request_fingerprint ~ '^[0-9a-f]{64}$'
        AND idempotency_key_hash ~ '^[0-9a-f]{64}$'
    )
);

CREATE INDEX ix_push_quality_golden_ai_exec_trace_v771
    ON push_quality_golden_ai_execution_receipts(
        project_id, trace_id, occurred_at DESC, id
    );

CREATE FUNCTION validate_push_quality_golden_ai_execution_v771()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
DECLARE
    expected_snapshot JSONB;
BEGIN
    SELECT jsonb_build_object(
               'schemaVersion',
                   'push-quality-golden-ai-execution-receipt-v1',
               'goldenDatasetId', NEW.golden_dataset_id::TEXT,
               'evaluatorCode', NEW.evaluator_code,
               'principalGrantId', NEW.principal_grant_id::TEXT,
               'principalUserId', NEW.principal_user_id::TEXT,
               'workflowRole', NEW.workflow_role,
               'operationType', NEW.operation_type,
               'subjectId', NEW.subject_id::TEXT,
               'provider', grant_row.provider,
               'model', grant_row.model,
               'agentProfileHash', grant_row.agent_profile_hash,
               'instructionHash', grant_row.instruction_hash,
               'inputHash', NEW.input_hash,
               'outputHash', NEW.output_hash,
               'traceId', NEW.trace_id,
               'attestationStrength', NEW.attestation_strength,
               'initiatedByUserId', NEW.initiated_by_user_id::TEXT
           )
      INTO expected_snapshot
      FROM push_quality_golden_datasets dataset
      JOIN push_quality_golden_dataset_participants participant
        ON participant.golden_dataset_id = dataset.id
       AND participant.project_id = dataset.project_id
       AND participant.evaluator_code = dataset.evaluator_code
       AND participant.participant_user_id = NEW.principal_user_id
       AND participant.participant_role = NEW.workflow_role
       AND participant.principal_type = 'AI_AGENT'
       AND participant.ai_principal_grant_id = NEW.principal_grant_id
       AND participant.revoked_at IS NULL
      JOIN push_quality_golden_ai_principal_grants grant_row
        ON grant_row.id = participant.ai_principal_grant_id
       AND grant_row.project_id = participant.project_id
       AND grant_row.principal_user_id = participant.participant_user_id
       AND grant_row.workflow_role = participant.participant_role
       AND grant_row.revoked_at IS NULL
      JOIN iam_users principal
        ON principal.id = participant.participant_user_id
       AND principal.account_type = 'SERVICE'
       AND principal.identity_source = 'SERVICE'
       AND principal.status = 'ACTIVE'
       AND NOT principal.interactive_login_allowed
     WHERE dataset.id = NEW.golden_dataset_id
       AND dataset.project_id = NEW.project_id
       AND dataset.evaluator_code = NEW.evaluator_code
       AND dataset.authority_model = 'AI_OPERATED'
       AND NEW.provider = grant_row.provider
       AND NEW.model = grant_row.model
       AND NEW.agent_profile_hash = grant_row.agent_profile_hash
       AND NEW.instruction_hash = grant_row.instruction_hash
       AND NEW.occurred_at >= grant_row.granted_at
       AND NEW.occurred_at >= participant.assigned_at
       AND push_quality_golden_curator_allowed_v761(
           NEW.initiated_by_user_id, NEW.project_id
       );

    IF expected_snapshot IS NULL
       OR NEW.execution_snapshot IS DISTINCT FROM expected_snapshot THEN
        RAISE EXCEPTION
            'AI Golden execution requires an exact active AI_AGENT grant, human delegation and sealed provenance snapshot'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_push_quality_golden_ai_exec_insert_v771
    BEFORE INSERT ON push_quality_golden_ai_execution_receipts
    FOR EACH ROW EXECUTE FUNCTION
        validate_push_quality_golden_ai_execution_v771();
CREATE TRIGGER trg_push_quality_golden_ai_exec_immutable_v771
    BEFORE UPDATE OR DELETE ON push_quality_golden_ai_execution_receipts
    FOR EACH ROW EXECUTE FUNCTION
        reject_push_quality_golden_ds_mutation_v769();

CREATE FUNCTION push_quality_golden_ai_execution_exists_v771(
    target_golden_dataset_id UUID,
    target_principal_user_id UUID,
    target_workflow_role VARCHAR,
    target_operation_type VARCHAR,
    target_subject_id UUID,
    target_output_hash CHAR(64)
)
RETURNS BOOLEAN
LANGUAGE sql
STABLE
AS $$
    SELECT EXISTS (
        SELECT 1
          FROM push_quality_golden_ai_execution_receipts receipt
          JOIN push_quality_golden_ai_principal_grants grant_row
            ON grant_row.id = receipt.principal_grant_id
           AND grant_row.project_id = receipt.project_id
           AND grant_row.principal_user_id = receipt.principal_user_id
           AND grant_row.workflow_role = receipt.workflow_role
           AND grant_row.revoked_at IS NULL
         WHERE receipt.golden_dataset_id = target_golden_dataset_id
           AND receipt.principal_user_id = target_principal_user_id
           AND receipt.workflow_role = target_workflow_role
           AND receipt.operation_type = target_operation_type
           AND receipt.subject_id = target_subject_id
           AND receipt.output_hash = target_output_hash
    );
$$;

CREATE FUNCTION push_quality_golden_record_ai_execution_v771(
    target_receipt_id UUID,
    target_golden_dataset_id UUID,
    target_project_id UUID,
    target_evaluator_code TEXT,
    target_principal_grant_id UUID,
    target_operation_type TEXT,
    target_subject_id UUID,
    target_input_hash TEXT,
    target_output_hash TEXT,
    target_trace_id TEXT,
    target_attestation_strength TEXT,
    target_initiated_by_user_id UUID,
    target_request_fingerprint TEXT,
    target_idempotency_key_hash TEXT,
    target_occurred_at TIMESTAMPTZ
)
RETURNS UUID
LANGUAGE plpgsql
VOLATILE
SECURITY INVOKER
SET search_path = pg_catalog, public
AS $$
DECLARE
    grant_row push_quality_golden_ai_principal_grants%ROWTYPE;
    existing push_quality_golden_ai_execution_receipts%ROWTYPE;
    canonical_snapshot JSONB;
BEGIN
    SELECT grant_value.*
      INTO grant_row
      FROM public.push_quality_golden_ai_principal_grants grant_value
      JOIN public.push_quality_golden_dataset_participants participant
        ON participant.golden_dataset_id = target_golden_dataset_id
       AND participant.project_id = grant_value.project_id
       AND participant.evaluator_code = target_evaluator_code
       AND participant.participant_user_id
           = grant_value.principal_user_id
       AND participant.participant_role = grant_value.workflow_role
       AND participant.principal_type = 'AI_AGENT'
       AND participant.ai_principal_grant_id = grant_value.id
       AND participant.revoked_at IS NULL
      JOIN public.push_quality_golden_datasets dataset
        ON dataset.id = participant.golden_dataset_id
       AND dataset.project_id = participant.project_id
       AND dataset.evaluator_code = participant.evaluator_code
       AND dataset.authority_model = 'AI_OPERATED'
     WHERE grant_value.id = target_principal_grant_id
       AND grant_value.project_id = target_project_id
       AND grant_value.revoked_at IS NULL;
    IF NOT FOUND THEN
        RAISE EXCEPTION
            'AI execution receipt requires its exact active dataset participant grant'
            USING ERRCODE = '23514';
    END IF;

    PERFORM pg_catalog.pg_advisory_xact_lock(pg_catalog.hashtextextended(
        pg_catalog.jsonb_build_array(
            target_golden_dataset_id, grant_row.principal_user_id,
            target_operation_type, target_idempotency_key_hash
        )::TEXT,
        771
    ));

    SELECT receipt.*
      INTO existing
      FROM public.push_quality_golden_ai_execution_receipts receipt
     WHERE receipt.golden_dataset_id = target_golden_dataset_id
       AND receipt.principal_user_id = grant_row.principal_user_id
       AND receipt.operation_type = target_operation_type
       AND receipt.idempotency_key_hash
           = target_idempotency_key_hash;
    IF FOUND THEN
        IF existing.id <> target_receipt_id
           OR existing.project_id <> target_project_id
           OR existing.evaluator_code <> target_evaluator_code
           OR existing.principal_grant_id <> target_principal_grant_id
           OR existing.subject_id <> target_subject_id
           OR existing.input_hash <> target_input_hash
           OR existing.output_hash <> target_output_hash
           OR existing.request_fingerprint <> target_request_fingerprint
           OR existing.attestation_strength
                <> target_attestation_strength
           OR existing.initiated_by_user_id
                <> target_initiated_by_user_id THEN
            RAISE EXCEPTION
                'AI execution idempotency key was reused for a different sealed subject'
                USING ERRCODE = '23505';
        END IF;
        RETURN existing.id;
    END IF;

    canonical_snapshot := pg_catalog.jsonb_build_object(
        'schemaVersion', 'push-quality-golden-ai-execution-receipt-v1',
        'goldenDatasetId', target_golden_dataset_id::TEXT,
        'evaluatorCode', target_evaluator_code,
        'principalGrantId', target_principal_grant_id::TEXT,
        'principalUserId', grant_row.principal_user_id::TEXT,
        'workflowRole', grant_row.workflow_role,
        'operationType', target_operation_type,
        'subjectId', target_subject_id::TEXT,
        'provider', grant_row.provider,
        'model', grant_row.model,
        'agentProfileHash', grant_row.agent_profile_hash,
        'instructionHash', grant_row.instruction_hash,
        'inputHash', target_input_hash,
        'outputHash', target_output_hash,
        'traceId', target_trace_id,
        'attestationStrength', target_attestation_strength,
        'initiatedByUserId', target_initiated_by_user_id::TEXT
    );

    INSERT INTO public.push_quality_golden_ai_execution_receipts (
        id, golden_dataset_id, project_id, evaluator_code,
        principal_grant_id, principal_user_id, workflow_role,
        operation_type, subject_id, provider, model,
        agent_profile_hash, instruction_hash, input_hash, output_hash,
        trace_id, execution_snapshot, execution_hash,
        attestation_strength, initiated_by_user_id,
        request_fingerprint, idempotency_key_hash, occurred_at
    ) VALUES (
        target_receipt_id, target_golden_dataset_id, target_project_id,
        target_evaluator_code, target_principal_grant_id,
        grant_row.principal_user_id, grant_row.workflow_role,
        target_operation_type, target_subject_id, grant_row.provider,
        grant_row.model, grant_row.agent_profile_hash,
        grant_row.instruction_hash, target_input_hash, target_output_hash,
        target_trace_id, canonical_snapshot,
        pg_catalog.encode(digest(
            pg_catalog.convert_to(canonical_snapshot::TEXT, 'UTF8'),
            'sha256'
        ), 'hex'),
        target_attestation_strength, target_initiated_by_user_id,
        target_request_fingerprint, target_idempotency_key_hash,
        target_occurred_at
    );
    RETURN target_receipt_id;
END;
$$;

COMMENT ON FUNCTION push_quality_golden_record_ai_execution_v771(
    UUID, UUID, UUID, TEXT, UUID, TEXT, UUID, TEXT, TEXT, TEXT,
    TEXT, UUID, TEXT, TEXT, TIMESTAMPTZ
) IS
    'SECURITY INVOKER command: insert the receipt before its subject in the same transaction. output_hash is the canonical subject_hash: registry_hash, import_manifest_hash, review_hash, evidence_hash, source_manifest_hash, selection_hash, deterministic vote hash, assessment_hash, compatibility_hash, release_hash, control_hash, or deterministic decision hash according to operation_type.';

ALTER TABLE push_quality_golden_dataset_release_candidates
    ADD COLUMN authority_model VARCHAR(24) NOT NULL
        DEFAULT 'HUMAN_INDEPENDENT',
    ADD COLUMN authority_manifest_hash CHAR(64),
    ADD COLUMN assurance_model VARCHAR(32) NOT NULL
        DEFAULT 'HUMAN_REVIEW',
    ADD COLUMN release_execution_receipt_id UUID,
    ADD CONSTRAINT fk_push_quality_golden_ds_release_ai_exec_v771
        FOREIGN KEY (
            release_execution_receipt_id, golden_dataset_id, project_id,
            evaluator_code, created_by_user_id
        ) REFERENCES push_quality_golden_ai_execution_receipts(
            id, golden_dataset_id, project_id, evaluator_code,
            principal_user_id
        ) ON DELETE RESTRICT,
    ADD CONSTRAINT ck_push_quality_golden_ds_release_authority_v771 CHECK (
        authority_model IN ('HUMAN_INDEPENDENT', 'AI_OPERATED')
        AND assurance_model IN ('HUMAN_REVIEW', 'INDEPENDENT_CONTROL')
        AND (
            authority_model = 'HUMAN_INDEPENDENT'
            AND authority_manifest_hash IS NULL
            AND assurance_model = 'HUMAN_REVIEW'
            AND release_execution_receipt_id IS NULL
            OR authority_model = 'AI_OPERATED'
            AND authority_manifest_hash ~ '^[0-9a-f]{64}$'
            AND assurance_model = 'INDEPENDENT_CONTROL'
            AND release_execution_receipt_id IS NOT NULL
        )
    );

CREATE FUNCTION validate_push_quality_golden_ds_release_authority_v771()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    IF NOT EXISTS (
        SELECT 1
          FROM push_quality_golden_datasets dataset
         WHERE dataset.id = NEW.golden_dataset_id
           AND dataset.project_id = NEW.project_id
           AND dataset.evaluator_code = NEW.evaluator_code
           AND dataset.authority_model = NEW.authority_model
           AND dataset.authority_manifest_hash
               IS NOT DISTINCT FROM NEW.authority_manifest_hash
    ) OR (
        NEW.authority_model = 'AI_OPERATED'
        AND NOT EXISTS (
            SELECT 1
              FROM push_quality_golden_ai_execution_receipts receipt
             WHERE receipt.id = NEW.release_execution_receipt_id
               AND receipt.golden_dataset_id = NEW.golden_dataset_id
               AND receipt.project_id = NEW.project_id
               AND receipt.evaluator_code = NEW.evaluator_code
               AND receipt.principal_user_id = NEW.created_by_user_id
               AND receipt.workflow_role = 'CURATOR'
               AND receipt.operation_type = 'MATERIALIZE_RELEASE'
               AND receipt.subject_id = NEW.id
               AND receipt.output_hash = NEW.release_hash
               AND receipt.request_fingerprint = NEW.request_fingerprint
               AND receipt.idempotency_key_hash
                   = NEW.idempotency_key_hash
        )
    ) THEN
        RAISE EXCEPTION
            'Golden release candidate authority does not match its dataset and execution provenance'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_push_quality_golden_ds_release_authority_v771
    BEFORE INSERT ON push_quality_golden_dataset_release_candidates
    FOR EACH ROW EXECUTE FUNCTION
        validate_push_quality_golden_ds_release_authority_v771();

CREATE TABLE push_quality_golden_dataset_ai_control_evidence
(
    id UUID PRIMARY KEY,
    candidate_id UUID NOT NULL,
    golden_dataset_id UUID NOT NULL,
    project_id UUID NOT NULL,
    evaluator_code VARCHAR(120) NOT NULL,
    anchor_evaluator_version_id UUID NOT NULL,
    test_run_id UUID NOT NULL,
    dataset_id UUID NOT NULL,
    revision_id UUID NOT NULL,
    execution_receipt_id UUID NOT NULL,
    item_count INTEGER NOT NULL,
    completed_item_count INTEGER NOT NULL,
    failed_item_count INTEGER NOT NULL,
    matched_oracle_count INTEGER NOT NULL,
    control_recommendation VARCHAR(24) NOT NULL,
    assurance_model VARCHAR(32) NOT NULL,
    attestation_strength VARCHAR(24) NOT NULL,
    control_snapshot JSONB NOT NULL,
    control_hash CHAR(64) NOT NULL,
    verified_by_user_id UUID NOT NULL REFERENCES iam_users(id)
        ON DELETE RESTRICT,
    request_fingerprint CHAR(64) NOT NULL,
    idempotency_key_hash CHAR(64) NOT NULL,
    correlation_id UUID NOT NULL,
    verified_at TIMESTAMPTZ NOT NULL,

    CONSTRAINT uq_push_quality_golden_ai_control_candidate_v771
        UNIQUE (candidate_id),
    CONSTRAINT uq_push_quality_golden_ai_control_run_v771
        UNIQUE (test_run_id),
    CONSTRAINT uq_push_quality_golden_ai_control_scope_v771
        UNIQUE (
            id, candidate_id, golden_dataset_id, project_id,
            evaluator_code, verified_by_user_id
        ),
    CONSTRAINT uq_push_quality_golden_ai_control_command_v771
        UNIQUE (
            golden_dataset_id, verified_by_user_id,
            idempotency_key_hash
        ),
    CONSTRAINT fk_push_quality_golden_ai_control_candidate_v771
        FOREIGN KEY (
            candidate_id, golden_dataset_id, project_id, evaluator_code
        ) REFERENCES push_quality_golden_dataset_release_candidates(
            id, golden_dataset_id, project_id, evaluator_code
        ) ON DELETE RESTRICT,
    CONSTRAINT fk_push_quality_golden_ai_control_run_v771
        FOREIGN KEY (test_run_id, project_id, dataset_id, revision_id)
        REFERENCES push_quality_dataset_test_runs(
            id, project_id, dataset_id, dataset_revision_id
        ) ON DELETE RESTRICT,
    CONSTRAINT fk_push_quality_golden_ai_control_anchor_v771
        FOREIGN KEY (anchor_evaluator_version_id, evaluator_code)
        REFERENCES push_evaluator_template_versions(id, evaluator_code)
        ON DELETE RESTRICT,
    CONSTRAINT fk_push_quality_golden_ai_control_exec_v771
        FOREIGN KEY (
            execution_receipt_id, golden_dataset_id, project_id,
            evaluator_code, verified_by_user_id
        ) REFERENCES push_quality_golden_ai_execution_receipts(
            id, golden_dataset_id, project_id, evaluator_code,
            principal_user_id
        ) ON DELETE RESTRICT,
    CONSTRAINT ck_push_quality_golden_ai_control_values_v771 CHECK (
        item_count >= 120
        AND completed_item_count BETWEEN 0 AND item_count
        AND failed_item_count BETWEEN 0 AND item_count
        AND matched_oracle_count BETWEEN 0 AND completed_item_count
        AND control_recommendation IN (
            'CONTROL_READY', 'CONTROL_FAILED', 'INCONCLUSIVE'
        )
        AND assurance_model = 'INDEPENDENT_CONTROL'
        AND attestation_strength IN ('DECLARED', 'RUNTIME_VERIFIED')
        AND jsonb_typeof(control_snapshot) = 'object'
        AND control_hash ~ '^[0-9a-f]{64}$'
        AND control_hash = encode(digest(
            convert_to(control_snapshot::TEXT, 'UTF8'), 'sha256'
        ), 'hex')
        AND request_fingerprint ~ '^[0-9a-f]{64}$'
        AND idempotency_key_hash ~ '^[0-9a-f]{64}$'
        AND (
            control_recommendation = 'CONTROL_READY'
            AND completed_item_count = item_count
            AND failed_item_count = 0
            AND matched_oracle_count = item_count
            OR control_recommendation <> 'CONTROL_READY'
        )
    )
);

CREATE INDEX ix_push_quality_golden_ai_control_project_v771
    ON push_quality_golden_dataset_ai_control_evidence(
        project_id, evaluator_code, verified_at DESC, id
    );

CREATE FUNCTION validate_push_quality_golden_ai_control_v771()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
DECLARE
    expected_snapshot JSONB;
    expected_recommendation VARCHAR(24);
BEGIN
    SELECT jsonb_build_object(
               'schemaVersion',
                   'push-quality-golden-ai-independent-control-v1',
               'candidateId', NEW.candidate_id::TEXT,
               'goldenDatasetId', NEW.golden_dataset_id::TEXT,
               'evaluatorCode', NEW.evaluator_code,
               'anchorEvaluatorVersionId',
                   NEW.anchor_evaluator_version_id::TEXT,
               'testRunId', NEW.test_run_id::TEXT,
               'controlDatasetId', NEW.dataset_id::TEXT,
               'controlRevisionId', NEW.revision_id::TEXT,
               'verificationExecutionReceiptId',
                   NEW.execution_receipt_id::TEXT,
               'itemCount', NEW.item_count,
               'completedItemCount', NEW.completed_item_count,
               'failedItemCount', NEW.failed_item_count,
               'matchedOracleCount', NEW.matched_oracle_count,
               'controlRecommendation', NEW.control_recommendation,
               'authorityModel', 'AI_OPERATED',
               'authorityManifestHash',
                   candidate.authority_manifest_hash,
               'assuranceModel', 'INDEPENDENT_CONTROL',
               'attestationStrength', NEW.attestation_strength,
               'verifiedByUserId', NEW.verified_by_user_id::TEXT
           ),
           CASE
               WHEN run.status = 'COMPLETED'
                AND run.completed_item_count = run.item_count
                AND run.failed_item_count = 0
                AND NEW.matched_oracle_count = run.item_count
                   THEN 'CONTROL_READY'
               WHEN run.status = 'COMPLETED'
                AND run.completed_item_count = run.item_count
                AND run.failed_item_count = 0
                   THEN 'CONTROL_FAILED'
               ELSE 'INCONCLUSIVE'
           END
      INTO expected_snapshot, expected_recommendation
      FROM push_quality_golden_dataset_release_candidates candidate
      JOIN push_quality_golden_datasets golden
        ON golden.id = candidate.golden_dataset_id
       AND golden.project_id = candidate.project_id
       AND golden.evaluator_code = candidate.evaluator_code
       AND golden.authority_model = 'AI_OPERATED'
       AND golden.authority_manifest_hash
           = candidate.authority_manifest_hash
      JOIN push_quality_golden_dataset_participants lead
        ON lead.golden_dataset_id = golden.id
       AND lead.project_id = golden.project_id
       AND lead.evaluator_code = golden.evaluator_code
       AND lead.participant_user_id = NEW.verified_by_user_id
       AND lead.participant_role = 'QA_LEAD'
       AND lead.principal_type = 'AI_AGENT'
       AND lead.revoked_at IS NULL
      JOIN push_quality_golden_ai_principal_grants grant_row
        ON grant_row.id = lead.ai_principal_grant_id
       AND grant_row.project_id = lead.project_id
       AND grant_row.principal_user_id = lead.participant_user_id
       AND grant_row.workflow_role = lead.participant_role
       AND grant_row.revoked_at IS NULL
      JOIN push_quality_datasets control_dataset
        ON control_dataset.id = NEW.dataset_id
       AND control_dataset.project_id = NEW.project_id
       AND control_dataset.purpose = 'HELD_OUT'
       AND control_dataset.status = 'ACTIVE'
      JOIN push_quality_dataset_revisions control_revision
        ON control_revision.id = NEW.revision_id
       AND control_revision.project_id = NEW.project_id
       AND control_revision.dataset_id = control_dataset.id
       AND control_revision.purpose = 'HELD_OUT'
       AND control_revision.contamination_status = 'CLEAN'
      JOIN push_quality_dataset_test_runs run
        ON run.id = NEW.test_run_id
       AND run.project_id = NEW.project_id
       AND run.dataset_id = control_dataset.id
       AND run.dataset_revision_id = control_revision.id
       AND run.purpose = 'HELD_OUT'
       AND run.status IN ('COMPLETED', 'PARTIAL')
      JOIN push_quality_dataset_test_run_bindings binding
        ON binding.run_id = run.id
       AND binding.project_id = run.project_id
       AND binding.dataset_id = run.dataset_id
       AND binding.dataset_revision_id = run.dataset_revision_id
       AND binding.evaluator_code = NEW.evaluator_code
       AND binding.evaluator_version_id
           = NEW.anchor_evaluator_version_id
      JOIN push_quality_golden_ai_execution_receipts receipt
        ON receipt.id = NEW.execution_receipt_id
       AND receipt.golden_dataset_id = NEW.golden_dataset_id
       AND receipt.project_id = NEW.project_id
       AND receipt.evaluator_code = NEW.evaluator_code
       AND receipt.principal_user_id = NEW.verified_by_user_id
       AND receipt.principal_grant_id = grant_row.id
       AND receipt.workflow_role = 'QA_LEAD'
       AND receipt.operation_type = 'VERIFY_INDEPENDENT_CONTROL'
       AND receipt.subject_id = NEW.id
       AND receipt.output_hash = NEW.control_hash
       AND receipt.input_hash = candidate.release_hash
       AND receipt.attestation_strength = NEW.attestation_strength
       AND receipt.request_fingerprint = NEW.request_fingerprint
       AND receipt.idempotency_key_hash = NEW.idempotency_key_hash
       AND receipt.occurred_at >= run.completed_at
       AND NEW.verified_at >= receipt.occurred_at
     WHERE candidate.id = NEW.candidate_id
       AND candidate.golden_dataset_id = NEW.golden_dataset_id
       AND candidate.project_id = NEW.project_id
       AND candidate.evaluator_code = NEW.evaluator_code
       AND candidate.anchor_evaluator_version_id
           = NEW.anchor_evaluator_version_id
       AND candidate.authority_model = 'AI_OPERATED'
       AND candidate.assurance_model = 'INDEPENDENT_CONTROL'
       AND candidate.dataset_id <> NEW.dataset_id
       AND candidate.revision_id <> NEW.revision_id
       AND run.item_count = NEW.item_count
       AND run.completed_item_count = NEW.completed_item_count
       AND run.failed_item_count = NEW.failed_item_count
       AND run.item_count = control_revision.item_count
       AND run.completed_item_count + run.failed_item_count = run.item_count
       AND NEW.matched_oracle_count = CASE
           WHEN COALESCE(
               run.metrics -> 'evaluators' -> NEW.evaluator_code
                   ->> 'exactDecisionMatches', ''
           ) ~ '^[0-9]+$'
           THEN (run.metrics -> 'evaluators' -> NEW.evaluator_code
               ->> 'exactDecisionMatches')::INTEGER
           ELSE -1
       END
       AND (SELECT count(*)
              FROM push_quality_dataset_test_run_items item
             WHERE item.run_id = run.id
               AND item.project_id = run.project_id
               AND item.dataset_id = run.dataset_id
               AND item.dataset_revision_id = run.dataset_revision_id)
           = run.item_count
       AND (SELECT count(*)
              FROM push_quality_dataset_test_run_bindings exact_binding
             WHERE exact_binding.run_id = run.id) = 1;

    IF expected_snapshot IS NULL
       OR NEW.control_recommendation <> expected_recommendation
       OR NEW.control_snapshot IS DISTINCT FROM expected_snapshot THEN
        RAISE EXCEPTION
            'AI Golden control evidence requires a separate CLEAN HELD_OUT exact-anchor run and sealed QA execution'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_push_quality_golden_ai_control_insert_v771
    BEFORE INSERT ON push_quality_golden_dataset_ai_control_evidence
    FOR EACH ROW EXECUTE FUNCTION
        validate_push_quality_golden_ai_control_v771();
CREATE TRIGGER trg_push_quality_golden_ai_control_immutable_v771
    BEFORE UPDATE OR DELETE
    ON push_quality_golden_dataset_ai_control_evidence
    FOR EACH ROW EXECUTE FUNCTION
        reject_push_quality_golden_ds_mutation_v769();

CREATE FUNCTION push_quality_golden_ai_control_release_eligible_v771(
    target_candidate_id UUID,
    target_qa_lead_user_id UUID
)
RETURNS BOOLEAN
LANGUAGE sql
STABLE
AS $$
    SELECT EXISTS (
        SELECT 1
          FROM push_quality_golden_dataset_ai_control_evidence control
          JOIN push_quality_golden_dataset_release_candidates candidate
            ON candidate.id = control.candidate_id
           AND candidate.golden_dataset_id = control.golden_dataset_id
           AND candidate.project_id = control.project_id
           AND candidate.evaluator_code = control.evaluator_code
           AND candidate.authority_model = 'AI_OPERATED'
           AND candidate.assurance_model = 'INDEPENDENT_CONTROL'
          JOIN push_quality_golden_dataset_participants lead
            ON lead.golden_dataset_id = control.golden_dataset_id
           AND lead.project_id = control.project_id
           AND lead.evaluator_code = control.evaluator_code
           AND lead.participant_user_id = control.verified_by_user_id
           AND lead.participant_role = 'QA_LEAD'
           AND lead.principal_type = 'AI_AGENT'
           AND lead.revoked_at IS NULL
          JOIN push_quality_golden_ai_principal_grants grant_row
            ON grant_row.id = lead.ai_principal_grant_id
           AND grant_row.project_id = lead.project_id
           AND grant_row.principal_user_id = lead.participant_user_id
           AND grant_row.workflow_role = lead.participant_role
           AND grant_row.revoked_at IS NULL
         WHERE control.candidate_id = target_candidate_id
           AND control.verified_by_user_id = target_qa_lead_user_id
           AND control.control_recommendation = 'CONTROL_READY'
           AND control.assurance_model = 'INDEPENDENT_CONTROL'
           AND control.completed_item_count = control.item_count
           AND control.failed_item_count = 0
           AND control.matched_oracle_count = control.item_count
    );
$$;

CREATE FUNCTION push_quality_golden_record_ai_control_v771(
    target_control_id UUID,
    target_candidate_id UUID,
    target_test_run_id UUID,
    target_execution_receipt_id UUID,
    target_qa_lead_grant_id UUID,
    target_trace_id TEXT,
    target_attestation_strength TEXT,
    target_initiated_by_user_id UUID,
    target_request_fingerprint TEXT,
    target_idempotency_key_hash TEXT,
    target_correlation_id UUID,
    target_verified_at TIMESTAMPTZ
)
RETURNS UUID
LANGUAGE plpgsql
VOLATILE
SECURITY INVOKER
SET search_path = pg_catalog, public
AS $$
DECLARE
    candidate_row public.push_quality_golden_dataset_release_candidates%ROWTYPE;
    run_row public.push_quality_dataset_test_runs%ROWTYPE;
    target_qa_lead_user_id UUID;
    target_control_dataset_id UUID;
    target_control_revision_id UUID;
    target_matched_oracle_count INTEGER;
    target_recommendation TEXT;
    target_snapshot JSONB;
    target_control_hash TEXT;
BEGIN
    PERFORM pg_catalog.pg_advisory_xact_lock(pg_catalog.hashtextextended(
        pg_catalog.jsonb_build_array(
            target_candidate_id, target_test_run_id,
            'RECORD_AI_CONTROL'
        )::TEXT,
        771
    ));
    SELECT candidate.*
      INTO candidate_row
      FROM public.push_quality_golden_dataset_release_candidates candidate
     WHERE candidate.id = target_candidate_id
       AND candidate.authority_model = 'AI_OPERATED'
       AND candidate.assurance_model = 'INDEPENDENT_CONTROL'
     FOR SHARE;
    IF NOT FOUND THEN
        RAISE EXCEPTION
            'AI control requires an exact AI_OPERATED release candidate'
            USING ERRCODE = '23514';
    END IF;

    SELECT run.*
      INTO run_row
      FROM public.push_quality_dataset_test_runs run
      JOIN public.push_quality_datasets dataset
        ON dataset.id = run.dataset_id
       AND dataset.project_id = run.project_id
       AND dataset.purpose = 'HELD_OUT'
       AND dataset.status = 'ACTIVE'
      JOIN public.push_quality_dataset_revisions revision
        ON revision.id = run.dataset_revision_id
       AND revision.project_id = run.project_id
       AND revision.dataset_id = run.dataset_id
       AND revision.purpose = 'HELD_OUT'
       AND revision.contamination_status = 'CLEAN'
       AND revision.item_count = run.item_count
      JOIN public.push_quality_dataset_test_run_bindings binding
        ON binding.run_id = run.id
       AND binding.project_id = run.project_id
       AND binding.dataset_id = run.dataset_id
       AND binding.dataset_revision_id = run.dataset_revision_id
       AND binding.evaluator_code = candidate_row.evaluator_code
       AND binding.evaluator_version_id
           = candidate_row.anchor_evaluator_version_id
     WHERE run.id = target_test_run_id
       AND run.project_id = candidate_row.project_id
       AND run.purpose = 'HELD_OUT'
       AND run.status IN ('COMPLETED', 'PARTIAL')
       AND run.dataset_id <> candidate_row.dataset_id
       AND run.dataset_revision_id <> candidate_row.revision_id
       AND run.completed_item_count + run.failed_item_count = run.item_count
       AND run.completed_at <= target_verified_at
       AND (SELECT count(*)
              FROM public.push_quality_dataset_test_run_bindings exact_value
             WHERE exact_value.run_id = run.id) = 1
       AND (SELECT count(*)
              FROM public.push_quality_dataset_test_run_items item
             WHERE item.run_id = run.id
               AND item.project_id = run.project_id
               AND item.dataset_id = run.dataset_id
               AND item.dataset_revision_id = run.dataset_revision_id)
           = run.item_count;
    IF NOT FOUND THEN
        RAISE EXCEPTION
            'AI control requires one terminal CLEAN HELD_OUT exact-anchor run with complete metrics'
            USING ERRCODE = '23514';
    END IF;
    target_control_dataset_id := run_row.dataset_id;
    target_control_revision_id := run_row.dataset_revision_id;
    target_matched_oracle_count := CASE
        WHEN COALESCE(
            run_row.metrics -> 'evaluators'
                -> candidate_row.evaluator_code
                ->> 'exactDecisionMatches', ''
        ) ~ '^[0-9]+$'
        THEN (run_row.metrics -> 'evaluators'
            -> candidate_row.evaluator_code
            ->> 'exactDecisionMatches')::INTEGER
        ELSE -1
    END;
    IF target_matched_oracle_count < 0 THEN
        RAISE EXCEPTION
            'AI control exact-decision metric is absent or malformed'
            USING ERRCODE = '23514';
    END IF;

    SELECT grant_row.principal_user_id
      INTO target_qa_lead_user_id
      FROM public.push_quality_golden_ai_principal_grants grant_row
      JOIN public.push_quality_golden_dataset_participants lead
        ON lead.ai_principal_grant_id = grant_row.id
       AND lead.golden_dataset_id = candidate_row.golden_dataset_id
       AND lead.project_id = candidate_row.project_id
       AND lead.evaluator_code = candidate_row.evaluator_code
       AND lead.participant_user_id = grant_row.principal_user_id
       AND lead.participant_role = 'QA_LEAD'
       AND lead.principal_type = 'AI_AGENT'
       AND lead.revoked_at IS NULL
     WHERE grant_row.id = target_qa_lead_grant_id
       AND grant_row.project_id = candidate_row.project_id
       AND grant_row.workflow_role = 'QA_LEAD'
       AND grant_row.revoked_at IS NULL;
    IF NOT FOUND THEN
        RAISE EXCEPTION 'AI control requires its exact active QA_LEAD grant'
            USING ERRCODE = '23514';
    END IF;

    target_recommendation := CASE
        WHEN run_row.status = 'COMPLETED'
         AND run_row.completed_item_count = run_row.item_count
         AND run_row.failed_item_count = 0
         AND target_matched_oracle_count = run_row.item_count
            THEN 'CONTROL_READY'
        WHEN run_row.status = 'COMPLETED'
         AND run_row.completed_item_count = run_row.item_count
         AND run_row.failed_item_count = 0
            THEN 'CONTROL_FAILED'
        ELSE 'INCONCLUSIVE'
    END;
    target_snapshot := pg_catalog.jsonb_build_object(
        'schemaVersion',
            'push-quality-golden-ai-independent-control-v1',
        'candidateId', candidate_row.id::TEXT,
        'goldenDatasetId', candidate_row.golden_dataset_id::TEXT,
        'evaluatorCode', candidate_row.evaluator_code,
        'anchorEvaluatorVersionId',
            candidate_row.anchor_evaluator_version_id::TEXT,
        'testRunId', run_row.id::TEXT,
        'controlDatasetId', target_control_dataset_id::TEXT,
        'controlRevisionId', target_control_revision_id::TEXT,
        'verificationExecutionReceiptId',
            target_execution_receipt_id::TEXT,
        'itemCount', run_row.item_count,
        'completedItemCount', run_row.completed_item_count,
        'failedItemCount', run_row.failed_item_count,
        'matchedOracleCount', target_matched_oracle_count,
        'controlRecommendation', target_recommendation,
        'authorityModel', 'AI_OPERATED',
        'authorityManifestHash', candidate_row.authority_manifest_hash,
        'assuranceModel', 'INDEPENDENT_CONTROL',
        'attestationStrength', target_attestation_strength,
        'verifiedByUserId', target_qa_lead_user_id::TEXT
    );
    target_control_hash := pg_catalog.encode(digest(
        pg_catalog.convert_to(target_snapshot::TEXT, 'UTF8'), 'sha256'
    ), 'hex');
    PERFORM public.push_quality_golden_record_ai_execution_v771(
        target_execution_receipt_id, candidate_row.golden_dataset_id,
        candidate_row.project_id, candidate_row.evaluator_code,
        target_qa_lead_grant_id, 'VERIFY_INDEPENDENT_CONTROL',
        target_control_id, candidate_row.release_hash,
        target_control_hash, target_trace_id,
        target_attestation_strength, target_initiated_by_user_id,
        target_request_fingerprint, target_idempotency_key_hash,
        target_verified_at
    );
    INSERT INTO public.push_quality_golden_dataset_ai_control_evidence (
        id, candidate_id, golden_dataset_id, project_id, evaluator_code,
        anchor_evaluator_version_id, test_run_id, dataset_id, revision_id,
        execution_receipt_id, item_count, completed_item_count,
        failed_item_count, matched_oracle_count, control_recommendation,
        assurance_model, attestation_strength, control_snapshot,
        control_hash, verified_by_user_id, request_fingerprint,
        idempotency_key_hash, correlation_id, verified_at
    ) VALUES (
        target_control_id, candidate_row.id,
        candidate_row.golden_dataset_id, candidate_row.project_id,
        candidate_row.evaluator_code,
        candidate_row.anchor_evaluator_version_id, run_row.id,
        target_control_dataset_id, target_control_revision_id,
        target_execution_receipt_id, run_row.item_count,
        run_row.completed_item_count, run_row.failed_item_count,
        target_matched_oracle_count, target_recommendation,
        'INDEPENDENT_CONTROL', target_attestation_strength,
        target_snapshot, target_control_hash, target_qa_lead_user_id,
        target_request_fingerprint, target_idempotency_key_hash,
        target_correlation_id, target_verified_at
    );
    RETURN target_control_id;
END;
$$;

COMMENT ON FUNCTION push_quality_golden_record_ai_control_v771(
    UUID, UUID, UUID, UUID, UUID, TEXT, TEXT, UUID, TEXT, TEXT, UUID,
    TIMESTAMPTZ
) IS
    'SECURITY INVOKER transaction command. Derives exact control metrics, records VERIFY_INDEPENDENT_CONTROL first, then inserts its immutable control subject.';

ALTER TABLE push_quality_golden_dataset_release_decisions
    ADD COLUMN authority_model VARCHAR(24) NOT NULL
        DEFAULT 'HUMAN_INDEPENDENT',
    ADD COLUMN control_evidence_id UUID,
    ADD COLUMN decision_execution_receipt_id UUID,
    ADD COLUMN assurance_model VARCHAR(32) NOT NULL
        DEFAULT 'HUMAN_REVIEW',
    ADD CONSTRAINT fk_push_quality_golden_ds_decision_control_v771
        FOREIGN KEY (
            control_evidence_id, candidate_id, golden_dataset_id,
            project_id, evaluator_code, qa_lead_user_id
        ) REFERENCES push_quality_golden_dataset_ai_control_evidence(
            id, candidate_id, golden_dataset_id, project_id,
            evaluator_code, verified_by_user_id
        ) ON DELETE RESTRICT,
    ADD CONSTRAINT fk_push_quality_golden_ds_decision_ai_exec_v771
        FOREIGN KEY (
            decision_execution_receipt_id, golden_dataset_id, project_id,
            evaluator_code, qa_lead_user_id
        ) REFERENCES push_quality_golden_ai_execution_receipts(
            id, golden_dataset_id, project_id, evaluator_code,
            principal_user_id
        ) ON DELETE RESTRICT,
    ADD CONSTRAINT ck_push_quality_golden_ds_decision_authority_v771 CHECK (
        authority_model IN ('HUMAN_INDEPENDENT', 'AI_OPERATED')
        AND assurance_model IN ('HUMAN_REVIEW', 'INDEPENDENT_CONTROL')
        AND (
            authority_model = 'HUMAN_INDEPENDENT'
            AND control_evidence_id IS NULL
            AND decision_execution_receipt_id IS NULL
            AND assurance_model = 'HUMAN_REVIEW'
            OR authority_model = 'AI_OPERATED'
            AND control_evidence_id IS NOT NULL
            AND decision_execution_receipt_id IS NOT NULL
            AND assurance_model = 'INDEPENDENT_CONTROL'
        )
    );

CREATE FUNCTION push_quality_golden_ai_decision_hash_v771(
    target_decision_id UUID,
    target_candidate_id UUID,
    target_golden_dataset_id UUID,
    target_evaluator_code VARCHAR,
    target_qa_lead_user_id UUID,
    target_verdict VARCHAR,
    target_rationale VARCHAR,
    target_system_recommendation VARCHAR,
    target_release_hash CHAR(64),
    target_control_evidence_id UUID,
    target_control_hash CHAR(64)
)
RETURNS CHAR(64)
LANGUAGE sql
IMMUTABLE
AS $$
    SELECT encode(digest(convert_to(jsonb_build_object(
        'schemaVersion',
            'push-quality-golden-ai-release-decision-v1',
        'decisionId', target_decision_id::TEXT,
        'candidateId', target_candidate_id::TEXT,
        'goldenDatasetId', target_golden_dataset_id::TEXT,
        'evaluatorCode', target_evaluator_code,
        'qaLeadUserId', target_qa_lead_user_id::TEXT,
        'verdict', target_verdict,
        'rationale', target_rationale,
        'systemRecommendation', target_system_recommendation,
        'releaseHash', target_release_hash,
        'controlEvidenceId', target_control_evidence_id::TEXT,
        'controlHash', target_control_hash,
        'authorityModel', 'AI_OPERATED',
        'assuranceModel', 'INDEPENDENT_CONTROL'
    )::TEXT, 'UTF8'), 'sha256'), 'hex')::CHAR(64);
$$;

DROP TRIGGER trg_push_quality_golden_ds_decision_insert_v770
    ON push_quality_golden_dataset_release_decisions;

CREATE FUNCTION validate_push_quality_golden_ds_decision_v771()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
DECLARE
    replay_type VARCHAR(24);
    recommendation VARCHAR(40);
    expected_decision_hash CHAR(64);
BEGIN
    IF NEW.authority_model = 'HUMAN_INDEPENDENT' THEN
        SELECT replay.comparison_type, replay.recommendation
          INTO replay_type, recommendation
          FROM push_quality_golden_dataset_release_candidates candidate
          JOIN push_quality_golden_dataset_participants lead
            ON lead.golden_dataset_id = candidate.golden_dataset_id
           AND lead.project_id = candidate.project_id
           AND lead.evaluator_code = candidate.evaluator_code
           AND lead.participant_role = 'QA_LEAD'
           AND lead.participant_user_id = NEW.qa_lead_user_id
           AND lead.principal_type = 'HUMAN'
           AND lead.revoked_at IS NULL
          JOIN push_quality_golden_dataset_replay_evidence replay
            ON replay.candidate_id = candidate.id
           AND replay.golden_dataset_id = candidate.golden_dataset_id
           AND replay.project_id = candidate.project_id
           AND replay.evaluator_code = candidate.evaluator_code
           AND replay.anchor_evaluator_version_id
               = candidate.anchor_evaluator_version_id
           AND replay.verified_by_user_id = NEW.qa_lead_user_id
           AND replay.request_fingerprint = NEW.request_fingerprint
           AND replay.idempotency_key_hash = NEW.idempotency_key_hash
         WHERE candidate.id = NEW.candidate_id
           AND candidate.golden_dataset_id = NEW.golden_dataset_id
           AND candidate.project_id = NEW.project_id
           AND candidate.evaluator_code = NEW.evaluator_code
           AND candidate.system_recommendation = NEW.system_recommendation
           AND candidate.release_hash = NEW.release_hash
           AND candidate.authority_model = 'HUMAN_INDEPENDENT'
           AND candidate.assurance_model = 'HUMAN_REVIEW';

        IF replay_type IS NULL THEN
            RAISE EXCEPTION
                'Human Golden decision requires its exact human QA lead, release hash and READY replay evidence'
                USING ERRCODE = '23514';
        END IF;
        IF NEW.verdict = 'APPROVED'
           AND NOT (
               replay_type = 'INITIAL_BASELINE'
               AND recommendation = 'INITIAL_BASELINE_READY'
               OR replay_type = 'PAIR'
               AND recommendation IN (
                   'IMPROVEMENT_LIKELY', 'NO_MATERIAL_CHANGE'
               )
           ) THEN
            RAISE EXCEPTION
                'Golden dataset replay recommendation blocks publication'
                USING ERRCODE = '23514';
        END IF;
    ELSE
        SELECT control.control_recommendation,
               push_quality_golden_ai_decision_hash_v771(
                   NEW.id, NEW.candidate_id, NEW.golden_dataset_id,
                   NEW.evaluator_code, NEW.qa_lead_user_id,
                   NEW.verdict, NEW.rationale,
                   NEW.system_recommendation, NEW.release_hash,
                   NEW.control_evidence_id, control.control_hash
               )
          INTO recommendation, expected_decision_hash
          FROM push_quality_golden_dataset_release_candidates candidate
          JOIN push_quality_golden_dataset_participants lead
            ON lead.golden_dataset_id = candidate.golden_dataset_id
           AND lead.project_id = candidate.project_id
           AND lead.evaluator_code = candidate.evaluator_code
           AND lead.participant_role = 'QA_LEAD'
           AND lead.participant_user_id = NEW.qa_lead_user_id
           AND lead.principal_type = 'AI_AGENT'
           AND lead.revoked_at IS NULL
          JOIN push_quality_golden_dataset_ai_control_evidence control
            ON control.id = NEW.control_evidence_id
           AND control.candidate_id = candidate.id
           AND control.golden_dataset_id = candidate.golden_dataset_id
           AND control.project_id = candidate.project_id
           AND control.evaluator_code = candidate.evaluator_code
           AND control.anchor_evaluator_version_id
               = candidate.anchor_evaluator_version_id
           AND control.verified_by_user_id = NEW.qa_lead_user_id
          JOIN push_quality_golden_ai_execution_receipts receipt
            ON receipt.id = NEW.decision_execution_receipt_id
           AND receipt.golden_dataset_id = candidate.golden_dataset_id
           AND receipt.project_id = candidate.project_id
           AND receipt.evaluator_code = candidate.evaluator_code
           AND receipt.principal_user_id = NEW.qa_lead_user_id
           AND receipt.principal_grant_id = lead.ai_principal_grant_id
           AND receipt.workflow_role = 'QA_LEAD'
           AND receipt.operation_type = 'DECIDE_RELEASE'
           AND receipt.subject_id = NEW.id
           AND receipt.input_hash = control.control_hash
           AND receipt.request_fingerprint = NEW.request_fingerprint
           AND receipt.idempotency_key_hash = NEW.idempotency_key_hash
         WHERE candidate.id = NEW.candidate_id
           AND candidate.golden_dataset_id = NEW.golden_dataset_id
           AND candidate.project_id = NEW.project_id
           AND candidate.evaluator_code = NEW.evaluator_code
           AND candidate.system_recommendation = NEW.system_recommendation
           AND candidate.release_hash = NEW.release_hash
           AND candidate.authority_model = 'AI_OPERATED'
           AND candidate.assurance_model = 'INDEPENDENT_CONTROL'
           AND (
               NEW.verdict = 'REJECTED'
               OR push_quality_golden_ai_control_release_eligible_v771(
                   candidate.id, NEW.qa_lead_user_id
               )
           )
           AND receipt.output_hash =
               push_quality_golden_ai_decision_hash_v771(
                   NEW.id, NEW.candidate_id, NEW.golden_dataset_id,
                   NEW.evaluator_code, NEW.qa_lead_user_id,
                   NEW.verdict, NEW.rationale,
                   NEW.system_recommendation, NEW.release_hash,
                   NEW.control_evidence_id, control.control_hash
               );

        IF recommendation IS NULL THEN
            RAISE EXCEPTION
                'AI Golden decision requires exact independent control and sealed QA execution evidence'
                USING ERRCODE = '23514';
        END IF;
        IF NEW.verdict = 'APPROVED'
           AND recommendation <> 'CONTROL_READY' THEN
            RAISE EXCEPTION
                'Independent control recommendation blocks publication'
                USING ERRCODE = '23514';
        END IF;
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_push_quality_golden_ds_decision_insert_v771
    BEFORE INSERT ON push_quality_golden_dataset_release_decisions
    FOR EACH ROW EXECUTE FUNCTION
        validate_push_quality_golden_ds_decision_v771();

ALTER TABLE push_quality_golden_manifest_entries
    ADD COLUMN authority_model VARCHAR(24) NOT NULL
        DEFAULT 'HUMAN_INDEPENDENT',
    ADD COLUMN authority_manifest_hash CHAR(64),
    ADD COLUMN assurance_model VARCHAR(32) NOT NULL
        DEFAULT 'HUMAN_REVIEW',
    ADD COLUMN control_evidence_hash CHAR(64),
    ADD CONSTRAINT ck_push_quality_golden_manifest_authority_v771 CHECK (
        authority_model IN ('HUMAN_INDEPENDENT', 'AI_OPERATED')
        AND assurance_model IN ('HUMAN_REVIEW', 'INDEPENDENT_CONTROL')
        AND (
            authority_model = 'HUMAN_INDEPENDENT'
            AND authority_manifest_hash IS NULL
            AND assurance_model = 'HUMAN_REVIEW'
            AND control_evidence_hash IS NULL
            OR authority_model = 'AI_OPERATED'
            AND authority_manifest_hash ~ '^[0-9a-f]{64}$'
            AND assurance_model = 'INDEPENDENT_CONTROL'
            AND control_evidence_hash ~ '^[0-9a-f]{64}$'
        )
    );

CREATE FUNCTION validate_push_quality_golden_manifest_entry_v771()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    IF NOT EXISTS (
        SELECT 1
          FROM push_quality_golden_datasets dataset
          JOIN push_quality_golden_dataset_release_candidates candidate
            ON candidate.golden_dataset_id = dataset.id
           AND candidate.project_id = dataset.project_id
           AND candidate.evaluator_code = dataset.evaluator_code
           AND candidate.anchor_evaluator_version_id
               = dataset.anchor_evaluator_version_id
           AND candidate.dataset_id = NEW.dataset_id
           AND candidate.revision_id = NEW.revision_id
           AND candidate.release_hash = NEW.release_hash
           AND candidate.authority_model = NEW.authority_model
           AND candidate.authority_manifest_hash
               IS NOT DISTINCT FROM NEW.authority_manifest_hash
           AND candidate.assurance_model = NEW.assurance_model
         WHERE dataset.id = NEW.golden_dataset_id
           AND dataset.project_id = NEW.project_id
           AND dataset.program_id = NEW.program_id
           AND dataset.evaluator_code = NEW.evaluator_code
           AND dataset.anchor_evaluator_version_id
               = NEW.anchor_evaluator_version_id
           AND dataset.status = 'PUBLISHED'
           AND dataset.authority_model = NEW.authority_model
           AND dataset.authority_manifest_hash
               IS NOT DISTINCT FROM NEW.authority_manifest_hash
           AND (
               NEW.authority_model = 'HUMAN_INDEPENDENT'
               AND NEW.control_evidence_hash IS NULL
               OR NEW.authority_model = 'AI_OPERATED'
               AND EXISTS (
                   SELECT 1
                     FROM push_quality_golden_dataset_ai_control_evidence control
                     JOIN push_quality_golden_dataset_release_decisions decision
                       ON decision.candidate_id = candidate.id
                      AND decision.golden_dataset_id
                          = candidate.golden_dataset_id
                      AND decision.project_id = candidate.project_id
                      AND decision.evaluator_code = candidate.evaluator_code
                      AND decision.control_evidence_id = control.id
                      AND decision.authority_model = 'AI_OPERATED'
                      AND decision.assurance_model = 'INDEPENDENT_CONTROL'
                      AND decision.verdict = 'APPROVED'
                    WHERE control.candidate_id = candidate.id
                      AND control.control_recommendation = 'CONTROL_READY'
                      AND control.control_hash = NEW.control_evidence_hash
               )
           )
    ) THEN
        RAISE EXCEPTION
            'Golden manifest entry authority and assurance evidence must match its exact published dataset'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_push_quality_golden_manifest_entry_insert_v771
    BEFORE INSERT ON push_quality_golden_manifest_entries
    FOR EACH ROW EXECUTE FUNCTION
        validate_push_quality_golden_manifest_entry_v771();

CREATE FUNCTION push_quality_golden_ai_vote_hash_v771(
    target_vote_id UUID,
    target_assignment_id UUID,
    target_unit_id UUID,
    target_wave_id UUID,
    target_golden_dataset_id UUID,
    target_evaluator_code TEXT,
    target_reviewer_user_id UUID,
    target_reviewer_role TEXT,
    target_vote_revision INTEGER,
    target_label TEXT,
    target_rationale TEXT,
    target_correction_of UUID
)
RETURNS CHAR(64)
LANGUAGE sql
IMMUTABLE
AS $$
    SELECT encode(digest(convert_to(jsonb_build_object(
        'schemaVersion', 'push-quality-golden-ai-vote-v1',
        'voteId', target_vote_id::TEXT,
        'assignmentId', target_assignment_id::TEXT,
        'unitId', target_unit_id::TEXT,
        'waveId', target_wave_id::TEXT,
        'goldenDatasetId', target_golden_dataset_id::TEXT,
        'evaluatorCode', target_evaluator_code,
        'reviewerUserId', target_reviewer_user_id::TEXT,
        'reviewerRole', target_reviewer_role,
        'voteRevision', target_vote_revision,
        'label', target_label,
        'rationale', target_rationale,
        'correctionOf', target_correction_of::TEXT
    )::TEXT, 'UTF8'), 'sha256'), 'hex')::CHAR(64);
$$;

CREATE FUNCTION require_push_quality_golden_ai_execution_v771()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
DECLARE
    subject JSONB := to_jsonb(NEW);
    target_dataset_id UUID;
    target_project_id UUID;
    target_evaluator_code TEXT;
    target_actor TEXT;
    target_role TEXT;
    target_operation TEXT;
    target_subject_id UUID;
    target_subject_hash TEXT;
    dataset_authority TEXT;
BEGIN
    target_dataset_id := (
        subject ->> COALESCE(NULLIF(TG_ARGV[4], ''),
            'golden_dataset_id')
    )::UUID;
    target_project_id := (subject ->> 'project_id')::UUID;
    target_evaluator_code := subject ->> 'evaluator_code';
    SELECT dataset.authority_model
      INTO dataset_authority
      FROM push_quality_golden_datasets dataset
     WHERE dataset.id = target_dataset_id
       AND dataset.project_id = target_project_id
       AND dataset.evaluator_code = target_evaluator_code;
    IF dataset_authority IS DISTINCT FROM 'AI_OPERATED' THEN
        RETURN NEW;
    END IF;

    target_actor := subject ->> TG_ARGV[2];
    target_role := CASE
        WHEN TG_ARGV[0] = '$reviewer_role'
            THEN subject ->> 'reviewer_role'
        ELSE TG_ARGV[0]
    END;
    target_operation := CASE
        WHEN TG_ARGV[1] = '$vote_operation'
             AND target_role = 'ADJUDICATOR' THEN 'ADJUDICATE'
        WHEN TG_ARGV[1] = '$vote_operation' THEN 'SUBMIT_VOTE'
        ELSE TG_ARGV[1]
    END;
    target_subject_id := (subject ->> 'id')::UUID;
    target_subject_hash := CASE
        WHEN TG_ARGV[3] = '$vote_hash' THEN
            push_quality_golden_ai_vote_hash_v771(
                target_subject_id,
                (subject ->> 'assignment_id')::UUID,
                (subject ->> 'unit_id')::UUID,
                (subject ->> 'wave_id')::UUID,
                target_dataset_id,
                target_evaluator_code,
                (subject ->> 'reviewer_id')::UUID,
                target_role,
                (subject ->> 'vote_revision')::INTEGER,
                subject ->> 'label', subject ->> 'rationale',
                (subject ->> 'correction_of')::UUID
            )::TEXT
        ELSE subject ->> TG_ARGV[3]
    END;

    IF target_subject_hash IS NULL OR NOT EXISTS (
        SELECT 1
          FROM push_quality_golden_ai_execution_receipts receipt
          JOIN iam_users principal
            ON principal.id = receipt.principal_user_id
           AND principal.account_type = 'SERVICE'
           AND principal.identity_source = 'SERVICE'
           AND principal.status = 'ACTIVE'
           AND NOT principal.interactive_login_allowed
         WHERE receipt.golden_dataset_id = target_dataset_id
           AND receipt.project_id = target_project_id
           AND receipt.evaluator_code = target_evaluator_code
           AND receipt.workflow_role = target_role
           AND receipt.operation_type = target_operation
           AND receipt.subject_id = target_subject_id
           AND receipt.output_hash = target_subject_hash
           AND target_actor IN (
               receipt.principal_user_id::TEXT, principal.username
           )
           AND (
               COALESCE(TG_ARGV[5], '') <> 'MATCH_REQUEST'
               OR receipt.request_fingerprint
                   = subject ->> 'request_fingerprint'
               AND receipt.idempotency_key_hash
                   = subject ->> 'idempotency_key_hash'
           )
    ) THEN
        RAISE EXCEPTION
            'AI_OPERATED Golden subject requires its exact prior execution receipt'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_push_quality_golden_import_ai_exec_v771
    BEFORE INSERT ON push_quality_golden_dataset_imports
    FOR EACH ROW EXECUTE FUNCTION
        require_push_quality_golden_ai_execution_v771(
            'CURATOR', 'IMPORT_CORPUS', 'imported_by_user_id',
            'import_manifest_hash', 'golden_dataset_id', 'MATCH_REQUEST'
        );
CREATE TRIGGER trg_push_quality_golden_review_ai_exec_v771
    BEFORE INSERT ON push_quality_golden_dataset_overlap_reviews
    FOR EACH ROW EXECUTE FUNCTION
        require_push_quality_golden_ai_execution_v771(
            'CURATOR', 'REVIEW_OVERLAP', 'reviewer_id',
            'review_hash', 'golden_dataset_id', ''
        );
CREATE TRIGGER trg_push_quality_golden_vote_ai_exec_v771
    BEFORE INSERT ON push_quality_golden_dataset_votes
    FOR EACH ROW EXECUTE FUNCTION
        require_push_quality_golden_ai_execution_v771(
            '$reviewer_role', '$vote_operation', 'reviewer_id',
            '$vote_hash', 'golden_dataset_id', ''
        );
CREATE TRIGGER trg_push_quality_golden_readiness_ai_exec_v771
    BEFORE INSERT ON push_quality_golden_dataset_readiness_assessments
    FOR EACH ROW EXECUTE FUNCTION
        require_push_quality_golden_ai_execution_v771(
            'CURATOR', 'ASSESS_READINESS', 'assessed_by',
            'assessment_hash', 'golden_dataset_id', 'MATCH_REQUEST'
        );
CREATE TRIGGER trg_push_quality_golden_attest_ai_exec_v771
    BEFORE INSERT ON push_quality_golden_dataset_attestations
    FOR EACH ROW EXECUTE FUNCTION
        require_push_quality_golden_ai_execution_v771(
            'CURATOR', 'ATTEST_CORPUS', 'attested_by',
            'evidence_hash', 'golden_dataset_id', 'MATCH_REQUEST'
        );
CREATE TRIGGER trg_push_quality_golden_compat_ai_exec_v771
    BEFORE INSERT ON push_quality_golden_oracle_compatibility_decisions
    FOR EACH ROW EXECUTE FUNCTION
        require_push_quality_golden_ai_execution_v771(
            'QA_LEAD', 'DECIDE_COMPATIBILITY', 'decided_by',
            'compatibility_hash', 'golden_dataset_id', ''
        );
CREATE TRIGGER trg_push_quality_golden_wave_ai_exec_v771
    BEFORE UPDATE OF status ON push_quality_golden_dataset_waves
    FOR EACH ROW
    WHEN (OLD.status IS DISTINCT FROM NEW.status AND NEW.status = 'LABELING')
    EXECUTE FUNCTION require_push_quality_golden_ai_execution_v771(
        'CURATOR', 'START_WAVE', 'updated_by',
        'selection_hash', 'golden_dataset_id', ''
    );
CREATE TRIGGER trg_push_quality_golden_corpus_freeze_ai_exec_v771
    BEFORE UPDATE OF status ON push_quality_golden_datasets
    FOR EACH ROW
    WHEN (
        OLD.status IS DISTINCT FROM NEW.status
        AND NEW.status = 'CORPUS_FROZEN'
    )
    EXECUTE FUNCTION require_push_quality_golden_ai_execution_v771(
        'CURATOR', 'FREEZE_CORPUS', 'updated_by',
        'source_manifest_hash', 'id', ''
    );

CREATE FUNCTION push_quality_golden_configure_ai_authority_v771(
    target_golden_dataset_id UUID,
    target_project_id UUID,
    target_expected_revision BIGINT,
    target_actor_user_id UUID,
    target_principals JSONB,
    target_assignment_reason TEXT,
    target_correlation_id UUID,
    target_occurred_at TIMESTAMPTZ
)
RETURNS BIGINT
LANGUAGE plpgsql
VOLATILE
SECURITY INVOKER
SET search_path = pg_catalog, public
AS $$
DECLARE
    principal JSONB;
    configured_manifest JSONB;
    configured_snapshot JSONB;
    configured_revision BIGINT;
    target_event_id UUID;
BEGIN
    IF pg_catalog.jsonb_typeof(target_principals) <> 'array'
       OR pg_catalog.jsonb_array_length(target_principals) <> 5
       OR (SELECT count(DISTINCT value ->> 'workflowRole')
             FROM pg_catalog.jsonb_array_elements(target_principals)
                  item(value)) <> 5
       OR (SELECT count(DISTINCT value ->> 'principalUserId')
             FROM pg_catalog.jsonb_array_elements(target_principals)
                  item(value)) <> 5
       OR EXISTS (
           SELECT 1
             FROM pg_catalog.jsonb_array_elements(target_principals)
                  item(value)
            WHERE value ->> 'workflowRole' NOT IN (
                'CURATOR', 'REVIEWER_A', 'REVIEWER_B',
                'ADJUDICATOR', 'QA_LEAD'
            )
               OR pg_catalog.jsonb_typeof(value) <> 'object'
       )
       OR target_assignment_reason IS NULL
       OR length(btrim(target_assignment_reason)) < 10
       OR target_correlation_id IS NULL
       OR target_occurred_at IS NULL
       OR NOT public.push_quality_golden_curator_allowed_v761(
           target_actor_user_id, target_project_id
       ) THEN
        RAISE EXCEPTION
            'AI authority configuration requires one distinct principal for each of the five roles and an authorized human delegator'
            USING ERRCODE = '23514';
    END IF;

    PERFORM pg_catalog.pg_advisory_xact_lock(pg_catalog.hashtextextended(
        pg_catalog.jsonb_build_array(
            target_project_id, target_golden_dataset_id,
            'CONFIGURE_AI_AUTHORITY'
        )::TEXT,
        771
    ));
    PERFORM 1
      FROM public.push_quality_golden_datasets dataset
     WHERE dataset.id = target_golden_dataset_id
       AND dataset.project_id = target_project_id
       AND dataset.status = 'DRAFT'
       AND dataset.authority_model = 'HUMAN_INDEPENDENT'
       AND dataset.aggregate_revision = target_expected_revision
       AND dataset.authority_manifest IS NULL
       AND NOT EXISTS (
           SELECT 1
             FROM public.push_quality_golden_dataset_participants participant
            WHERE participant.golden_dataset_id = dataset.id
              AND participant.revoked_at IS NULL
       )
     FOR UPDATE;
    IF NOT FOUND THEN
        RAISE EXCEPTION
            'AI authority configuration requires an empty exact HUMAN_INDEPENDENT DRAFT revision'
            USING ERRCODE = '40001';
    END IF;

    UPDATE public.push_quality_golden_datasets
       SET authority_model = 'AI_OPERATED',
           aggregate_revision = aggregate_revision + 1,
           updated_by = target_actor_user_id::TEXT,
           updated_at = target_occurred_at
     WHERE id = target_golden_dataset_id
       AND project_id = target_project_id
       AND aggregate_revision = target_expected_revision
    RETURNING aggregate_revision INTO configured_revision;

    FOR principal IN
        SELECT value
          FROM pg_catalog.jsonb_array_elements(target_principals) item(value)
         ORDER BY value ->> 'workflowRole'
    LOOP
        IF NOT EXISTS (
            SELECT 1
              FROM public.push_quality_golden_ai_principal_grants grant_row
             WHERE grant_row.id = (principal ->> 'grantId')::UUID
               AND grant_row.project_id = target_project_id
               AND grant_row.principal_user_id
                   = (principal ->> 'principalUserId')::UUID
               AND grant_row.workflow_role
                   = principal ->> 'workflowRole'
               AND grant_row.provider = principal ->> 'provider'
               AND grant_row.model = principal ->> 'model'
               AND grant_row.agent_profile_hash
                   = principal ->> 'agentProfileHash'
               AND grant_row.instruction_hash
                   = principal ->> 'instructionHash'
               AND grant_row.revoked_at IS NULL
        ) THEN
            INSERT INTO public.push_quality_golden_ai_principal_grants (
                id, project_id, principal_user_id, workflow_role,
                provider, model, agent_profile_hash, instruction_hash,
                granted_by_user_id, grant_reason, granted_at
            ) VALUES (
                (principal ->> 'grantId')::UUID, target_project_id,
                (principal ->> 'principalUserId')::UUID,
                principal ->> 'workflowRole', principal ->> 'provider',
                principal ->> 'model',
                principal ->> 'agentProfileHash',
                principal ->> 'instructionHash', target_actor_user_id,
                principal ->> 'grantReason', target_occurred_at
            );
        END IF;

        INSERT INTO public.push_quality_golden_dataset_participants (
            id, golden_dataset_id, project_id, evaluator_code,
            membership_id, participant_user_id, participant_role,
            assigned_by, assignment_reason, assigned_at,
            principal_type, ai_principal_grant_id
        )
        SELECT (principal ->> 'participantId')::UUID,
               dataset.id, dataset.project_id, dataset.evaluator_code,
               NULL, (principal ->> 'principalUserId')::UUID,
               principal ->> 'workflowRole', target_actor_user_id,
               target_assignment_reason, target_occurred_at,
               'AI_AGENT', (principal ->> 'grantId')::UUID
          FROM public.push_quality_golden_datasets dataset
         WHERE dataset.id = target_golden_dataset_id
           AND dataset.project_id = target_project_id;
    END LOOP;

    configured_manifest :=
        public.push_quality_golden_ai_authority_manifest_v771(
            target_golden_dataset_id
        );
    configured_snapshot := pg_catalog.jsonb_build_object(
        'schemaVersion',
            'push-quality-golden-ai-authority-configured-v1',
        'goldenDatasetId', target_golden_dataset_id::TEXT,
        'authorityModel', 'AI_OPERATED',
        'authorityManifest', configured_manifest,
        'authorityManifestHash', pg_catalog.encode(digest(
            pg_catalog.convert_to(configured_manifest::TEXT, 'UTF8'),
            'sha256'
        ), 'hex'),
        'configuredByUserId', target_actor_user_id::TEXT
    );
    target_event_id := md5(
        'v771-ai-authority-configured:'
            || target_golden_dataset_id::TEXT
    )::UUID;
    INSERT INTO public.push_quality_golden_dataset_events (
        id, golden_dataset_id, project_id, evaluator_code,
        aggregate_revision, event_type, from_status, to_status,
        event_snapshot, event_hash, actor_id, correlation_id, occurred_at
    )
    SELECT target_event_id, dataset.id, dataset.project_id,
           dataset.evaluator_code, configured_revision,
           'AI_AUTHORITY_CONFIGURED', 'DRAFT', 'DRAFT',
           configured_snapshot, pg_catalog.encode(digest(
               pg_catalog.convert_to(configured_snapshot::TEXT, 'UTF8'),
               'sha256'
           ), 'hex'), target_actor_user_id::TEXT,
           target_correlation_id, target_occurred_at
      FROM public.push_quality_golden_datasets dataset
     WHERE dataset.id = target_golden_dataset_id
       AND dataset.project_id = target_project_id;
    RETURN configured_revision;
END;
$$;

CREATE FUNCTION push_quality_golden_freeze_ai_registry_v771(
    target_golden_dataset_id UUID,
    target_project_id UUID,
    target_expected_revision BIGINT,
    target_registry_snapshot JSONB,
    target_source_cutoff_at TIMESTAMPTZ,
    target_curator_grant_id UUID,
    target_execution_receipt_id UUID,
    target_trace_id TEXT,
    target_attestation_strength TEXT,
    target_initiated_by_user_id UUID,
    target_request_fingerprint TEXT,
    target_idempotency_key_hash TEXT,
    target_event_id UUID,
    target_correlation_id UUID,
    target_occurred_at TIMESTAMPTZ
)
RETURNS BIGINT
LANGUAGE plpgsql
VOLATILE
SECURITY INVOKER
SET search_path = pg_catalog, public
AS $$
DECLARE
    computed_authority_manifest JSONB;
    computed_authority_hash TEXT;
    computed_registry_hash TEXT;
    curator_user_id UUID;
    target_evaluator_code TEXT;
    frozen_revision BIGINT;
    event_snapshot JSONB;
BEGIN
    PERFORM pg_catalog.pg_advisory_xact_lock(pg_catalog.hashtextextended(
        pg_catalog.jsonb_build_array(
            target_project_id, target_golden_dataset_id,
            'FREEZE_AI_REGISTRY'
        )::TEXT,
        771
    ));
    SELECT dataset.evaluator_code, grant_row.principal_user_id
      INTO target_evaluator_code, curator_user_id
      FROM public.push_quality_golden_datasets dataset
      JOIN public.push_quality_golden_dataset_participants participant
        ON participant.golden_dataset_id = dataset.id
       AND participant.project_id = dataset.project_id
       AND participant.evaluator_code = dataset.evaluator_code
       AND participant.participant_role = 'CURATOR'
       AND participant.principal_type = 'AI_AGENT'
       AND participant.ai_principal_grant_id = target_curator_grant_id
       AND participant.revoked_at IS NULL
      JOIN public.push_quality_golden_ai_principal_grants grant_row
        ON grant_row.id = participant.ai_principal_grant_id
       AND grant_row.project_id = participant.project_id
       AND grant_row.principal_user_id = participant.participant_user_id
       AND grant_row.workflow_role = 'CURATOR'
       AND grant_row.revoked_at IS NULL
     WHERE dataset.id = target_golden_dataset_id
       AND dataset.project_id = target_project_id
       AND dataset.authority_model = 'AI_OPERATED'
       AND dataset.status = 'DRAFT'
       AND dataset.aggregate_revision = target_expected_revision
     FOR UPDATE OF dataset;
    IF NOT FOUND THEN
        RAISE EXCEPTION
            'AI registry freeze requires the exact DRAFT revision and active CURATOR grant'
            USING ERRCODE = '40001';
    END IF;

    computed_authority_manifest :=
        public.push_quality_golden_ai_authority_manifest_v771(
            target_golden_dataset_id
        );
    computed_authority_hash := pg_catalog.encode(digest(
        pg_catalog.convert_to(
            computed_authority_manifest::TEXT, 'UTF8'
        ), 'sha256'
    ), 'hex');
    IF pg_catalog.jsonb_typeof(target_registry_snapshot) <> 'object'
       OR target_registry_snapshot ->> 'goldenDatasetId'
            <> target_golden_dataset_id::TEXT
       OR target_registry_snapshot ->> 'evaluatorCode'
            <> target_evaluator_code
       OR target_registry_snapshot ->> 'authorityModel' <> 'AI_OPERATED'
       OR target_registry_snapshot ->> 'authorityManifestHash'
            <> computed_authority_hash THEN
        RAISE EXCEPTION
            'AI registry snapshot must bind the exact dataset, evaluator and authority manifest'
            USING ERRCODE = '23514';
    END IF;
    computed_registry_hash := pg_catalog.encode(digest(
        pg_catalog.convert_to(target_registry_snapshot::TEXT, 'UTF8'),
        'sha256'
    ), 'hex');

    PERFORM public.push_quality_golden_record_ai_execution_v771(
        target_execution_receipt_id, target_golden_dataset_id,
        target_project_id, target_evaluator_code,
        target_curator_grant_id, 'FREEZE_REGISTRY',
        target_golden_dataset_id, computed_authority_hash,
        computed_registry_hash,
        target_trace_id, target_attestation_strength,
        target_initiated_by_user_id, target_request_fingerprint,
        target_idempotency_key_hash, target_occurred_at
    );

    UPDATE public.push_quality_golden_datasets
       SET status = 'REGISTRY_FROZEN',
           registry_snapshot = target_registry_snapshot,
           registry_hash = computed_registry_hash,
           source_cutoff_at = target_source_cutoff_at,
           authority_manifest = computed_authority_manifest,
           authority_manifest_hash = computed_authority_hash,
           aggregate_revision = aggregate_revision + 1,
           updated_by = curator_user_id::TEXT,
           updated_at = target_occurred_at
     WHERE id = target_golden_dataset_id
       AND project_id = target_project_id
       AND aggregate_revision = target_expected_revision
    RETURNING aggregate_revision INTO frozen_revision;
    IF NOT FOUND THEN
        RAISE EXCEPTION 'AI registry freeze lost its revision race'
            USING ERRCODE = '40001';
    END IF;

    event_snapshot := pg_catalog.jsonb_build_object(
        'schemaVersion', 'push-quality-golden-dataset-event-v1',
        'eventType', 'GOLDEN_DATASET_REGISTRY_FROZEN',
        'goldenDatasetId', target_golden_dataset_id::TEXT,
        'evaluatorCode', target_evaluator_code,
        'authorityModel', 'AI_OPERATED',
        'authorityManifestHash', computed_authority_hash,
        'registryHash', computed_registry_hash,
        'executionReceiptId', target_execution_receipt_id::TEXT,
        'sourceCutoffAt', target_source_cutoff_at
    );
    INSERT INTO public.push_quality_golden_dataset_events (
        id, golden_dataset_id, project_id, evaluator_code,
        aggregate_revision, event_type, from_status, to_status,
        event_snapshot, event_hash, actor_id, correlation_id, occurred_at
    ) VALUES (
        target_event_id, target_golden_dataset_id, target_project_id,
        target_evaluator_code, frozen_revision,
        'GOLDEN_DATASET_REGISTRY_FROZEN', 'DRAFT', 'REGISTRY_FROZEN',
        event_snapshot, pg_catalog.encode(digest(
            pg_catalog.convert_to(event_snapshot::TEXT, 'UTF8'), 'sha256'
        ), 'hex'), curator_user_id::TEXT,
        target_correlation_id, target_occurred_at
    );
    RETURN frozen_revision;
END;
$$;

COMMENT ON FUNCTION push_quality_golden_configure_ai_authority_v771(
    UUID, UUID, BIGINT, UUID, JSONB, TEXT, UUID, TIMESTAMPTZ
) IS
    'SECURITY INVOKER transaction command. Selects AI_OPERATED authority, reuses or creates the exact five project grants, assigns five distinct AI_AGENT participants and appends one configuration event.';
COMMENT ON FUNCTION push_quality_golden_freeze_ai_registry_v771(
    UUID, UUID, BIGINT, JSONB, TIMESTAMPTZ, UUID, UUID, TEXT, TEXT,
    UUID, TEXT, TEXT, UUID, UUID, TIMESTAMPTZ
) IS
    'SECURITY INVOKER transaction command. Records FREEZE_REGISTRY execution first, then freezes the exact authority and registry manifests and appends the lifecycle event without an FK cycle.';

REVOKE ALL ON TABLE
    push_quality_golden_ai_principal_grants,
    push_quality_golden_ai_execution_receipts,
    push_quality_golden_dataset_ai_control_evidence
FROM PUBLIC;

REVOKE ALL ON FUNCTION
    validate_push_quality_golden_ai_grant_v771(),
    guard_push_quality_golden_ai_grant_v771(),
    guard_push_quality_golden_ai_identity_v771(),
    reject_push_quality_golden_ai_human_grant_v771(),
    validate_push_quality_golden_ds_participant_v771(),
    guard_push_quality_golden_ds_participant_v771(),
    push_quality_golden_ai_authority_manifest_v771(UUID),
    validate_push_quality_golden_ds_authority_v771(),
    validate_push_quality_golden_ai_execution_v771(),
    push_quality_golden_ai_execution_exists_v771(
        UUID, UUID, VARCHAR, VARCHAR, UUID, CHAR
    ),
    push_quality_golden_record_ai_execution_v771(
        UUID, UUID, UUID, TEXT, UUID, TEXT, UUID, TEXT, TEXT, TEXT,
        TEXT, UUID, TEXT, TEXT, TIMESTAMPTZ
    ),
    validate_push_quality_golden_ds_release_authority_v771(),
    validate_push_quality_golden_ai_control_v771(),
    push_quality_golden_ai_control_release_eligible_v771(UUID, UUID),
    push_quality_golden_record_ai_control_v771(
        UUID, UUID, UUID, UUID, UUID, TEXT, TEXT, UUID, TEXT, TEXT,
        UUID, TIMESTAMPTZ
    ),
    push_quality_golden_ai_decision_hash_v771(
        UUID, UUID, UUID, VARCHAR, UUID, VARCHAR, VARCHAR, VARCHAR,
        CHAR, UUID, CHAR
    ),
    validate_push_quality_golden_ds_decision_v771(),
    validate_push_quality_golden_manifest_entry_v771(),
    push_quality_golden_ai_vote_hash_v771(
        UUID, UUID, UUID, UUID, UUID, TEXT, UUID, TEXT, INTEGER,
        TEXT, TEXT, UUID
    ),
    require_push_quality_golden_ai_execution_v771(),
    push_quality_golden_configure_ai_authority_v771(
        UUID, UUID, BIGINT, UUID, JSONB, TEXT, UUID, TIMESTAMPTZ
    ),
    push_quality_golden_freeze_ai_registry_v771(
        UUID, UUID, BIGINT, JSONB, TIMESTAMPTZ, UUID, UUID, TEXT,
        TEXT, UUID, TEXT, TEXT, UUID, UUID, TIMESTAMPTZ
    )
FROM PUBLIC;

DO $golden_ai_operated_v771_runtime_acl$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_runtime') THEN
        REVOKE ALL PRIVILEGES ON TABLE
            push_quality_golden_ai_principal_grants,
            push_quality_golden_ai_execution_receipts,
            push_quality_golden_dataset_ai_control_evidence
        FROM qa_runtime;
        GRANT SELECT, INSERT, UPDATE ON TABLE
            push_quality_golden_ai_principal_grants
        TO qa_runtime;
        GRANT SELECT, INSERT ON TABLE
            push_quality_golden_ai_execution_receipts,
            push_quality_golden_dataset_ai_control_evidence
        TO qa_runtime;

        REVOKE EXECUTE ON FUNCTION
            validate_push_quality_golden_ai_grant_v771(),
            guard_push_quality_golden_ai_grant_v771(),
            guard_push_quality_golden_ai_identity_v771(),
            reject_push_quality_golden_ai_human_grant_v771(),
            validate_push_quality_golden_ds_participant_v771(),
            guard_push_quality_golden_ds_participant_v771(),
            validate_push_quality_golden_ds_authority_v771(),
            validate_push_quality_golden_ai_execution_v771(),
            validate_push_quality_golden_ds_release_authority_v771(),
            validate_push_quality_golden_ai_control_v771(),
            validate_push_quality_golden_ds_decision_v771(),
            validate_push_quality_golden_manifest_entry_v771(),
            require_push_quality_golden_ai_execution_v771()
        FROM qa_runtime;
        GRANT EXECUTE ON FUNCTION
            push_quality_golden_ai_authority_manifest_v771(UUID),
            push_quality_golden_ai_execution_exists_v771(
                UUID, UUID, VARCHAR, VARCHAR, UUID, CHAR
            ),
            push_quality_golden_record_ai_execution_v771(
                UUID, UUID, UUID, TEXT, UUID, TEXT, UUID, TEXT, TEXT,
                TEXT, TEXT, UUID, TEXT, TEXT, TIMESTAMPTZ
            ),
            push_quality_golden_ai_control_release_eligible_v771(
                UUID, UUID
            ),
            push_quality_golden_record_ai_control_v771(
                UUID, UUID, UUID, UUID, UUID, TEXT, TEXT, UUID, TEXT,
                TEXT, UUID, TIMESTAMPTZ
            ),
            push_quality_golden_ai_decision_hash_v771(
                UUID, UUID, UUID, VARCHAR, UUID, VARCHAR, VARCHAR,
                VARCHAR, CHAR, UUID, CHAR
            ),
            push_quality_golden_ai_vote_hash_v771(
                UUID, UUID, UUID, UUID, UUID, TEXT, UUID, TEXT,
                INTEGER, TEXT, TEXT, UUID
            ),
            push_quality_golden_configure_ai_authority_v771(
                UUID, UUID, BIGINT, UUID, JSONB, TEXT, UUID,
                TIMESTAMPTZ
            ),
            push_quality_golden_freeze_ai_registry_v771(
                UUID, UUID, BIGINT, JSONB, TIMESTAMPTZ, UUID, UUID,
                TEXT, TEXT, UUID, TEXT, TEXT, UUID, UUID, TIMESTAMPTZ
            )
        TO qa_runtime;
    END IF;
END;
$golden_ai_operated_v771_runtime_acl$;

COMMENT ON TABLE push_quality_golden_ai_principal_grants IS
    'Project-scoped grants for five distinct non-interactive SERVICE principals. They do not create project memberships or human permissions.';
COMMENT ON TABLE push_quality_golden_ai_execution_receipts IS
    'Append-only declared or runtime-verified execution provenance. The receipt is inserted before its subject in the same transaction.';
COMMENT ON TABLE push_quality_golden_dataset_ai_control_evidence IS
    'Append-only exact-anchor evidence over a separate CLEAN HELD_OUT revision. INDEPENDENT_CONTROL is an explicit machine assurance model, never production or human review.';
COMMENT ON COLUMN
    push_quality_golden_ai_execution_receipts.output_hash IS
    'Canonical subject_hash selected by operation_type and checked again by the subject validator.';
