-- Production persistence for project-scoped semantic duplicate clustering.
-- Raw push text and recipient identifiers are deliberately excluded.

CREATE TABLE push_semantic_clustering_runs
(
    run_id UUID PRIMARY KEY
        REFERENCES push_evaluation_runs(id) ON DELETE RESTRICT,
    project_id UUID NOT NULL
        REFERENCES test_case_projects(id) ON DELETE RESTRICT,
    config_fingerprint VARCHAR(64) NOT NULL,
    status VARCHAR(24) NOT NULL,
    profile_version VARCHAR(80),
    algorithm_version VARCHAR(80),
    candidate_index_version VARCHAR(160),
    embedding_version VARCHAR(160),
    embedding_model_digest VARCHAR(64),
    normalization_version VARCHAR(80),
    threshold_version VARCHAR(80),
    calibration_manifest_digest VARCHAR(64),
    cosine_threshold NUMERIC(9,8),
    max_candidates_per_content INTEGER,
    input_fingerprint VARCHAR(64),
    total_rows INTEGER NOT NULL DEFAULT 0,
    eligible_rows INTEGER NOT NULL DEFAULT 0,
    embedded_rows INTEGER NOT NULL DEFAULT 0,
    clustered_rows INTEGER NOT NULL DEFAULT 0,
    unique_content_count INTEGER NOT NULL DEFAULT 0,
    semantic_cluster_count INTEGER NOT NULL DEFAULT 0,
    near_duplicate_row_count INTEGER NOT NULL DEFAULT 0,
    effective_variant_count DOUBLE PRECISION,
    reason_counts_json JSONB NOT NULL DEFAULT '{}'::jsonb,
    failure_code VARCHAR(80),
    started_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    completed_at TIMESTAMPTZ,
    retention_deadline TIMESTAMPTZ NOT NULL,

    CONSTRAINT uq_push_semantic_clustering_runs_scope
        UNIQUE (project_id, run_id),
    CONSTRAINT chk_push_semantic_clustering_runs_status
        CHECK (status IN (
            'RUNNING', 'COMPLETED', 'PARTIAL', 'FAILED', 'NOT_CONFIGURED'
        )),
    CONSTRAINT chk_push_semantic_clustering_runs_hashes
        CHECK (
            config_fingerprint ~ '^[0-9a-f]{64}$'
            AND (
                embedding_model_digest IS NULL
                OR embedding_model_digest ~ '^[0-9a-f]{64}$'
            )
            AND (
                calibration_manifest_digest IS NULL
                OR calibration_manifest_digest ~ '^[0-9a-f]{64}$'
            )
            AND (
                input_fingerprint IS NULL
                OR input_fingerprint ~ '^[0-9a-f]{64}$'
            )
        ),
    CONSTRAINT chk_push_semantic_clustering_runs_threshold
        CHECK (
            cosine_threshold IS NULL
            OR (cosine_threshold >= 0.5 AND cosine_threshold < 1.0)
        ),
    CONSTRAINT chk_push_semantic_clustering_runs_candidates
        CHECK (
            max_candidates_per_content IS NULL
            OR max_candidates_per_content BETWEEN 1 AND 128
        ),
    CONSTRAINT chk_push_semantic_clustering_runs_counts
        CHECK (
            total_rows >= 0
            AND eligible_rows BETWEEN 0 AND total_rows
            AND embedded_rows BETWEEN 0 AND eligible_rows
            AND clustered_rows BETWEEN 0 AND embedded_rows
            AND unique_content_count >= 0
            AND semantic_cluster_count >= 0
            AND near_duplicate_row_count BETWEEN 0 AND clustered_rows
            AND (
                effective_variant_count IS NULL
                OR effective_variant_count >= 1.0
            )
        ),
    CONSTRAINT chk_push_semantic_clustering_runs_json
        CHECK (jsonb_typeof(reason_counts_json) = 'object'),
    CONSTRAINT chk_push_semantic_clustering_runs_terminal
        CHECK (
            (status = 'RUNNING' AND completed_at IS NULL)
            OR (status <> 'RUNNING' AND completed_at IS NOT NULL)
        ),
    CONSTRAINT chk_push_semantic_clustering_runs_profile
        CHECK (
            status IN ('FAILED', 'NOT_CONFIGURED')
            OR (
                profile_version IS NOT NULL
                AND algorithm_version IS NOT NULL
                AND candidate_index_version IS NOT NULL
                AND embedding_version IS NOT NULL
                AND embedding_model_digest IS NOT NULL
                AND normalization_version IS NOT NULL
                AND threshold_version IS NOT NULL
                AND calibration_manifest_digest IS NOT NULL
                AND cosine_threshold IS NOT NULL
                AND max_candidates_per_content IS NOT NULL
                AND input_fingerprint IS NOT NULL
            )
        )
);

