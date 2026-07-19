CREATE EXTENSION IF NOT EXISTS pgcrypto;

-- Контексты J8 содержат только схему и правила. Строки набора сюда не попадают.
CREATE TABLE IF NOT EXISTS agent_j6_verified_test_data_specs
(
    plan_id                  UUID PRIMARY KEY,
    workspace_id             UUID                     NOT NULL
        REFERENCES agent_task_workspaces(id) ON DELETE RESTRICT,
    task_board_id            UUID                     NOT NULL
        REFERENCES agent_runtime_task_boards(id) ON DELETE RESTRICT,
    task_id                  UUID                     NOT NULL
        REFERENCES agent_runtime_tasks(id) ON DELETE RESTRICT,
    tenant_id                VARCHAR(120)             NOT NULL,
    project_id               UUID                     NOT NULL,
    session_id               UUID                     NOT NULL,
    schema_hash              CHAR(64)                 NOT NULL,
    constraints_hash         CHAR(64)                 NOT NULL,
    source_snapshot_hash     CHAR(64)                 NOT NULL,
    policy_hash              CHAR(64)                 NOT NULL,
    policy_action_hash       CHAR(64)                 NOT NULL,
    policy_claim_hash        CHAR(64)                 NOT NULL,
    policy_receipt_digest    CHAR(64)                 NOT NULL,
    schema_artifact_hash     CHAR(64)                 NOT NULL,
    policy_artifact_hash     CHAR(64)                 NOT NULL,
    environment_artifact_hash CHAR(64)                NOT NULL,
    authority_hash           CHAR(64)                 NOT NULL,
    data_schema_json         TEXT                     NOT NULL,
    privacy_policy_json      TEXT                     NOT NULL,
    allowed_environment_json TEXT                     NOT NULL,
    requested_at             TIMESTAMP WITH TIME ZONE NOT NULL,
    registered_at            TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT clock_timestamp(),
    CONSTRAINT chk_agent_j6_spec_hashes CHECK (
        schema_hash ~ '^[0-9a-f]{64}$'
        AND constraints_hash ~ '^[0-9a-f]{64}$'
        AND source_snapshot_hash ~ '^[0-9a-f]{64}$'
        AND policy_hash ~ '^[0-9a-f]{64}$'
        AND policy_action_hash ~ '^[0-9a-f]{64}$'
        AND policy_claim_hash ~ '^[0-9a-f]{64}$'
        AND policy_receipt_digest ~ '^[0-9a-f]{64}$'
        AND schema_artifact_hash ~ '^[0-9a-f]{64}$'
        AND policy_artifact_hash ~ '^[0-9a-f]{64}$'
        AND environment_artifact_hash ~ '^[0-9a-f]{64}$'
        AND authority_hash ~ '^[0-9a-f]{64}$'
    ),
    CONSTRAINT chk_agent_j6_spec_json CHECK (
        jsonb_typeof(data_schema_json::JSONB) = 'object'
        AND jsonb_typeof(privacy_policy_json::JSONB) = 'object'
        AND jsonb_typeof(allowed_environment_json::JSONB) = 'object'
        AND data_schema_json::JSONB #>> '{schemaHash}' = schema_hash
        AND data_schema_json::JSONB #>> '{constraintsHash}' = constraints_hash
        AND data_schema_json::JSONB #>> '{sourceSnapshotHash}' = source_snapshot_hash
        AND privacy_policy_json::JSONB #>> '{policy,policyHash}' = policy_hash
    )
);

-- Время шага фиксируется один раз. Повтор не создаёт новый документ с иным временем.
CREATE TABLE IF NOT EXISTS agent_j6_step_clocks
(
    step_id       UUID PRIMARY KEY,
    workspace_id  UUID                     NOT NULL
        REFERENCES agent_task_workspaces(id) ON DELETE RESTRICT,
    tenant_id     VARCHAR(120)             NOT NULL,
    project_id    UUID                     NOT NULL,
    session_id    UUID                     NOT NULL,
    requested_at  TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT clock_timestamp()
);

