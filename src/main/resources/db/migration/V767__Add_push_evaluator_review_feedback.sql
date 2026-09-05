-- Durable, project-scoped reviewer feedback for global Push Quality
-- evaluator definitions.  Feedback and links are append-only; corrections
-- are represented by a new row whose supersedes_feedback_id points at the
-- immutable original.

CREATE TABLE push_evaluator_review_feedback
(
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL
        REFERENCES test_case_projects(id) ON DELETE RESTRICT,
    sentiment VARCHAR(16) NOT NULL,
    push_title TEXT NOT NULL,
    push_description TEXT NOT NULL,
    reviewer_comment TEXT,
    proposed_title TEXT,
    proposed_description TEXT,
    reviewer_id VARCHAR(255) NOT NULL,
    reviewer_name VARCHAR(255) NOT NULL,
    source_name VARCHAR(512),
    source_observed_on DATE,
    source_row_number INTEGER,
    source_sha256 CHAR(64),
    source_original_score NUMERIC(5, 4),
    supersedes_feedback_id UUID
        REFERENCES push_evaluator_review_feedback(id) ON DELETE RESTRICT,
    idempotency_key_hash CHAR(64) NOT NULL,
    request_fingerprint CHAR(64) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,

    CONSTRAINT uq_push_evaluator_review_feedback_idempotency
        UNIQUE (project_id, reviewer_id, idempotency_key_hash),
    CONSTRAINT uq_push_evaluator_review_feedback_supersedes
        UNIQUE (supersedes_feedback_id),
    CONSTRAINT chk_push_evaluator_review_feedback_sentiment
        CHECK (sentiment IN ('LIKE', 'DISLIKE')),
    CONSTRAINT chk_push_evaluator_review_feedback_text
        CHECK (
            push_title = btrim(push_title)
            AND char_length(push_title) BETWEEN 1 AND 5000
            AND push_description = btrim(push_description)
            AND char_length(push_description) BETWEEN 1 AND 10000
            AND (
                reviewer_comment IS NULL
                OR (
                    reviewer_comment = btrim(reviewer_comment)
                    AND char_length(reviewer_comment) BETWEEN 1 AND 20000
                )
            )
            AND reviewer_id = btrim(reviewer_id)
            AND char_length(reviewer_id) BETWEEN 1 AND 255
            AND reviewer_name = btrim(reviewer_name)
            AND char_length(reviewer_name) BETWEEN 1 AND 255
            AND (
                proposed_title IS NULL
                OR (
                    proposed_title = btrim(proposed_title)
                    AND char_length(proposed_title) BETWEEN 1 AND 5000
                )
            )
            AND (
                proposed_description IS NULL
                OR (
                    proposed_description = btrim(proposed_description)
                    AND char_length(proposed_description) BETWEEN 1 AND 10000
                )
            )
        ),
    CONSTRAINT chk_push_evaluator_review_feedback_source
        CHECK (
            (
                source_name IS NULL
                AND source_observed_on IS NULL
                AND source_row_number IS NULL
                AND source_sha256 IS NULL
                AND source_original_score IS NULL
            )
            OR (
                source_name = btrim(source_name)
                AND char_length(source_name) BETWEEN 1 AND 512
                AND source_observed_on IS NOT NULL
                AND source_row_number > 0
                AND source_sha256 ~ '^[0-9a-f]{64}$'
                AND (
                    source_original_score IS NULL
                    OR source_original_score BETWEEN 0 AND 1
                )
            )
        ),
    CONSTRAINT chk_push_evaluator_review_feedback_hashes
        CHECK (
            idempotency_key_hash ~ '^[0-9a-f]{64}$'
            AND request_fingerprint ~ '^[0-9a-f]{64}$'
        ),
    CONSTRAINT chk_push_evaluator_review_feedback_supersession
        CHECK (supersedes_feedback_id IS DISTINCT FROM id)
);

