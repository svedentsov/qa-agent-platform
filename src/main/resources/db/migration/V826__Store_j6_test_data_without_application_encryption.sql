-- The local installation has no J6 datasets or frozen lifecycle documents.
-- Never discard ciphertext or silently rewrite a frozen receipt in another installation.
LOCK TABLE agent_j6_local_datasets IN ACCESS EXCLUSIVE MODE;

DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM agent_j6_local_datasets WHERE encrypted_payload IS NOT NULL)
       OR EXISTS (SELECT 1 FROM agent_j6_verified_test_data_specs)
       OR EXISTS (SELECT 1 FROM agent_test_data_lifecycle_documents)
       OR EXISTS (SELECT 1 FROM agent_j6_local_operation_reservations) THEN
        RAISE EXCEPTION 'J6_PLAINTEXT_CUTOVER_REQUIRES_VERIFIED_LEGACY_MIGRATION'
            USING ERRCODE = '55000';
    END IF;
END;
$$;

ALTER TABLE agent_j6_local_datasets DROP COLUMN encryption_key_version;
ALTER TABLE agent_j6_local_datasets RENAME COLUMN encrypted_payload TO payload_utf8;
DROP TABLE agent_j6_local_encryption_keys;

COMMENT ON COLUMN agent_j6_local_datasets.payload_utf8 IS
    'Исходный UTF-8 JSON только в PostgreSQL, без прикладного шифрования; content_hash проверяется при чтении.';
COMMENT ON TABLE agent_j6_local_datasets IS
    'Тестовые данные J6 без прикладного шифрования. Изоляция, неизменность содержимого и retention обязательны.';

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
       OR OLD.created_at <> NEW.created_at THEN
        RAISE EXCEPTION 'J6 dataset identity is immutable' USING ERRCODE = '23514';
    END IF;
    IF NOT ((OLD.state = 'QUARANTINED' AND NEW.state IN ('STORED', 'RETENTION_CLEANED'))
        OR (OLD.state = 'STORED' AND NEW.state IN ('ISSUED', 'CLEANED', 'RETENTION_CLEANED'))
        OR (OLD.state = 'ISSUED' AND NEW.state IN ('CLEANED', 'RETENTION_CLEANED'))) THEN
        RAISE EXCEPTION 'J6 dataset state transition is invalid' USING ERRCODE = '23514';
    END IF;
    IF OLD.payload_utf8 IS NULL
       OR (NEW.state NOT IN ('CLEANED', 'RETENTION_CLEANED')
           AND OLD.payload_utf8 IS DISTINCT FROM NEW.payload_utf8) THEN
        RAISE EXCEPTION 'J6 payload cannot be replaced or restored' USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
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
    IF dataset.dataset_id IS NULL OR dataset.payload_utf8 IS NULL THEN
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
    deleted_count := deleted_count + removed + 1;

    UPDATE agent_j6_local_datasets
    SET payload_utf8 = NULL,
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
    WHERE item.dataset_id = p_dataset_id AND item.payload_utf8 IS NOT NULL;
    SELECT residual_count + COUNT(*) INTO residual_count
    FROM agent_j6_local_access_grants item WHERE item.dataset_id = p_dataset_id;
    SELECT residual_count + COUNT(*) INTO residual_count
    FROM agent_j6_local_dataset_bindings item WHERE item.dataset_id = p_dataset_id;

    RETURN QUERY SELECT deleted_count, residual_count, completed_at, target_state;
END;
$$;

REVOKE ALL ON FUNCTION purge_agent_j6_local_dataset(UUID, VARCHAR, CHAR, TIMESTAMP WITH TIME ZONE)
    FROM PUBLIC;
