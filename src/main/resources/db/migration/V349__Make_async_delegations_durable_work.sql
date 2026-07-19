ALTER TABLE agent_async_delegations
    ADD COLUMN IF NOT EXISTS delegation_key VARCHAR(240),
    ADD COLUMN IF NOT EXISTS request_fingerprint VARCHAR(64),
    ADD COLUMN IF NOT EXISTS delegation_kind VARCHAR(40),
    ADD COLUMN IF NOT EXISTS parent_handle_id UUID,
    ADD COLUMN IF NOT EXISTS group_handle_id UUID,
    ADD COLUMN IF NOT EXISTS parallel_index INTEGER,
    ADD COLUMN IF NOT EXISTS parallel_child_count INTEGER,
    ADD COLUMN IF NOT EXISTS branch_id UUID,
    ADD COLUMN IF NOT EXISTS turn_id UUID,
    ADD COLUMN IF NOT EXISTS parent_message_id UUID,
    ADD COLUMN IF NOT EXISTS parent_run_id UUID,
    ADD COLUMN IF NOT EXISTS task_id UUID,
    ADD COLUMN IF NOT EXISTS command_json JSONB,
    ADD COLUMN IF NOT EXISTS command_canonical_json TEXT,
    ADD COLUMN IF NOT EXISTS command_schema_version INTEGER,
    ADD COLUMN IF NOT EXISTS command_fingerprint VARCHAR(64),
    ADD COLUMN IF NOT EXISTS context_packet_canonical_json TEXT,
    ADD COLUMN IF NOT EXISTS available_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    ADD COLUMN IF NOT EXISTS claimed_by VARCHAR(160),
    ADD COLUMN IF NOT EXISTS claim_token UUID,
    ADD COLUMN IF NOT EXISTS claim_generation BIGINT NOT NULL DEFAULT 0,
    ADD COLUMN IF NOT EXISTS claimed_at TIMESTAMPTZ,
    ADD COLUMN IF NOT EXISTS heartbeat_at TIMESTAMPTZ,
    ADD COLUMN IF NOT EXISTS lease_expires_at TIMESTAMPTZ,
    ADD COLUMN IF NOT EXISTS attempt_count INTEGER NOT NULL DEFAULT 0,
    ADD COLUMN IF NOT EXISTS max_attempts INTEGER NOT NULL DEFAULT 8,
    ADD COLUMN IF NOT EXISTS optimistic_version BIGINT NOT NULL DEFAULT 0,
    ADD COLUMN IF NOT EXISTS cancel_requested_at TIMESTAMPTZ,
    ADD COLUMN IF NOT EXISTS cancel_requested_by VARCHAR(160),
    ADD COLUMN IF NOT EXISTS cancel_reason VARCHAR(1000),
    ADD COLUMN IF NOT EXISTS child_run_id UUID,
    ADD COLUMN IF NOT EXISTS failure_code VARCHAR(80),
    ADD COLUMN IF NOT EXISTS completed_at TIMESTAMPTZ;

-- V305 does not know OPERATOR_ACTION, so widen the lifecycle before touching legacy RUNNING rows.
ALTER TABLE agent_async_delegations
    DROP CONSTRAINT IF EXISTS chk_agent_async_delegations_status;

-- A pre-V349 RUNNING row contains no exact command and cannot be resumed safely. The discriminator
-- deliberately excludes every V349 row, including a live lease owned by another application replica.
UPDATE agent_async_delegations
SET status = 'OPERATOR_ACTION',
    failure_code = COALESCE(failure_code, 'LEGACY_COMMAND_NOT_RECOVERABLE'),
    failure_reason = COALESCE(
        NULLIF(BTRIM(failure_reason), ''),
        'Legacy RUNNING delegation has no durable command; operator reconciliation is required.'
    ),
    completed_at = COALESCE(completed_at, now()),
    updated_at = now(),
    optimistic_version = optimistic_version + 1
WHERE status = 'RUNNING'
  AND delegation_key IS NULL
  AND command_json IS NULL
  AND claim_token IS NULL
  AND lease_expires_at IS NULL;

ALTER TABLE agent_async_delegations
    DROP CONSTRAINT IF EXISTS chk_agent_async_delegations_durable_command,
    DROP CONSTRAINT IF EXISTS chk_agent_async_delegations_durable_topology,
    DROP CONSTRAINT IF EXISTS chk_agent_async_delegations_durable_attempts,
    DROP CONSTRAINT IF EXISTS chk_agent_async_delegations_durable_claim,
    DROP CONSTRAINT IF EXISTS chk_agent_async_delegations_durable_cancel,
    DROP CONSTRAINT IF EXISTS chk_agent_async_delegations_durable_completion;

