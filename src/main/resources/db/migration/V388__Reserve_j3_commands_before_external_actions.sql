CREATE TABLE IF NOT EXISTS agent_workspace_defect_journey_commands
(
    reservation_id                  UUID PRIMARY KEY,
    owner_token                     UUID                     NOT NULL UNIQUE,
    journey_id                      UUID                     NOT NULL,
    tenant_id                       VARCHAR(160)             NOT NULL,
    project_id                      VARCHAR(160)             NOT NULL,
    workspace_id                    UUID                     NOT NULL
        REFERENCES agent_task_workspaces(id) ON DELETE RESTRICT,
    scope_hash                      CHAR(64)                 NOT NULL,
    expected_sequence               BIGINT                   NOT NULL,
    expected_previous_snapshot_hash CHAR(64)                 NOT NULL,
    idempotency_key                 VARCHAR(160)             NOT NULL,
    command_hash                    CHAR(64)                 NOT NULL,
    requested_at                    TIMESTAMP WITH TIME ZONE NOT NULL,
    reserved_at                     TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT clock_timestamp(),
    CONSTRAINT uq_workspace_defect_command_idempotency
        UNIQUE (scope_hash, idempotency_key),
    CONSTRAINT uq_workspace_defect_command_sequence
        UNIQUE (journey_id, expected_sequence),
    CONSTRAINT chk_workspace_defect_command_sequence
        CHECK (expected_sequence > 0),
    CONSTRAINT chk_workspace_defect_command_hashes CHECK (
        scope_hash ~ '^[0-9a-f]{64}$'
        AND expected_previous_snapshot_hash ~ '^[0-9a-f]{64}$'
        AND command_hash ~ '^[0-9a-f]{64}$'
    )
);

CREATE TABLE IF NOT EXISTS agent_workspace_defect_journey_command_completions
(
    reservation_id UUID PRIMARY KEY
        REFERENCES agent_workspace_defect_journey_commands(reservation_id) ON DELETE RESTRICT,
    snapshot_hash  CHAR(64)                 NOT NULL UNIQUE
        REFERENCES agent_workspace_defect_journey_states(snapshot_hash) ON DELETE RESTRICT,
    completed_at   TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT clock_timestamp(),
    CONSTRAINT chk_workspace_defect_command_completion_hash
        CHECK (snapshot_hash ~ '^[0-9a-f]{64}$')
);

CREATE INDEX IF NOT EXISTS idx_workspace_defect_command_journey
    ON agent_workspace_defect_journey_commands(journey_id, expected_sequence);

CREATE OR REPLACE FUNCTION reserve_workspace_defect_journey_command(
    p_reservation_id UUID,
    p_owner_token UUID,
    p_journey_id UUID,
    p_tenant_id VARCHAR,
    p_project_id VARCHAR,
    p_workspace_id UUID,
    p_scope_hash CHAR(64),
    p_expected_sequence BIGINT,
    p_expected_previous_hash CHAR(64),
    p_idempotency_key VARCHAR,
    p_command_hash CHAR(64),
    p_requested_at TIMESTAMP WITH TIME ZONE
)
RETURNS TABLE(
    reservation_status VARCHAR,
    stored_reservation_id UUID,
    stored_snapshot_hash CHAR(64)
)
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, pg_temp
AS $$
DECLARE
    existing_row agent_workspace_defect_journey_commands%ROWTYPE;
    occupied_slot agent_workspace_defect_journey_commands%ROWTYPE;
    completion_row agent_workspace_defect_journey_command_completions%ROWTYPE;
    current_state agent_workspace_defect_journey_states%ROWTYPE;
    recovered_snapshot agent_workspace_defect_journey_states%ROWTYPE;
