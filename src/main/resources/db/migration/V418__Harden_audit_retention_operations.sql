-- Canonical Audit retention is a two-step, fail-closed operation:
--   1. prepare an immutable, bounded manifest;
--   2. purge exactly the rows captured by that unexpired manifest.
-- Direct DELETE remains unavailable to every application/operator role.

ALTER TABLE audit_retention_policies
    ADD COLUMN policy_version BIGINT NOT NULL DEFAULT 1;

ALTER TABLE audit_retention_policies
    ADD CONSTRAINT ck_audit_retention_policy_version CHECK (policy_version > 0);

-- DEC-AUD-07 research defaults. They are deliberately disabled until named
-- Security and Privacy owners approve the target-environment policy.
INSERT INTO audit_retention_policies (
    retention_class, retain_for, enabled, updated_by, policy_version
) VALUES
    ('SECURITY_ACCESS', INTERVAL '365 days', FALSE, 'DEC-AUD-07_UNAPPROVED_BASELINE', 1),
    ('CONTROL_PLANE', INTERVAL '365 days', FALSE, 'DEC-AUD-07_UNAPPROVED_BASELINE', 1),
    ('USER_ACTIVITY', INTERVAL '180 days', FALSE, 'DEC-AUD-07_UNAPPROVED_BASELINE', 1),
    ('AGENT_LIFECYCLE', INTERVAL '90 days', FALSE, 'DEC-AUD-07_UNAPPROVED_BASELINE', 1),
    ('SYSTEM_OPERATION', INTERVAL '90 days', FALSE, 'DEC-AUD-07_UNAPPROVED_BASELINE', 1)
ON CONFLICT (retention_class) DO NOTHING;

CREATE OR REPLACE FUNCTION audit_retention_policy_version_guard()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    NEW.policy_version := OLD.policy_version + 1;
    NEW.updated_at := clock_timestamp();
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_audit_retention_policy_version
BEFORE UPDATE ON audit_retention_policies
FOR EACH ROW EXECUTE FUNCTION audit_retention_policy_version_guard();

CREATE TABLE audit_retention_manifests (
    manifest_id              UUID PRIMARY KEY,
    retention_class          VARCHAR(80) NOT NULL,
    policy_version           BIGINT NOT NULL,
    cutoff_at                TIMESTAMPTZ NOT NULL,
    candidate_count          INTEGER NOT NULL,
    candidate_min_recorded_at TIMESTAMPTZ,
    candidate_max_recorded_at TIMESTAMPTZ,
    manifest_digest          CHAR(64) NOT NULL,
    hard_max                 INTEGER NOT NULL,
    requested_by             VARCHAR(200) NOT NULL,
    created_at               TIMESTAMPTZ NOT NULL,
    expires_at               TIMESTAMPTZ NOT NULL,
    CONSTRAINT fk_audit_retention_manifest_policy
        FOREIGN KEY (retention_class) REFERENCES audit_retention_policies(retention_class),
    CONSTRAINT ck_audit_retention_manifest_count
        CHECK (candidate_count >= 0 AND candidate_count <= hard_max),
    CONSTRAINT ck_audit_retention_manifest_hard_max
        CHECK (hard_max BETWEEN 1 AND 5000),
    CONSTRAINT ck_audit_retention_manifest_digest
        CHECK (manifest_digest ~ '^[0-9a-f]{64}$'),
    CONSTRAINT ck_audit_retention_manifest_window
        CHECK (expires_at > created_at AND cutoff_at <= created_at),
    CONSTRAINT ck_audit_retention_manifest_range
        CHECK (
            (candidate_count = 0
                AND candidate_min_recorded_at IS NULL
                AND candidate_max_recorded_at IS NULL)
            OR
            (candidate_count > 0
                AND candidate_min_recorded_at IS NOT NULL
                AND candidate_max_recorded_at IS NOT NULL
                AND candidate_min_recorded_at <= candidate_max_recorded_at
                AND candidate_max_recorded_at < cutoff_at)
        )
);

