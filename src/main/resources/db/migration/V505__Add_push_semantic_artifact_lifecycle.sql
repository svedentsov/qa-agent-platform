-- Durable ownership and fenced cleanup for private semantic artifacts.
-- A manifest reservation always precedes the filesystem write. Metadata and
-- AVAILABLE publication commit atomically; every other state is recoverable
-- by the bounded retention/orphan workers.

CREATE TABLE push_semantic_artifact_manifests
(
    artifact_id UUID PRIMARY KEY,
    -- Raw orphan fences must also represent a namespace whose project/run
    -- metadata has already disappeared, so these coordinates intentionally
    -- have no FK. Normal reservations are admitted only by a SELECT from the
    -- live project/run rows in the repository transaction.
    project_id UUID NOT NULL,
    run_id UUID NOT NULL,
    artifact_kind VARCHAR(32) NOT NULL,
    metadata_id UUID,
    semantic_batch_id UUID,
    semantic_task_type VARCHAR(40),
    stage_attempt_id UUID,
    retention_deadline TIMESTAMPTZ NOT NULL,
    lifecycle_status VARCHAR(24) NOT NULL,
    artifact_locator VARCHAR(320) NOT NULL,
    artifact_plaintext_sha256 VARCHAR(64),
    artifact_plaintext_bytes INTEGER,
    write_token UUID,
    write_lease_expires_at TIMESTAMPTZ,
    delete_token UUID,
    metadata_committed_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT statement_timestamp(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT statement_timestamp(),

    CONSTRAINT uq_push_semantic_artifact_manifest_metadata
        UNIQUE (artifact_kind, metadata_id),
    CONSTRAINT chk_push_semantic_artifact_manifest_kind
        CHECK (artifact_kind IN ('BATCH_INPUT', 'STAGE_RESULT')),
    CONSTRAINT chk_push_semantic_artifact_manifest_task
        CHECK (
            semantic_task_type IS NULL
            OR semantic_task_type IN (
                'CLAIM_EXTRACT', 'LANGUAGE_RELATION_EVALUATE',
                'TONE_SAFETY_CLASSIFY', 'FINDING_VERIFY',
                'REMEDIATION_PLAN'
            )
        ),
    CONSTRAINT chk_push_semantic_artifact_manifest_coordinates
        CHECK (
            (
                metadata_id IS NULL
                AND semantic_batch_id IS NULL
                AND semantic_task_type IS NULL
                AND stage_attempt_id IS NULL
                AND lifecycle_status IN ('ORPHAN_FENCED', 'DELETED')
            )
            OR (
                artifact_kind = 'BATCH_INPUT'
                AND metadata_id IS NOT NULL
                AND semantic_batch_id = metadata_id
                AND semantic_task_type IS NOT NULL
                AND stage_attempt_id IS NULL
            )
            OR (
                artifact_kind = 'STAGE_RESULT'
                AND metadata_id IS NOT NULL
                AND semantic_batch_id IS NOT NULL
                AND semantic_task_type IS NOT NULL
                AND stage_attempt_id IS NOT NULL
            )
        ),
    CONSTRAINT chk_push_semantic_artifact_manifest_locator
        CHECK (
            artifact_locator =
                'pushquality://projects/' || project_id::text
                || '/runs/' || run_id::text
                || '/semantic/'
                || CASE artifact_kind
                       WHEN 'BATCH_INPUT' THEN 'batches/'
                       ELSE 'results/'
                   END
                || artifact_id::text
        ),
    CONSTRAINT chk_push_semantic_artifact_manifest_payload
        CHECK (
            (artifact_plaintext_sha256 IS NULL)
                = (artifact_plaintext_bytes IS NULL)
            AND (
                artifact_plaintext_sha256 IS NULL
                OR (
                    artifact_plaintext_sha256 ~ '^[0-9a-f]{64}$'
                    AND artifact_plaintext_bytes BETWEEN 1 AND 131072
                )
            )
        ),
    CONSTRAINT chk_push_semantic_artifact_manifest_status
        CHECK (lifecycle_status IN (
            'RESERVED', 'AVAILABLE', 'EXPIRED', 'DELETE_PENDING',
            'ORPHAN_FENCED', 'DELETED'
        )),
    CONSTRAINT chk_push_semantic_artifact_manifest_fences
        CHECK (
            (
                lifecycle_status = 'RESERVED'
                AND write_token IS NOT NULL
                AND write_lease_expires_at IS NOT NULL
                AND delete_token IS NULL
                AND metadata_committed_at IS NULL
            )
            OR (
                lifecycle_status = 'AVAILABLE'
                AND write_token IS NULL
                AND write_lease_expires_at IS NULL
                AND delete_token IS NULL
                AND metadata_committed_at IS NOT NULL
                AND artifact_plaintext_sha256 IS NOT NULL
            )
            OR (
                lifecycle_status = 'EXPIRED'
                AND write_token IS NULL
                AND write_lease_expires_at IS NULL
                AND delete_token IS NULL
            )
            OR (
                lifecycle_status IN ('DELETE_PENDING', 'ORPHAN_FENCED')
                AND write_token IS NULL
                AND write_lease_expires_at IS NULL
                AND delete_token IS NOT NULL
            )
            OR (
                lifecycle_status = 'DELETED'
                AND write_token IS NULL
                AND write_lease_expires_at IS NULL
                AND delete_token IS NULL
            )
        ),
    CONSTRAINT chk_push_semantic_artifact_manifest_timestamps
        CHECK (
            updated_at >= created_at
            AND (
                write_lease_expires_at IS NULL
                OR write_lease_expires_at > created_at
            )
            AND (
                metadata_committed_at IS NULL
                OR metadata_committed_at >= created_at
            )
        )
);

CREATE INDEX idx_push_semantic_artifact_manifest_due
    ON push_semantic_artifact_manifests(
        lifecycle_status, retention_deadline,
        write_lease_expires_at, artifact_id
    )
    WHERE lifecycle_status <> 'DELETED';

CREATE INDEX idx_push_semantic_artifact_manifest_run
    ON push_semantic_artifact_manifests(
        project_id, run_id, lifecycle_status, artifact_id
    );

-- Backfill every pre-existing private artifact before the new writer is
-- enabled. Existing opaque locators remain immutable.
INSERT INTO push_semantic_artifact_manifests (
    artifact_id, project_id, run_id, artifact_kind,
    metadata_id, semantic_batch_id, semantic_task_type,
    stage_attempt_id, retention_deadline, lifecycle_status,
    artifact_locator, artifact_plaintext_sha256,
    artifact_plaintext_bytes, metadata_committed_at,
    created_at, updated_at
)
SELECT batch.artifact_id,
       batch.project_id,
       batch.run_id,
       'BATCH_INPUT',
       batch.id,
       batch.id,
       batch.semantic_task_type,
       NULL,
       batch.retention_deadline,
       CASE WHEN batch.status = 'EXPIRED'
            THEN 'EXPIRED'
            ELSE 'AVAILABLE'
       END,
       batch.artifact_locator,
       batch.artifact_plaintext_sha256,
       batch.artifact_plaintext_bytes,
       batch.created_at,
       batch.created_at,
       GREATEST(batch.updated_at, batch.created_at)
  FROM push_semantic_batches batch;

INSERT INTO push_semantic_artifact_manifests (
    artifact_id, project_id, run_id, artifact_kind,
    metadata_id, semantic_batch_id, semantic_task_type,
    stage_attempt_id, retention_deadline, lifecycle_status,
    artifact_locator, artifact_plaintext_sha256,
    artifact_plaintext_bytes, metadata_committed_at,
    created_at, updated_at
)
SELECT result.artifact_id,
       result.project_id,
       result.run_id,
       'STAGE_RESULT',
       result.id,
       result.semantic_batch_id,
       result.semantic_task_type,
       result.stage_attempt_id,
       batch.retention_deadline,
       CASE WHEN batch.status = 'EXPIRED'
            THEN 'EXPIRED'
            ELSE 'AVAILABLE'
       END,
       result.artifact_locator,
       result.artifact_plaintext_sha256,
       result.artifact_plaintext_bytes,
       result.created_at,
       result.created_at,
       result.created_at
  FROM push_semantic_stage_results result
  JOIN push_semantic_batches batch
    ON batch.id = result.semantic_batch_id;

CREATE OR REPLACE FUNCTION protect_push_semantic_artifact_manifest()
RETURNS trigger
LANGUAGE plpgsql
AS $$
BEGIN
    IF TG_OP = 'DELETE' THEN
        RAISE EXCEPTION 'push semantic artifact manifests cannot be deleted';
    END IF;
    IF to_jsonb(NEW) - ARRAY[
        'lifecycle_status', 'artifact_plaintext_sha256',
        'artifact_plaintext_bytes', 'write_token',
        'write_lease_expires_at', 'delete_token',
        'metadata_committed_at', 'updated_at'
    ] IS DISTINCT FROM to_jsonb(OLD) - ARRAY[
        'lifecycle_status', 'artifact_plaintext_sha256',
        'artifact_plaintext_bytes', 'write_token',
        'write_lease_expires_at', 'delete_token',
        'metadata_committed_at', 'updated_at'
    ] THEN
        RAISE EXCEPTION 'push semantic artifact coordinates are immutable';
    END IF;
    IF NOT (
        NEW.lifecycle_status = OLD.lifecycle_status
        OR (OLD.lifecycle_status = 'RESERVED'
            AND NEW.lifecycle_status IN (
                'AVAILABLE', 'DELETE_PENDING', 'EXPIRED'
            ))
        OR (OLD.lifecycle_status = 'AVAILABLE'
            AND NEW.lifecycle_status = 'EXPIRED')
        OR (OLD.lifecycle_status IN (
                'EXPIRED', 'DELETE_PENDING', 'ORPHAN_FENCED'
            )
            AND NEW.lifecycle_status = 'DELETED')
        OR (OLD.lifecycle_status = 'DELETED'
            AND NEW.lifecycle_status = 'ORPHAN_FENCED')
    ) THEN
        RAISE EXCEPTION 'push semantic artifact lifecycle transition is invalid';
    END IF;
    RETURN NEW;
END
$$;

CREATE TRIGGER trg_push_semantic_artifact_manifest_protected
    BEFORE UPDATE OR DELETE ON push_semantic_artifact_manifests
    FOR EACH ROW
    EXECUTE FUNCTION protect_push_semantic_artifact_manifest();

-- Consumed batches retain immutable provenance but their private artifact is
-- still allowed to expire at its deadline or immediately after user deletion.
CREATE OR REPLACE FUNCTION protect_push_semantic_batch()
RETURNS trigger
LANGUAGE plpgsql
AS $$
DECLARE
    run_deleted BOOLEAN;
BEGIN
    IF TG_OP = 'DELETE' THEN
        RAISE EXCEPTION 'push semantic batches cannot be deleted directly';
    END IF;
    IF to_jsonb(NEW) - ARRAY['status', 'updated_at']
        IS DISTINCT FROM
       to_jsonb(OLD) - ARRAY['status', 'updated_at'] THEN
        RAISE EXCEPTION 'push semantic batch facts are immutable';
    END IF;
    IF OLD.status = 'EXPIRED' AND NEW.status <> OLD.status THEN
        RAISE EXCEPTION 'expired push semantic batch is immutable';
    END IF;
    IF OLD.status = 'CONSUMED'
        AND NEW.status NOT IN ('CONSUMED', 'EXPIRED') THEN
        RAISE EXCEPTION 'consumed push semantic batch cannot be reopened';
    END IF;
    IF NEW.status = 'EXPIRED' AND OLD.status <> 'EXPIRED' THEN
        SELECT EXISTS (
            SELECT 1
              FROM push_evaluation_runs run
             WHERE run.id = OLD.run_id
               AND run.project_id = OLD.project_id
               AND (
                   run.deleted_at IS NOT NULL
                   OR run.source_state = 'DELETED'
               )
        ) INTO run_deleted;
        IF clock_timestamp() < OLD.retention_deadline
            AND NOT run_deleted THEN
            RAISE EXCEPTION 'push semantic batch cannot expire early';
        END IF;
    END IF;
    RETURN NEW;
END
$$;

-- Extend the shared fenced work queue with exact semantic artifact kinds.
ALTER TABLE push_retention_work
    DROP CONSTRAINT chk_push_retention_work_type,
    DROP CONSTRAINT chk_push_retention_work_coordinates,
    DROP CONSTRAINT chk_push_retention_work_completion_phase;

ALTER TABLE push_retention_work
    ADD CONSTRAINT chk_push_retention_work_type
        CHECK (work_type IN (
            'DRAFT_SOURCE', 'TERMINAL_SOURCE', 'EXPORT_ARTIFACT',
            'SEMANTIC_BATCH_INPUT', 'SEMANTIC_STAGE_RESULT',
            'RUN_METADATA', 'EXPORT_METADATA'
        )),
    ADD CONSTRAINT chk_push_retention_work_coordinates
        CHECK (
            (
                work_type IN (
                    'DRAFT_SOURCE', 'TERMINAL_SOURCE', 'RUN_METADATA'
                )
                AND resource_id = run_id
                AND export_id IS NULL
            )
            OR (
                work_type IN ('EXPORT_ARTIFACT', 'EXPORT_METADATA')
                AND resource_id = export_id
                AND export_id IS NOT NULL
            )
            OR (
                work_type IN (
                    'SEMANTIC_BATCH_INPUT', 'SEMANTIC_STAGE_RESULT'
                )
                AND export_id IS NULL
            )
        ),
    ADD CONSTRAINT chk_push_retention_work_completion_phase
        CHECK (
            status <> 'COMPLETED'
            OR (
                work_type IN (
                    'DRAFT_SOURCE', 'TERMINAL_SOURCE', 'EXPORT_ARTIFACT',
                    'SEMANTIC_BATCH_INPUT', 'SEMANTIC_STAGE_RESULT'
                )
                AND phase = 'RESOURCE_DELETED'
            )
            OR (
                work_type IN ('RUN_METADATA', 'EXPORT_METADATA')
                AND phase = 'METADATA_PURGED'
            )
        );

-- The existing table is intentionally reused, but each namespace owns its
-- own singleton lease/cursor row.
ALTER TABLE push_retention_orphan_scan
    DROP CONSTRAINT chk_push_retention_orphan_scan_key,
    DROP CONSTRAINT chk_push_retention_orphan_scan_cursor;

ALTER TABLE push_retention_orphan_scan
    ADD CONSTRAINT chk_push_retention_orphan_scan_key
        CHECK (scan_key IN (
            'push-filesystem-orphans-v1',
            'push-semantic-filesystem-orphans-v1'
        )),
    ADD CONSTRAINT chk_push_retention_orphan_scan_cursor
        CHECK (
            cursor_key IS NULL
            OR cursor_key ~ (
                '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-'
                '[0-9a-f]{4}-[0-9a-f]{12}/'
                '[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-'
                '[0-9a-f]{4}-[0-9a-f]{12}/[01]$'
            )
            OR cursor_key ~ (
                '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-'
                '[0-9a-f]{4}-[0-9a-f]{12}/'
                '[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-'
                '[0-9a-f]{4}-[0-9a-f]{12}/[234]/'
                '[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-'
                '[0-9a-f]{4}-[0-9a-f]{12}$'
            )
        );

INSERT INTO push_retention_orphan_scan(scan_key)
VALUES ('push-semantic-filesystem-orphans-v1')
ON CONFLICT (scan_key) DO NOTHING;

REVOKE ALL ON TABLE push_semantic_artifact_manifests FROM PUBLIC;
REVOKE ALL ON FUNCTION protect_push_semantic_artifact_manifest() FROM PUBLIC;
REVOKE ALL ON FUNCTION protect_push_semantic_batch() FROM PUBLIC;

DO $push_semantic_artifact_lifecycle_acl$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_runtime') THEN
        GRANT SELECT, INSERT, UPDATE
            ON TABLE push_semantic_artifact_manifests
            TO qa_runtime;
        REVOKE DELETE, TRUNCATE
            ON TABLE push_semantic_artifact_manifests
            FROM qa_runtime;
    END IF;
END
$push_semantic_artifact_lifecycle_acl$;

COMMENT ON TABLE push_semantic_artifact_manifests IS
    'Durable reservation, publication and deletion fence for every private semantic artifact.';
COMMENT ON COLUMN push_semantic_artifact_manifests.metadata_id IS
    'Batch id or stage-result id; NULL only for a database-fenced raw filesystem orphan.';
COMMENT ON COLUMN push_semantic_artifact_manifests.lifecycle_status IS
    'Monotonic artifact lifecycle; no deleted artifact id can be revived by a stale writer.';