-- Бронь и завершённый ответ каждой операции находятся в одной локальной транзакции.
-- Поэтому сбой до commit не оставляет ни набор, ни ложную квитанцию, а commit даёт точный replay.
CREATE TABLE IF NOT EXISTS agent_j6_local_operation_reservations
(
    operation_id       UUID PRIMARY KEY,
    operation_kind     VARCHAR(32)              NOT NULL,
    dataset_id         UUID                     NOT NULL,
    plan_id            UUID                     NOT NULL
        REFERENCES agent_j6_verified_test_data_specs(plan_id) ON DELETE RESTRICT,
    workspace_id       UUID                     NOT NULL
        REFERENCES agent_task_workspaces(id) ON DELETE RESTRICT,
    tenant_id          VARCHAR(120)             NOT NULL,
    project_id         UUID                     NOT NULL,
    session_id         UUID                     NOT NULL,
    request_hash       CHAR(64)                 NOT NULL,
    request_json       TEXT                     NOT NULL,
    status             VARCHAR(16)              NOT NULL,
    owner_token        UUID                     NOT NULL,
    reserved_at        TIMESTAMP WITH TIME ZONE NOT NULL,
    claim_hash         CHAR(64)                 NOT NULL,
    receipt_digest     CHAR(64)                 NOT NULL UNIQUE,
    claim_json         TEXT                     NOT NULL,
    completed_at       TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uq_agent_j6_operation_payload UNIQUE
        (plan_id, operation_kind, request_hash),
    CONSTRAINT chk_agent_j6_operation_kind CHECK (
        operation_kind IN ('MATERIALIZATION', 'VALIDATION', 'STORAGE',
                           'BINDING', 'ISSUANCE', 'CLEANUP')
    ),
    CONSTRAINT chk_agent_j6_operation_complete CHECK (
        status = 'COMPLETED'
        AND completed_at >= reserved_at
        AND request_hash ~ '^[0-9a-f]{64}$'
        AND claim_hash ~ '^[0-9a-f]{64}$'
        AND receipt_digest ~ '^[0-9a-f]{64}$'
        AND jsonb_typeof(request_json::JSONB) = 'object'
        AND jsonb_typeof(claim_json::JSONB) = 'object'
    )
);

-- Ключ создаётся базой, не записывается в конфигурацию и не возвращается оркестратору.
CREATE TABLE IF NOT EXISTS agent_j6_local_encryption_keys
(
    key_version  INTEGER PRIMARY KEY,
    key_material TEXT                     NOT NULL,
    created_at   TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT clock_timestamp(),
    active       BOOLEAN                  NOT NULL DEFAULT TRUE,
    CONSTRAINT chk_agent_j6_key_material CHECK (key_material ~ '^[0-9a-f]{64}$')
);

INSERT INTO agent_j6_local_encryption_keys(key_version, key_material)
VALUES (1, encode(gen_random_bytes(32), 'hex'))
ON CONFLICT (key_version) DO NOTHING;

