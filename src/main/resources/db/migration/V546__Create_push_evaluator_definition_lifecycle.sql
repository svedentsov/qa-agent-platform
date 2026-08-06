-- Project-scoped lifecycle for Push evaluator definitions.
--
-- The executable implementation remains server-owned. Project definitions
-- may only point at an allowlisted packaged implementation key validated by
-- the application. Packaged definitions use reversible project overlays.

CREATE TABLE push_evaluator_definitions
(
    project_id UUID NOT NULL,
    evaluator_code VARCHAR(120) NOT NULL,
    implementation_key VARCHAR(120) NOT NULL,
    ownership_kind VARCHAR(24) NOT NULL,
    lifecycle_state VARCHAR(24) NOT NULL,
    restore_state VARCHAR(24),
    label VARCHAR(200) NOT NULL,
    description VARCHAR(2000) NOT NULL,
    definition_revision BIGINT NOT NULL DEFAULT 1,
    ever_bound BOOLEAN NOT NULL DEFAULT FALSE,
    ever_executed BOOLEAN NOT NULL DEFAULT FALSE,
    ever_calibrated BOOLEAN NOT NULL DEFAULT FALSE,
    created_by VARCHAR(255) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    updated_by VARCHAR(255) NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,
    archived_by VARCHAR(255),
    archived_at TIMESTAMPTZ,
    archive_reason VARCHAR(500),

    PRIMARY KEY (project_id, evaluator_code),
    CONSTRAINT fk_push_evaluator_definition_project
        FOREIGN KEY (project_id)
        REFERENCES test_case_projects(id)
        ON DELETE RESTRICT,
    CONSTRAINT chk_push_evaluator_definition_codes
        CHECK (
            evaluator_code ~ '^TOV_[A-Z0-9_]{1,116}$'
            AND implementation_key ~ '^TOV_[A-Z0-9_]{1,116}$'
        ),
    CONSTRAINT chk_push_evaluator_definition_ownership
        CHECK (
            (ownership_kind = 'PACKAGED'
                AND evaluator_code = implementation_key)
            OR
            (ownership_kind = 'PROJECT'
                AND evaluator_code <> implementation_key)
        ),
    CONSTRAINT chk_push_evaluator_definition_lifecycle
        CHECK (
            lifecycle_state IN ('DRAFT', 'ACTIVE', 'ARCHIVED')
            AND (restore_state IS NULL
                OR restore_state = ANY (
                    ARRAY['DRAFT'::VARCHAR, 'ACTIVE'::VARCHAR]
                ))
            AND (
                (lifecycle_state = 'ARCHIVED'
                    AND restore_state IS NOT NULL
                    AND archived_by IS NOT NULL
                    AND archived_at IS NOT NULL
                    AND archive_reason IS NOT NULL
                    AND btrim(archive_reason) <> '')
                OR
                (lifecycle_state <> 'ARCHIVED'
                    AND restore_state IS NULL
                    AND archived_by IS NULL
                    AND archived_at IS NULL
                    AND archive_reason IS NULL)
            )
            AND (ownership_kind <> 'PACKAGED'
                OR lifecycle_state <> 'DRAFT')
        ),
    CONSTRAINT chk_push_evaluator_definition_metadata
        CHECK (
            btrim(label) <> ''
            AND btrim(description) <> ''
            AND definition_revision > 0
            AND btrim(created_by) <> ''
            AND btrim(updated_by) <> ''
            AND updated_at >= created_at
        )
);

CREATE INDEX idx_push_evaluator_definitions_catalog
    ON push_evaluator_definitions(
        project_id, lifecycle_state, updated_at DESC, evaluator_code
    );

