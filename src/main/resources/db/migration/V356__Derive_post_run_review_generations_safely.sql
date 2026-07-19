CREATE SEQUENCE IF NOT EXISTS agent_post_run_review_generation_seq
    AS BIGINT
    MINVALUE 1;

DO $$
DECLARE
    first_unused_generation BIGINT;
BEGIN
    SELECT GREATEST(COALESCE(MAX(generation), 0) + 1, 1)
    INTO first_unused_generation
    FROM agent_post_run_reviews;

    PERFORM setval(
        'agent_post_run_review_generation_seq',
        first_unused_generation,
        false
    );
END;
$$;

ALTER TABLE agent_post_run_reviews
    ADD COLUMN IF NOT EXISTS derived_from_review_id UUID,
    ADD COLUMN IF NOT EXISTS derivation_kind VARCHAR(32),
    ADD COLUMN IF NOT EXISTS derivation_key VARCHAR(64);

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1
        FROM pg_constraint
        WHERE conname = 'fk_agent_post_run_review_derivation_source'
          AND conrelid = 'agent_post_run_reviews'::regclass
    ) THEN
        ALTER TABLE agent_post_run_reviews
            ADD CONSTRAINT fk_agent_post_run_review_derivation_source
            FOREIGN KEY (derived_from_review_id)
            REFERENCES agent_post_run_reviews(id)
            ON DELETE RESTRICT;
    END IF;
END;
$$;

ALTER TABLE agent_post_run_reviews
    DROP CONSTRAINT IF EXISTS chk_agent_post_run_review_derivation_shape;
ALTER TABLE agent_post_run_reviews
    ADD CONSTRAINT chk_agent_post_run_review_derivation_shape CHECK (
        (
            derived_from_review_id IS NULL
            AND derivation_kind IS NULL
            AND derivation_key IS NULL
        )
        OR (
            derived_from_review_id IS NOT NULL
            AND derivation_kind IN ('MANUAL_RETRY', 'MANUAL_REPLAY')
            AND derivation_key ~ '^[0-9a-f]{64}$'
            AND derived_from_review_id <> id
        )
    );

CREATE UNIQUE INDEX IF NOT EXISTS ux_agent_post_run_review_derivation
    ON agent_post_run_reviews (
        derived_from_review_id,
        derivation_kind,
        derivation_key
    )
    WHERE derived_from_review_id IS NOT NULL;

CREATE OR REPLACE FUNCTION guard_agent_post_run_review_derivation_identity()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    IF NEW.derived_from_review_id IS DISTINCT FROM OLD.derived_from_review_id
       OR NEW.derivation_kind IS DISTINCT FROM OLD.derivation_kind
       OR NEW.derivation_key IS DISTINCT FROM OLD.derivation_key THEN
        RAISE EXCEPTION 'post-run review derivation identity is immutable'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

DROP TRIGGER IF EXISTS trg_guard_agent_post_run_review_derivation_identity
    ON agent_post_run_reviews;
CREATE TRIGGER trg_guard_agent_post_run_review_derivation_identity
BEFORE UPDATE OF derived_from_review_id, derivation_kind, derivation_key
ON agent_post_run_reviews
FOR EACH ROW
EXECUTE FUNCTION guard_agent_post_run_review_derivation_identity();

COMMENT ON COLUMN agent_post_run_reviews.derived_from_review_id IS
    'Immutable source review for a manual retry or approved replay generation.';
COMMENT ON COLUMN agent_post_run_reviews.derivation_kind IS
    'Bounded derivation operation: MANUAL_RETRY or MANUAL_REPLAY.';
COMMENT ON COLUMN agent_post_run_reviews.derivation_key IS
    'Exact idempotency fingerprint for one derivation request.';