CREATE TABLE IF NOT EXISTS agent_j6_local_datasets
(
    dataset_id              UUID PRIMARY KEY,
    plan_id                 UUID                     NOT NULL
        REFERENCES agent_j6_verified_test_data_specs(plan_id) ON DELETE RESTRICT,
    workspace_id            UUID                     NOT NULL
        REFERENCES agent_task_workspaces(id) ON DELETE RESTRICT,
    tenant_id               VARCHAR(120)             NOT NULL,
    project_id              UUID                     NOT NULL,
    session_id              UUID                     NOT NULL,
    schema_hash             CHAR(64)                 NOT NULL,
    constraints_hash        CHAR(64)                 NOT NULL,
    source_snapshot_hash    CHAR(64)                 NOT NULL,
    content_hash            CHAR(64)                 NOT NULL,
    manifest_hash           CHAR(64)                 NOT NULL,
    row_count               BIGINT                   NOT NULL,
    deterministic_seed_hash CHAR(64)                 NOT NULL,
    quarantine_handle_hash  CHAR(64)                 NOT NULL,
    storage_handle_hash     CHAR(64),
    storage_class           VARCHAR(32),
    encryption_key_version  INTEGER                  NOT NULL
        REFERENCES agent_j6_local_encryption_keys(key_version) ON DELETE RESTRICT,
    encrypted_payload       BYTEA,
    state                   VARCHAR(32)              NOT NULL,
    retention_job_id        VARCHAR(160),
    retention_expires_at    TIMESTAMP WITH TIME ZONE,
    created_at              TIMESTAMP WITH TIME ZONE NOT NULL,
    stored_at               TIMESTAMP WITH TIME ZONE,
    issued_at               TIMESTAMP WITH TIME ZONE,
    cleaned_at              TIMESTAMP WITH TIME ZONE,
    cleanup_reason          VARCHAR(32),
    CONSTRAINT chk_agent_j6_dataset_hashes CHECK (
        schema_hash ~ '^[0-9a-f]{64}$'
        AND constraints_hash ~ '^[0-9a-f]{64}$'
        AND source_snapshot_hash ~ '^[0-9a-f]{64}$'
        AND content_hash ~ '^[0-9a-f]{64}$'
        AND manifest_hash ~ '^[0-9a-f]{64}$'
        AND deterministic_seed_hash ~ '^[0-9a-f]{64}$'
        AND quarantine_handle_hash ~ '^[0-9a-f]{64}$'
        AND (storage_handle_hash IS NULL OR storage_handle_hash ~ '^[0-9a-f]{64}$')
    ),
    CONSTRAINT chk_agent_j6_dataset_state CHECK (
        state IN ('QUARANTINED', 'STORED', 'ISSUED', 'CLEANED', 'RETENTION_CLEANED')
    ),
    CONSTRAINT chk_agent_j6_dataset_payload_state CHECK (
        (state IN ('QUARANTINED', 'STORED', 'ISSUED') AND encrypted_payload IS NOT NULL)
        OR (state IN ('CLEANED', 'RETENTION_CLEANED') AND encrypted_payload IS NULL
            AND cleaned_at IS NOT NULL AND cleanup_reason IS NOT NULL)
    ),
    CONSTRAINT chk_agent_j6_dataset_storage_state CHECK (
        state = 'QUARANTINED'
        OR (storage_handle_hash IS NOT NULL AND storage_class IS NOT NULL
            AND retention_job_id IS NOT NULL AND retention_expires_at IS NOT NULL
            AND stored_at IS NOT NULL)
    ),
    CONSTRAINT chk_agent_j6_dataset_rows CHECK (row_count > 0 AND row_count <= 10000)
);

CREATE TABLE IF NOT EXISTS agent_j6_local_dataset_bindings
(
    binding_id        UUID PRIMARY KEY,
    binding_receipt_id UUID                    NOT NULL,
    dataset_id        UUID                    NOT NULL
        REFERENCES agent_j6_local_datasets(dataset_id) ON DELETE RESTRICT,
    test_id           VARCHAR(200)            NOT NULL,
    environment_id    VARCHAR(200)            NOT NULL,
    data_alias        VARCHAR(200)            NOT NULL,
    required_schema_hash CHAR(64)              NOT NULL,
    bindings_hash     CHAR(64)                NOT NULL,
    created_at        TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uq_agent_j6_binding_target UNIQUE
        (dataset_id, test_id, environment_id, data_alias),
    CONSTRAINT chk_agent_j6_binding_hashes CHECK (
        required_schema_hash ~ '^[0-9a-f]{64}$'
        AND bindings_hash ~ '^[0-9a-f]{64}$'
    )
);

CREATE TABLE IF NOT EXISTS agent_j6_local_access_grants
(
    grant_id          UUID PRIMARY KEY,
    issuance_receipt_id UUID                  NOT NULL,
    dataset_id        UUID                    NOT NULL
        REFERENCES agent_j6_local_datasets(dataset_id) ON DELETE RESTRICT,
    binding_receipt_id UUID                   NOT NULL,
    audience_hash     CHAR(64)                NOT NULL,
    access_grant_hash CHAR(64)                NOT NULL UNIQUE,
    issued_at         TIMESTAMP WITH TIME ZONE NOT NULL,
    expires_at        TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT chk_agent_j6_grant_hashes CHECK (
        audience_hash ~ '^[0-9a-f]{64}$'
        AND access_grant_hash ~ '^[0-9a-f]{64}$'
        AND expires_at > issued_at
    )
);