BEGIN
    IF p_reservation_id IS NULL OR p_owner_token IS NULL OR p_journey_id IS NULL
       OR p_workspace_id IS NULL OR p_requested_at IS NULL
       OR p_expected_sequence IS NULL OR p_expected_sequence < 1
       OR NULLIF(BTRIM(p_tenant_id), '') IS NULL
       OR NULLIF(BTRIM(p_project_id), '') IS NULL
       OR NULLIF(BTRIM(p_idempotency_key), '') IS NULL
       OR p_scope_hash !~ '^[0-9a-f]{64}$'
       OR p_expected_previous_hash !~ '^[0-9a-f]{64}$'
       OR p_command_hash !~ '^[0-9a-f]{64}$' THEN
        RAISE EXCEPTION 'Defect journey reservation is incomplete or corrupt'
            USING ERRCODE = '22023';
    END IF;

    -- Используется тот же ключ, что и в append_workspace_defect_journey_state:
    -- проверка вершины и первая бронь не могут разминуться с сохранением шага.
    PERFORM pg_advisory_xact_lock(hashtextextended(p_journey_id::TEXT, 366));

    SELECT item.* INTO existing_row
    FROM agent_workspace_defect_journey_commands item
    WHERE item.scope_hash = p_scope_hash
      AND item.idempotency_key = BTRIM(p_idempotency_key)
    FOR SHARE;

    IF existing_row.reservation_id IS NULL THEN
        SELECT item.* INTO occupied_slot
        FROM agent_workspace_defect_journey_commands item
        WHERE item.journey_id = p_journey_id
          AND item.expected_sequence = p_expected_sequence
        FOR SHARE;
        IF occupied_slot.reservation_id IS NOT NULL THEN
            RAISE EXCEPTION 'Defect journey sequence is already reserved by another command'
                USING ERRCODE = '23505';
        END IF;

        SELECT item.* INTO current_state
        FROM agent_workspace_defect_journey_states item
        WHERE item.journey_id = p_journey_id
        ORDER BY item.sequence DESC
        LIMIT 1
        FOR SHARE;

        IF current_state.journey_id IS NULL THEN
            IF p_expected_sequence <> 1
               OR p_expected_previous_hash <> repeat('0', 64) THEN
                RAISE EXCEPTION 'Defect journey reservation has no exact predecessor'
                    USING ERRCODE = '23514';
            END IF;
        ELSE
            IF p_expected_sequence <> current_state.sequence + 1
               OR p_expected_previous_hash <> current_state.snapshot_hash
               OR p_scope_hash <> current_state.scope_hash
               OR BTRIM(p_tenant_id) <> current_state.tenant_id
               OR BTRIM(p_project_id) <> current_state.project_id
               OR p_workspace_id <> current_state.workspace_id THEN
                RAISE EXCEPTION 'Defect journey reservation does not match the current head'
                    USING ERRCODE = '23514';
            END IF;
        END IF;

        PERFORM set_config(
            'app.j3_command_reservation_insert_id', p_reservation_id::TEXT, TRUE
        );
        INSERT INTO agent_workspace_defect_journey_commands(
            reservation_id, owner_token, journey_id, tenant_id, project_id,
            workspace_id, scope_hash, expected_sequence,
            expected_previous_snapshot_hash, idempotency_key, command_hash, requested_at
        ) VALUES (
            p_reservation_id, p_owner_token, p_journey_id, BTRIM(p_tenant_id),
            BTRIM(p_project_id), p_workspace_id, p_scope_hash, p_expected_sequence,
            p_expected_previous_hash, BTRIM(p_idempotency_key), p_command_hash, p_requested_at
        );
        PERFORM set_config('app.j3_command_reservation_insert_id', '', TRUE);
        RETURN QUERY SELECT 'ACQUIRED'::VARCHAR, p_reservation_id, NULL::CHAR(64);
        RETURN;
    END IF;

    IF existing_row.journey_id <> p_journey_id
       OR existing_row.tenant_id <> BTRIM(p_tenant_id)
       OR existing_row.project_id <> BTRIM(p_project_id)
       OR existing_row.workspace_id <> p_workspace_id
       OR existing_row.expected_sequence <> p_expected_sequence
       OR existing_row.expected_previous_snapshot_hash <> p_expected_previous_hash
       OR existing_row.command_hash <> p_command_hash
       OR existing_row.requested_at <> p_requested_at THEN
        RAISE EXCEPTION 'Defect journey idempotency key has another exact command'
            USING ERRCODE = '23505';
    END IF;

    -- Синхронизирует обычное завершение владельцем и восстановление после сбоя.
    PERFORM pg_advisory_xact_lock(hashtextextended(existing_row.reservation_id::TEXT, 388));

    SELECT item.* INTO completion_row
    FROM agent_workspace_defect_journey_command_completions item
    WHERE item.reservation_id = existing_row.reservation_id;

    IF completion_row.reservation_id IS NOT NULL THEN
        RETURN QUERY SELECT 'COMPLETED'::VARCHAR, existing_row.reservation_id,
            completion_row.snapshot_hash;
    ELSE
        -- Восстановление после сбоя между append снимка и complete брони.
        -- Внешнее действие не повторяется: принимается только уже сохранённый
        -- снимок с полным точным соответствием неизменяемой брони.
        SELECT item.* INTO recovered_snapshot
        FROM agent_workspace_defect_journey_states item
        WHERE item.scope_hash = existing_row.scope_hash
          AND item.idempotency_key = existing_row.idempotency_key
        FOR SHARE;
        IF recovered_snapshot.journey_id IS NOT NULL THEN
            IF recovered_snapshot.journey_id <> existing_row.journey_id
               OR recovered_snapshot.sequence <> existing_row.expected_sequence
               OR recovered_snapshot.tenant_id <> existing_row.tenant_id
               OR recovered_snapshot.project_id <> existing_row.project_id
               OR recovered_snapshot.workspace_id <> existing_row.workspace_id
               OR recovered_snapshot.scope_hash <> existing_row.scope_hash
               OR recovered_snapshot.previous_snapshot_hash
                    <> existing_row.expected_previous_snapshot_hash
               OR recovered_snapshot.command_hash <> existing_row.command_hash THEN
                RAISE EXCEPTION 'Stored defect journey result does not match its reservation'
                    USING ERRCODE = '23514';
            END IF;
            PERFORM set_config(
                'app.j3_command_completion_insert_id',
                existing_row.reservation_id::TEXT,
                TRUE
            );
            INSERT INTO agent_workspace_defect_journey_command_completions(
                reservation_id, snapshot_hash
            ) VALUES (existing_row.reservation_id, recovered_snapshot.snapshot_hash);
            PERFORM set_config('app.j3_command_completion_insert_id', '', TRUE);
            RETURN QUERY SELECT 'COMPLETED'::VARCHAR, existing_row.reservation_id,
                recovered_snapshot.snapshot_hash;
        ELSE
            RETURN QUERY SELECT 'IN_PROGRESS'::VARCHAR, existing_row.reservation_id,
                NULL::CHAR(64);
        END IF;
    END IF;