CREATE TABLE push_evaluator_definition_events
(
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL,
    evaluator_code VARCHAR(120) NOT NULL,
    event_type VARCHAR(40) NOT NULL,
    definition_revision BIGINT NOT NULL,
    before_json JSONB,
    after_json JSONB,
    actor_id VARCHAR(255) NOT NULL,
    reason VARCHAR(500),
    correlation_id UUID NOT NULL,
    idempotency_key_hash CHAR(64) NOT NULL,
    request_fingerprint CHAR(64) NOT NULL,
    occurred_at TIMESTAMPTZ NOT NULL,

    CONSTRAINT fk_push_evaluator_definition_event_project
        FOREIGN KEY (project_id)
        REFERENCES test_case_projects(id)
        ON DELETE RESTRICT,
    CONSTRAINT uq_push_evaluator_definition_event_idempotency
        UNIQUE (project_id, idempotency_key_hash),
    CONSTRAINT chk_push_evaluator_definition_event_type
        CHECK (event_type IN (
            'CREATED', 'METADATA_UPDATED', 'ARCHIVED', 'RESTORED',
            'DELETED', 'DELETE_REJECTED'
        )),
    CONSTRAINT chk_push_evaluator_definition_event_shape
        CHECK (
            evaluator_code ~ '^TOV_[A-Z0-9_]{1,116}$'
            AND definition_revision > 0
            AND (before_json IS NULL
                OR jsonb_typeof(before_json) = 'object')
            AND (after_json IS NULL
                OR jsonb_typeof(after_json) = 'object')
            AND btrim(actor_id) <> ''
            AND idempotency_key_hash ~ '^[0-9a-f]{64}$'
            AND request_fingerprint ~ '^[0-9a-f]{64}$'
        )
);

CREATE INDEX idx_push_evaluator_definition_events_history
    ON push_evaluator_definition_events(
        project_id, evaluator_code, occurred_at DESC, id DESC
    );

CREATE OR REPLACE FUNCTION guard_push_evaluator_definition_mutation()
RETURNS trigger
LANGUAGE plpgsql
AS $$
BEGIN
    IF TG_OP = 'DELETE' THEN
        IF OLD.ownership_kind <> 'PROJECT'
            OR OLD.lifecycle_state <> 'DRAFT'
            OR OLD.ever_bound
            OR OLD.ever_executed
            OR OLD.ever_calibrated
            OR EXISTS (
                SELECT 1
                  FROM push_evaluator_prompt_definitions prompt_definition
                 WHERE prompt_definition.project_id = OLD.project_id
                   AND prompt_definition.evaluator_code = OLD.evaluator_code
            )
        THEN
            RAISE EXCEPTION 'push evaluator definition requires archive'
                USING ERRCODE = '23514';
        END IF;
        RETURN OLD;
    END IF;

    IF NEW.project_id IS DISTINCT FROM OLD.project_id
        OR NEW.evaluator_code IS DISTINCT FROM OLD.evaluator_code
        OR NEW.implementation_key IS DISTINCT FROM OLD.implementation_key
        OR NEW.ownership_kind IS DISTINCT FROM OLD.ownership_kind
        OR NEW.created_by IS DISTINCT FROM OLD.created_by
        OR NEW.created_at IS DISTINCT FROM OLD.created_at
        OR (OLD.ever_bound AND NOT NEW.ever_bound)
        OR (OLD.ever_executed AND NOT NEW.ever_executed)
        OR (OLD.ever_calibrated AND NOT NEW.ever_calibrated)
        OR NEW.definition_revision <> OLD.definition_revision + 1
        OR NEW.updated_at < OLD.updated_at
    THEN
        RAISE EXCEPTION 'push evaluator definition mutation is invalid'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END
$$;

CREATE TRIGGER trg_push_evaluator_definitions_guarded
    BEFORE UPDATE OR DELETE ON push_evaluator_definitions
    FOR EACH ROW
    EXECUTE FUNCTION guard_push_evaluator_definition_mutation();

CREATE TRIGGER trg_push_evaluator_definition_events_append_only
    BEFORE UPDATE OR DELETE ON push_evaluator_definition_events
    FOR EACH ROW
    EXECUTE FUNCTION reject_pushquality_append_only_mutation();

REVOKE ALL ON TABLE
    push_evaluator_definitions,
    push_evaluator_definition_events
FROM PUBLIC;

DO $push_evaluator_definition_runtime_acl$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_runtime') THEN
        RETURN;
    END IF;

    REVOKE ALL PRIVILEGES ON TABLE
        push_evaluator_definitions,
        push_evaluator_definition_events
    FROM qa_runtime;

    GRANT SELECT, INSERT, UPDATE, DELETE ON TABLE
        push_evaluator_definitions
    TO qa_runtime;

    GRANT SELECT, INSERT ON TABLE
        push_evaluator_definition_events
    TO qa_runtime;