CREATE TABLE audit_retention_manifest_items (
    manifest_id       UUID NOT NULL,
    ordinal           INTEGER NOT NULL,
    event_id          UUID NOT NULL,
    PRIMARY KEY (manifest_id, ordinal),
    CONSTRAINT uq_audit_retention_manifest_event UNIQUE (manifest_id, event_id),
    CONSTRAINT fk_audit_retention_manifest_item
        FOREIGN KEY (manifest_id) REFERENCES audit_retention_manifests(manifest_id),
    CONSTRAINT ck_audit_retention_manifest_ordinal CHECK (ordinal > 0)
);

CREATE TABLE audit_retention_purge_runs (
    run_id             UUID PRIMARY KEY,
    manifest_id        UUID NOT NULL UNIQUE,
    retention_class    VARCHAR(80) NOT NULL,
    policy_version     BIGINT NOT NULL,
    cutoff_at          TIMESTAMPTZ NOT NULL,
    deleted_count      INTEGER NOT NULL,
    manifest_digest    CHAR(64) NOT NULL,
    executed_by        VARCHAR(200) NOT NULL,
    executed_at        TIMESTAMPTZ NOT NULL,
    CONSTRAINT fk_audit_retention_purge_manifest
        FOREIGN KEY (manifest_id) REFERENCES audit_retention_manifests(manifest_id),
    CONSTRAINT ck_audit_retention_purge_count CHECK (deleted_count > 0 AND deleted_count <= 5000),
    CONSTRAINT ck_audit_retention_purge_digest CHECK (manifest_digest ~ '^[0-9a-f]{64}$')
);

CREATE INDEX ix_audit_retention_manifests_expiry
    ON audit_retention_manifests (expires_at, created_at, manifest_id);
CREATE INDEX ix_audit_retention_purge_runs_executed
    ON audit_retention_purge_runs (executed_at DESC, run_id DESC);

CREATE OR REPLACE FUNCTION audit_reject_immutable_retention_artifact_mutation()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    RAISE EXCEPTION 'Audit retention manifests and purge receipts are immutable'
        USING ERRCODE = '55000';
END;
$$;

CREATE TRIGGER trg_audit_retention_manifests_immutable
BEFORE UPDATE OR DELETE ON audit_retention_manifests
FOR EACH ROW EXECUTE FUNCTION audit_reject_immutable_retention_artifact_mutation();

CREATE TRIGGER trg_audit_retention_manifest_items_immutable
BEFORE UPDATE OR DELETE ON audit_retention_manifest_items
FOR EACH ROW EXECUTE FUNCTION audit_reject_immutable_retention_artifact_mutation();

CREATE TRIGGER trg_audit_retention_purge_runs_immutable
BEFORE UPDATE OR DELETE ON audit_retention_purge_runs
FOR EACH ROW EXECUTE FUNCTION audit_reject_immutable_retention_artifact_mutation();

CREATE OR REPLACE FUNCTION audit_reject_immutable_retention_artifact_truncate()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    RAISE EXCEPTION 'Audit retention manifests and purge receipts cannot be truncated'
        USING ERRCODE = '55000';
END;
$$;

CREATE TRIGGER trg_audit_retention_manifests_reject_truncate
BEFORE TRUNCATE ON audit_retention_manifests
FOR EACH STATEMENT EXECUTE FUNCTION audit_reject_immutable_retention_artifact_truncate();

CREATE TRIGGER trg_audit_retention_manifest_items_reject_truncate
BEFORE TRUNCATE ON audit_retention_manifest_items
FOR EACH STATEMENT EXECUTE FUNCTION audit_reject_immutable_retention_artifact_truncate();

CREATE TRIGGER trg_audit_retention_purge_runs_reject_truncate
BEFORE TRUNCATE ON audit_retention_purge_runs
FOR EACH STATEMENT EXECUTE FUNCTION audit_reject_immutable_retention_artifact_truncate();

CREATE OR REPLACE FUNCTION audit_reject_event_truncate()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    RAISE EXCEPTION 'Canonical Audit events cannot be truncated' USING ERRCODE = '55000';
END;
$$;