END;
$$;

CREATE OR REPLACE FUNCTION complete_workspace_defect_journey_command(
    p_reservation_id UUID,
    p_owner_token UUID,
    p_snapshot_hash CHAR(64)
)
RETURNS TABLE(completed_new BOOLEAN, stored_snapshot_hash CHAR(64))
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, pg_temp
AS $$
DECLARE
    reservation_row agent_workspace_defect_journey_commands%ROWTYPE;
    completion_row agent_workspace_defect_journey_command_completions%ROWTYPE;
    snapshot_row agent_workspace_defect_journey_states%ROWTYPE;
BEGIN
    IF p_reservation_id IS NULL OR p_owner_token IS NULL
       OR p_snapshot_hash !~ '^[0-9a-f]{64}$' THEN
        RAISE EXCEPTION 'Defect journey completion is incomplete or corrupt'
            USING ERRCODE = '22023';
    END IF;

    PERFORM pg_advisory_xact_lock(hashtextextended(p_reservation_id::TEXT, 388));

    SELECT item.* INTO reservation_row
    FROM agent_workspace_defect_journey_commands item
    WHERE item.reservation_id = p_reservation_id
    FOR SHARE;
    IF reservation_row.reservation_id IS NULL THEN
        RAISE EXCEPTION 'Defect journey reservation does not exist'
            USING ERRCODE = '23503';
    END IF;
    IF reservation_row.owner_token <> p_owner_token THEN
        RAISE EXCEPTION 'Defect journey reservation owner mismatch'
            USING ERRCODE = '42501';
    END IF;

    SELECT item.* INTO completion_row
    FROM agent_workspace_defect_journey_command_completions item
    WHERE item.reservation_id = p_reservation_id
    FOR SHARE;
    IF completion_row.reservation_id IS NOT NULL THEN
        IF completion_row.snapshot_hash <> p_snapshot_hash THEN
            RAISE EXCEPTION 'Defect journey reservation already has another result'
                USING ERRCODE = '23505';
        END IF;
        RETURN QUERY SELECT FALSE, completion_row.snapshot_hash;
        RETURN;
    END IF;

    SELECT item.* INTO snapshot_row
    FROM agent_workspace_defect_journey_states item
    WHERE item.snapshot_hash = p_snapshot_hash
    FOR SHARE;
    IF snapshot_row.journey_id IS NULL THEN
        RAISE EXCEPTION 'Reserved defect journey snapshot does not exist'
            USING ERRCODE = '23503';
    END IF;
    IF snapshot_row.journey_id <> reservation_row.journey_id
       OR snapshot_row.sequence <> reservation_row.expected_sequence
       OR snapshot_row.tenant_id <> reservation_row.tenant_id
       OR snapshot_row.project_id <> reservation_row.project_id
       OR snapshot_row.workspace_id <> reservation_row.workspace_id
       OR snapshot_row.scope_hash <> reservation_row.scope_hash
       OR snapshot_row.previous_snapshot_hash <> reservation_row.expected_previous_snapshot_hash
       OR snapshot_row.idempotency_key <> reservation_row.idempotency_key
       OR snapshot_row.command_hash <> reservation_row.command_hash THEN
        RAISE EXCEPTION 'Reserved defect journey snapshot binding mismatch'
            USING ERRCODE = '23514';
    END IF;

    PERFORM set_config(
        'app.j3_command_completion_insert_id', p_reservation_id::TEXT, TRUE
    );
    INSERT INTO agent_workspace_defect_journey_command_completions(
        reservation_id, snapshot_hash
    ) VALUES (p_reservation_id, p_snapshot_hash);
    PERFORM set_config('app.j3_command_completion_insert_id', '', TRUE);
    RETURN QUERY SELECT TRUE, p_snapshot_hash;
