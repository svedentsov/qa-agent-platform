-- Durable Push Quality retention policy and fenced cleanup work.
--
-- The database clock is authoritative for due-time and lease decisions.  The
-- legacy retention_deadline column remains as a compatibility projection while
-- draft, source, and metadata deadlines become independent lifecycle facts.

ALTER TABLE push_evaluation_runs
    ADD COLUMN retention_policy_version VARCHAR(80) NOT NULL
        DEFAULT 'push-retention-v1',
    ADD COLUMN draft_expires_at TIMESTAMPTZ,
    ADD COLUMN source_expires_at TIMESTAMPTZ,
    ADD COLUMN metadata_expires_at TIMESTAMPTZ;

UPDATE push_evaluation_runs
   SET draft_expires_at = CASE
           WHEN started_at IS NULL
               THEN COALESCE(retention_deadline, uploaded_at + INTERVAL '24 hours')
           ELSE NULL
       END,
       source_expires_at = CASE
           WHEN started_at IS NOT NULL
               AND status IN ('COMPLETED', 'FAILED', 'CANCELLED')
               AND completed_at IS NOT NULL
               THEN completed_at + INTERVAL '7 days'
           ELSE NULL
       END,
       metadata_expires_at = CASE
           WHEN status IN ('COMPLETED', 'FAILED', 'CANCELLED')
               AND completed_at IS NOT NULL
               THEN completed_at + INTERVAL '365 days'
           ELSE NULL
       END,
       retention_deadline = CASE
           WHEN started_at IS NULL
               THEN COALESCE(retention_deadline, uploaded_at + INTERVAL '24 hours')
           WHEN status IN ('COMPLETED', 'FAILED', 'CANCELLED')
               AND completed_at IS NOT NULL
               THEN completed_at + INTERVAL '7 days'
           ELSE NULL
       END,
       preflight_summary_json = preflight_summary_json - 'previewRows';

ALTER TABLE push_evaluation_runs
    ADD CONSTRAINT chk_push_evaluation_runs_retention_policy
        CHECK (retention_policy_version = 'push-retention-v1'),
    ADD CONSTRAINT chk_push_evaluation_runs_retention_deadlines
        CHECK (
            (draft_expires_at IS NULL OR draft_expires_at >= uploaded_at)
            AND (started_at IS NULL OR draft_expires_at IS NULL)
            AND (
                source_expires_at IS NULL
                OR (
                    started_at IS NOT NULL
                    AND completed_at IS NOT NULL
                    AND status IN ('COMPLETED', 'FAILED', 'CANCELLED')
                    AND source_expires_at >= completed_at
                )
            )
            AND (
                metadata_expires_at IS NULL
                OR (
                    completed_at IS NOT NULL
                    AND status IN ('COMPLETED', 'FAILED', 'CANCELLED')
                    AND metadata_expires_at >= completed_at
                )
            )
        );

CREATE INDEX idx_push_evaluation_runs_draft_expiry
    ON push_evaluation_runs(draft_expires_at, id)
    WHERE started_at IS NULL
      AND status IN ('UPLOADED', 'CANCELLED')
      AND source_state IN ('AVAILABLE', 'EXPIRED');

CREATE INDEX idx_push_evaluation_runs_source_expiry
    ON push_evaluation_runs(source_expires_at, id)
    WHERE started_at IS NOT NULL
      AND status IN ('COMPLETED', 'FAILED', 'CANCELLED')
      AND source_state IN ('AVAILABLE', 'EXPIRED');

CREATE INDEX idx_push_evaluation_runs_metadata_expiry
    ON push_evaluation_runs(metadata_expires_at, id)
    WHERE status IN ('COMPLETED', 'FAILED', 'CANCELLED');

