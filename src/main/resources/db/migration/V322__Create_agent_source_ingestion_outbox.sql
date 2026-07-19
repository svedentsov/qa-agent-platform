-- Durable, idempotent hand-off between Source Registry transactions and asynchronous
-- extraction/indexing workers. This migration intentionally adds no worker and enables
-- no legacy dual-write path; both are activated only after backfill verification.

CREATE TABLE IF NOT EXISTS agent_source_ingestion_outbox
(
    event_id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    source_id UUID NOT NULL,
    version_id UUID NOT NULL,
    stage VARCHAR(20) NOT NULL,
    status VARCHAR(20) NOT NULL DEFAULT 'PENDING',
    idempotency_key VARCHAR(255) NOT NULL,
    payload JSONB NOT NULL DEFAULT '{}'::jsonb,
    available_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    claimed_by VARCHAR(255),
    claim_token UUID,
    claimed_at TIMESTAMPTZ,
    lease_expires_at TIMESTAMPTZ,
    attempt_count INTEGER NOT NULL DEFAULT 0,
    max_attempts INTEGER NOT NULL DEFAULT 5,
    last_error_code VARCHAR(128),
    last_error_message TEXT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    completed_at TIMESTAMPTZ,
    dead_lettered_at TIMESTAMPTZ,
    optimistic_version BIGINT NOT NULL DEFAULT 0,

    CONSTRAINT fk_agent_source_ingestion_outbox_version
        FOREIGN KEY (source_id, version_id)
        REFERENCES agent_source_versions(source_id, version_id)
        ON DELETE RESTRICT,
    CONSTRAINT uq_agent_source_ingestion_outbox_idempotency
        UNIQUE (idempotency_key),
    CONSTRAINT uq_agent_source_ingestion_outbox_version_stage
        UNIQUE (version_id, stage),
    CONSTRAINT chk_agent_source_ingestion_outbox_stage
        CHECK (stage IN ('EXTRACTION', 'INDEXING')),
    CONSTRAINT chk_agent_source_ingestion_outbox_status
        CHECK (status IN ('PENDING', 'CLAIMED', 'RETRY_WAIT', 'COMPLETED', 'DEAD_LETTER')),
    CONSTRAINT chk_agent_source_ingestion_outbox_idempotency_key
        CHECK (btrim(idempotency_key) <> ''),
    CONSTRAINT chk_agent_source_ingestion_outbox_payload
        CHECK (jsonb_typeof(payload) = 'object'),
    CONSTRAINT chk_agent_source_ingestion_outbox_attempts
        CHECK (max_attempts BETWEEN 1 AND 100 AND attempt_count BETWEEN 0 AND max_attempts),
    CONSTRAINT chk_agent_source_ingestion_outbox_claim
        CHECK (
            (
                status = 'CLAIMED'
                AND claimed_by IS NOT NULL
                AND btrim(claimed_by) <> ''
                AND claim_token IS NOT NULL
                AND claimed_at IS NOT NULL
                AND lease_expires_at IS NOT NULL
                AND lease_expires_at > claimed_at
            )
            OR (
                status <> 'CLAIMED'
                AND claimed_by IS NULL
                AND claim_token IS NULL
                AND claimed_at IS NULL
                AND lease_expires_at IS NULL
            )
        ),
    CONSTRAINT chk_agent_source_ingestion_outbox_terminal_timestamps
        CHECK (
            (status = 'COMPLETED' AND completed_at IS NOT NULL AND dead_lettered_at IS NULL)
            OR (status = 'DEAD_LETTER' AND dead_lettered_at IS NOT NULL AND completed_at IS NULL)
            OR (status NOT IN ('COMPLETED', 'DEAD_LETTER') AND completed_at IS NULL AND dead_lettered_at IS NULL)
        ),
    CONSTRAINT chk_agent_source_ingestion_outbox_error
        CHECK (last_error_message IS NULL OR last_error_code IS NOT NULL),
    CONSTRAINT chk_agent_source_ingestion_outbox_timestamps
        CHECK (
            updated_at >= created_at
            AND (claimed_at IS NULL OR claimed_at >= created_at)
            AND (completed_at IS NULL OR completed_at >= created_at)
            AND (dead_lettered_at IS NULL OR dead_lettered_at >= created_at)
        ),
    CONSTRAINT chk_agent_source_ingestion_outbox_optimistic_version
        CHECK (optimistic_version >= 0)
);

