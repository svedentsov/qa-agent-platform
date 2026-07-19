-- Durable, append-only model-native tool transcript and restart checkpoint.
-- V331 owns branch lifecycle hardening; this migration consumes the canonical branch identity.

-- Defense in depth: the Java codec redacts before persistence, while this immutable recursive
-- predicate rejects forbidden keys even for direct SQL writers and nested arrays/objects.
CREATE OR REPLACE FUNCTION agent_runtime_native_json_has_forbidden_key(document JSONB)
RETURNS BOOLEAN
LANGUAGE plpgsql
IMMUTABLE
PARALLEL SAFE
AS $$
DECLARE
    member RECORD;
    item JSONB;
    normalized_key TEXT;
BEGIN
    IF document IS NULL THEN
        RETURN FALSE;
    END IF;
    IF jsonb_typeof(document) = 'object' THEN
        FOR member IN SELECT entry.key, entry.value FROM jsonb_each(document) entry LOOP
            normalized_key := regexp_replace(lower(member.key), '[^a-z0-9]', '', 'g');
            IF normalized_key IN (
                'secret', 'password', 'token', 'accesstoken', 'refreshtoken',
                'authorization', 'apikey', 'storageuri', 'storagepath', 'storagekey',
                'filepath', 'owner', 'ownerid', 'internalacl', 'internalaccess',
                'internalpermission', 'internalpermissions'
            ) THEN
                RETURN TRUE;
            END IF;
            IF agent_runtime_native_json_has_forbidden_key(member.value) THEN
                RETURN TRUE;
            END IF;
        END LOOP;
    ELSIF jsonb_typeof(document) = 'array' THEN
        FOR item IN SELECT element.value FROM jsonb_array_elements(document) element LOOP
            IF agent_runtime_native_json_has_forbidden_key(item) THEN
                RETURN TRUE;
            END IF;
        END LOOP;
    END IF;
    RETURN FALSE;
END;
$$;