-- Normalized content is created while its terminal source deadline is still
-- unknown.  Keep that fact provisional (NULL) until the fenced run transition
-- publishes the canonical root source deadline.  A guessed started_at + 7 days
-- can expire long-running work early and must not be persisted.
ALTER TABLE push_content_revisions
    ALTER COLUMN retention_deadline DROP NOT NULL,
    DROP CONSTRAINT chk_push_content_revisions_retention,
    ADD CONSTRAINT chk_push_content_revisions_retention
        CHECK (
            retention_deadline IS NULL
            OR retention_deadline >= created_at
        );

-- Reconcile pre-policy revisions.  MIN is deliberate: if legacy data links a
-- revision to more than one root, retention can never be extended by a child.
ALTER TABLE push_content_revisions
    DISABLE TRIGGER trg_push_content_revisions_immutable;

UPDATE push_content_revisions
   SET retention_deadline = NULL;

CREATE OR REPLACE FUNCTION resolve_push_content_revision_retention(
    target_project_id UUID,
    target_revision_id UUID
)
RETURNS TIMESTAMPTZ
LANGUAGE sql
STABLE
SECURITY DEFINER
SET search_path = pg_catalog, public, pg_temp
AS $$
    WITH linked_roots AS (
        -- Canonical relation for completed and future individual revisions.
        SELECT evaluation.root_run_id
          FROM push_row_evaluations evaluation
         WHERE evaluation.project_id = target_project_id
           AND evaluation.content_revision_id = target_revision_id

        UNION

        -- Crash-safe ingestion relation before a row evaluation exists.
        SELECT COALESCE(source_run.root_run_id, source_run.id)
          FROM push_content_revisions revision
          JOIN push_evaluation_rows evaluation_row
            ON evaluation_row.project_id = revision.project_id
           AND evaluation_row.origin_row_id = revision.origin_row_id
           AND evaluation_row.content_hash = revision.content_hash
          JOIN push_evaluation_runs source_run
            ON source_run.project_id = evaluation_row.project_id
           AND source_run.id = evaluation_row.run_id
         WHERE revision.project_id = target_project_id
           AND revision.id = target_revision_id
    )
    SELECT MIN(root_run.source_expires_at)
      FROM linked_roots linked
      JOIN push_evaluation_runs root_run
        ON root_run.project_id = target_project_id
       AND root_run.id = linked.root_run_id
$$;

REVOKE ALL ON FUNCTION resolve_push_content_revision_retention(UUID, UUID)
    FROM PUBLIC;

DO $pushquality_revision_retention_acl$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_runtime') THEN
        GRANT EXECUTE ON FUNCTION
            resolve_push_content_revision_retention(UUID, UUID)
            TO qa_runtime;
    END IF;
END
$pushquality_revision_retention_acl$;

WITH canonical_revision_deadlines AS (
    SELECT revision.id,
           resolve_push_content_revision_retention(
               revision.project_id,
               revision.id
           ) AS source_expires_at
      FROM push_content_revisions revision
)
UPDATE push_content_revisions revision
   SET retention_deadline = deadline.source_expires_at
  FROM canonical_revision_deadlines deadline
 WHERE revision.id = deadline.id;

