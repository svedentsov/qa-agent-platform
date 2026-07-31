-- PCQG-E1-19: indexed product-metric read model and bounded immutable
-- dashboard snapshot cache.

ALTER TABLE push_dashboard_snapshots
    ADD COLUMN last_accessed_at TIMESTAMPTZ NOT NULL DEFAULT now();

ALTER TABLE push_dashboard_snapshots
    DROP CONSTRAINT chk_push_dashboard_snapshots_timestamps,
    ADD CONSTRAINT chk_push_dashboard_snapshots_timestamps
        CHECK (created_at <= expires_at);

ALTER TABLE push_dashboard_snapshots
    DROP CONSTRAINT uq_push_dashboard_snapshots_identity;

CREATE INDEX idx_push_dashboard_snapshots_identity
    ON push_dashboard_snapshots(
        project_id, run_id, decision_version, review_cutoff, data_watermark,
        config_fingerprint, filter_fingerprint,
        metric_catalog_version, metric_definition_version,
        created_at DESC
    );

DROP TRIGGER trg_push_dashboard_snapshots_append_only
    ON push_dashboard_snapshots;

CREATE OR REPLACE FUNCTION protect_push_dashboard_snapshot()
RETURNS trigger
LANGUAGE plpgsql
AS $$
BEGIN
    IF NEW.id IS DISTINCT FROM OLD.id
        OR NEW.opaque_token_hash IS DISTINCT FROM OLD.opaque_token_hash
        OR NEW.project_id IS DISTINCT FROM OLD.project_id
        OR NEW.run_id IS DISTINCT FROM OLD.run_id
        OR NEW.decision_version IS DISTINCT FROM OLD.decision_version
        OR NEW.review_cutoff IS DISTINCT FROM OLD.review_cutoff
        OR NEW.data_watermark IS DISTINCT FROM OLD.data_watermark
        OR NEW.config_fingerprint IS DISTINCT FROM OLD.config_fingerprint
        OR NEW.filter_fingerprint IS DISTINCT FROM OLD.filter_fingerprint
        OR NEW.metric_catalog_version IS DISTINCT FROM OLD.metric_catalog_version
        OR NEW.metric_definition_version IS DISTINCT FROM OLD.metric_definition_version
        OR NEW.etag IS DISTINCT FROM OLD.etag
        OR NEW.aggregate_payload IS DISTINCT FROM OLD.aggregate_payload
        OR NEW.created_at IS DISTINCT FROM OLD.created_at
        OR NEW.expires_at IS DISTINCT FROM OLD.expires_at
    THEN
        RAISE EXCEPTION 'push dashboard snapshot facts are immutable'
            USING ERRCODE = '55000';
    END IF;
    IF NEW.last_accessed_at < OLD.last_accessed_at THEN
        RAISE EXCEPTION 'push dashboard snapshot access time cannot move backwards'
            USING ERRCODE = '22007';
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_push_dashboard_snapshots_immutable
    BEFORE UPDATE ON push_dashboard_snapshots
    FOR EACH ROW EXECUTE FUNCTION protect_push_dashboard_snapshot();

ALTER TABLE push_dashboard_snapshots
    ADD CONSTRAINT chk_push_dashboard_snapshots_access
        CHECK (
            last_accessed_at >= created_at
            AND last_accessed_at <= expires_at
        );

CREATE INDEX idx_push_dashboard_snapshots_bounded_cache
    ON push_dashboard_snapshots(
        project_id, run_id, last_accessed_at ASC, id
    );

CREATE TABLE push_dashboard_snapshot_tokens
(
    opaque_token_hash VARCHAR(64) PRIMARY KEY,
    project_id UUID NOT NULL
        REFERENCES test_case_projects(id) ON DELETE RESTRICT,
    run_id UUID NOT NULL
        REFERENCES push_evaluation_runs(id) ON DELETE RESTRICT,
    decision_version BIGINT NOT NULL,
    review_cutoff TIMESTAMPTZ NOT NULL,
    data_watermark TIMESTAMPTZ NOT NULL,
    config_fingerprint VARCHAR(64) NOT NULL,
    filter_fingerprint VARCHAR(64) NOT NULL,
    metric_catalog_version VARCHAR(80) NOT NULL,
    metric_definition_version VARCHAR(80) NOT NULL,
    filter_json JSONB NOT NULL,
    filtered_population BIGINT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    expires_at TIMESTAMPTZ NOT NULL,

    CONSTRAINT chk_push_dashboard_snapshot_tokens_hashes
        CHECK (
            opaque_token_hash ~ '^[0-9a-f]{64}$'
            AND config_fingerprint ~ '^[0-9a-f]{64}$'
            AND filter_fingerprint ~ '^[0-9a-f]{64}$'
        ),
    CONSTRAINT chk_push_dashboard_snapshot_tokens_filter
        CHECK (jsonb_typeof(filter_json) = 'object'),
    CONSTRAINT chk_push_dashboard_snapshot_tokens_population
        CHECK (filtered_population >= 0),
    CONSTRAINT chk_push_dashboard_snapshot_tokens_timestamps
        CHECK (created_at <= expires_at)
);