CREATE INDEX idx_push_semantic_clustering_runs_project
    ON push_semantic_clustering_runs(project_id, status, run_id);

CREATE TABLE push_semantic_content_embeddings
(
    project_id UUID NOT NULL
        REFERENCES test_case_projects(id) ON DELETE RESTRICT,
    run_id UUID NOT NULL
        REFERENCES push_evaluation_runs(id) ON DELETE RESTRICT,
    config_fingerprint VARCHAR(64) NOT NULL,
    content_hash VARCHAR(64) NOT NULL,
    embedding_version VARCHAR(160) NOT NULL,
    embedding_model_digest VARCHAR(64) NOT NULL,
    normalization_version VARCHAR(80) NOT NULL,
    dimensions INTEGER NOT NULL,
    retention_deadline TIMESTAMPTZ NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),

    PRIMARY KEY (project_id, run_id, config_fingerprint, content_hash),
    CONSTRAINT fk_push_semantic_content_embeddings_receipt
        FOREIGN KEY (run_id)
        REFERENCES push_semantic_clustering_runs(run_id) ON DELETE RESTRICT,
    CONSTRAINT chk_push_semantic_content_embeddings_hashes
        CHECK (
            config_fingerprint ~ '^[0-9a-f]{64}$'
            AND content_hash ~ '^[0-9a-f]{64}$'
            AND embedding_model_digest ~ '^[0-9a-f]{64}$'
        ),
    CONSTRAINT chk_push_semantic_content_embeddings_dimensions
        CHECK (dimensions = 1024)
);

-- The application image uses pgvector. Plain PostgreSQL is retained as a
-- migration-contract fallback so repository-wide schema tests do not pretend
-- that ANN is available when the extension is absent.
DO $push_semantic_embedding_type$
BEGIN
    IF EXISTS (
        SELECT 1
          FROM pg_available_extensions
         WHERE name = 'vector'
    ) THEN
        CREATE EXTENSION IF NOT EXISTS vector WITH SCHEMA public;
        EXECUTE '
            ALTER TABLE push_semantic_content_embeddings
            ADD COLUMN embedding public.vector(1024) NOT NULL
        ';
        EXECUTE '
            CREATE INDEX idx_push_semantic_content_embeddings_hnsw
                ON push_semantic_content_embeddings
                USING hnsw (embedding public.vector_cosine_ops)
        ';
    ELSE
        ALTER TABLE push_semantic_content_embeddings
            ADD COLUMN embedding REAL[] NOT NULL;
    END IF;
END
$push_semantic_embedding_type$;

CREATE INDEX idx_push_semantic_content_embeddings_scope
    ON push_semantic_content_embeddings(
        project_id,
        run_id,
        config_fingerprint,
        content_hash
    );
CREATE INDEX idx_push_semantic_content_embeddings_retention
    ON push_semantic_content_embeddings(retention_deadline, run_id);

ALTER TABLE push_evaluation_clusters
    ADD COLUMN candidate_index_version VARCHAR(160),
    ADD COLUMN cosine_threshold NUMERIC(9,8),
    ADD COLUMN unique_content_count INTEGER,
    ADD COLUMN semantic_near_duplicate BOOLEAN,
    ADD COLUMN members_fingerprint VARCHAR(64);

ALTER TABLE push_evaluation_clusters
    ADD CONSTRAINT chk_push_evaluation_clusters_semantic_metadata
        CHECK (
            (
                candidate_index_version IS NULL
                AND cosine_threshold IS NULL
                AND unique_content_count IS NULL
                AND semantic_near_duplicate IS NULL
                AND members_fingerprint IS NULL
            )
            OR
            (
                candidate_index_version IS NOT NULL
                AND cosine_threshold >= 0.5
                AND cosine_threshold < 1.0
                AND unique_content_count > 0
                AND semantic_near_duplicate =
                    (unique_content_count > 1)
                AND members_fingerprint ~ '^[0-9a-f]{64}$'
            )
        );

CREATE UNIQUE INDEX uq_push_evaluation_clusters_members
    ON push_evaluation_clusters(
        project_id,
        run_id,
        config_fingerprint,
        members_fingerprint
    )
    WHERE members_fingerprint IS NOT NULL;

