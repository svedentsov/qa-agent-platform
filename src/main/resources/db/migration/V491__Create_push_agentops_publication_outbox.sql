CREATE TABLE push_agentops_publication_outbox
(
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL REFERENCES test_case_projects(id)
        ON DELETE RESTRICT,
    run_id UUID NOT NULL REFERENCES push_evaluation_runs(id)
        ON DELETE RESTRICT,
    publication_type VARCHAR(32) NOT NULL,
    status VARCHAR(24) NOT NULL DEFAULT 'PENDING',
    attempt_count INTEGER NOT NULL DEFAULT 0,
    next_attempt_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    lease_owner VARCHAR(160),
    lease_token UUID,
    lease_expires_at TIMESTAMPTZ,
    failure_code VARCHAR(80),
    scorecard_id UUID,
    created_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    published_at TIMESTAMPTZ,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    metadata_expires_at TIMESTAMPTZ NOT NULL,

    CONSTRAINT uq_push_agentops_publication_run UNIQUE (run_id),
    CONSTRAINT chk_push_agentops_publication_type
        CHECK (publication_type = 'COMPLETED_BATCH_SCORECARD'),
    CONSTRAINT chk_push_agentops_publication_status
        CHECK (status IN (
            'PENDING', 'CLAIMED', 'RETRY_WAIT', 'PUBLISHED', 'FAILED'
        )),
    CONSTRAINT chk_push_agentops_publication_attempt
        CHECK (attempt_count >= 0),
    CONSTRAINT chk_push_agentops_publication_lease
        CHECK (
            (
                status = 'CLAIMED'
                AND lease_owner IS NOT NULL
                AND lease_token IS NOT NULL
                AND lease_expires_at IS NOT NULL
            )
            OR
            (
                status <> 'CLAIMED'
                AND lease_owner IS NULL
                AND lease_token IS NULL
                AND lease_expires_at IS NULL
            )
        ),
    CONSTRAINT chk_push_agentops_publication_terminal
        CHECK (
            (
                status = 'PUBLISHED'
                AND scorecard_id IS NOT NULL
                AND published_at IS NOT NULL
                AND failure_code IS NULL
            )
            OR
            (
                status <> 'PUBLISHED'
                AND scorecard_id IS NULL
                AND published_at IS NULL
            )
        ),
    CONSTRAINT chk_push_agentops_publication_timestamps
        CHECK (
            updated_at >= created_at
            AND metadata_expires_at > created_at
        )
);

CREATE INDEX idx_push_agentops_publication_claim
    ON push_agentops_publication_outbox (
        status,
        next_attempt_at,
        created_at
    )
    WHERE status IN ('PENDING', 'RETRY_WAIT', 'CLAIMED');

CREATE OR REPLACE FUNCTION validate_push_agentops_publication()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $validate_push_agentops_publication$
DECLARE
    source_project_id UUID;
    source_status VARCHAR(24);
    source_score NUMERIC(6, 3);
    source_verdict VARCHAR(16);
    source_decision_version BIGINT;
    source_completed_at TIMESTAMPTZ;
    source_metadata_expires_at TIMESTAMPTZ;
BEGIN
    SELECT
        project_id,
        status,
        total_score,
        verdict,
        decision_version,
        completed_at,
        metadata_expires_at
    INTO
        source_project_id,
        source_status,
        source_score,
        source_verdict,
        source_decision_version,
        source_completed_at,
        source_metadata_expires_at
    FROM push_evaluation_runs
    WHERE id = NEW.run_id
    FOR KEY SHARE;

    IF source_project_id IS DISTINCT FROM NEW.project_id
        OR source_status IS DISTINCT FROM 'COMPLETED'
        OR source_score IS NULL
        OR source_verdict IS NULL
        OR source_decision_version < 1
        OR source_completed_at IS NULL
        OR source_metadata_expires_at IS NULL
        OR NEW.created_at < source_completed_at
        OR NEW.metadata_expires_at IS DISTINCT FROM
            source_metadata_expires_at
    THEN
        RAISE EXCEPTION 'invalid Push AgentOps publication source'
            USING ERRCODE = '23514';
    END IF;

    RETURN NEW;
END
$validate_push_agentops_publication$;

CREATE TRIGGER trg_push_agentops_publication_validate
    BEFORE INSERT ON push_agentops_publication_outbox
    FOR EACH ROW
    EXECUTE FUNCTION validate_push_agentops_publication();

REVOKE ALL ON TABLE push_agentops_publication_outbox FROM PUBLIC;
REVOKE ALL ON FUNCTION validate_push_agentops_publication() FROM PUBLIC;

DO $push_agentops_publication_acl$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_runtime') THEN
        GRANT SELECT, INSERT ON TABLE
            push_agentops_publication_outbox TO qa_runtime;
        GRANT UPDATE (
            status,
            attempt_count,
            next_attempt_at,
            lease_owner,
            lease_token,
            lease_expires_at,
            failure_code,
            scorecard_id,
            published_at,
            updated_at
        ) ON TABLE push_agentops_publication_outbox TO qa_runtime;
    END IF;
END
$push_agentops_publication_acl$;

COMMENT ON TABLE push_agentops_publication_outbox IS
    'Privacy-minimal transactional outbox for completed batch scorecards; individual row revisions never enter this table.';