CREATE UNIQUE INDEX uq_push_evaluator_review_feedback_source_revision
    ON push_evaluator_review_feedback (
        project_id,
        source_sha256,
        source_row_number,
        COALESCE(
            supersedes_feedback_id,
            '00000000-0000-0000-0000-000000000000'::UUID
        )
    )
    WHERE source_sha256 IS NOT NULL
      AND source_row_number IS NOT NULL;

CREATE INDEX idx_push_evaluator_review_feedback_project_created
    ON push_evaluator_review_feedback(project_id, created_at DESC, id DESC);

CREATE TABLE push_evaluator_review_feedback_links
(
    feedback_id UUID NOT NULL
        REFERENCES push_evaluator_review_feedback(id) ON DELETE RESTRICT,
    evaluator_code VARCHAR(120) NOT NULL
        REFERENCES push_evaluator_template_definitions(evaluator_code)
        ON DELETE RESTRICT,
    evaluator_version_id UUID,
    created_at TIMESTAMPTZ NOT NULL,

    PRIMARY KEY (feedback_id, evaluator_code),
    CONSTRAINT fk_push_evaluator_review_feedback_link_version
        FOREIGN KEY (evaluator_version_id, evaluator_code)
        REFERENCES push_evaluator_template_versions(id, evaluator_code)
        ON DELETE RESTRICT
);

CREATE INDEX idx_push_evaluator_review_feedback_links_evaluator
    ON push_evaluator_review_feedback_links(
        evaluator_code, created_at DESC, feedback_id
    );

CREATE OR REPLACE FUNCTION reject_push_evaluator_review_feedback_mutation()
RETURNS trigger
LANGUAGE plpgsql
AS $reject_push_evaluator_review_feedback_mutation$
BEGIN
    RAISE EXCEPTION 'push evaluator review feedback is append-only'
        USING ERRCODE = '23514';
END
$reject_push_evaluator_review_feedback_mutation$;

CREATE TRIGGER trg_reject_push_evaluator_review_feedback_mutation
    BEFORE UPDATE OR DELETE ON push_evaluator_review_feedback
    FOR EACH ROW EXECUTE FUNCTION
        reject_push_evaluator_review_feedback_mutation();

CREATE TRIGGER trg_reject_push_evaluator_review_feedback_link_mutation
    BEFORE UPDATE OR DELETE ON push_evaluator_review_feedback_links
    FOR EACH ROW EXECUTE FUNCTION
        reject_push_evaluator_review_feedback_mutation();

REVOKE ALL ON TABLE push_evaluator_review_feedback FROM PUBLIC;
REVOKE ALL ON TABLE push_evaluator_review_feedback_links FROM PUBLIC;
REVOKE ALL ON FUNCTION reject_push_evaluator_review_feedback_mutation()
    FROM PUBLIC;

DO $push_evaluator_review_feedback_runtime_acl$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_runtime') THEN
        REVOKE ALL ON TABLE push_evaluator_review_feedback FROM qa_runtime;
        REVOKE ALL ON TABLE push_evaluator_review_feedback_links
            FROM qa_runtime;
        GRANT SELECT, INSERT ON TABLE push_evaluator_review_feedback
            TO qa_runtime;
        GRANT SELECT, INSERT ON TABLE push_evaluator_review_feedback_links
            TO qa_runtime;
        REVOKE EXECUTE ON FUNCTION
            reject_push_evaluator_review_feedback_mutation()
            FROM qa_runtime;
    END IF;
END
$push_evaluator_review_feedback_runtime_acl$;

COMMENT ON TABLE push_evaluator_review_feedback IS
    'Immutable project-scoped reviewer feedback for evaluator calibration.';
COMMENT ON TABLE push_evaluator_review_feedback_links IS
    'Many-to-many links from immutable reviewer feedback to evaluator definitions and optional observed versions.';
COMMENT ON COLUMN push_evaluator_review_feedback.supersedes_feedback_id IS
    'Optional immutable predecessor; list reads hide a record once exactly one successor exists.';