ALTER TABLE agent_async_delegations
    ADD CONSTRAINT chk_agent_async_delegations_status CHECK (
        status IN (
            'READY', 'WAITING_CHILDREN', 'RUNNING', 'RETRY_WAIT', 'REENTRY_PENDING',
            'SUCCEEDED', 'FAILED', 'CANCELLED', 'REJECTED', 'OPERATOR_ACTION'
        )
    ) NOT VALID,
    ADD CONSTRAINT chk_agent_async_delegations_durable_command CHECK (
        delegation_key IS NULL
        OR COALESCE((
            NULLIF(BTRIM(delegation_key), '') IS NOT NULL
            AND request_fingerprint ~ '^[0-9a-f]{64}$'
            AND delegation_kind IN ('DIRECT_CHILD', 'BACKGROUND_CHILD', 'PARALLEL_GROUP', 'PARALLEL_CHILD')
            AND parent_execution_id IS NOT NULL
            AND session_id IS NOT NULL
            AND branch_id IS NOT NULL
            AND turn_id IS NOT NULL
            AND parent_message_id IS NOT NULL
            AND parent_run_id IS NOT NULL
            AND task_id IS NOT NULL
            AND jsonb_typeof(command_json) = 'object'
            AND NULLIF(BTRIM(command_canonical_json), '') IS NOT NULL
            AND command_canonical_json::JSONB = command_json
            AND command_schema_version > 0
            AND command_fingerprint ~ '^[0-9a-f]{64}$'
            AND command_fingerprint = encode(
                digest(command_canonical_json, 'sha256'), 'hex'
            )
            AND request_fingerprint = encode(digest(
                delegation_key || '|' || command_fingerprint ||
                CASE
                    WHEN delegation_kind = 'PARALLEL_GROUP' THEN ''
                    ELSE '|' || context_packet_digest
                END,
                'sha256'
            ), 'hex')
            AND (
                (delegation_kind = 'PARALLEL_GROUP'
                    AND target IS NULL
                    AND context_packet_json IS NULL
                    AND context_packet_canonical_json IS NULL
                    AND context_packet_digest IS NULL
                    AND context_packet_key_id IS NULL
                    AND context_packet_expires_at IS NULL
                    AND context_packet_schema_version IS NULL)
                OR (delegation_kind <> 'PARALLEL_GROUP'
                    AND NULLIF(BTRIM(target), '') IS NOT NULL
                    AND jsonb_typeof(context_packet_json) = 'object'
                    AND NULLIF(BTRIM(context_packet_canonical_json), '') IS NOT NULL
                    AND context_packet_canonical_json::JSONB = context_packet_json
                    AND context_packet_digest ~ '^[0-9a-f]{64}$'
                    AND context_packet_digest = encode(
                        digest(context_packet_canonical_json, 'sha256'), 'hex'
                    )
                    AND NULLIF(BTRIM(context_packet_key_id), '') IS NOT NULL
                    AND context_packet_expires_at IS NOT NULL
                    AND NULLIF(BTRIM(context_packet_schema_version), '') IS NOT NULL
                    AND (context_packet_json ->> 'keyId') IS NOT DISTINCT FROM
                        context_packet_key_id
                    AND (context_packet_json ->> 'schemaVersion') IS NOT DISTINCT FROM
                        context_packet_schema_version
                    AND ((context_packet_json ->> 'expiresAt')::TIMESTAMPTZ)
                        IS NOT DISTINCT FROM context_packet_expires_at
                    AND NULLIF(BTRIM(context_packet_json ->> 'integritySignature'), '')
                        IS NOT NULL
                    AND (context_packet_json ->> 'allowScopeExpansion')
                        IS NOT DISTINCT FROM 'false')
            )
        ), FALSE)
    ) NOT VALID,
    ADD CONSTRAINT chk_agent_async_delegations_durable_topology CHECK (
        delegation_key IS NULL
        OR COALESCE((
            (delegation_kind = 'PARALLEL_GROUP'
                AND child_execution_id IS NULL
                AND parent_handle_id IS NULL
                AND group_handle_id IS NULL
                AND parallel_index IS NULL
                AND parallel_child_count >= 1)
            OR (delegation_kind = 'PARALLEL_CHILD'
                AND child_execution_id IS NOT NULL
                AND group_handle_id IS NOT NULL
                AND parallel_index >= 0
                AND parallel_child_count IS NULL)
            OR (delegation_kind IN ('DIRECT_CHILD', 'BACKGROUND_CHILD')
                AND child_execution_id IS NOT NULL
                AND group_handle_id IS NULL
                AND parallel_index IS NULL
                AND parallel_child_count IS NULL)
        ), FALSE)
    ) NOT VALID,
    ADD CONSTRAINT chk_agent_async_delegations_durable_attempts CHECK (
        delegation_key IS NULL
        OR COALESCE((
            max_attempts BETWEEN 1 AND 100
            AND attempt_count BETWEEN 0 AND max_attempts
            AND claim_generation >= 0
            AND optimistic_version >= 0
        ), FALSE)
    ) NOT VALID,
    ADD CONSTRAINT chk_agent_async_delegations_durable_claim CHECK (
        delegation_key IS NULL
        OR COALESCE((
            (status = 'RUNNING'
                AND claimed_by IS NOT NULL
                AND claim_token IS NOT NULL
                AND claimed_at IS NOT NULL
                AND heartbeat_at >= claimed_at
                AND lease_expires_at > heartbeat_at)
            OR (status <> 'RUNNING'
                AND claimed_by IS NULL
                AND claim_token IS NULL
                AND claimed_at IS NULL
                AND heartbeat_at IS NULL
                AND lease_expires_at IS NULL)
        ), FALSE)
    ) NOT VALID,
    ADD CONSTRAINT chk_agent_async_delegations_durable_cancel CHECK (
        delegation_key IS NULL
        OR COALESCE((
            (status IN ('RUNNING', 'CANCELLED')
                AND cancel_requested_at IS NOT NULL
                AND NULLIF(BTRIM(cancel_requested_by), '') IS NOT NULL
                AND NULLIF(BTRIM(cancel_reason), '') IS NOT NULL)
            OR (status = 'RUNNING'
                AND cancel_requested_at IS NULL
                AND cancel_requested_by IS NULL
                AND cancel_reason IS NULL)
            OR (status NOT IN ('RUNNING', 'CANCELLED')
                AND cancel_requested_at IS NULL
                AND cancel_requested_by IS NULL
                AND cancel_reason IS NULL)
        ), FALSE)
    ) NOT VALID,
    ADD CONSTRAINT chk_agent_async_delegations_durable_completion CHECK (
        delegation_key IS NULL
        OR COALESCE((
            (status IN ('SUCCEEDED', 'FAILED', 'CANCELLED', 'REJECTED', 'OPERATOR_ACTION')
                AND completed_at IS NOT NULL)
            OR (status NOT IN ('SUCCEEDED', 'FAILED', 'CANCELLED', 'REJECTED', 'OPERATOR_ACTION')
                AND completed_at IS NULL)
        ), FALSE)
    ) NOT VALID;