CREATE INDEX IF NOT EXISTS idx_agent_source_ingestion_outbox_available
    ON agent_source_ingestion_outbox(available_at, created_at, event_id)
    WHERE status IN ('PENDING', 'RETRY_WAIT');

CREATE INDEX IF NOT EXISTS idx_agent_source_ingestion_outbox_expired_claim
    ON agent_source_ingestion_outbox(lease_expires_at, event_id)
    WHERE status = 'CLAIMED';

CREATE INDEX IF NOT EXISTS idx_agent_source_ingestion_outbox_version_stage
    ON agent_source_ingestion_outbox(version_id, stage, status, updated_at DESC);

CREATE INDEX IF NOT EXISTS idx_agent_source_ingestion_outbox_dead_letter
    ON agent_source_ingestion_outbox(dead_lettered_at DESC, stage)
    WHERE status = 'DEAD_LETTER';

CREATE TABLE IF NOT EXISTS agent_source_backfill_runs
(
    run_id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    run_key VARCHAR(255) NOT NULL,
    status VARCHAR(40) NOT NULL DEFAULT 'RUNNING',
    discovered_count BIGINT NOT NULL DEFAULT 0,
    migrated_count BIGINT NOT NULL DEFAULT 0,
    reconciled_count BIGINT NOT NULL DEFAULT 0,
    quarantined_count BIGINT NOT NULL DEFAULT 0,
    failed_count BIGINT NOT NULL DEFAULT 0,
    checkpoint JSONB NOT NULL DEFAULT '{}'::jsonb,
    error_code VARCHAR(128),
    error_message TEXT,
    started_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    finished_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    optimistic_version BIGINT NOT NULL DEFAULT 0,

    CONSTRAINT uq_agent_source_backfill_runs_key UNIQUE (run_key),
    CONSTRAINT chk_agent_source_backfill_runs_key CHECK (btrim(run_key) <> ''),
    CONSTRAINT chk_agent_source_backfill_runs_status CHECK (
        status IN ('RUNNING', 'COMPLETED', 'COMPLETED_WITH_QUARANTINE', 'FAILED', 'CANCELLED')
    ),
    CONSTRAINT chk_agent_source_backfill_runs_counters CHECK (
        discovered_count >= 0
        AND migrated_count >= 0
        AND reconciled_count >= 0
        AND quarantined_count >= 0
        AND failed_count >= 0
    ),
    CONSTRAINT chk_agent_source_backfill_runs_checkpoint
        CHECK (jsonb_typeof(checkpoint) = 'object'),
    CONSTRAINT chk_agent_source_backfill_runs_error CHECK (
        (status = 'FAILED' AND error_code IS NOT NULL AND btrim(error_code) <> '')
        OR (status <> 'FAILED' AND error_code IS NULL AND error_message IS NULL)
    ),
    CONSTRAINT chk_agent_source_backfill_runs_error_message
        CHECK (error_message IS NULL OR error_code IS NOT NULL),
    CONSTRAINT chk_agent_source_backfill_runs_completion CHECK (
        (status = 'RUNNING' AND finished_at IS NULL)
        OR (status <> 'RUNNING' AND finished_at IS NOT NULL)
    ),
    CONSTRAINT chk_agent_source_backfill_runs_timestamps CHECK (
        started_at >= created_at
        AND updated_at >= created_at
        AND (finished_at IS NULL OR finished_at >= started_at)
    ),
    CONSTRAINT chk_agent_source_backfill_runs_optimistic_version
        CHECK (optimistic_version >= 0)
);

CREATE INDEX IF NOT EXISTS idx_agent_source_backfill_runs_status
    ON agent_source_backfill_runs(status, updated_at DESC);

CREATE INDEX IF NOT EXISTS idx_agent_source_backfill_runs_finished
    ON agent_source_backfill_runs(finished_at DESC)
    WHERE finished_at IS NOT NULL;

COMMENT ON TABLE agent_source_ingestion_outbox IS
    'Transactional outbox for one idempotent extraction and indexing event per immutable source version.';
COMMENT ON COLUMN agent_source_ingestion_outbox.claim_token IS
    'Lease ownership CAS token. Completion, retry and explicit dead-letter updates must match it and optimistic_version.';
COMMENT ON COLUMN agent_source_ingestion_outbox.attempt_count IS
    'Number of successful claims, including lease-expiry reclaims; exhausted expired claims are moved to DEAD_LETTER.';
COMMENT ON TABLE agent_source_backfill_runs IS
    'Auditable legacy-to-Source-Registry backfill runs with CAS-protected progress counters and checkpoints.';