CREATE TRIGGER trg_audit_events_reject_truncate
BEFORE TRUNCATE ON audit_events
FOR EACH STATEMENT EXECUTE FUNCTION audit_reject_event_truncate();

-- The row trigger permits DELETE only while the controlled apply function has
-- installed a local manifest id and the exact row remains policy-eligible.
CREATE OR REPLACE FUNCTION audit_reject_event_mutation()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
DECLARE
    manifest_setting TEXT;
    allowed BOOLEAN := FALSE;
BEGIN
    IF TG_OP = 'DELETE' THEN
        manifest_setting := current_setting('app.audit_retention.manifest_id', TRUE);
        IF manifest_setting IS NOT NULL
                AND manifest_setting ~ '^[0-9a-fA-F-]{36}$' THEN
            SELECT EXISTS (
                SELECT 1
                  FROM audit_retention_manifests manifest
                  JOIN audit_retention_manifest_items item
                    ON item.manifest_id = manifest.manifest_id
                  JOIN audit_retention_policies policy
                    ON policy.retention_class = manifest.retention_class
                 WHERE manifest.manifest_id = manifest_setting::UUID
                   AND item.event_id = OLD.event_id
                   AND manifest.retention_class = OLD.retention_class
                   AND manifest.policy_version = policy.policy_version
                   AND policy.enabled
                   AND OLD.recorded_at < manifest.cutoff_at
            ) INTO allowed;
        END IF;
        IF allowed THEN
            RETURN OLD;
        END IF;
        RAISE EXCEPTION 'Audit event is not covered by an approved retention manifest'
            USING ERRCODE = '55000';
    END IF;
    RAISE EXCEPTION 'Canonical Audit events are append-only' USING ERRCODE = '55000';
END;
$$;

CREATE OR REPLACE FUNCTION audit_retention_prepare_manifest(
    p_retention_class TEXT,
    p_hard_max INTEGER,
    p_requested_by TEXT,
    p_manifest_ttl INTERVAL
)
RETURNS TABLE (
    manifest_id UUID,
    retention_class TEXT,
    policy_version BIGINT,
    cutoff_at TIMESTAMPTZ,
    candidate_count INTEGER,
    manifest_digest TEXT,
    created_at TIMESTAMPTZ,
    expires_at TIMESTAMPTZ
)
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public
AS $$
DECLARE
    policy audit_retention_policies%ROWTYPE;
    v_manifest_id UUID := gen_random_uuid();
    v_event_ids UUID[] := ARRAY[]::UUID[];
    v_count INTEGER := 0;
    v_min_recorded_at TIMESTAMPTZ;
    v_max_recorded_at TIMESTAMPTZ;
    v_digest TEXT;
    v_created_at TIMESTAMPTZ := clock_timestamp();
    v_cutoff_at TIMESTAMPTZ;
    v_expires_at TIMESTAMPTZ;