-- Content facts stay immutable except for provisional -> exact canonical
-- finalization and a monotonic decrease if another already-associated root
-- publishes an earlier absolute deadline.  The guard resolves every source
-- root in the database, so an application caller cannot invent or extend it.
CREATE OR REPLACE FUNCTION guard_push_content_revision_mutation()
RETURNS trigger
LANGUAGE plpgsql
AS $$
BEGIN
    IF TG_OP = 'DELETE' THEN
        RAISE EXCEPTION 'push content revisions cannot be deleted directly'
            USING ERRCODE = '23514';
    END IF;

    IF NEW.retention_deadline IS NOT NULL
        AND (
            OLD.retention_deadline IS NULL
            OR NEW.retention_deadline < OLD.retention_deadline
        )
        AND OLD.content_visibility = 'AVAILABLE'
        AND (
            to_jsonb(NEW) - 'retention_deadline'
        ) IS NOT DISTINCT FROM (
            to_jsonb(OLD) - 'retention_deadline'
        )
        AND NEW.retention_deadline = resolve_push_content_revision_retention(
            OLD.project_id,
            OLD.id
        )
    THEN
        RETURN NEW;
    END IF;

    IF NEW.id IS DISTINCT FROM OLD.id
        OR NEW.project_id IS DISTINCT FROM OLD.project_id
        OR NEW.origin_row_id IS DISTINCT FROM OLD.origin_row_id
        OR NEW.parent_content_revision_id IS DISTINCT FROM OLD.parent_content_revision_id
        OR NEW.content_hash IS DISTINCT FROM OLD.content_hash
        OR NEW.encrypted_artifact_locator IS DISTINCT FROM OLD.encrypted_artifact_locator
        OR NEW.created_by IS DISTINCT FROM OLD.created_by
        OR NEW.created_at IS DISTINCT FROM OLD.created_at
        OR NEW.retention_deadline IS DISTINCT FROM OLD.retention_deadline
        OR NOT (
            OLD.content_visibility = NEW.content_visibility
            OR (
                OLD.content_visibility = 'AVAILABLE'
                AND NEW.content_visibility IN ('EXPIRED', 'DELETED')
            )
            OR (
                OLD.content_visibility = 'EXPIRED'
                AND NEW.content_visibility = 'DELETED'
            )
        )
    THEN
        RAISE EXCEPTION 'push content revision facts are immutable'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END
$$;

ALTER TABLE push_content_revisions
    ENABLE TRIGGER trg_push_content_revisions_immutable;

CREATE OR REPLACE FUNCTION finalize_push_content_revision_retention()
RETURNS trigger
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, pg_temp
AS $$
DECLARE
    attempted_extension BOOLEAN;
BEGIN
    IF NEW.source_expires_at IS NULL
        OR NEW.status NOT IN ('COMPLETED', 'FAILED', 'CANCELLED')
    THEN
        RETURN NEW;
    END IF;

    WITH target_revisions AS (
        SELECT DISTINCT revision.id,
               revision.project_id,
               revision.retention_deadline
          FROM push_content_revisions revision
         WHERE revision.project_id = NEW.project_id
           AND revision.content_visibility = 'AVAILABLE'
           AND (
               EXISTS (
                   SELECT 1
                     FROM push_row_evaluations evaluation
                    WHERE evaluation.project_id = NEW.project_id
                      AND evaluation.source_run_id = NEW.id
                      AND evaluation.content_revision_id = revision.id
               )
               OR EXISTS (
                   SELECT 1
                     FROM push_evaluation_rows evaluation_row
                    WHERE evaluation_row.project_id = NEW.project_id
                      AND evaluation_row.run_id = NEW.id
                      AND evaluation_row.origin_row_id =
                          revision.origin_row_id
                      AND evaluation_row.content_hash =
                          revision.content_hash
               )
           )
    ),
    canonical_deadlines AS (
        SELECT target.id,
               target.retention_deadline,
               resolve_push_content_revision_retention(
                   target.project_id,
                   target.id
               ) AS source_expires_at
          FROM target_revisions target
    )
    SELECT EXISTS (
        SELECT 1
          FROM canonical_deadlines deadline
         WHERE deadline.source_expires_at IS NOT NULL
           AND deadline.retention_deadline
               < deadline.source_expires_at
    )
      INTO attempted_extension;

    IF attempted_extension THEN
        RAISE EXCEPTION 'canonical content retention deadline cannot be extended'
            USING ERRCODE = '23514';
    END IF;

    WITH target_revisions AS (
        SELECT DISTINCT revision.id,
               revision.project_id
          FROM push_content_revisions revision
         WHERE revision.project_id = NEW.project_id
           AND revision.content_visibility = 'AVAILABLE'
           AND (
               EXISTS (
                   SELECT 1
                     FROM push_row_evaluations evaluation
                    WHERE evaluation.project_id = NEW.project_id
                      AND evaluation.source_run_id = NEW.id
                      AND evaluation.content_revision_id = revision.id
               )
               OR EXISTS (
                   SELECT 1
                     FROM push_evaluation_rows evaluation_row
                    WHERE evaluation_row.project_id = NEW.project_id
                      AND evaluation_row.run_id = NEW.id
                      AND evaluation_row.origin_row_id =
                          revision.origin_row_id
                      AND evaluation_row.content_hash =
                          revision.content_hash
               )
           )
    ),
    canonical_deadlines AS (
        SELECT target.id,
               resolve_push_content_revision_retention(
                   target.project_id,
                   target.id
               ) AS source_expires_at
          FROM target_revisions target
    )
    UPDATE push_content_revisions revision
       SET retention_deadline = deadline.source_expires_at
      FROM canonical_deadlines deadline
     WHERE revision.id = deadline.id
       AND deadline.source_expires_at IS NOT NULL
       AND (
           revision.retention_deadline IS NULL
           OR deadline.source_expires_at < revision.retention_deadline
       );

    RETURN NEW;