END;
$$;

CREATE OR REPLACE FUNCTION guard_workspace_defect_command_reservation_insert()
RETURNS TRIGGER
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, pg_temp
AS $$
DECLARE
    call_context TEXT;
    trusted_reservation_id TEXT;
BEGIN
    GET DIAGNOSTICS call_context = PG_CONTEXT;
    trusted_reservation_id := NULLIF(
        current_setting('app.j3_command_reservation_insert_id', TRUE), ''
    );
    IF trusted_reservation_id IS DISTINCT FROM NEW.reservation_id::TEXT
       OR NOT EXISTS (
            SELECT 1
            FROM regexp_split_to_table(call_context, E'\n') AS context_line
            WHERE context_line ~
                '^PL/pgSQL function (public[.])?reserve_workspace_defect_journey_command[(][^)]*[)] line [0-9]+ at SQL statement$'
       ) THEN
        RAISE EXCEPTION 'J3 command reservations may be inserted only through reserve boundary'
            USING ERRCODE = '42501';
    END IF;
    RETURN NEW;
END;
$$;

CREATE OR REPLACE FUNCTION guard_workspace_defect_command_completion_insert()
RETURNS TRIGGER
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, pg_temp
AS $$
DECLARE
    call_context TEXT;
    trusted_reservation_id TEXT;