-- Legacy rows are explicitly excluded by delegation_key IS NULL (and legacy RUNNING rows were
-- reconciled above), so leaving these constraints perpetually NOT VALID would only hide corruption.
ALTER TABLE agent_async_delegations
    VALIDATE CONSTRAINT chk_agent_async_delegations_status,
    VALIDATE CONSTRAINT chk_agent_async_delegations_durable_command,
    VALIDATE CONSTRAINT chk_agent_async_delegations_durable_topology,
    VALIDATE CONSTRAINT chk_agent_async_delegations_durable_attempts,
    VALIDATE CONSTRAINT chk_agent_async_delegations_durable_claim,
    VALIDATE CONSTRAINT chk_agent_async_delegations_durable_cancel,
    VALIDATE CONSTRAINT chk_agent_async_delegations_durable_completion,
    VALIDATE CONSTRAINT chk_agent_async_delegations_context_packet_complete,
    VALIDATE CONSTRAINT chk_agent_async_delegations_context_packet_identity,
    VALIDATE CONSTRAINT chk_agent_async_delegations_context_packet_no_internal_fields;

CREATE UNIQUE INDEX IF NOT EXISTS uq_agent_async_delegations_delegation_key
    ON agent_async_delegations(delegation_key);

CREATE UNIQUE INDEX IF NOT EXISTS uq_agent_async_delegations_parallel_child
    ON agent_async_delegations(group_handle_id, parallel_index);

CREATE INDEX IF NOT EXISTS idx_agent_async_delegations_durable_available
    ON agent_async_delegations(available_at, created_at, handle_id)
    WHERE delegation_key IS NOT NULL AND status IN ('READY', 'RETRY_WAIT');