CREATE TABLE IF NOT EXISTS agent_runtime_native_runs
(
    run_id UUID PRIMARY KEY,
    session_id UUID NOT NULL REFERENCES chat_sessions(session_id) ON DELETE CASCADE,
    branch_id UUID NOT NULL,
    turn_id UUID NOT NULL,
    task_id UUID NOT NULL REFERENCES async_tasks(id) ON DELETE RESTRICT,
    status VARCHAR(40) NOT NULL DEFAULT 'RUNNING',
    schema_version VARCHAR(16) NOT NULL DEFAULT '1.0',
    capability_profile VARCHAR(32) NOT NULL,
    toolset_fingerprint VARCHAR(64) NOT NULL,
    seed_payload JSONB NOT NULL,
    seed_payload_hash VARCHAR(64) GENERATED ALWAYS AS (
        encode(digest(seed_payload::text, 'sha256'), 'hex')
    ) STORED,
    next_sequence BIGINT NOT NULL DEFAULT 0,
    iteration INTEGER NOT NULL DEFAULT 0,
    agent_call_count INTEGER NOT NULL DEFAULT 0,
    final_answer TEXT,
    failure_code VARCHAR(80),
    lease_owner VARCHAR(255),
    lease_token UUID,
    lease_expires_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    terminal_at TIMESTAMPTZ,
    optimistic_version BIGINT NOT NULL DEFAULT 0,

    CONSTRAINT uq_agent_runtime_native_run_coordinates
        UNIQUE (run_id, session_id, branch_id, turn_id, task_id),
    CONSTRAINT fk_agent_runtime_native_run_branch
        FOREIGN KEY (session_id, branch_id)
        REFERENCES agent_chat_branches(session_id, branch_id)
        ON DELETE CASCADE,
    CONSTRAINT fk_agent_runtime_native_run_turn
        FOREIGN KEY (session_id, turn_id)
        REFERENCES chat_messages(session_id, id)
        ON DELETE CASCADE,
    CONSTRAINT chk_agent_runtime_native_run_status CHECK (
        status IN (
            'RUNNING', 'RESUME_PENDING', 'PENDING_APPROVAL',
            'COMPLETED', 'CONTROLLED_STOP', 'PROVIDER_ERROR',
            'BUDGET_EXHAUSTED', 'TIMEOUT', 'CANCELLED', 'INCOMPLETE',
            'FAILED', 'RECOVERY_ACTION_REQUIRED'
        )
    ),
    CONSTRAINT chk_agent_runtime_native_run_schema CHECK (schema_version = '1.0'),
    CONSTRAINT chk_agent_runtime_native_run_profile CHECK (btrim(capability_profile) <> ''),
    CONSTRAINT chk_agent_runtime_native_run_toolset_hash
        CHECK (toolset_fingerprint ~ '^[0-9a-f]{64}$'),
    CONSTRAINT chk_agent_runtime_native_run_seed CHECK (
        jsonb_typeof(seed_payload) = 'object'
        AND octet_length(convert_to(seed_payload::text, 'UTF8')) BETWEEN 2 AND 131072
        AND NOT agent_runtime_native_json_has_forbidden_key(seed_payload)
    ),
    CONSTRAINT chk_agent_runtime_native_run_sequence CHECK (next_sequence >= 0),
    CONSTRAINT chk_agent_runtime_native_run_budgets CHECK (
        iteration >= 0 AND agent_call_count >= 0 AND agent_call_count <= iteration
    ),
    CONSTRAINT chk_agent_runtime_native_run_failure CHECK (
        failure_code IS NULL OR btrim(failure_code) <> ''
    ),
    CONSTRAINT chk_agent_runtime_native_run_answer CHECK (
        final_answer IS NULL OR char_length(final_answer) <= 65536
    ),
    CONSTRAINT chk_agent_runtime_native_run_lease CHECK (
        (lease_owner IS NULL AND lease_token IS NULL AND lease_expires_at IS NULL)
        OR (
            lease_owner IS NOT NULL AND btrim(lease_owner) <> ''
            AND lease_token IS NOT NULL
            AND lease_expires_at IS NOT NULL
        )
    ),
    CONSTRAINT chk_agent_runtime_native_run_terminal CHECK (
        (
            status IN ('RUNNING', 'RESUME_PENDING', 'PENDING_APPROVAL')
            AND terminal_at IS NULL
        )
        OR (
            status NOT IN ('RUNNING', 'RESUME_PENDING', 'PENDING_APPROVAL')
            AND terminal_at IS NOT NULL
        )
    ),
    CONSTRAINT chk_agent_runtime_native_run_timestamps CHECK (
        updated_at >= created_at
        AND (terminal_at IS NULL OR terminal_at >= created_at)
        AND (lease_expires_at IS NULL OR lease_expires_at >= created_at)
    ),
    CONSTRAINT chk_agent_runtime_native_run_version CHECK (optimistic_version >= 0),
    CONSTRAINT chk_agent_runtime_native_run_distinct_coordinates CHECK (
        run_id <> session_id
        AND run_id <> branch_id
        AND run_id <> turn_id
        AND run_id <> task_id
        AND session_id <> branch_id
        AND session_id <> turn_id
        AND session_id <> task_id
        AND branch_id <> turn_id
        AND branch_id <> task_id
        AND turn_id <> task_id
    )
);