END
$$;

CREATE TRIGGER trg_push_content_revision_retention_finalized
    AFTER UPDATE OF status, source_expires_at ON push_evaluation_runs
    FOR EACH ROW
    EXECUTE FUNCTION finalize_push_content_revision_retention();

REVOKE ALL ON FUNCTION finalize_push_content_revision_retention()
    FROM PUBLIC;

ALTER TABLE push_evaluation_exports
    ADD COLUMN retention_policy_version VARCHAR(80) NOT NULL
        DEFAULT 'push-retention-v1',
    ADD COLUMN metadata_expires_at TIMESTAMPTZ;

-- V470 freezes completed exports.  Temporarily suspend only that owner trigger
-- while deriving the new immutable metadata deadline for pre-V473 rows.
ALTER TABLE push_evaluation_exports
    DISABLE TRIGGER trg_push_evaluation_exports_terminal_immutable;

UPDATE push_evaluation_exports
   SET metadata_expires_at = completed_at + INTERVAL '365 days'
 WHERE completed_at IS NOT NULL
   AND status IN ('COMPLETED', 'EXPIRED')
   AND metadata_expires_at IS NULL;

ALTER TABLE push_evaluation_exports
    ENABLE TRIGGER trg_push_evaluation_exports_terminal_immutable;

ALTER TABLE push_evaluation_exports
    ADD CONSTRAINT chk_push_evaluation_exports_retention_policy
        CHECK (retention_policy_version = 'push-retention-v1'),
    ADD CONSTRAINT chk_push_evaluation_exports_metadata_expiry
        CHECK (
            metadata_expires_at IS NULL
            OR (
                completed_at IS NOT NULL
                AND status IN ('COMPLETED', 'EXPIRED')
                AND metadata_expires_at >= completed_at
            )
        );

CREATE INDEX idx_push_evaluation_exports_metadata_expiry
    ON push_evaluation_exports(metadata_expires_at, id)
    WHERE status IN ('COMPLETED', 'EXPIRED');

CREATE INDEX idx_push_evaluation_exports_artifact_expiry
    ON push_evaluation_exports(expires_at, id)
    WHERE status IN ('COMPLETED', 'EXPIRED')
      AND artifact_locator IS NOT NULL;

CREATE UNIQUE INDEX uq_push_evaluation_exports_project_identity
    ON push_evaluation_exports(project_id, id);