CREATE INDEX IF NOT EXISTS idx_agent_async_delegations_durable_expired_lease
    ON agent_async_delegations(lease_expires_at, handle_id)
    WHERE delegation_key IS NOT NULL AND status = 'RUNNING';

CREATE TABLE IF NOT EXISTS agent_async_delegation_results (
    result_id UUID PRIMARY KEY,
    handle_id UUID NOT NULL UNIQUE REFERENCES agent_async_delegations(handle_id) ON DELETE RESTRICT,
    claim_generation BIGINT NOT NULL,
    outcome VARCHAR(20) NOT NULL,
    child_run_id UUID NOT NULL,
    result_json JSONB NOT NULL,
    result_canonical_json TEXT NOT NULL,
    result_schema_version INTEGER NOT NULL,
    result_fingerprint VARCHAR(64) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT chk_agent_async_delegation_results_generation CHECK (claim_generation >= 1),
    CONSTRAINT chk_agent_async_delegation_results_outcome CHECK (outcome IN ('SUCCEEDED', 'FAILED')),
    CONSTRAINT chk_agent_async_delegation_results_payload CHECK (
        jsonb_typeof(result_json) = 'object'
        AND NULLIF(BTRIM(result_canonical_json), '') IS NOT NULL
        AND result_canonical_json::JSONB = result_json
        AND result_schema_version > 0
        AND result_fingerprint ~ '^[0-9a-f]{64}$'
        AND result_fingerprint = encode(
            digest(result_canonical_json, 'sha256'), 'hex'
        )
    )
);

-- A result is valid only as the atomic consequence of the exact handle generation reaching the
-- lifecycle state appropriate for its kind. Deferred validation allows the fenced UPDATE and the
-- INSERT to live in one data-modifying CTE while rejecting early/orphan result reservations.
CREATE OR REPLACE FUNCTION validate_agent_async_delegation_result_link()
RETURNS trigger AS $$
BEGIN
    IF NOT EXISTS (
        SELECT 1
          FROM agent_async_delegations delegation
         WHERE delegation.handle_id = NEW.handle_id
           AND delegation.delegation_key IS NOT NULL
           AND delegation.claim_generation = NEW.claim_generation
           AND delegation.child_run_id = NEW.child_run_id
           AND delegation.updated_at = NEW.created_at
           AND (
                (delegation.delegation_kind = 'BACKGROUND_CHILD'
                    AND delegation.child_execution_id = NEW.child_run_id
                    AND delegation.status = 'REENTRY_PENDING'
                    AND delegation.completed_at IS NULL)
                OR (delegation.delegation_kind IN ('DIRECT_CHILD', 'PARALLEL_CHILD')
                    AND delegation.child_execution_id = NEW.child_run_id
                    AND delegation.status = NEW.outcome
                    AND delegation.completed_at = NEW.created_at)
                OR (delegation.delegation_kind = 'PARALLEL_GROUP'
                    AND delegation.handle_id = NEW.child_run_id
                    AND delegation.status = NEW.outcome
                    AND delegation.completed_at = NEW.created_at)
           )
    ) THEN
        RAISE EXCEPTION
            'async delegation result is not linked to an exact fenced lifecycle transition'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

DROP TRIGGER IF EXISTS trg_validate_agent_async_delegation_result_link
    ON agent_async_delegation_results;
CREATE CONSTRAINT TRIGGER trg_validate_agent_async_delegation_result_link
    AFTER INSERT ON agent_async_delegation_results
    DEFERRABLE INITIALLY DEFERRED
    FOR EACH ROW EXECUTE FUNCTION validate_agent_async_delegation_result_link();

-- Conversely, no durable handle may expose a result-bearing state without the exact immutable
-- result row. This closes direct UPDATE paths that would bypass the fenced commit CTE.
CREATE OR REPLACE FUNCTION validate_agent_async_delegation_result_state()
RETURNS trigger AS $$
BEGIN
    IF NEW.delegation_key IS NOT NULL
       AND (
            (NEW.delegation_kind = 'BACKGROUND_CHILD'
                AND NEW.status IN ('REENTRY_PENDING', 'SUCCEEDED', 'FAILED'))
            OR (NEW.delegation_kind IN ('DIRECT_CHILD', 'PARALLEL_CHILD', 'PARALLEL_GROUP')
                AND NEW.status IN ('SUCCEEDED', 'FAILED'))
       )
       AND NOT EXISTS (
            SELECT 1
              FROM agent_async_delegation_results result
             WHERE result.handle_id = NEW.handle_id
               AND result.claim_generation = NEW.claim_generation
               AND result.child_run_id = NEW.child_run_id
               AND (
                    (NEW.status = 'REENTRY_PENDING')
                    OR result.outcome = NEW.status
               )
       ) THEN
        RAISE EXCEPTION 'durable result-bearing state has no exact immutable result'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

