-- Durable multi-instance admission for ordinary session turns and deployment capacity.
-- Raw scope keys are persistence coordinates only; observability must expose scope type/work class,
-- never tenant, principal, session, work or claim identifiers as metric labels.

CREATE TABLE IF NOT EXISTS runtime_session_turn_leases
(
    session_id UUID PRIMARY KEY REFERENCES chat_sessions(session_id) ON DELETE CASCADE,
    active_work_id UUID,
    work_class VARCHAR(32),
    lease_status VARCHAR(24) NOT NULL DEFAULT 'IDLE',
    owner_id VARCHAR(255),
    claim_token UUID,
    claim_generation BIGINT NOT NULL DEFAULT 0,
    claimed_at TIMESTAMPTZ,
    heartbeat_at TIMESTAMPTZ,
    expires_at TIMESTAMPTZ,
    cancel_requested_at TIMESTAMPTZ,
    cancel_reason VARCHAR(255),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),

    CONSTRAINT chk_runtime_session_turn_lease_status CHECK (
        lease_status IN ('IDLE', 'ACTIVE', 'CANCEL_REQUESTED', 'EXPIRED')
    ),
    CONSTRAINT chk_runtime_session_turn_lease_generation CHECK (claim_generation >= 0),
    CONSTRAINT chk_runtime_session_turn_lease_work_class CHECK (
        work_class IS NULL OR work_class = 'INTERACTIVE'
    ),
    CONSTRAINT chk_runtime_session_turn_lease_shape CHECK (
        (
            lease_status = 'IDLE'
            AND active_work_id IS NULL
            AND work_class IS NULL
            AND owner_id IS NULL
            AND claim_token IS NULL
            AND claimed_at IS NULL
            AND heartbeat_at IS NULL
            AND expires_at IS NULL
            AND cancel_requested_at IS NULL
            AND cancel_reason IS NULL
        )
        OR (
            lease_status IN ('ACTIVE', 'CANCEL_REQUESTED', 'EXPIRED')
            AND active_work_id IS NOT NULL
            AND work_class IS NOT NULL
            AND owner_id IS NOT NULL
            AND btrim(owner_id) <> ''
            AND claim_token IS NOT NULL
            AND claim_generation >= 1
            AND claimed_at IS NOT NULL
            AND heartbeat_at IS NOT NULL
            AND expires_at IS NOT NULL
        )
    ),
    CONSTRAINT chk_runtime_session_turn_lease_cancel CHECK (
        (lease_status = 'CANCEL_REQUESTED' AND cancel_requested_at IS NOT NULL)
        OR (lease_status <> 'CANCEL_REQUESTED')
    ),
    CONSTRAINT chk_runtime_session_turn_lease_timestamps CHECK (
        updated_at >= created_at
        AND (claimed_at IS NULL OR heartbeat_at >= claimed_at)
        AND (heartbeat_at IS NULL OR expires_at > heartbeat_at)
        AND (cancel_requested_at IS NULL OR cancel_requested_at >= claimed_at)
    )
);

CREATE INDEX IF NOT EXISTS idx_runtime_session_turn_leases_expiry
    ON runtime_session_turn_leases(expires_at, session_id)
    WHERE lease_status IN ('ACTIVE', 'CANCEL_REQUESTED');

CREATE TABLE IF NOT EXISTS runtime_capacity_buckets
(
    scope_type VARCHAR(16) NOT NULL,
    scope_key VARCHAR(255) NOT NULL,
    work_class VARCHAR(32) NOT NULL,
    capacity_limit INTEGER NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),

    PRIMARY KEY (scope_type, scope_key, work_class),
    CONSTRAINT chk_runtime_capacity_bucket_scope_type CHECK (
        scope_type IN ('GLOBAL', 'TENANT', 'PRINCIPAL')
    ),
    CONSTRAINT chk_runtime_capacity_bucket_scope_key CHECK (btrim(scope_key) <> ''),
    CONSTRAINT chk_runtime_capacity_bucket_work_class CHECK (
        work_class IN ('INTERACTIVE', 'CHILD', 'BACKGROUND', 'MAINTENANCE', 'SYSTEM')
    ),
    CONSTRAINT chk_runtime_capacity_bucket_limit CHECK (capacity_limit > 0),
    CONSTRAINT chk_runtime_capacity_bucket_timestamps CHECK (updated_at >= created_at)
);