CREATE TABLE IF NOT EXISTS agent_j6_cleanup_authorizations
(
    approval_id             UUID PRIMARY KEY,
    dataset_id              UUID                     NOT NULL
        REFERENCES agent_j6_local_datasets(dataset_id) ON DELETE RESTRICT,
    plan_id                 UUID                     NOT NULL,
    workspace_id            UUID                     NOT NULL,
    tenant_id               VARCHAR(120)             NOT NULL,
    project_id              UUID                     NOT NULL,
    session_id              UUID                     NOT NULL,
    action_hash             CHAR(64)                 NOT NULL UNIQUE,
    scope_hash              CHAR(64)                 NOT NULL,
    policy_hash             CHAR(64)                 NOT NULL,
    requested_by            VARCHAR(160)             NOT NULL,
    approved_by             VARCHAR(160)             NOT NULL,
    authority_snapshot_hash CHAR(64)                 NOT NULL,
    approved_at             TIMESTAMP WITH TIME ZONE NOT NULL,
    expires_at              TIMESTAMP WITH TIME ZONE NOT NULL,
    receipt_digest          CHAR(64)                 NOT NULL UNIQUE,
    used_at                 TIMESTAMP WITH TIME ZONE,
    CONSTRAINT chk_agent_j6_cleanup_authorization CHECK (
        action_hash ~ '^[0-9a-f]{64}$'
        AND scope_hash ~ '^[0-9a-f]{64}$'
        AND policy_hash ~ '^[0-9a-f]{64}$'
        AND authority_snapshot_hash ~ '^[0-9a-f]{64}$'
        AND receipt_digest ~ '^[0-9a-f]{64}$'
        AND requested_by <> approved_by
        AND expires_at > approved_at
    )
);

CREATE TABLE IF NOT EXISTS agent_j6_cleanup_queue
(
    retention_job_id    VARCHAR(160) PRIMARY KEY,
    dataset_id          UUID                     NOT NULL UNIQUE
        REFERENCES agent_j6_local_datasets(dataset_id) ON DELETE RESTRICT,
    due_at              TIMESTAMP WITH TIME ZONE NOT NULL,
    state               VARCHAR(24)              NOT NULL DEFAULT 'PENDING',
    attempt_count       INTEGER                  NOT NULL DEFAULT 0,
    next_attempt_at     TIMESTAMP WITH TIME ZONE NOT NULL,
    last_error_code     VARCHAR(160),
    cleaned_at          TIMESTAMP WITH TIME ZONE,
    cleanup_receipt_hash CHAR(64),
    CONSTRAINT chk_agent_j6_cleanup_queue_state CHECK (
        state IN ('PENDING', 'RETRY', 'CLEANED', 'JOURNEY_CLEANED')
    ),
    CONSTRAINT chk_agent_j6_cleanup_queue_attempts CHECK (
        attempt_count >= 0
        AND (cleanup_receipt_hash IS NULL OR cleanup_receipt_hash ~ '^[0-9a-f]{64}$')
    )
);

CREATE TABLE IF NOT EXISTS agent_j6_receipt_verifications
(
    verification_request_id UUID PRIMARY KEY,
    verification_kind       VARCHAR(32)              NOT NULL,
    workspace_id            UUID                     NOT NULL,
    tenant_id               VARCHAR(120)             NOT NULL,
    project_id              UUID                     NOT NULL,
    session_id              UUID                     NOT NULL,
    request_hash            CHAR(64)                 NOT NULL,
    source_receipt_digest   CHAR(64)                 NOT NULL,
    verification_json       TEXT                     NOT NULL,
    verification_hash       CHAR(64)                 NOT NULL UNIQUE,
    verified_at             TIMESTAMP WITH TIME ZONE NOT NULL,
    expires_at              TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT chk_agent_j6_verification_hashes CHECK (
        request_hash ~ '^[0-9a-f]{64}$'
        AND source_receipt_digest ~ '^[0-9a-f]{64}$'
        AND verification_hash ~ '^[0-9a-f]{64}$'
        AND jsonb_typeof(verification_json::JSONB) = 'object'
        AND expires_at > verified_at
    )
);

