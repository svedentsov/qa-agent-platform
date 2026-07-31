CREATE TABLE push_project_operational_observations
(
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL REFERENCES test_case_projects(id)
        ON DELETE RESTRICT,
    kind VARCHAR(40) NOT NULL,
    status VARCHAR(24),
    category VARCHAR(80),
    duration_millis BIGINT,
    occurred_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    expires_at TIMESTAMPTZ NOT NULL,

    CONSTRAINT chk_push_project_operational_kind
        CHECK (kind IN (
            'DASHBOARD_QUERY',
            'DASHBOARD_CACHE',
            'DASHBOARD_STALE',
            'ROW_EVALUATION_CONFLICT'
        )),
    CONSTRAINT chk_push_project_operational_status
        CHECK (
            status IS NULL
            OR status IN ('SUCCESS', 'FAILURE', 'UNAVAILABLE')
        ),
    CONSTRAINT chk_push_project_operational_category
        CHECK (
            category IS NULL
            OR category ~ '^[A-Z][A-Z0-9_]{0,79}$'
        ),
    CONSTRAINT chk_push_project_operational_duration
        CHECK (duration_millis IS NULL OR duration_millis >= 0),
    CONSTRAINT chk_push_project_operational_shape
        CHECK (
            (
                kind = 'DASHBOARD_QUERY'
                AND status IS NOT NULL
                AND category IS NOT NULL
                AND duration_millis IS NOT NULL
            )
            OR
            (
                kind <> 'DASHBOARD_QUERY'
                AND status IS NULL
                AND category IS NOT NULL
                AND duration_millis IS NULL
            )
        ),
    CONSTRAINT chk_push_project_operational_retention
        CHECK (expires_at > occurred_at)
);

CREATE INDEX idx_push_project_operational_rollup
    ON push_project_operational_observations(
        project_id,
        kind,
        occurred_at,
        category
    );

CREATE INDEX idx_push_project_operational_expiry
    ON push_project_operational_observations(expires_at, id);

CREATE OR REPLACE FUNCTION guard_push_project_operational_observation_mutation()
RETURNS TRIGGER
LANGUAGE plpgsql
SECURITY INVOKER
SET search_path = pg_catalog, public, pg_temp
AS $push_project_operational_mutation$
BEGIN
    IF TG_OP = 'DELETE'
       AND OLD.expires_at <= statement_timestamp() THEN
        RETURN OLD;
    END IF;

    RAISE EXCEPTION
        'Push project operational observations are append-only until expiry'
        USING ERRCODE = '55000';
END;
$push_project_operational_mutation$;

REVOKE ALL ON FUNCTION
    guard_push_project_operational_observation_mutation()
    FROM PUBLIC;

CREATE TRIGGER trg_push_project_operational_observations_immutable
    BEFORE UPDATE OR DELETE ON push_project_operational_observations
    FOR EACH ROW
    EXECUTE FUNCTION guard_push_project_operational_observation_mutation();

REVOKE ALL ON TABLE push_project_operational_observations FROM PUBLIC;

DO $push_project_operational_acl$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_runtime') THEN
        GRANT SELECT, INSERT, DELETE
            ON TABLE push_project_operational_observations TO qa_runtime;
    END IF;
END
$push_project_operational_acl$;

COMMENT ON TABLE push_project_operational_observations IS
    'Privacy-safe project operational observations without run, row, user or content identifiers; rows are immutable and deletable only after expiry.';