BEGIN
    IF session_user <> 'qa_audit_retention_operator' THEN
        RAISE EXCEPTION 'Dedicated Audit retention operator role is required'
            USING ERRCODE = '42501';
    END IF;
    IF p_retention_class IS NULL OR p_retention_class !~ '^[A-Z][A-Z0-9_]{0,79}$' THEN
        RAISE EXCEPTION 'Invalid retention class' USING ERRCODE = '22023';
    END IF;
    IF p_hard_max IS NULL OR p_hard_max < 1 OR p_hard_max > 5000 THEN
        RAISE EXCEPTION 'Retention hard maximum must be between 1 and 5000'
            USING ERRCODE = '22023';
    END IF;
    IF p_requested_by IS NULL
            OR p_requested_by !~ '^[A-Za-z0-9][A-Za-z0-9_.:@-]{0,199}$' THEN
        RAISE EXCEPTION 'Invalid retention operator id' USING ERRCODE = '22023';
    END IF;
    IF p_manifest_ttl IS NULL
            OR p_manifest_ttl < INTERVAL '5 minutes'
            OR p_manifest_ttl > INTERVAL '24 hours' THEN
        RAISE EXCEPTION 'Manifest TTL must be between 5 minutes and 24 hours'
            USING ERRCODE = '22023';
    END IF;

    SELECT * INTO STRICT policy
      FROM audit_retention_policies
     WHERE audit_retention_policies.retention_class = p_retention_class
       AND enabled
     FOR SHARE;

    v_cutoff_at := v_created_at - policy.retain_for;
    v_expires_at := v_created_at + p_manifest_ttl;

    SELECT
        COALESCE(array_agg(candidate.event_id ORDER BY candidate.recorded_at, candidate.event_id), ARRAY[]::UUID[]),
        count(*)::INTEGER,
        min(candidate.recorded_at),
        max(candidate.recorded_at)
      INTO v_event_ids, v_count, v_min_recorded_at, v_max_recorded_at
      FROM (
          SELECT event_id, recorded_at
            FROM audit_events
           WHERE audit_events.retention_class = p_retention_class
             AND recorded_at < v_cutoff_at
           ORDER BY recorded_at, event_id
           LIMIT p_hard_max
      ) candidate;

    v_digest := encode(
        digest(convert_to(COALESCE(array_to_string(v_event_ids, E'\n'), ''), 'UTF8'), 'sha256'),
        'hex'
    );

    INSERT INTO audit_retention_manifests (
        manifest_id, retention_class, policy_version, cutoff_at,
        candidate_count, candidate_min_recorded_at, candidate_max_recorded_at,
        manifest_digest, hard_max, requested_by, created_at, expires_at
    ) VALUES (
        v_manifest_id, p_retention_class, policy.policy_version, v_cutoff_at,
        v_count, v_min_recorded_at, v_max_recorded_at,
        v_digest, p_hard_max, p_requested_by, v_created_at, v_expires_at
    );

    INSERT INTO audit_retention_manifest_items (manifest_id, ordinal, event_id)
    SELECT v_manifest_id, ordinal::INTEGER, event_id
      FROM unnest(v_event_ids) WITH ORDINALITY AS item(event_id, ordinal);

    RETURN QUERY SELECT
        v_manifest_id,
        p_retention_class,
        policy.policy_version,
        v_cutoff_at,
        v_count,
        v_digest,
        v_created_at,
        v_expires_at;
EXCEPTION
    WHEN NO_DATA_FOUND THEN
        RAISE EXCEPTION 'Retention policy is absent or disabled for class %', p_retention_class
            USING ERRCODE = '55000';
END;
$$;

CREATE OR REPLACE FUNCTION audit_retention_apply_manifest(
    p_manifest_id UUID,
    p_expected_digest TEXT,
    p_expected_count INTEGER,
    p_executed_by TEXT
)
RETURNS TABLE (
    run_id UUID,
    manifest_id UUID,
    retention_class TEXT,
    policy_version BIGINT,
    cutoff_at TIMESTAMPTZ,
    deleted_count INTEGER,
    manifest_digest TEXT,
    executed_by TEXT,
    executed_at TIMESTAMPTZ
)
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public
AS $$
DECLARE
    manifest audit_retention_manifests%ROWTYPE;
    policy audit_retention_policies%ROWTYPE;
    v_run_id UUID := gen_random_uuid();
    v_executed_at TIMESTAMPTZ := clock_timestamp();
    v_eligible_count INTEGER;
    v_deleted_count INTEGER;
    v_digest TEXT;