CREATE TABLE IF NOT EXISTS agent_runtime_native_events
(
    event_id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    run_id UUID NOT NULL,
    session_id UUID NOT NULL,
    branch_id UUID NOT NULL,
    turn_id UUID NOT NULL,
    task_id UUID NOT NULL,
    sequence BIGINT NOT NULL,
    event_type VARCHAR(40) NOT NULL,
    tool_call_id UUID,
    decision_type VARCHAR(80),
    action_safety VARCHAR(32),
    idempotency_key VARCHAR(128),
    outcome_status VARCHAR(32),
    failure_code VARCHAR(80),
    payload JSONB NOT NULL,
    payload_hash VARCHAR(64) GENERATED ALWAYS AS (
        encode(digest(payload::text, 'sha256'), 'hex')
    ) STORED,
    provider_usage JSONB NOT NULL DEFAULT '{}'::jsonb,
    evidence_ids UUID[] NOT NULL DEFAULT ARRAY[]::UUID[],
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),

    CONSTRAINT uq_agent_runtime_native_event_sequence UNIQUE (run_id, sequence),
    CONSTRAINT fk_agent_runtime_native_event_run
        FOREIGN KEY (run_id, session_id, branch_id, turn_id, task_id)
        REFERENCES agent_runtime_native_runs(run_id, session_id, branch_id, turn_id, task_id)
        ON DELETE CASCADE,
    CONSTRAINT chk_agent_runtime_native_event_sequence CHECK (sequence > 0),
    CONSTRAINT chk_agent_runtime_native_event_type CHECK (
        event_type IN (
            'RUN_STARTED', 'DECISION_PENDING', 'OBSERVATION_COMMITTED',
            'PLANNER_REPAIR_COMMITTED', 'PROVIDER_FAILURE_COMMITTED',
            'RUN_TERMINAL', 'RECOVERY_ACTION_REQUIRED'
        )
    ),
    CONSTRAINT chk_agent_runtime_native_event_decision CHECK (
        event_type <> 'DECISION_PENDING' OR decision_type IS NOT NULL
    ),
    CONSTRAINT chk_agent_runtime_native_event_tool_shape CHECK (
        (
            event_type IN ('DECISION_PENDING', 'OBSERVATION_COMMITTED')
            AND tool_call_id IS NOT NULL
        )
        OR event_type NOT IN ('DECISION_PENDING', 'OBSERVATION_COMMITTED')
    ),
    CONSTRAINT chk_agent_runtime_native_event_action_safety CHECK (
        action_safety IS NULL OR action_safety IN (
            'PURE_READ', 'IDEMPOTENT_READ', 'IDEMPOTENT_WRITE',
            'SIDE_EFFECT', 'TERMINAL', 'PLANNER_REPAIR'
        )
    ),
    CONSTRAINT chk_agent_runtime_native_event_idempotency CHECK (
        idempotency_key IS NULL
        OR (btrim(idempotency_key) <> '' AND char_length(idempotency_key) <= 128)
    ),
    CONSTRAINT chk_agent_runtime_native_event_outcome CHECK (
        outcome_status IS NULL OR outcome_status IN (
            'SUCCESS', 'FAILURE', 'UNSUPPORTED', 'PENDING_APPROVAL',
            'COMPLETED', 'CONTROLLED_STOP', 'PROVIDER_ERROR',
            'BUDGET_EXHAUSTED', 'TIMEOUT', 'CANCELLED', 'INCOMPLETE',
            'FAILED', 'RECOVERY_ACTION_REQUIRED'
        )
    ),
    CONSTRAINT chk_agent_runtime_native_event_failure CHECK (
        failure_code IS NULL OR btrim(failure_code) <> ''
    ),
    CONSTRAINT chk_agent_runtime_native_event_payload CHECK (
        jsonb_typeof(payload) = 'object'
        AND octet_length(convert_to(payload::text, 'UTF8')) BETWEEN 2 AND 65536
        AND NOT agent_runtime_native_json_has_forbidden_key(payload)
    ),
    CONSTRAINT chk_agent_runtime_native_event_provider_usage CHECK (
        jsonb_typeof(provider_usage) = 'object'
        AND octet_length(convert_to(provider_usage::text, 'UTF8')) <= 8192
        AND NOT agent_runtime_native_json_has_forbidden_key(provider_usage)
    ),
    CONSTRAINT chk_agent_runtime_native_event_evidence CHECK (
        cardinality(evidence_ids) <= 64
        AND array_position(evidence_ids, NULL) IS NULL
    ),
    CONSTRAINT chk_agent_runtime_native_event_distinct_coordinates CHECK (
        run_id <> session_id
        AND run_id <> branch_id
        AND run_id <> turn_id
        AND run_id <> task_id
        AND (tool_call_id IS NULL OR (
            tool_call_id <> run_id
            AND tool_call_id <> session_id
            AND tool_call_id <> branch_id
            AND tool_call_id <> turn_id
            AND tool_call_id <> task_id
        ))
    )
);

CREATE UNIQUE INDEX IF NOT EXISTS uq_agent_runtime_native_pending_tool_call
    ON agent_runtime_native_events(run_id, tool_call_id)
    WHERE event_type = 'DECISION_PENDING';

CREATE UNIQUE INDEX IF NOT EXISTS uq_agent_runtime_native_observed_tool_call
    ON agent_runtime_native_events(run_id, tool_call_id)
    WHERE event_type = 'OBSERVATION_COMMITTED';

CREATE INDEX IF NOT EXISTS idx_agent_runtime_native_runs_recovery
    ON agent_runtime_native_runs(status, lease_expires_at, updated_at, run_id)
    WHERE status IN ('RUNNING', 'RESUME_PENDING');

CREATE INDEX IF NOT EXISTS idx_agent_runtime_native_runs_retention
    ON agent_runtime_native_runs(terminal_at, run_id)
    WHERE terminal_at IS NOT NULL;

CREATE INDEX IF NOT EXISTS idx_agent_runtime_native_events_tool_pair
    ON agent_runtime_native_events(run_id, tool_call_id, sequence)
    WHERE tool_call_id IS NOT NULL;

CREATE INDEX IF NOT EXISTS idx_agent_runtime_native_events_evidence
    ON agent_runtime_native_events USING GIN(evidence_ids)
    WHERE cardinality(evidence_ids) > 0;

