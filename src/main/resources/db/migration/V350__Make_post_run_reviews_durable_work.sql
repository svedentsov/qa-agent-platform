ALTER TABLE agent_post_run_reviews
    ADD COLUMN IF NOT EXISTS generation BIGINT NOT NULL DEFAULT 0,
    ADD COLUMN IF NOT EXISTS phase VARCHAR(40) NOT NULL DEFAULT 'PREPARING',
    ADD COLUMN IF NOT EXISTS available_at TIMESTAMPTZ,
    ADD COLUMN IF NOT EXISTS claimed_by VARCHAR(160),
    ADD COLUMN IF NOT EXISTS claim_token UUID,
    ADD COLUMN IF NOT EXISTS claimed_at TIMESTAMPTZ,
    ADD COLUMN IF NOT EXISTS lease_expires_at TIMESTAMPTZ,
    ADD COLUMN IF NOT EXISTS heartbeat_at TIMESTAMPTZ,
    ADD COLUMN IF NOT EXISTS attempt_count INTEGER NOT NULL DEFAULT 0,
    ADD COLUMN IF NOT EXISTS max_attempts INTEGER NOT NULL DEFAULT 4,
    ADD COLUMN IF NOT EXISTS optimistic_version BIGINT NOT NULL DEFAULT 0,
    ADD COLUMN IF NOT EXISTS cancel_requested_at TIMESTAMPTZ,
    ADD COLUMN IF NOT EXISTS cancel_requested_by VARCHAR(160),
    ADD COLUMN IF NOT EXISTS cancel_reason_code VARCHAR(80),
    ADD COLUMN IF NOT EXISTS reviewer_output_json TEXT,
    ADD COLUMN IF NOT EXISTS reviewer_output_hash VARCHAR(64);

-- The V312 constraint rejects RECOVERY_ACTION_REQUIRED, so widen it before
-- migrating ambiguous legacy RUNNING rows.
ALTER TABLE agent_post_run_reviews
    DROP CONSTRAINT IF EXISTS chk_agent_post_run_reviews_status;
ALTER TABLE agent_post_run_reviews
    ADD CONSTRAINT chk_agent_post_run_reviews_status CHECK (status IN (
        'QUEUED', 'RUNNING', 'COMPLETED', 'SKIPPED',
        'FAILED_RETRYABLE', 'FAILED_FINAL', 'CANCELLED',
        'RECOVERY_ACTION_REQUIRED'
    ));

UPDATE agent_post_run_reviews
SET status = 'RECOVERY_ACTION_REQUIRED',
    phase = 'RECOVERY_ACTION_REQUIRED',
    failure_type = COALESCE(failure_type, 'LEGACY_RUNNING_STATE_AMBIGUOUS'),
    failure_message = COALESCE(
        failure_message,
        'Legacy RUNNING review cannot prove whether candidate side effects were already applied.'
    ),
    claimed_by = NULL,
    claim_token = NULL,
    claimed_at = NULL,
    lease_expires_at = NULL,
    heartbeat_at = NULL,
    updated_at = GREATEST(updated_at, clock_timestamp())
WHERE status = 'RUNNING';

UPDATE agent_post_run_reviews
SET phase = CASE
        WHEN status IN ('COMPLETED', 'SKIPPED', 'FAILED_FINAL') THEN 'TERMINAL'
        WHEN status = 'RECOVERY_ACTION_REQUIRED' THEN 'RECOVERY_ACTION_REQUIRED'
        ELSE 'PREPARING'
    END,
    available_at = COALESCE(next_retry_at, created_at, clock_timestamp()),
    attempt_count = LEAST(GREATEST(COALESCE(retry_count, 0), 0), 99),
    max_attempts = LEAST(GREATEST(COALESCE(retry_count, 0) + 1, 4), 100),
    generation = GREATEST(generation, 0),
    optimistic_version = GREATEST(optimistic_version, 0);

ALTER TABLE agent_post_run_reviews
    ALTER COLUMN available_at SET DEFAULT now(),
    ALTER COLUMN available_at SET NOT NULL;

ALTER TABLE agent_post_run_reviews
    DROP CONSTRAINT IF EXISTS chk_agent_post_run_reviews_phase;
ALTER TABLE agent_post_run_reviews
    ADD CONSTRAINT chk_agent_post_run_reviews_phase CHECK (phase IN (
        'PREPARING', 'REVIEWING', 'OUTPUT_PERSISTED', 'ROUTING',
        'FINALIZING', 'TERMINAL', 'RECOVERY_ACTION_REQUIRED'
    ));