BEGIN
    IF session_user <> 'qa_audit_retention_operator' THEN
        RAISE EXCEPTION 'Dedicated Audit retention operator role is required'
            USING ERRCODE = '42501';
    END IF;
    IF p_manifest_id IS NULL THEN
        RAISE EXCEPTION 'Manifest id is required' USING ERRCODE = '22023';
    END IF;
    IF p_expected_digest IS NULL OR p_expected_digest !~ '^[0-9a-f]{64}$' THEN
        RAISE EXCEPTION 'Expected manifest digest is invalid' USING ERRCODE = '22023';
    END IF;
    IF p_expected_count IS NULL OR p_expected_count < 1 OR p_expected_count > 5000 THEN
        RAISE EXCEPTION 'Expected candidate count must be between 1 and 5000'
            USING ERRCODE = '22023';
    END IF;
    IF p_executed_by IS NULL
            OR p_executed_by !~ '^[A-Za-z0-9][A-Za-z0-9_.:@-]{0,199}$' THEN
        RAISE EXCEPTION 'Invalid retention operator id' USING ERRCODE = '22023';
    END IF;

    PERFORM pg_advisory_xact_lock(hashtextextended(p_manifest_id::TEXT, 0));

    SELECT * INTO STRICT manifest
      FROM audit_retention_manifests
     WHERE audit_retention_manifests.manifest_id = p_manifest_id;

    IF manifest.expires_at <= v_executed_at THEN
        RAISE EXCEPTION 'Retention manifest has expired' USING ERRCODE = '55000';
    END IF;
    IF manifest.candidate_count = 0 THEN
        RAISE EXCEPTION 'Empty retention manifest cannot be purged' USING ERRCODE = '55000';
    END IF;
    IF manifest.candidate_count <> p_expected_count
            OR btrim(manifest.manifest_digest) <> p_expected_digest THEN
        RAISE EXCEPTION 'Retention manifest confirmation does not match'
            USING ERRCODE = '55000';
    END IF;
    IF EXISTS (SELECT 1 FROM audit_retention_purge_runs purge WHERE purge.manifest_id = p_manifest_id) THEN
        RAISE EXCEPTION 'Retention manifest has already been applied' USING ERRCODE = '55000';
    END IF;

    SELECT * INTO STRICT policy
      FROM audit_retention_policies
     WHERE audit_retention_policies.retention_class = manifest.retention_class
       AND enabled
     FOR SHARE;

    IF policy.policy_version <> manifest.policy_version THEN
        RAISE EXCEPTION 'Retention policy changed after manifest preparation'
            USING ERRCODE = '55000';
    END IF;

    SELECT
        count(*)::INTEGER,
        encode(
            digest(
                convert_to(string_agg(item.event_id::TEXT, E'\n' ORDER BY item.ordinal), 'UTF8'),
                'sha256'
            ),
            'hex'
        )
      INTO v_eligible_count, v_digest
      FROM audit_retention_manifest_items item
      JOIN audit_events event ON event.event_id = item.event_id
     WHERE item.manifest_id = p_manifest_id
       AND event.retention_class = manifest.retention_class
       AND event.recorded_at < manifest.cutoff_at;

    IF v_eligible_count <> manifest.candidate_count
            OR v_digest IS DISTINCT FROM btrim(manifest.manifest_digest) THEN
        RAISE EXCEPTION 'Retention manifest no longer matches eligible canonical rows'
            USING ERRCODE = '55000';
    END IF;

    PERFORM set_config('app.audit_retention.manifest_id', p_manifest_id::TEXT, TRUE);
    DELETE FROM audit_events event
     USING audit_retention_manifest_items item
     WHERE item.manifest_id = p_manifest_id
       AND event.event_id = item.event_id;
    GET DIAGNOSTICS v_deleted_count = ROW_COUNT;

    IF v_deleted_count <> manifest.candidate_count THEN
        RAISE EXCEPTION 'Retention purge did not delete the exact manifest batch'
            USING ERRCODE = '55000';
    END IF;

    INSERT INTO audit_retention_purge_runs (
        run_id, manifest_id, retention_class, policy_version, cutoff_at,
        deleted_count, manifest_digest, executed_by, executed_at
    ) VALUES (
        v_run_id, p_manifest_id, manifest.retention_class, manifest.policy_version,
        manifest.cutoff_at, v_deleted_count, manifest.manifest_digest,
        p_executed_by, v_executed_at
    );

    RETURN QUERY SELECT
        v_run_id,
        p_manifest_id,
        manifest.retention_class::TEXT,
        manifest.policy_version,
        manifest.cutoff_at,
        v_deleted_count,
        btrim(manifest.manifest_digest),
        p_executed_by,
        v_executed_at;
EXCEPTION
    WHEN NO_DATA_FOUND THEN
        RAISE EXCEPTION 'Retention manifest or active policy was not found'
            USING ERRCODE = '55000';
END;
$$;