CREATE INDEX IF NOT EXISTS idx_agent_j6_cleanup_queue_due
    ON agent_j6_cleanup_queue(next_attempt_at, due_at, dataset_id)
    WHERE state IN ('PENDING', 'RETRY');

CREATE INDEX IF NOT EXISTS idx_agent_j6_operations_dataset
    ON agent_j6_local_operation_reservations(dataset_id, operation_kind, completed_at);

CREATE OR REPLACE FUNCTION reject_agent_j6_immutable_row_mutation()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    RAISE EXCEPTION 'J6 immutable evidence cannot be changed' USING ERRCODE = '23514';
END;
$$;

DROP TRIGGER IF EXISTS trg_agent_j6_specs_immutable ON agent_j6_verified_test_data_specs;
CREATE TRIGGER trg_agent_j6_specs_immutable
    BEFORE UPDATE OR DELETE ON agent_j6_verified_test_data_specs
    FOR EACH ROW EXECUTE FUNCTION reject_agent_j6_immutable_row_mutation();

DROP TRIGGER IF EXISTS trg_agent_j6_step_clocks_immutable ON agent_j6_step_clocks;
CREATE TRIGGER trg_agent_j6_step_clocks_immutable
    BEFORE UPDATE OR DELETE ON agent_j6_step_clocks
    FOR EACH ROW EXECUTE FUNCTION reject_agent_j6_immutable_row_mutation();

DROP TRIGGER IF EXISTS trg_agent_j6_operations_immutable ON agent_j6_local_operation_reservations;
CREATE TRIGGER trg_agent_j6_operations_immutable
    BEFORE UPDATE OR DELETE ON agent_j6_local_operation_reservations
    FOR EACH ROW EXECUTE FUNCTION reject_agent_j6_immutable_row_mutation();

DROP TRIGGER IF EXISTS trg_agent_j6_verifications_immutable ON agent_j6_receipt_verifications;
CREATE TRIGGER trg_agent_j6_verifications_immutable
    BEFORE UPDATE OR DELETE ON agent_j6_receipt_verifications
    FOR EACH ROW EXECUTE FUNCTION reject_agent_j6_immutable_row_mutation();

CREATE OR REPLACE FUNCTION validate_agent_j6_dataset_transition()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    IF OLD.dataset_id <> NEW.dataset_id OR OLD.plan_id <> NEW.plan_id
       OR OLD.workspace_id <> NEW.workspace_id OR OLD.tenant_id <> NEW.tenant_id
       OR OLD.project_id <> NEW.project_id OR OLD.session_id <> NEW.session_id
       OR OLD.schema_hash <> NEW.schema_hash OR OLD.constraints_hash <> NEW.constraints_hash
       OR OLD.source_snapshot_hash <> NEW.source_snapshot_hash
       OR OLD.content_hash <> NEW.content_hash OR OLD.manifest_hash <> NEW.manifest_hash
       OR OLD.row_count <> NEW.row_count
       OR OLD.deterministic_seed_hash <> NEW.deterministic_seed_hash
       OR OLD.quarantine_handle_hash <> NEW.quarantine_handle_hash
       OR OLD.encryption_key_version <> NEW.encryption_key_version
       OR OLD.created_at <> NEW.created_at THEN
        RAISE EXCEPTION 'J6 dataset identity is immutable' USING ERRCODE = '23514';
    END IF;
    IF NOT ((OLD.state = 'QUARANTINED' AND NEW.state IN ('STORED', 'RETENTION_CLEANED'))
        OR (OLD.state = 'STORED' AND NEW.state IN ('ISSUED', 'CLEANED', 'RETENTION_CLEANED'))
        OR (OLD.state = 'ISSUED' AND NEW.state IN ('CLEANED', 'RETENTION_CLEANED'))) THEN
        RAISE EXCEPTION 'J6 dataset state transition is invalid' USING ERRCODE = '23514';
    END IF;
    IF OLD.encrypted_payload IS NULL
       OR (NEW.state NOT IN ('CLEANED', 'RETENTION_CLEANED')
           AND OLD.encrypted_payload IS DISTINCT FROM NEW.encrypted_payload) THEN
        RAISE EXCEPTION 'J6 encrypted payload cannot be replaced or restored' USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