CREATE UNIQUE INDEX IF NOT EXISTS uq_agent_runtime_native_singleton_events
    ON agent_runtime_native_events(run_id, event_type)
    WHERE event_type IN ('RUN_STARTED', 'RUN_TERMINAL', 'RECOVERY_ACTION_REQUIRED');

CREATE OR REPLACE FUNCTION enforce_agent_runtime_native_run_update()
RETURNS trigger
LANGUAGE plpgsql
AS $$
BEGIN
    IF NEW.run_id IS DISTINCT FROM OLD.run_id
        OR NEW.session_id IS DISTINCT FROM OLD.session_id
        OR NEW.branch_id IS DISTINCT FROM OLD.branch_id
        OR NEW.turn_id IS DISTINCT FROM OLD.turn_id
        OR NEW.task_id IS DISTINCT FROM OLD.task_id
        OR NEW.schema_version IS DISTINCT FROM OLD.schema_version
        OR NEW.capability_profile IS DISTINCT FROM OLD.capability_profile
        OR NEW.toolset_fingerprint IS DISTINCT FROM OLD.toolset_fingerprint
        OR NEW.seed_payload IS DISTINCT FROM OLD.seed_payload
        OR NEW.created_at IS DISTINCT FROM OLD.created_at THEN
        RAISE EXCEPTION 'agent runtime native run identity/seed is immutable'
            USING ERRCODE = '23514';
    END IF;

    IF OLD.status NOT IN ('RUNNING', 'RESUME_PENDING', 'PENDING_APPROVAL') THEN
        RAISE EXCEPTION 'terminal agent runtime native run is immutable'
            USING ERRCODE = '23514';
    END IF;

    IF OLD.status = 'RESUME_PENDING'
        AND NEW.status NOT IN (
            'RESUME_PENDING', 'RUNNING', 'RECOVERY_ACTION_REQUIRED',
            'FAILED', 'CANCELLED', 'TIMEOUT', 'INCOMPLETE'
        ) THEN
        RAISE EXCEPTION 'invalid RESUME_PENDING native run transition'
            USING ERRCODE = '23514';
    END IF;

    IF OLD.status = 'PENDING_APPROVAL'
        AND NEW.status NOT IN (
            'PENDING_APPROVAL', 'RUNNING', 'COMPLETED',
            'FAILED', 'CANCELLED', 'TIMEOUT', 'INCOMPLETE'
        ) THEN
        RAISE EXCEPTION 'invalid PENDING_APPROVAL native run transition'
            USING ERRCODE = '23514';
    END IF;

    -- A writer may supply created_at from a host whose clock is slightly ahead
    -- of the database container. Keep updates monotonic across that clock skew
    -- instead of making an otherwise valid row violate the timestamp check.
    NEW.updated_at := GREATEST(clock_timestamp(), OLD.updated_at, NEW.created_at);
    NEW.optimistic_version := OLD.optimistic_version + 1;
    RETURN NEW;
END;
$$;

CREATE OR REPLACE FUNCTION enforce_agent_runtime_native_run_delete()
RETURNS trigger
LANGUAGE plpgsql
AS $$
BEGIN
    IF OLD.status IN ('RUNNING', 'RESUME_PENDING', 'PENDING_APPROVAL')
        OR OLD.terminal_at IS NULL THEN
        RAISE EXCEPTION 'active agent runtime native run cannot be deleted'
            USING ERRCODE = '23514';
    END IF;
    RETURN OLD;
END;
$$;

DROP TRIGGER IF EXISTS trg_agent_runtime_native_run_update
    ON agent_runtime_native_runs;
CREATE TRIGGER trg_agent_runtime_native_run_update
    BEFORE UPDATE ON agent_runtime_native_runs
    FOR EACH ROW
    EXECUTE FUNCTION enforce_agent_runtime_native_run_update();

DROP TRIGGER IF EXISTS trg_agent_runtime_native_run_delete
    ON agent_runtime_native_runs;
CREATE TRIGGER trg_agent_runtime_native_run_delete
    BEFORE DELETE ON agent_runtime_native_runs
    FOR EACH ROW
    EXECUTE FUNCTION enforce_agent_runtime_native_run_delete();

CREATE OR REPLACE FUNCTION validate_agent_runtime_native_event()
RETURNS trigger
LANGUAGE plpgsql
AS $$
DECLARE
    pending_sequence BIGINT;
    requested_evidence_id UUID;
    evidence_matches BOOLEAN;