DROP TRIGGER IF EXISTS trg_validate_agent_async_delegation_result_state
    ON agent_async_delegations;
CREATE CONSTRAINT TRIGGER trg_validate_agent_async_delegation_result_state
    AFTER INSERT OR UPDATE ON agent_async_delegations
    DEFERRABLE INITIALLY DEFERRED
    FOR EACH ROW EXECUTE FUNCTION validate_agent_async_delegation_result_state();

CREATE TABLE IF NOT EXISTS agent_async_delegation_recovery_proofs (
    handle_id UUID NOT NULL REFERENCES agent_async_delegations(handle_id) ON DELETE RESTRICT,
    previous_generation BIGINT NOT NULL,
    claim_generation BIGINT NOT NULL,
    worker_id VARCHAR(160) NOT NULL,
    proof_json JSONB NOT NULL,
    proof_fingerprint VARCHAR(64) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT pk_agent_async_delegation_recovery_proofs PRIMARY KEY (handle_id, claim_generation),
    CONSTRAINT chk_agent_async_delegation_recovery_generation CHECK (
        previous_generation >= 1 AND claim_generation = previous_generation + 1
    ),
    CONSTRAINT chk_agent_async_delegation_recovery_payload CHECK (
        NULLIF(BTRIM(worker_id), '') IS NOT NULL
        AND jsonb_typeof(proof_json) = 'object'
        AND proof_fingerprint ~ '^[0-9a-f]{64}$'
    )
);

CREATE TABLE IF NOT EXISTS agent_async_delegation_reentry_outbox (
    outbox_id UUID PRIMARY KEY,
    handle_id UUID NOT NULL UNIQUE REFERENCES agent_async_delegations(handle_id) ON DELETE RESTRICT,
    result_id UUID NOT NULL UNIQUE REFERENCES agent_async_delegation_results(result_id) ON DELETE RESTRICT,
    event_key VARCHAR(280) NOT NULL UNIQUE,
    session_id UUID NOT NULL,
    branch_id UUID NOT NULL,
    turn_id UUID NOT NULL,
    parent_message_id UUID NOT NULL,
    parent_run_id UUID NOT NULL,
    task_id UUID NOT NULL,
    status VARCHAR(20) NOT NULL DEFAULT 'PENDING',
    available_at TIMESTAMPTZ NOT NULL,
    claimed_by VARCHAR(160),
    claim_token UUID,
    claim_generation BIGINT NOT NULL DEFAULT 0,
    claimed_at TIMESTAMPTZ,
    heartbeat_at TIMESTAMPTZ,
    lease_expires_at TIMESTAMPTZ,
    attempt_count INTEGER NOT NULL DEFAULT 0,
    max_attempts INTEGER NOT NULL DEFAULT 8,
    last_error_code VARCHAR(80),
    last_error_message VARCHAR(1000),
    receipt_json JSONB,
    receipt_fingerprint VARCHAR(64),
    delivered_message_id UUID UNIQUE,
    delivered_journal_event_id UUID UNIQUE,
    created_at TIMESTAMPTZ NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,
    delivered_at TIMESTAMPTZ,
    CONSTRAINT chk_agent_async_delegation_reentry_status CHECK (
        status IN ('PENDING', 'CLAIMED', 'DELIVERED', 'DEAD_LETTER')
    ),
    CONSTRAINT chk_agent_async_delegation_reentry_attempts CHECK (
        max_attempts BETWEEN 1 AND 100
        AND attempt_count BETWEEN 0 AND max_attempts
        AND claim_generation >= 0
    ),
    CONSTRAINT chk_agent_async_delegation_reentry_claim CHECK (
        (status = 'CLAIMED'
            AND claimed_by IS NOT NULL
            AND claim_token IS NOT NULL
            AND claimed_at IS NOT NULL
            AND heartbeat_at >= claimed_at
            AND lease_expires_at > heartbeat_at)
        OR (status <> 'CLAIMED'
            AND claimed_by IS NULL
            AND claim_token IS NULL
            AND claimed_at IS NULL
            AND heartbeat_at IS NULL
            AND lease_expires_at IS NULL)
    ),
    CONSTRAINT chk_agent_async_delegation_reentry_receipt CHECK (
        (status = 'DELIVERED'
            AND jsonb_typeof(receipt_json) = 'object'
            AND receipt_fingerprint ~ '^[0-9a-f]{64}$'
            AND delivered_message_id IS NOT NULL
            AND delivered_journal_event_id IS NOT NULL
            AND delivered_at IS NOT NULL)
        OR (status <> 'DELIVERED'
            AND receipt_json IS NULL
            AND receipt_fingerprint IS NULL
            AND delivered_message_id IS NULL
            AND delivered_journal_event_id IS NULL
            AND delivered_at IS NULL)
    )
);