REVOKE ALL ON FUNCTION audit_retention_prepare_manifest(TEXT, INTEGER, TEXT, INTERVAL) FROM PUBLIC;
REVOKE ALL ON FUNCTION audit_retention_apply_manifest(UUID, TEXT, INTEGER, TEXT) FROM PUBLIC;

DO $audit_retention_privileges$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_runtime') THEN
        REVOKE DELETE, TRUNCATE ON TABLE audit_events FROM qa_runtime;
        -- V413 grants broad default DML to runtime for ordinary new tables.
        -- Explicitly remove it from immutable retention artifacts; runtime only
        -- reads purge receipts to reconcile/project a missing self-event.
        REVOKE ALL ON TABLE audit_retention_manifests, audit_retention_manifest_items,
            audit_retention_purge_runs FROM qa_runtime;
        GRANT SELECT ON TABLE audit_retention_purge_runs TO qa_runtime;
        REVOKE ALL ON FUNCTION audit_retention_prepare_manifest(TEXT, INTEGER, TEXT, INTERVAL)
            FROM qa_runtime;
        REVOKE ALL ON FUNCTION audit_retention_apply_manifest(UUID, TEXT, INTEGER, TEXT)
            FROM qa_runtime;
    END IF;

    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_audit_query') THEN
        REVOKE ALL ON TABLE audit_retention_manifests, audit_retention_manifest_items,
            audit_retention_purge_runs FROM qa_audit_query;
        REVOKE ALL ON FUNCTION audit_retention_prepare_manifest(TEXT, INTEGER, TEXT, INTERVAL)
            FROM qa_audit_query;
        REVOKE ALL ON FUNCTION audit_retention_apply_manifest(UUID, TEXT, INTEGER, TEXT)
            FROM qa_audit_query;
    END IF;

    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_audit_retention') THEN
        REVOKE DELETE, TRUNCATE ON TABLE audit_events FROM qa_audit_retention;
        REVOKE ALL ON TABLE audit_retention_manifests, audit_retention_manifest_items,
            audit_retention_purge_runs FROM qa_audit_retention;
        REVOKE ALL ON FUNCTION audit_retention_prepare_manifest(TEXT, INTEGER, TEXT, INTERVAL)
            FROM qa_audit_retention;
        REVOKE ALL ON FUNCTION audit_retention_apply_manifest(UUID, TEXT, INTEGER, TEXT)
            FROM qa_audit_retention;
    END IF;

    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_audit_retention_operator') THEN
        GRANT USAGE ON SCHEMA public TO qa_audit_retention_operator;
        REVOKE CREATE ON SCHEMA public FROM qa_audit_retention_operator;
        REVOKE ALL ON TABLE audit_events, audit_event_outbox, audit_retention_policies,
            audit_retention_manifests, audit_retention_manifest_items,
            audit_retention_purge_runs FROM qa_audit_retention_operator;
        GRANT EXECUTE ON FUNCTION audit_retention_prepare_manifest(TEXT, INTEGER, TEXT, INTERVAL)
            TO qa_audit_retention_operator;
        GRANT EXECUTE ON FUNCTION audit_retention_apply_manifest(UUID, TEXT, INTEGER, TEXT)
            TO qa_audit_retention_operator;
    END IF;
END;
$audit_retention_privileges$;

COMMENT ON TABLE audit_retention_manifests IS
    'Immutable, bounded dry-run snapshots. Manifests contain event ids internally; canonical completion events expose only aggregate count and digest.';
COMMENT ON TABLE audit_retention_purge_runs IS
    'Immutable native receipts for completed canonical Audit purges; missing self-events are safely reconstructable from these receipts.';
COMMENT ON FUNCTION audit_retention_prepare_manifest(TEXT, INTEGER, TEXT, INTERVAL) IS
    'Dedicated-role dry run that creates an immutable exact candidate manifest without deleting canonical rows.';
COMMENT ON FUNCTION audit_retention_apply_manifest(UUID, TEXT, INTEGER, TEXT) IS
    'Dedicated-role purge of one unexpired, unchanged manifest with exact count/digest confirmation and a durable receipt.';