-- Expiry is published before physical artifact deletion, closing the download
-- race.  A later fenced cleanup may clear the opaque locator exactly once.
CREATE OR REPLACE FUNCTION guard_terminal_push_evaluation_export()
RETURNS trigger
LANGUAGE plpgsql
AS $$
BEGIN
    IF TG_OP = 'DELETE' THEN
        IF OLD.status IN ('COMPLETED', 'EXPIRED') THEN
            RAISE EXCEPTION 'terminal push evaluation export is immutable'
                USING ERRCODE = '23514';
        END IF;
        RETURN OLD;
    END IF;

    IF OLD.status = 'EXPIRED' THEN
        IF NEW.status = 'EXPIRED'
            AND OLD.artifact_locator IS NOT NULL
            AND NEW.artifact_locator IS NULL
            AND (
                to_jsonb(NEW) - ARRAY['artifact_locator', 'updated_at']
            ) IS NOT DISTINCT FROM (
                to_jsonb(OLD) - ARRAY['artifact_locator', 'updated_at']
            )
            AND NEW.updated_at >= OLD.updated_at
        THEN
            RETURN NEW;
        END IF;
        IF NEW IS DISTINCT FROM OLD THEN
            RAISE EXCEPTION 'expired push evaluation export is immutable'
                USING ERRCODE = '23514';
        END IF;
    ELSIF OLD.status = 'COMPLETED' THEN
        IF NEW.status = 'COMPLETED' AND NEW IS NOT DISTINCT FROM OLD THEN
            RETURN NEW;
        END IF;
        IF NEW.status <> 'EXPIRED'
            OR (
                to_jsonb(NEW) - ARRAY['status', 'updated_at']
            ) IS DISTINCT FROM (
                to_jsonb(OLD) - ARRAY['status', 'updated_at']
            )
            OR NEW.updated_at < OLD.updated_at
        THEN
            RAISE EXCEPTION 'completed push evaluation export is immutable'
                USING ERRCODE = '23514';
        END IF;
    END IF;
    RETURN NEW;
END
$$;

-- Sequence values intentionally survive rollback: every discovery attempt gets
-- a unique rotating start class, including concurrent batch sizes 1 and 2.
CREATE SEQUENCE push_retention_sync_ticket_seq
    AS BIGINT
    MINVALUE 0
    START WITH 0;