CREATE INDEX IF NOT EXISTS idx_agent_async_delegation_reentry_available
    ON agent_async_delegation_reentry_outbox(available_at, created_at, outbox_id)
    WHERE status = 'PENDING';

CREATE INDEX IF NOT EXISTS idx_agent_async_delegation_reentry_expired_lease
    ON agent_async_delegation_reentry_outbox(lease_expires_at, outbox_id)
    WHERE status = 'CLAIMED';

CREATE OR REPLACE FUNCTION guard_durable_agent_async_delegation()
RETURNS trigger AS $$
BEGIN
    -- Rows without a delegation key still belong to the compatibility implementation.
    IF OLD.delegation_key IS NULL THEN
        RETURN NEW;
    END IF;

    IF NEW.delegation_key IS DISTINCT FROM OLD.delegation_key
       OR NEW.request_fingerprint IS DISTINCT FROM OLD.request_fingerprint
       OR NEW.delegation_kind IS DISTINCT FROM OLD.delegation_kind
       OR NEW.parent_execution_id IS DISTINCT FROM OLD.parent_execution_id
       OR NEW.child_execution_id IS DISTINCT FROM OLD.child_execution_id
       OR NEW.session_id IS DISTINCT FROM OLD.session_id
       OR NEW.branch_id IS DISTINCT FROM OLD.branch_id
       OR NEW.turn_id IS DISTINCT FROM OLD.turn_id
       OR NEW.parent_message_id IS DISTINCT FROM OLD.parent_message_id
       OR NEW.parent_run_id IS DISTINCT FROM OLD.parent_run_id
       OR NEW.task_id IS DISTINCT FROM OLD.task_id
       OR NEW.parent_handle_id IS DISTINCT FROM OLD.parent_handle_id
       OR NEW.group_handle_id IS DISTINCT FROM OLD.group_handle_id
       OR NEW.parallel_index IS DISTINCT FROM OLD.parallel_index
       OR NEW.parallel_child_count IS DISTINCT FROM OLD.parallel_child_count
       OR NEW.target IS DISTINCT FROM OLD.target
       OR NEW.command_json IS DISTINCT FROM OLD.command_json
       OR NEW.command_canonical_json IS DISTINCT FROM OLD.command_canonical_json
       OR NEW.command_schema_version IS DISTINCT FROM OLD.command_schema_version
       OR NEW.command_fingerprint IS DISTINCT FROM OLD.command_fingerprint
       OR NEW.context_packet_json IS DISTINCT FROM OLD.context_packet_json
       OR NEW.context_packet_canonical_json IS DISTINCT FROM OLD.context_packet_canonical_json
       OR NEW.context_packet_digest IS DISTINCT FROM OLD.context_packet_digest
       OR NEW.context_packet_key_id IS DISTINCT FROM OLD.context_packet_key_id
       OR NEW.context_packet_expires_at IS DISTINCT FROM OLD.context_packet_expires_at
       OR NEW.context_packet_schema_version IS DISTINCT FROM OLD.context_packet_schema_version
       OR NEW.max_attempts IS DISTINCT FROM OLD.max_attempts THEN
        RAISE EXCEPTION 'durable async delegation command and coordinates are immutable'
            USING ERRCODE = '23514';
    END IF;

    IF OLD.status IN ('SUCCEEDED', 'FAILED', 'CANCELLED', 'REJECTED', 'OPERATOR_ACTION')
       AND NEW IS DISTINCT FROM OLD THEN
        RAISE EXCEPTION 'terminal durable async delegation is immutable'
            USING ERRCODE = '23514';
    END IF;

    IF NEW.claim_generation < OLD.claim_generation
       OR NEW.claim_generation > OLD.claim_generation + 1 THEN
        RAISE EXCEPTION 'async delegation claim generation is not monotonic'
            USING ERRCODE = '23514';
    END IF;

    IF OLD.status = 'RUNNING' AND NEW.status = 'RUNNING' THEN
        IF NEW.claim_token IS DISTINCT FROM OLD.claim_token
           AND NEW.claim_generation <> OLD.claim_generation + 1 THEN
            RAISE EXCEPTION 'a replacement lease must advance the fencing generation'
                USING ERRCODE = '23514';
        END IF;
        IF NEW.claim_token IS NOT DISTINCT FROM OLD.claim_token
           AND NEW.claim_generation <> OLD.claim_generation THEN
            RAISE EXCEPTION 'heartbeat must retain the current fencing generation'
                USING ERRCODE = '23514';
        END IF;
    END IF;

    IF OLD.status IS DISTINCT FROM NEW.status AND NOT (
        (OLD.status = 'READY' AND NEW.status IN ('RUNNING', 'CANCELLED', 'REJECTED', 'OPERATOR_ACTION'))
        OR (OLD.status = 'WAITING_CHILDREN' AND NEW.status IN (
            'SUCCEEDED', 'FAILED', 'CANCELLED', 'OPERATOR_ACTION'
        ))
        OR (OLD.status = 'RUNNING' AND NEW.status IN (
            'REENTRY_PENDING', 'SUCCEEDED', 'FAILED', 'CANCELLED', 'OPERATOR_ACTION'
        ))
        OR (OLD.status = 'RETRY_WAIT' AND NEW.status IN ('RUNNING', 'CANCELLED', 'OPERATOR_ACTION'))
        OR (OLD.status = 'REENTRY_PENDING' AND NEW.status IN ('SUCCEEDED', 'FAILED', 'OPERATOR_ACTION'))
    ) THEN
        RAISE EXCEPTION 'illegal durable async delegation status transition: % -> %', OLD.status, NEW.status
            USING ERRCODE = '23514';
    END IF;

    IF NEW.status = 'REENTRY_PENDING' AND NEW.delegation_kind <> 'BACKGROUND_CHILD' THEN
        RAISE EXCEPTION 'only BACKGROUND_CHILD may enter durable result re-entry'
            USING ERRCODE = '23514';
    END IF;
    IF OLD.status = 'WAITING_CHILDREN'
       AND NEW.delegation_kind <> 'PARALLEL_GROUP' THEN
        RAISE EXCEPTION 'WAITING_CHILDREN lifecycle is reserved for PARALLEL_GROUP'
            USING ERRCODE = '23514';
    END IF;

    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