END
$push_evaluator_definition_runtime_acl$;

-- Lifecycle permissions are intentionally separate so UI capabilities and
-- mutation authorization cannot silently collapse into profile editing.
DO $push_evaluator_definition_permissions$
BEGIN
    IF to_regclass('public.iam_permissions') IS NULL THEN
        RETURN;
    END IF;

    INSERT INTO iam_permissions (
        id, code, category, name, description, risk_level, audience,
        grant_policy, direct_grant_allowed, display_order, enabled
    ) VALUES
        ('10000000-0000-0000-0000-000000000511',
         'PUSH_QUALITY_EVALUATOR_CREATE', 'PUSH_QUALITY',
         'Создание push-проверок',
         'Создание project-scoped проверок только из разрешённых серверных шаблонов.',
         'HIGH', 'HUMAN', 'ASSIGNABLE', TRUE, 711, TRUE),
        ('10000000-0000-0000-0000-000000000512',
         'PUSH_QUALITY_EVALUATOR_EDIT', 'PUSH_QUALITY',
         'Редактирование push-проверок',
         'Версионное изменение метаданных project-scoped проверок.',
         'HIGH', 'HUMAN', 'ASSIGNABLE', TRUE, 712, TRUE),
        ('10000000-0000-0000-0000-000000000513',
         'PUSH_QUALITY_EVALUATOR_ARCHIVE', 'PUSH_QUALITY',
         'Архивация push-проверок',
         'Исключение проверки из новых bindings с сохранением исторической lineage.',
         'HIGH', 'HUMAN', 'ASSIGNABLE', TRUE, 713, TRUE),
        ('10000000-0000-0000-0000-000000000514',
         'PUSH_QUALITY_EVALUATOR_RESTORE', 'PUSH_QUALITY',
         'Восстановление push-проверок',
         'Возврат архивной проверки после повторной серверной валидации.',
         'HIGH', 'HUMAN', 'ASSIGNABLE', TRUE, 714, TRUE),
        ('10000000-0000-0000-0000-000000000515',
         'PUSH_QUALITY_EVALUATOR_DELETE', 'PUSH_QUALITY',
         'Удаление черновиков push-проверок',
         'Физическое удаление только пустого никогда не использованного project draft.',
         'CRITICAL', 'HUMAN', 'ASSIGNABLE', TRUE, 715, TRUE)
    ON CONFLICT (code) DO NOTHING;

    INSERT INTO iam_permission_dependencies (
        permission_id, required_permission_id
    )
    SELECT permission.id, required.id
      FROM (VALUES
          ('PUSH_QUALITY_EVALUATOR_CREATE', 'PUSH_QUALITY_PROFILE_READ'),
          ('PUSH_QUALITY_EVALUATOR_EDIT', 'PUSH_QUALITY_PROFILE_READ'),
          ('PUSH_QUALITY_EVALUATOR_ARCHIVE', 'PUSH_QUALITY_PROFILE_READ'),
          ('PUSH_QUALITY_EVALUATOR_RESTORE', 'PUSH_QUALITY_PROFILE_READ'),
          ('PUSH_QUALITY_EVALUATOR_DELETE', 'PUSH_QUALITY_PROFILE_READ')
      ) AS edge(permission_code, required_code)
      JOIN iam_permissions permission
        ON permission.code = edge.permission_code
      JOIN iam_permissions required
        ON required.code = edge.required_code
    ON CONFLICT DO NOTHING;

    IF to_regclass('public.iam_authorization_state') IS NOT NULL THEN
        UPDATE iam_authorization_state
           SET catalog_version = GREATEST(catalog_version, 5),
               updated_at = now()
         WHERE singleton_id = 1;
    END IF;
END
$push_evaluator_definition_permissions$;

COMMENT ON TABLE push_evaluator_definitions IS
    'Project-owned Push evaluator definitions and reversible packaged overlays; executable implementations remain server-owned.';
COMMENT ON TABLE push_evaluator_definition_events IS
    'Append-only audit trail for Push evaluator definition lifecycle mutations and rejected deletes.';