CREATE TABLE push_retention_work
(
    id UUID PRIMARY KEY,
    policy_version VARCHAR(80) NOT NULL,
    work_type VARCHAR(32) NOT NULL,
    project_id UUID NOT NULL REFERENCES test_case_projects(id) ON DELETE RESTRICT,
    resource_id UUID NOT NULL,
    run_id UUID NOT NULL,
    export_id UUID,
    status VARCHAR(24) NOT NULL,
    phase VARCHAR(32) NOT NULL,
    cursor BIGINT NOT NULL DEFAULT 0,
    attempt_count INTEGER NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ NOT NULL DEFAULT statement_timestamp(),
    next_attempt_at TIMESTAMPTZ NOT NULL DEFAULT statement_timestamp(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT statement_timestamp(),
    lease_owner VARCHAR(160),
    lease_token UUID,
    lease_expires_at TIMESTAMPTZ,
    completion_token UUID,
    failure_code VARCHAR(80),
    completed_at TIMESTAMPTZ,

    CONSTRAINT fk_push_retention_work_run
        FOREIGN KEY (project_id, run_id)
        REFERENCES push_evaluation_runs(project_id, id)
        ON DELETE RESTRICT,
    CONSTRAINT fk_push_retention_work_export
        FOREIGN KEY (project_id, export_id)
        REFERENCES push_evaluation_exports(project_id, id)
        ON DELETE RESTRICT,
    CONSTRAINT uq_push_retention_work_resource
        UNIQUE (policy_version, work_type, resource_id),
    CONSTRAINT chk_push_retention_work_policy
        CHECK (policy_version = 'push-retention-v1'),
    CONSTRAINT chk_push_retention_work_type
        CHECK (work_type IN (
            'DRAFT_SOURCE', 'TERMINAL_SOURCE', 'EXPORT_ARTIFACT',
            'RUN_METADATA', 'EXPORT_METADATA'
        )),
    CONSTRAINT chk_push_retention_work_coordinates
        CHECK (
            (
                work_type IN ('DRAFT_SOURCE', 'TERMINAL_SOURCE', 'RUN_METADATA')
                AND resource_id = run_id
                AND export_id IS NULL
            )
            OR
            (
                work_type IN ('EXPORT_ARTIFACT', 'EXPORT_METADATA')
                AND resource_id = export_id
                AND export_id IS NOT NULL
            )
        ),
    CONSTRAINT chk_push_retention_work_status
        CHECK (status IN ('PENDING', 'CLAIMED', 'RETRY_WAIT', 'COMPLETED')),
    CONSTRAINT chk_push_retention_work_phase
        CHECK (phase IN (
            'DISCOVERED', 'SOURCE_EXPIRED', 'ARTIFACT_DELETED',
            'RESOURCE_DELETED', 'METADATA_PURGED'
        )),
    CONSTRAINT chk_push_retention_work_completion_phase
        CHECK (
            status <> 'COMPLETED'
            OR (
                work_type IN (
                    'DRAFT_SOURCE', 'TERMINAL_SOURCE', 'EXPORT_ARTIFACT'
                )
                AND phase = 'RESOURCE_DELETED'
            )
            OR (
                work_type IN ('RUN_METADATA', 'EXPORT_METADATA')
                AND phase = 'METADATA_PURGED'
            )
        ),
    CONSTRAINT chk_push_retention_work_counters
        CHECK (cursor >= 0 AND attempt_count >= 0),
    CONSTRAINT chk_push_retention_work_failure
        CHECK (
            failure_code IS NULL
            OR failure_code ~ '^[A-Z][A-Z0-9_]{0,79}$'
        ),
    CONSTRAINT chk_push_retention_work_lease
        CHECK (
            (
                status = 'CLAIMED'
                AND lease_owner IS NOT NULL
                AND lease_token IS NOT NULL
                AND lease_expires_at IS NOT NULL
                AND completion_token IS NULL
                AND completed_at IS NULL
            )
            OR
            (
                status IN ('PENDING', 'RETRY_WAIT')
                AND lease_owner IS NULL
                AND lease_token IS NULL
                AND lease_expires_at IS NULL
                AND completion_token IS NULL
                AND completed_at IS NULL
            )
            OR
            (
                status = 'COMPLETED'
                AND lease_owner IS NULL
                AND lease_token IS NULL
                AND lease_expires_at IS NULL
                AND completion_token IS NOT NULL
                AND completed_at IS NOT NULL
            )
        ),
    CONSTRAINT chk_push_retention_work_timestamps
        CHECK (
            next_attempt_at >= created_at
            AND updated_at >= created_at
            AND (completed_at IS NULL OR completed_at >= created_at)
        )
);

CREATE INDEX idx_push_retention_work_claim
    ON push_retention_work(status, next_attempt_at, lease_expires_at, created_at, id)
    WHERE status IN ('PENDING', 'CLAIMED', 'RETRY_WAIT');

CREATE INDEX idx_push_retention_work_run
    ON push_retention_work(project_id, run_id, work_type, status);

REVOKE ALL ON TABLE push_retention_work FROM PUBLIC;
REVOKE ALL ON SEQUENCE push_retention_sync_ticket_seq FROM PUBLIC;

DO $pushquality_retention_acl$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_runtime') THEN
        GRANT SELECT, INSERT, UPDATE ON TABLE push_retention_work TO qa_runtime;
        GRANT USAGE, SELECT ON SEQUENCE push_retention_sync_ticket_seq
            TO qa_runtime;
    END IF;
END
$pushquality_retention_acl$;

COMMENT ON SEQUENCE push_retention_sync_ticket_seq IS
    'Durable, concurrent fairness ticket for bounded retention discovery.';
COMMENT ON TABLE push_retention_work IS
    'Fenced, bounded cleanup work for the push-retention-v1 policy.';
COMMENT ON COLUMN push_retention_work.resource_id IS
    'Canonical run or export UUID used for exact idempotency; never raw content.';