ALTER TABLE agent_post_run_reviews
    DROP CONSTRAINT IF EXISTS chk_agent_post_run_reviews_durable_counters;
ALTER TABLE agent_post_run_reviews
    ADD CONSTRAINT chk_agent_post_run_reviews_durable_counters CHECK (
        generation >= 0
        AND attempt_count >= 0
        AND max_attempts BETWEEN 1 AND 100
        AND attempt_count <= max_attempts
        AND optimistic_version >= 0
    );

ALTER TABLE agent_post_run_reviews
    DROP CONSTRAINT IF EXISTS chk_agent_post_run_reviews_claim_shape;
ALTER TABLE agent_post_run_reviews
    ADD CONSTRAINT chk_agent_post_run_reviews_claim_shape CHECK (
        (
            status = 'RUNNING'
            AND claimed_by IS NOT NULL
            AND claim_token IS NOT NULL
            AND claimed_at IS NOT NULL
            AND lease_expires_at IS NOT NULL
            AND heartbeat_at IS NOT NULL
            AND lease_expires_at > heartbeat_at
        )
        OR
        (
            status <> 'RUNNING'
            AND claimed_by IS NULL
            AND claim_token IS NULL
            AND claimed_at IS NULL
            AND lease_expires_at IS NULL
            AND heartbeat_at IS NULL
        )
    );

ALTER TABLE agent_post_run_reviews
    DROP CONSTRAINT IF EXISTS chk_agent_post_run_reviews_reviewer_output;
ALTER TABLE agent_post_run_reviews
    ADD CONSTRAINT chk_agent_post_run_reviews_reviewer_output CHECK (
        (reviewer_output_json IS NULL AND reviewer_output_hash IS NULL)
        OR (
            reviewer_output_json IS NOT NULL
            AND reviewer_output_hash ~ '^[0-9a-f]{64}$'
            AND reviewer_output_hash = encode(digest(reviewer_output_json, 'sha256'), 'hex')
        )
    );

ALTER TABLE agent_post_run_reviews
    DROP CONSTRAINT IF EXISTS chk_agent_post_run_reviews_cancel_request;
ALTER TABLE agent_post_run_reviews
    ADD CONSTRAINT chk_agent_post_run_reviews_cancel_request CHECK (
        (
            cancel_requested_at IS NULL
            AND cancel_requested_by IS NULL
            AND cancel_reason_code IS NULL
        )
        OR (
            cancel_requested_at IS NOT NULL
            AND NULLIF(BTRIM(cancel_requested_by), '') IS NOT NULL
            AND NULLIF(BTRIM(cancel_reason_code), '') IS NOT NULL
        )
    );

CREATE OR REPLACE FUNCTION guard_agent_post_run_review_cancel_request()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    IF OLD.cancel_requested_at IS NOT NULL AND (
        NEW.cancel_requested_at IS DISTINCT FROM OLD.cancel_requested_at
        OR NEW.cancel_requested_by IS DISTINCT FROM OLD.cancel_requested_by
        OR NEW.cancel_reason_code IS DISTINCT FROM OLD.cancel_reason_code
    ) THEN
        RAISE EXCEPTION 'post-run review cancellation request is immutable'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

DROP TRIGGER IF EXISTS trg_guard_agent_post_run_review_cancel_request
    ON agent_post_run_reviews;
CREATE TRIGGER trg_guard_agent_post_run_review_cancel_request
BEFORE UPDATE OF cancel_requested_at, cancel_requested_by, cancel_reason_code
ON agent_post_run_reviews
FOR EACH ROW
EXECUTE FUNCTION guard_agent_post_run_review_cancel_request();

DROP INDEX IF EXISTS ux_agent_post_run_reviews_idempotency;
CREATE UNIQUE INDEX IF NOT EXISTS ux_agent_post_run_reviews_generation
    ON agent_post_run_reviews (
        trajectory_id,
        reviewer_version,
        runtime_mode_fingerprint,
        generation
    );

CREATE INDEX IF NOT EXISTS idx_agent_post_run_reviews_ready_work
    ON agent_post_run_reviews (available_at, created_at, id)
    WHERE status IN ('QUEUED', 'FAILED_RETRYABLE');

CREATE INDEX IF NOT EXISTS idx_agent_post_run_reviews_expired_lease
    ON agent_post_run_reviews (lease_expires_at, id)
    WHERE status = 'RUNNING';