DROP TRIGGER IF EXISTS trg_agent_j6_dataset_transition ON agent_j6_local_datasets;
CREATE TRIGGER trg_agent_j6_dataset_transition
    BEFORE UPDATE ON agent_j6_local_datasets
    FOR EACH ROW EXECUTE FUNCTION validate_agent_j6_dataset_transition();

CREATE OR REPLACE FUNCTION read_agent_j6_quarantine_payload(
    p_dataset_id UUID,
    p_plan_id UUID,
    p_workspace_id UUID,
    p_tenant_id VARCHAR,
    p_project_id UUID,
    p_session_id UUID
)
RETURNS TEXT
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, pg_temp
AS $$
DECLARE
    payload agent_j6_local_datasets%ROWTYPE;
    secret TEXT;
BEGIN
    SELECT item.* INTO payload
    FROM agent_j6_local_datasets item
    WHERE item.dataset_id = p_dataset_id
      AND item.plan_id = p_plan_id
      AND item.workspace_id = p_workspace_id
      AND item.tenant_id = BTRIM(p_tenant_id)
      AND item.project_id = p_project_id
      AND item.session_id = p_session_id
    FOR SHARE;
    IF payload.dataset_id IS NULL OR payload.encrypted_payload IS NULL
       OR payload.state NOT IN ('QUARANTINED', 'STORED', 'ISSUED') THEN
        RAISE EXCEPTION 'J6 dataset is absent, cleaned or outside scope' USING ERRCODE = '42501';
    END IF;
    SELECT key_material INTO secret
    FROM agent_j6_local_encryption_keys
    WHERE key_version = payload.encryption_key_version AND active
    FOR SHARE;
    IF secret IS NULL THEN
        RAISE EXCEPTION 'J6 encryption key is unavailable' USING ERRCODE = '55000';
    END IF;
    RETURN pgp_sym_decrypt(payload.encrypted_payload, secret);
END;
$$;

CREATE OR REPLACE FUNCTION purge_agent_j6_local_dataset(
    p_dataset_id UUID,
    p_mode VARCHAR,
    p_action_hash CHAR(64),
    p_now TIMESTAMP WITH TIME ZONE
)
RETURNS TABLE(deleted_object_count BIGINT, residual_object_count BIGINT,
              cleaned_at TIMESTAMP WITH TIME ZONE, resulting_state VARCHAR)
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, pg_temp
AS $$
DECLARE
    dataset agent_j6_local_datasets%ROWTYPE;
    cleanup_authorization agent_j6_cleanup_authorizations%ROWTYPE;
    deleted_count BIGINT := 0;
    removed BIGINT := 0;
    residual_count BIGINT := 0;
    completed_at TIMESTAMP WITH TIME ZONE := clock_timestamp();
    target_state VARCHAR;