BEGIN
    IF NEW.event_type = 'OBSERVATION_COMMITTED' THEN
        SELECT event.sequence
          INTO pending_sequence
          FROM agent_runtime_native_events event
         WHERE event.run_id = NEW.run_id
           AND event.tool_call_id = NEW.tool_call_id
           AND event.event_type = 'DECISION_PENDING';
        IF pending_sequence IS NULL OR pending_sequence >= NEW.sequence THEN
            RAISE EXCEPTION 'observation requires an earlier pending decision for the same tool call'
                USING ERRCODE = '23514';
        END IF;
    END IF;

    FOREACH requested_evidence_id IN ARRAY NEW.evidence_ids LOOP
        SELECT EXISTS (
            SELECT 1
              FROM agent_runtime_evidence evidence
             WHERE evidence.evidence_id = requested_evidence_id
               AND evidence.run_id = NEW.run_id
               AND evidence.session_id = NEW.session_id
               AND evidence.branch_id = NEW.branch_id
               AND evidence.turn_id = NEW.turn_id
               AND evidence.tool_call_id = NEW.tool_call_id
        ) INTO evidence_matches;
        IF NOT evidence_matches THEN
            RAISE EXCEPTION 'native transcript evidence does not match exact runtime/tool coordinates'
                USING ERRCODE = '23514';
        END IF;
    END LOOP;
    RETURN NEW;
END;
$$;

DROP TRIGGER IF EXISTS trg_agent_runtime_native_event_validate
    ON agent_runtime_native_events;
CREATE TRIGGER trg_agent_runtime_native_event_validate
    BEFORE INSERT ON agent_runtime_native_events
    FOR EACH ROW
    EXECUTE FUNCTION validate_agent_runtime_native_event();

-- Deferred validation sees the final state of a data-modifying CTE. This avoids relying on
-- sibling-CTE snapshot visibility while still rejecting direct/out-of-order event inserts.
CREATE OR REPLACE FUNCTION validate_agent_runtime_native_sequence_checkpoint()
RETURNS trigger
LANGUAGE plpgsql
AS $$
DECLARE
    checkpoint_sequence BIGINT;
    event_count BIGINT;
    minimum_sequence BIGINT;
    maximum_sequence BIGINT;
BEGIN
    SELECT native_run.next_sequence,
           count(event.event_id),
           min(event.sequence),
           max(event.sequence)
      INTO checkpoint_sequence, event_count, minimum_sequence, maximum_sequence
      FROM agent_runtime_native_runs native_run
      LEFT JOIN agent_runtime_native_events event ON event.run_id = native_run.run_id
     WHERE native_run.run_id = NEW.run_id
     GROUP BY native_run.next_sequence;
    IF checkpoint_sequence IS NULL
        OR event_count <> checkpoint_sequence
        OR (event_count > 0 AND (minimum_sequence <> 1 OR maximum_sequence <> checkpoint_sequence)) THEN
        RAISE EXCEPTION 'native transcript event sequence differs from the run checkpoint'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

DROP TRIGGER IF EXISTS trg_agent_runtime_native_sequence_checkpoint
    ON agent_runtime_native_events;
CREATE CONSTRAINT TRIGGER trg_agent_runtime_native_sequence_checkpoint
    AFTER INSERT ON agent_runtime_native_events
    DEFERRABLE INITIALLY DEFERRED
    FOR EACH ROW
    EXECUTE FUNCTION validate_agent_runtime_native_sequence_checkpoint();

CREATE OR REPLACE FUNCTION reject_agent_runtime_native_event_mutation()
RETURNS trigger
LANGUAGE plpgsql
AS $$
BEGIN
    -- Child rows may disappear only as the database-owned ON DELETE CASCADE of a terminal run.
    -- Direct event deletion still sees its parent and remains forbidden.
    IF TG_OP = 'DELETE' AND NOT EXISTS (
        SELECT 1
          FROM agent_runtime_native_runs native_run
         WHERE native_run.run_id = OLD.run_id
    ) THEN
        RETURN OLD;
    END IF;
    RAISE EXCEPTION 'agent runtime native transcript is append-only'
        USING ERRCODE = '23514';
END;
$$;

DROP TRIGGER IF EXISTS trg_agent_runtime_native_event_append_only
    ON agent_runtime_native_events;
CREATE TRIGGER trg_agent_runtime_native_event_append_only
    BEFORE UPDATE OR DELETE ON agent_runtime_native_events
    FOR EACH ROW
    EXECUTE FUNCTION reject_agent_runtime_native_event_mutation();

COMMENT ON TABLE agent_runtime_native_runs IS
    'Durable restart checkpoint for one exact accepted agent-runtime turn.';
COMMENT ON TABLE agent_runtime_native_events IS
    'Append-only ordered model-native decision/tool-call/observation transcript.';