DROP TRIGGER IF EXISTS trg_guard_durable_agent_async_delegation ON agent_async_delegations;
CREATE TRIGGER trg_guard_durable_agent_async_delegation
    BEFORE UPDATE ON agent_async_delegations
    FOR EACH ROW EXECUTE FUNCTION guard_durable_agent_async_delegation();

CREATE OR REPLACE FUNCTION guard_durable_parallel_child_insert()
RETURNS trigger AS $$
BEGIN
    IF NEW.delegation_key IS NOT NULL AND NEW.delegation_kind = 'PARALLEL_CHILD' THEN
        IF NEW.parent_handle_id IS DISTINCT FROM NEW.group_handle_id OR NOT EXISTS (
            SELECT 1
            FROM agent_async_delegations parent_group
            WHERE parent_group.handle_id = NEW.group_handle_id
              AND parent_group.delegation_kind = 'PARALLEL_GROUP'
              AND parent_group.status = 'WAITING_CHILDREN'
              AND NEW.parallel_index < parent_group.parallel_child_count
              AND parent_group.parent_execution_id = NEW.parent_execution_id
              AND parent_group.session_id = NEW.session_id
              AND parent_group.branch_id = NEW.branch_id
              AND parent_group.turn_id = NEW.turn_id
              AND parent_group.parent_message_id = NEW.parent_message_id
              AND parent_group.parent_run_id = NEW.parent_run_id
              AND parent_group.task_id = NEW.task_id
            FOR KEY SHARE
        ) THEN
            RAISE EXCEPTION 'parallel child is not linked to an open compatible group'
                USING ERRCODE = '23514';
        END IF;
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

DROP TRIGGER IF EXISTS trg_guard_durable_parallel_child_insert ON agent_async_delegations;
CREATE TRIGGER trg_guard_durable_parallel_child_insert
    BEFORE INSERT ON agent_async_delegations
    FOR EACH ROW EXECUTE FUNCTION guard_durable_parallel_child_insert();

