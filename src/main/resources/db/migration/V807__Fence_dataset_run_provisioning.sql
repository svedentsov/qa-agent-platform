-- Identities are committed before source publication; row-locked epochs fence
-- each recoverable DB phase. Worker inference starts only after job commit.
CREATE SEQUENCE push_quality_dataset_provisioning_epoch;
CREATE TABLE push_quality_dataset_run_provisioning (
    run_id UUID PRIMARY KEY,
    project_id UUID NOT NULL,
    operational_run_id UUID NOT NULL UNIQUE,
    source_hash CHAR(64) NOT NULL CHECK(source_hash ~ '^[0-9a-f]{64}$'),
    start_key VARCHAR(200) NOT NULL UNIQUE CHECK(btrim(start_key) <> ''),
    phase VARCHAR(20) NOT NULL DEFAULT 'RESERVED',
    owner_epoch BIGINT NOT NULL DEFAULT 0 CHECK(owner_epoch >= 0),
    owner_transaction BIGINT NOT NULL DEFAULT 0,
    start_command JSONB,
    created_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    FOREIGN KEY(run_id, project_id) REFERENCES push_quality_dataset_test_runs(id, project_id) ON DELETE RESTRICT,
    CONSTRAINT ck_push_dataset_provisioning_shape CHECK((
        (phase IN ('RESERVED','DRAFT_READY') AND start_command IS NULL)
        OR (phase IN ('START_READY','ATTACHED') AND jsonb_typeof(start_command) = 'object'
            AND start_command->>'runId' = operational_run_id::text
            AND start_command->>'projectId' = project_id::text
            AND start_command->>'ownerId' = 'push-evaluator-quality-comparison-worker-v1'
            AND start_command->>'idempotencyKeyHash' = encode(sha256(convert_to(start_key, 'UTF8')), 'hex')
            AND jsonb_typeof(start_command->'inputSnapshot') = 'object'
            AND start_command->>'inputSnapshotHash' ~ '^[0-9a-f]{64}$'
            AND start_command->>'configFingerprint' ~ '^[0-9a-f]{64}$')
    ) IS TRUE)
);

CREATE FUNCTION guard_push_dataset_provisioning() RETURNS TRIGGER
LANGUAGE plpgsql AS $$
BEGIN
    IF TG_OP = 'DELETE' THEN
        RAISE EXCEPTION 'Dataset provisioning identity is durable' USING ERRCODE='23514';
    END IF;
    IF NEW.run_id IS DISTINCT FROM OLD.run_id OR NEW.project_id IS DISTINCT FROM OLD.project_id
        OR NEW.operational_run_id IS DISTINCT FROM OLD.operational_run_id
        OR NEW.source_hash IS DISTINCT FROM OLD.source_hash OR NEW.start_key IS DISTINCT FROM OLD.start_key
        OR NEW.created_at IS DISTINCT FROM OLD.created_at
        OR NEW.owner_epoch < OLD.owner_epoch
        OR (OLD.start_command IS NOT NULL AND NEW.start_command IS DISTINCT FROM OLD.start_command)
        OR NOT (NEW.phase = OLD.phase OR (OLD.phase,NEW.phase) IN
            (('RESERVED','DRAFT_READY'),('DRAFT_READY','START_READY'),('START_READY','ATTACHED'))) THEN
        RAISE EXCEPTION 'Dataset provisioning identity or phase is immutable' USING ERRCODE='23514';
    END IF;
    RETURN NEW;
END;
$$;
CREATE TRIGGER trg_push_dataset_provisioning_guard BEFORE UPDATE OR DELETE ON push_quality_dataset_run_provisioning
    FOR EACH ROW EXECUTE FUNCTION guard_push_dataset_provisioning();

DO $$ BEGIN
    IF EXISTS(SELECT 1 FROM pg_roles WHERE rolname='qa_runtime') THEN
        GRANT SELECT,INSERT,UPDATE ON push_quality_dataset_run_provisioning TO qa_runtime;
        GRANT USAGE,SELECT ON SEQUENCE push_quality_dataset_provisioning_epoch TO qa_runtime;
    END IF;
END $$;