BEGIN
    IF p_mode NOT IN ('JOURNEY', 'RETENTION') OR p_now IS NULL THEN
        RAISE EXCEPTION 'J6 cleanup mode is invalid' USING ERRCODE = '22023';
    END IF;
    PERFORM pg_advisory_xact_lock(hashtextextended(p_dataset_id::TEXT, 395));
    SELECT item.* INTO dataset
    FROM agent_j6_local_datasets item
    WHERE item.dataset_id = p_dataset_id
    FOR UPDATE;
    IF dataset.dataset_id IS NULL OR dataset.encrypted_payload IS NULL THEN
        RAISE EXCEPTION 'J6 cleanup target is absent or already cleaned' USING ERRCODE = '23514';
    END IF;
    IF p_mode = 'JOURNEY' THEN
        IF dataset.state <> 'ISSUED' OR p_action_hash IS NULL
           OR p_action_hash !~ '^[0-9a-f]{64}$' THEN
            RAISE EXCEPTION 'J6 journey cleanup target is invalid' USING ERRCODE = '42501';
        END IF;
        SELECT item.* INTO cleanup_authorization
        FROM agent_j6_cleanup_authorizations item
        WHERE item.dataset_id = p_dataset_id AND item.action_hash = p_action_hash
        FOR UPDATE;
        IF cleanup_authorization.approval_id IS NULL OR cleanup_authorization.used_at IS NOT NULL
           OR p_now < cleanup_authorization.approved_at
           OR p_now >= cleanup_authorization.expires_at THEN
            RAISE EXCEPTION 'J6 cleanup authorization is missing, used or expired'
                USING ERRCODE = '42501';
        END IF;
        UPDATE agent_j6_cleanup_authorizations
        SET used_at = completed_at
        WHERE approval_id = cleanup_authorization.approval_id;
        target_state := 'CLEANED';
    ELSE
        IF dataset.retention_expires_at IS NULL OR p_now < dataset.retention_expires_at THEN
            RAISE EXCEPTION 'J6 retention cleanup is not due' USING ERRCODE = '22023';
        END IF;
        target_state := 'RETENTION_CLEANED';
    END IF;

    DELETE FROM agent_j6_local_access_grants WHERE dataset_id = p_dataset_id;
    GET DIAGNOSTICS removed = ROW_COUNT;
    deleted_count := deleted_count + removed;
    DELETE FROM agent_j6_local_dataset_bindings WHERE dataset_id = p_dataset_id;
    GET DIAGNOSTICS removed = ROW_COUNT;
    deleted_count := deleted_count + removed;
    deleted_count := deleted_count + 1; -- зашифрованный объект набора

    UPDATE agent_j6_local_datasets
    SET encrypted_payload = NULL,
        state = target_state,
        cleaned_at = completed_at,
        cleanup_reason = p_mode
    WHERE dataset_id = p_dataset_id;

    UPDATE agent_j6_cleanup_queue
    SET state = CASE WHEN p_mode = 'JOURNEY' THEN 'JOURNEY_CLEANED' ELSE 'CLEANED' END,
        cleaned_at = completed_at,
        attempt_count = attempt_count + 1,
        last_error_code = NULL
    WHERE dataset_id = p_dataset_id;

    SELECT COUNT(*) INTO residual_count
    FROM agent_j6_local_datasets item
    WHERE item.dataset_id = p_dataset_id AND item.encrypted_payload IS NOT NULL;
    SELECT residual_count + COUNT(*) INTO residual_count
    FROM agent_j6_local_access_grants item WHERE item.dataset_id = p_dataset_id;
    SELECT residual_count + COUNT(*) INTO residual_count
    FROM agent_j6_local_dataset_bindings item WHERE item.dataset_id = p_dataset_id;

    RETURN QUERY SELECT deleted_count, residual_count, completed_at, target_state;
END;
$$;

REVOKE ALL ON TABLE agent_j6_local_encryption_keys FROM PUBLIC;
REVOKE ALL ON FUNCTION read_agent_j6_quarantine_payload(UUID, UUID, UUID, VARCHAR, UUID, UUID)
    FROM PUBLIC;
REVOKE ALL ON FUNCTION purge_agent_j6_local_dataset(UUID, VARCHAR, CHAR, TIMESTAMP WITH TIME ZONE)
    FROM PUBLIC;

COMMENT ON TABLE agent_j6_local_datasets IS
    'Зашифрованные локальные синтетические наборы J6; после очистки остаются только отпечатки и время.';
COMMENT ON TABLE agent_j6_cleanup_queue IS
    'Страхующая очередь удаления J6: срок не может быть продлён, а сбой получает повтор.';
COMMENT ON TABLE agent_j6_local_operation_reservations IS
    'Точные завершённые брони операций J6 для безопасного повтора после сбоя.';