CREATE INDEX idx_push_dashboard_snapshot_tokens_run_expiry
    ON push_dashboard_snapshot_tokens(
        project_id, run_id, expires_at, opaque_token_hash
    );

CREATE OR REPLACE FUNCTION protect_push_dashboard_snapshot_token()
RETURNS trigger
LANGUAGE plpgsql
AS $$
BEGIN
    IF TG_OP = 'UPDATE' THEN
        RAISE EXCEPTION 'push dashboard snapshot token is immutable'
            USING ERRCODE = '55000';
    END IF;
    IF TG_OP = 'DELETE'
        AND OLD.expires_at > statement_timestamp()
    THEN
        RAISE EXCEPTION 'active push dashboard snapshot token cannot be deleted'
            USING ERRCODE = '55000';
    END IF;
    RETURN OLD;
END;
$$;

CREATE TRIGGER trg_push_dashboard_snapshot_tokens_immutable
    BEFORE UPDATE OR DELETE ON push_dashboard_snapshot_tokens
    FOR EACH ROW EXECUTE FUNCTION protect_push_dashboard_snapshot_token();

CREATE INDEX idx_push_evaluation_rows_metric_facets
    ON push_evaluation_rows(
        project_id, run_id, system_verdict, effective_verdict,
        max_severity, semantic_state, review_state, quality_score,
        row_number, id
    );

CREATE INDEX idx_push_evaluation_rows_cluster_facets
    ON push_evaluation_rows(project_id, run_id, cluster_id, row_number, id)
    WHERE cluster_id IS NOT NULL;

CREATE INDEX idx_push_row_review_decisions_cutoff
    ON push_row_review_decisions(
        project_id, row_evaluation_id, created_at DESC, decision_version DESC
    );

CREATE INDEX idx_push_row_metric_results_numeric
    ON push_row_metric_results(
        project_id, run_id, metric_key, metric_definition_version,
        numeric_value, row_id
    )
    WHERE status = 'AVAILABLE' AND value_type = 'NUMBER';

CREATE INDEX idx_push_row_metric_results_text
    ON push_row_metric_results(
        project_id, run_id, metric_key, metric_definition_version,
        text_value, row_id
    )
    WHERE status = 'AVAILABLE' AND value_type = 'TEXT';

CREATE INDEX idx_push_row_metric_results_boolean
    ON push_row_metric_results(
        project_id, run_id, metric_key, metric_definition_version,
        boolean_value, row_id
    )
    WHERE status = 'AVAILABLE' AND value_type = 'BOOLEAN';

CREATE INDEX idx_push_evaluation_rows_title_graphemes
    ON push_evaluation_rows(
        project_id,
        run_id,
        ((display_metrics_json ->> 'titleGraphemes')::integer),
        row_number,
        id
    )
    WHERE display_metrics_json ? 'titleGraphemes';

CREATE INDEX idx_push_evaluation_rows_description_graphemes
    ON push_evaluation_rows(
        project_id,
        run_id,
        ((display_metrics_json ->> 'descriptionGraphemes')::integer),
        row_number,
        id
    )
    WHERE display_metrics_json ? 'descriptionGraphemes';

REVOKE ALL ON TABLE push_dashboard_snapshot_tokens FROM PUBLIC;

DO $push_metric_runtime_acl$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_runtime') THEN
        GRANT SELECT, INSERT, DELETE
            ON TABLE push_dashboard_snapshot_tokens
            TO qa_runtime;
        GRANT DELETE
            ON TABLE push_dashboard_snapshots
            TO qa_runtime;
        GRANT UPDATE (last_accessed_at)
            ON TABLE push_dashboard_snapshots
            TO qa_runtime;
    END IF;
END
$push_metric_runtime_acl$;

COMMENT ON TABLE push_dashboard_snapshot_tokens IS
    'Immutable non-sensitive snapshot identity/filter metadata retained until token expiry even after bounded aggregate-cache eviction.';