CREATE TABLE push_semantic_cluster_memberships
(
    project_id UUID NOT NULL
        REFERENCES test_case_projects(id) ON DELETE RESTRICT,
    run_id UUID NOT NULL
        REFERENCES push_evaluation_runs(id) ON DELETE RESTRICT,
    cluster_id UUID NOT NULL
        REFERENCES push_evaluation_clusters(id) ON DELETE RESTRICT,
    row_id UUID NOT NULL
        REFERENCES push_evaluation_rows(id) ON DELETE RESTRICT,
    content_hash VARCHAR(64) NOT NULL,
    semantic_near_duplicate BOOLEAN NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),

    PRIMARY KEY (run_id, row_id),
    CONSTRAINT uq_push_semantic_cluster_memberships_scope
        UNIQUE (project_id, run_id, row_id),
    CONSTRAINT chk_push_semantic_cluster_memberships_hash
        CHECK (content_hash ~ '^[0-9a-f]{64}$')
);

CREATE INDEX idx_push_semantic_cluster_memberships_cluster
    ON push_semantic_cluster_memberships(
        project_id,
        run_id,
        cluster_id,
        row_id
    );
CREATE INDEX idx_push_semantic_cluster_memberships_semantic
    ON push_semantic_cluster_memberships(
        project_id,
        run_id,
        semantic_near_duplicate,
        row_id
    );

CREATE OR REPLACE FUNCTION guard_push_semantic_clustering_run_mutation()
RETURNS trigger
LANGUAGE plpgsql
AS $guard_push_semantic_clustering_run$
BEGIN
    IF TG_OP = 'DELETE' THEN
        RAISE EXCEPTION 'semantic clustering receipts cannot be deleted directly'
            USING ERRCODE = '23514';
    END IF;
    IF OLD.status <> 'RUNNING' THEN
        RAISE EXCEPTION 'terminal semantic clustering receipt is immutable'
            USING ERRCODE = '23514';
    END IF;
    IF NEW.run_id IS DISTINCT FROM OLD.run_id
        OR NEW.project_id IS DISTINCT FROM OLD.project_id
        OR NEW.config_fingerprint IS DISTINCT FROM OLD.config_fingerprint
        OR NEW.started_at IS DISTINCT FROM OLD.started_at
        OR NEW.retention_deadline IS DISTINCT FROM OLD.retention_deadline
    THEN
        RAISE EXCEPTION 'semantic clustering receipt identity is immutable'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END
$guard_push_semantic_clustering_run$;

CREATE TRIGGER trg_push_semantic_clustering_runs_guard
    BEFORE UPDATE OR DELETE ON push_semantic_clustering_runs
    FOR EACH ROW
    EXECUTE FUNCTION guard_push_semantic_clustering_run_mutation();

CREATE TRIGGER trg_push_semantic_cluster_memberships_append_only
    BEFORE UPDATE OR DELETE ON push_semantic_cluster_memberships
    FOR EACH ROW EXECUTE FUNCTION reject_pushquality_append_only_mutation();

CREATE TRIGGER trg_push_semantic_content_embeddings_no_update
    BEFORE UPDATE ON push_semantic_content_embeddings
    FOR EACH ROW EXECUTE FUNCTION reject_pushquality_append_only_mutation();

REVOKE ALL ON TABLE
    push_semantic_clustering_runs,
    push_semantic_content_embeddings,
    push_semantic_cluster_memberships
FROM PUBLIC;

DO $push_semantic_clustering_runtime_acl$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_runtime') THEN
        GRANT SELECT, INSERT, UPDATE ON TABLE
            push_semantic_clustering_runs
        TO qa_runtime;

        GRANT SELECT, INSERT ON TABLE
            push_semantic_cluster_memberships
        TO qa_runtime;

        GRANT SELECT, INSERT, DELETE ON TABLE
            push_semantic_content_embeddings
        TO qa_runtime;
    END IF;
END
$push_semantic_clustering_runtime_acl$;

COMMENT ON TABLE push_semantic_clustering_runs IS
    'Versioned project/run clustering receipt; absence is never interpreted as zero near-duplicates.';
COMMENT ON TABLE push_semantic_content_embeddings IS
    'Private derived vectors only; raw push text and recipient identifiers are prohibited.';
COMMENT ON TABLE push_semantic_cluster_memberships IS
    'Append-only authoritative row membership; push_evaluation_rows.cluster_id is its read projection.';