CREATE TABLE IF NOT EXISTS agent_post_run_review_candidate_receipts
(
    review_id UUID NOT NULL REFERENCES agent_post_run_reviews(id) ON DELETE CASCADE,
    generation BIGINT NOT NULL,
    decision_index INTEGER NOT NULL,
    decision_key VARCHAR(64) NOT NULL,
    ref_json TEXT NOT NULL,
    payload_hash VARCHAR(64) GENERATED ALWAYS AS (
        encode(digest(ref_json, 'sha256'), 'hex')
    ) STORED,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (review_id, generation, decision_key),
    CONSTRAINT uq_agent_post_run_review_receipt_index
        UNIQUE (review_id, generation, decision_index),
    CONSTRAINT chk_agent_post_run_review_receipt_generation CHECK (generation >= 0),
    CONSTRAINT chk_agent_post_run_review_receipt_index CHECK (decision_index >= 0),
    CONSTRAINT chk_agent_post_run_review_receipt_key CHECK (
        decision_key ~ '^[0-9a-f]{64}$'
    )
);

CREATE INDEX IF NOT EXISTS idx_agent_post_run_review_receipts_review
    ON agent_post_run_review_candidate_receipts(review_id, generation, decision_index);

CREATE OR REPLACE FUNCTION prevent_agent_post_run_review_receipt_update()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    IF TG_OP = 'UPDATE' THEN
        RAISE EXCEPTION 'post-run review candidate receipts are immutable';
    END IF;
    IF TG_OP = 'DELETE' AND EXISTS (
        SELECT 1 FROM agent_post_run_reviews review WHERE review.id = OLD.review_id
    ) THEN
        RAISE EXCEPTION 'post-run review candidate receipts are immutable';
    END IF;
    -- Parent review deletion remains possible through the declared ON DELETE CASCADE.
    RETURN OLD;
END;
$$;

DROP TRIGGER IF EXISTS trg_immutable_agent_post_run_review_receipt
    ON agent_post_run_review_candidate_receipts;
CREATE TRIGGER trg_immutable_agent_post_run_review_receipt
BEFORE UPDATE OR DELETE ON agent_post_run_review_candidate_receipts
FOR EACH ROW
EXECUTE FUNCTION prevent_agent_post_run_review_receipt_update();

CREATE OR REPLACE FUNCTION audit_agent_post_run_review_durable_transition()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    INSERT INTO agent_post_run_review_audit_events(
        id, review_id, event_type, actor, reason, details_json, created_at
    )
    SELECT gen_random_uuid(),
           NEW.id,
           event.event_type,
           CASE
               WHEN event.event_type = 'CANCEL_REQUESTED' THEN NEW.cancel_requested_by
               ELSE 'durable-post-run-worker'
           END,
           CASE
               WHEN event.event_type = 'CANCEL_REQUESTED' THEN NEW.cancel_reason_code
               ELSE NULL
           END,
           jsonb_build_object(
               'status', NEW.status,
               'phase', NEW.phase,
               'generation', NEW.generation,
               'attemptCount', NEW.attempt_count
           )::text,
           clock_timestamp()
    FROM (VALUES
        (CASE
            WHEN NEW.status = 'RUNNING'
             AND OLD.status IN ('QUEUED', 'FAILED_RETRYABLE')
             AND NEW.claim_token IS DISTINCT FROM OLD.claim_token
                THEN 'CLAIMED'
         END),
        (CASE
            WHEN OLD.evidence_summary IS DISTINCT FROM NEW.evidence_summary
             AND NEW.evidence_summary IS NOT NULL
                THEN 'EVIDENCE_ATTACHED'
         END),
        (CASE
            WHEN OLD.reviewer_output_json IS NULL
             AND NEW.reviewer_output_json IS NOT NULL
                THEN 'OUTPUT_PERSISTED'
         END),
        (CASE
            WHEN OLD.phase IS DISTINCT FROM NEW.phase
             AND NEW.phase IN ('ROUTING', 'FINALIZING')
                THEN 'PHASE_CHANGED'
         END),
        (CASE
            WHEN OLD.status IS DISTINCT FROM NEW.status
             AND NEW.status = 'FAILED_RETRYABLE'
                THEN 'RETRY_SCHEDULED'
         END),
        (CASE
            WHEN OLD.status IS DISTINCT FROM NEW.status
             AND NEW.status = 'FAILED_FINAL'
                THEN 'FAILED'
         END),
        (CASE
            WHEN OLD.status IS DISTINCT FROM NEW.status
             AND NEW.status = 'COMPLETED'
                THEN 'COMPLETED'
         END),
        (CASE
            WHEN OLD.status IS DISTINCT FROM NEW.status
             AND NEW.status = 'SKIPPED'
                THEN 'SKIPPED'
         END),
        (CASE
            WHEN OLD.status IS DISTINCT FROM NEW.status
             AND NEW.status = 'CANCELLED'
                THEN 'CANCELLED'
         END),
        (CASE
            WHEN OLD.status = 'RUNNING'
             AND NEW.status = 'QUEUED'
                THEN 'RECOVERED'
         END),
        (CASE
            WHEN OLD.cancel_requested_at IS NULL
             AND NEW.cancel_requested_at IS NOT NULL
                THEN 'CANCEL_REQUESTED'
         END)
    ) AS event(event_type)
    WHERE event.event_type IS NOT NULL;
    RETURN NEW;