CREATE TABLE IF NOT EXISTS runtime_capacity_admissions
(
    work_id UUID PRIMARY KEY,
    work_class VARCHAR(32) NOT NULL,
    owner_id VARCHAR(255) NOT NULL,
    claim_token UUID NOT NULL,
    claim_generation BIGINT NOT NULL,
    lease_status VARCHAR(24) NOT NULL,
    claimed_at TIMESTAMPTZ NOT NULL,
    heartbeat_at TIMESTAMPTZ NOT NULL,
    expires_at TIMESTAMPTZ NOT NULL,
    cancel_requested_at TIMESTAMPTZ,
    cancel_reason VARCHAR(255),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),

    CONSTRAINT uq_runtime_capacity_admission_work_class UNIQUE (work_id, work_class),
    CONSTRAINT chk_runtime_capacity_admission_work_class CHECK (
        work_class IN ('INTERACTIVE', 'CHILD', 'BACKGROUND', 'MAINTENANCE', 'SYSTEM')
    ),
    CONSTRAINT chk_runtime_capacity_admission_owner CHECK (btrim(owner_id) <> ''),
    CONSTRAINT chk_runtime_capacity_admission_generation CHECK (claim_generation >= 1),
    CONSTRAINT chk_runtime_capacity_admission_status CHECK (
        lease_status IN ('ACTIVE', 'CANCEL_REQUESTED', 'RELEASED', 'EXPIRED')
    ),
    CONSTRAINT chk_runtime_capacity_admission_cancel CHECK (
        (lease_status = 'CANCEL_REQUESTED' AND cancel_requested_at IS NOT NULL)
        OR (lease_status <> 'CANCEL_REQUESTED')
    ),
    CONSTRAINT chk_runtime_capacity_admission_timestamps CHECK (
        updated_at >= created_at
        AND heartbeat_at >= claimed_at
        AND expires_at > heartbeat_at
        AND (cancel_requested_at IS NULL OR cancel_requested_at >= claimed_at)
    )
);

CREATE TABLE IF NOT EXISTS runtime_capacity_allocations
(
    work_id UUID NOT NULL,
    scope_type VARCHAR(16) NOT NULL,
    scope_key VARCHAR(255) NOT NULL,
    work_class VARCHAR(32) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),

    PRIMARY KEY (work_id, scope_type, scope_key, work_class),
    CONSTRAINT uq_runtime_capacity_allocation_scope UNIQUE (work_id, scope_type),
    CONSTRAINT fk_runtime_capacity_allocation_admission
        FOREIGN KEY (work_id, work_class)
        REFERENCES runtime_capacity_admissions(work_id, work_class)
        ON DELETE CASCADE,
    CONSTRAINT fk_runtime_capacity_allocation_bucket
        FOREIGN KEY (scope_type, scope_key, work_class)
        REFERENCES runtime_capacity_buckets(scope_type, scope_key, work_class)
        ON DELETE RESTRICT
);

CREATE INDEX IF NOT EXISTS idx_runtime_capacity_admissions_expiry
    ON runtime_capacity_admissions(expires_at, work_id)
    WHERE lease_status IN ('ACTIVE', 'CANCEL_REQUESTED');

CREATE INDEX IF NOT EXISTS idx_runtime_capacity_allocations_bucket
    ON runtime_capacity_allocations(scope_type, scope_key, work_class, work_id);

COMMENT ON TABLE runtime_session_turn_leases IS
    'One durable, fenced ordinary-turn lease per chat session. Rows remain after release to preserve monotonic generation.';
COMMENT ON TABLE runtime_capacity_buckets IS
    'Deployment-global and tenant/principal bulkhead definitions locked in stable key order during admission.';
COMMENT ON TABLE runtime_capacity_admissions IS
    'One fenced capacity admission per runtime work item; cancel requests retain capacity until release or expiry.';
COMMENT ON COLUMN runtime_capacity_admissions.claim_generation IS
    'Monotonic generation incremented on every successful reacquisition of the same work id.';