CREATE OR REPLACE FUNCTION guard_agent_async_delegation_result_immutable()
RETURNS trigger AS $$
BEGIN
    RAISE EXCEPTION 'agent async delegation result is immutable'
        USING ERRCODE = '23514';
END;
$$ LANGUAGE plpgsql;

DROP TRIGGER IF EXISTS trg_guard_agent_async_delegation_result_immutable
    ON agent_async_delegation_results;
CREATE TRIGGER trg_guard_agent_async_delegation_result_immutable
    BEFORE UPDATE OR DELETE ON agent_async_delegation_results
    FOR EACH ROW EXECUTE FUNCTION guard_agent_async_delegation_result_immutable();

DROP TRIGGER IF EXISTS trg_guard_agent_async_delegation_recovery_proof_immutable
    ON agent_async_delegation_recovery_proofs;
CREATE TRIGGER trg_guard_agent_async_delegation_recovery_proof_immutable
    BEFORE UPDATE OR DELETE ON agent_async_delegation_recovery_proofs
    FOR EACH ROW EXECUTE FUNCTION guard_agent_async_delegation_result_immutable();

CREATE OR REPLACE FUNCTION guard_agent_async_delegation_reentry()
RETURNS trigger AS $$
BEGIN
    IF NEW.handle_id IS DISTINCT FROM OLD.handle_id
       OR NEW.result_id IS DISTINCT FROM OLD.result_id
       OR NEW.event_key IS DISTINCT FROM OLD.event_key
       OR NEW.session_id IS DISTINCT FROM OLD.session_id
       OR NEW.branch_id IS DISTINCT FROM OLD.branch_id
       OR NEW.turn_id IS DISTINCT FROM OLD.turn_id
       OR NEW.parent_message_id IS DISTINCT FROM OLD.parent_message_id
       OR NEW.parent_run_id IS DISTINCT FROM OLD.parent_run_id
       OR NEW.task_id IS DISTINCT FROM OLD.task_id
       OR NEW.max_attempts IS DISTINCT FROM OLD.max_attempts THEN
        RAISE EXCEPTION 'async delegation re-entry coordinates are immutable'
            USING ERRCODE = '23514';
    END IF;

    IF OLD.status IN ('DELIVERED', 'DEAD_LETTER') AND NEW IS DISTINCT FROM OLD THEN
        RAISE EXCEPTION 'terminal async delegation re-entry is immutable'
            USING ERRCODE = '23514';
    END IF;

    IF NEW.claim_generation < OLD.claim_generation
       OR NEW.claim_generation > OLD.claim_generation + 1 THEN
        RAISE EXCEPTION 'async delegation re-entry generation is not monotonic'
            USING ERRCODE = '23514';
    END IF;

    IF OLD.status = 'CLAIMED' AND NEW.status = 'CLAIMED' THEN
        IF NEW.claim_token IS DISTINCT FROM OLD.claim_token
           AND NEW.claim_generation <> OLD.claim_generation + 1 THEN
            RAISE EXCEPTION 'a replacement re-entry lease must advance the generation'
                USING ERRCODE = '23514';
        END IF;
        IF NEW.claim_token IS NOT DISTINCT FROM OLD.claim_token
           AND NEW.claim_generation <> OLD.claim_generation THEN
            RAISE EXCEPTION 're-entry heartbeat must retain the generation'
                USING ERRCODE = '23514';
        END IF;
    END IF;

    IF OLD.status IS DISTINCT FROM NEW.status AND NOT (
        (OLD.status = 'PENDING' AND NEW.status = 'CLAIMED')
        OR (OLD.status = 'CLAIMED' AND NEW.status IN ('PENDING', 'DELIVERED', 'DEAD_LETTER'))
    ) THEN
        RAISE EXCEPTION 'illegal async delegation re-entry transition: % -> %', OLD.status, NEW.status
            USING ERRCODE = '23514';
    END IF;

    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

DROP TRIGGER IF EXISTS trg_guard_agent_async_delegation_reentry
    ON agent_async_delegation_reentry_outbox;
CREATE TRIGGER trg_guard_agent_async_delegation_reentry
    BEFORE UPDATE ON agent_async_delegation_reentry_outbox
    FOR EACH ROW EXECUTE FUNCTION guard_agent_async_delegation_reentry();

COMMENT ON TABLE agent_async_delegation_results IS
    'Immutable full redacted result committed by the worker that owns the current fencing generation.';
COMMENT ON TABLE agent_async_delegation_reentry_outbox IS
    'Durable exactly-once re-entry work and its canonical journal/message delivery receipt.';