END;
$$;

DROP TRIGGER IF EXISTS trg_agent_post_run_review_durable_audit
    ON agent_post_run_reviews;
CREATE TRIGGER trg_agent_post_run_review_durable_audit
AFTER UPDATE ON agent_post_run_reviews
FOR EACH ROW
EXECUTE FUNCTION audit_agent_post_run_review_durable_transition();

CREATE OR REPLACE FUNCTION prevent_agent_post_run_review_audit_mutation()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    IF TG_OP = 'UPDATE' THEN
        RAISE EXCEPTION 'post-run review audit events are immutable';
    END IF;
    IF TG_OP = 'DELETE' AND EXISTS (
        SELECT 1 FROM agent_post_run_reviews review WHERE review.id = OLD.review_id
    ) THEN
        RAISE EXCEPTION 'post-run review audit events are immutable';
    END IF;
    -- Parent review deletion remains possible through the declared ON DELETE CASCADE.
    RETURN OLD;
END;
$$;

DROP TRIGGER IF EXISTS trg_immutable_agent_post_run_review_audit
    ON agent_post_run_review_audit_events;
CREATE TRIGGER trg_immutable_agent_post_run_review_audit
BEFORE UPDATE OR DELETE ON agent_post_run_review_audit_events
FOR EACH ROW
EXECUTE FUNCTION prevent_agent_post_run_review_audit_mutation();

-- The legacy RUNNING conversion happened before the trigger was installed.
INSERT INTO agent_post_run_review_audit_events(
    id, review_id, event_type, actor, reason, details_json, created_at
)
SELECT gen_random_uuid(),
       review.id,
       'RECOVERY_ACTION_REQUIRED',
       'v350-migration',
       'Legacy RUNNING state had no provable side-effect checkpoint.',
       jsonb_build_object(
           'status', review.status,
           'phase', review.phase,
           'generation', review.generation,
           'attemptCount', review.attempt_count
       )::text,
       clock_timestamp()
FROM agent_post_run_reviews review
WHERE review.status = 'RECOVERY_ACTION_REQUIRED'
  AND NOT EXISTS (
      SELECT 1
      FROM agent_post_run_review_audit_events audit
      WHERE audit.review_id = review.id
        AND audit.event_type = 'RECOVERY_ACTION_REQUIRED'
  );

-- Candidate creation predates durable post-run receipts. Preserve the newest usable row and
-- exclude older duplicate post-run candidates before enforcing the side-effect idempotency key.
WITH ranked AS (
    SELECT id,
           row_number() OVER (
               PARTITION BY source_trajectory_id, candidate_type, COALESCE(target_ref, '')
               ORDER BY created_at DESC, id DESC
           ) AS duplicate_rank
    FROM agent_learning_candidates
    WHERE source_trajectory_id IS NOT NULL
      AND patch_json ~ '"source"[[:space:]]*:[[:space:]]*"post_run_review"'
      AND excluded_from_learning = FALSE
)
UPDATE agent_learning_candidates candidate
SET excluded_from_learning = TRUE,
    integrity_status = 'SUPERSEDED_DUPLICATE',
    integrity_reason = COALESCE(
        integrity_reason,
        'Superseded by V350 durable post-run candidate idempotency.'
    ),
    updated_at = GREATEST(updated_at, clock_timestamp())
FROM ranked
WHERE candidate.id = ranked.id
  AND ranked.duplicate_rank > 1;

CREATE UNIQUE INDEX IF NOT EXISTS ux_agent_learning_post_run_candidate_effect
    ON agent_learning_candidates(
        source_trajectory_id,
        candidate_type,
        (COALESCE(target_ref, ''))
    )
    WHERE source_trajectory_id IS NOT NULL
      AND excluded_from_learning = FALSE
      AND patch_json ~ '"source"[[:space:]]*:[[:space:]]*"post_run_review"';

COMMENT ON TABLE agent_post_run_review_candidate_receipts IS
    'Immutable receipts proving which post-run candidate decisions were already routed.';