BEGIN
    GET DIAGNOSTICS call_context = PG_CONTEXT;
    trusted_reservation_id := NULLIF(
        current_setting('app.j3_command_completion_insert_id', TRUE), ''
    );
    IF trusted_reservation_id IS DISTINCT FROM NEW.reservation_id::TEXT
       OR NOT EXISTS (
            SELECT 1
            FROM regexp_split_to_table(call_context, E'\n') AS context_line
            WHERE context_line ~
                '^PL/pgSQL function (public[.])?(reserve|complete)_workspace_defect_journey_command[(][^)]*[)] line [0-9]+ at SQL statement$'
       ) THEN
        RAISE EXCEPTION 'J3 command completions may be inserted only through verified boundary'
            USING ERRCODE = '42501';
    END IF;
    RETURN NEW;
END;
$$;

DROP TRIGGER IF EXISTS trg_workspace_defect_command_insert
    ON agent_workspace_defect_journey_commands;
CREATE TRIGGER trg_workspace_defect_command_insert
    BEFORE INSERT ON agent_workspace_defect_journey_commands
    FOR EACH ROW EXECUTE FUNCTION guard_workspace_defect_command_reservation_insert();

DROP TRIGGER IF EXISTS trg_workspace_defect_completion_insert
    ON agent_workspace_defect_journey_command_completions;
CREATE TRIGGER trg_workspace_defect_completion_insert
    BEFORE INSERT ON agent_workspace_defect_journey_command_completions
    FOR EACH ROW EXECUTE FUNCTION guard_workspace_defect_command_completion_insert();

DROP TRIGGER IF EXISTS trg_workspace_defect_command_update
    ON agent_workspace_defect_journey_commands;
CREATE TRIGGER trg_workspace_defect_command_update
    BEFORE UPDATE ON agent_workspace_defect_journey_commands
    FOR EACH ROW EXECUTE FUNCTION reject_workspace_defect_journey_mutation();

DROP TRIGGER IF EXISTS trg_workspace_defect_command_delete
    ON agent_workspace_defect_journey_commands;
CREATE TRIGGER trg_workspace_defect_command_delete
    BEFORE DELETE ON agent_workspace_defect_journey_commands
    FOR EACH ROW EXECUTE FUNCTION reject_workspace_defect_journey_mutation();

DROP TRIGGER IF EXISTS trg_workspace_defect_completion_update
    ON agent_workspace_defect_journey_command_completions;
CREATE TRIGGER trg_workspace_defect_completion_update
    BEFORE UPDATE ON agent_workspace_defect_journey_command_completions
    FOR EACH ROW EXECUTE FUNCTION reject_workspace_defect_journey_mutation();

DROP TRIGGER IF EXISTS trg_workspace_defect_completion_delete
    ON agent_workspace_defect_journey_command_completions;
CREATE TRIGGER trg_workspace_defect_completion_delete
    BEFORE DELETE ON agent_workspace_defect_journey_command_completions
    FOR EACH ROW EXECUTE FUNCTION reject_workspace_defect_journey_mutation();

DROP TRIGGER IF EXISTS trg_workspace_defect_command_truncate
    ON agent_workspace_defect_journey_commands;
CREATE TRIGGER trg_workspace_defect_command_truncate
    BEFORE TRUNCATE ON agent_workspace_defect_journey_commands
    FOR EACH STATEMENT EXECUTE FUNCTION reject_workspace_defect_journey_mutation();

DROP TRIGGER IF EXISTS trg_workspace_defect_completion_truncate
    ON agent_workspace_defect_journey_command_completions;
CREATE TRIGGER trg_workspace_defect_completion_truncate
    BEFORE TRUNCATE ON agent_workspace_defect_journey_command_completions
    FOR EACH STATEMENT EXECUTE FUNCTION reject_workspace_defect_journey_mutation();

REVOKE INSERT, UPDATE, DELETE, TRUNCATE
    ON agent_workspace_defect_journey_commands FROM PUBLIC;
REVOKE INSERT, UPDATE, DELETE, TRUNCATE
    ON agent_workspace_defect_journey_command_completions FROM PUBLIC;

COMMENT ON TABLE agent_workspace_defect_journey_commands IS
    'Неизменяемые брони J3, создаваемые до любого внешнего действия.';
COMMENT ON TABLE agent_workspace_defect_journey_command_completions IS
    'Неизменяемая связь брони J3 с проверенным сохранённым снимком.';
