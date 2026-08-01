-- Semantic clustering runs while the parent evaluation is AGGREGATING.
-- V473 deliberately keeps source_expires_at NULL until the parent becomes
-- terminal, so no pre-terminal deadline estimate may be persisted here.
-- Store a provisional NULL and finalize it atomically to the exact canonical
-- source deadline published by the terminal parent transition.

ALTER TABLE push_semantic_clustering_runs
    ALTER COLUMN retention_deadline DROP NOT NULL;
ALTER TABLE push_semantic_content_embeddings
    ALTER COLUMN retention_deadline DROP NOT NULL;

CREATE OR REPLACE FUNCTION guard_push_semantic_clustering_run_mutation()
RETURNS trigger
LANGUAGE plpgsql
AS $guard_push_semantic_clustering_run$
BEGIN
    IF TG_OP = 'DELETE' THEN
        IF current_user = pg_get_userbyid((
                SELECT relation.relowner
                  FROM pg_class relation
                 WHERE relation.oid = TG_RELID
            ))
            AND current_setting(
                'qa.push_semantic_retention_run_id',
                TRUE
            ) = OLD.run_id::text
            AND EXISTS (
                SELECT 1
                  FROM push_evaluation_runs run
                 WHERE run.id = OLD.run_id
                   AND run.project_id = OLD.project_id
                   AND run.source_state IN ('EXPIRED', 'DELETED')
                   AND (
                       (
                           run.started_at IS NULL
                           AND run.draft_expires_at
                               <= clock_timestamp()
                       )
                       OR (
                           run.started_at IS NOT NULL
                           AND run.source_expires_at
                               <= clock_timestamp()
                       )
                   )
            )
        THEN
            RETURN OLD;
        END IF;
        RAISE EXCEPTION
            'semantic clustering receipts require fenced retention purge'
            USING ERRCODE = '55000';
    END IF;

    -- The owner-only terminal trigger may publish the one canonical deadline.
    -- Every other receipt fact, including terminal status, stays immutable.
    IF current_user = pg_get_userbyid((
            SELECT relation.relowner
              FROM pg_class relation
             WHERE relation.oid = TG_RELID
        ))
        AND OLD.retention_deadline IS NULL
        AND NEW.retention_deadline IS NOT NULL
        AND (
            to_jsonb(NEW) - 'retention_deadline'
        ) IS NOT DISTINCT FROM (
            to_jsonb(OLD) - 'retention_deadline'
        )
        AND EXISTS (
            SELECT 1
              FROM push_evaluation_runs run
             WHERE run.id = OLD.run_id
               AND run.project_id = OLD.project_id
               AND run.status IN ('COMPLETED', 'FAILED', 'CANCELLED')
               AND run.source_expires_at = NEW.retention_deadline
        )
    THEN
        RETURN NEW;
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

CREATE OR REPLACE FUNCTION guard_push_semantic_source_derived_mutation()
RETURNS trigger
LANGUAGE plpgsql
AS $guard_push_semantic_source_derived$
BEGIN
    IF TG_OP = 'DELETE'
        AND current_user = pg_get_userbyid((
            SELECT relation.relowner
              FROM pg_class relation
             WHERE relation.oid = TG_RELID
        ))
        AND current_setting(
            'qa.push_semantic_retention_run_id',
            TRUE
        ) = OLD.run_id::text
        AND EXISTS (
            SELECT 1
              FROM push_evaluation_runs run
             WHERE run.id = OLD.run_id
               AND run.project_id = OLD.project_id
               AND run.source_state IN ('EXPIRED', 'DELETED')
               AND (
                   (
                       run.started_at IS NULL
                       AND run.draft_expires_at
                           <= clock_timestamp()
                   )
                   OR (
                       run.started_at IS NOT NULL
                       AND run.source_expires_at
                           <= clock_timestamp()
                   )
               )
        )
    THEN
        RETURN OLD;
    END IF;

    IF TG_OP = 'UPDATE'
        AND TG_RELID =
            'public.push_semantic_content_embeddings'::regclass
    THEN
        IF current_user = pg_get_userbyid((
                SELECT relation.relowner
                  FROM pg_class relation
                 WHERE relation.oid = TG_RELID
            ))
            AND OLD.retention_deadline IS NULL
            AND NEW.retention_deadline IS NOT NULL
            AND (
                to_jsonb(NEW) - 'retention_deadline'
            ) IS NOT DISTINCT FROM (
                to_jsonb(OLD) - 'retention_deadline'
            )
            AND EXISTS (
                SELECT 1
                  FROM push_evaluation_runs run
                 WHERE run.id = OLD.run_id
                   AND run.project_id = OLD.project_id
                   AND run.status IN (
                       'COMPLETED',
                       'FAILED',
                       'CANCELLED'
                   )
                   AND run.source_expires_at =
                       NEW.retention_deadline
            )
        THEN
            RETURN NEW;
        END IF;
    END IF;

    RAISE EXCEPTION
        'semantic source-derived data require fenced retention purge'
        USING ERRCODE = '55000';
END
$guard_push_semantic_source_derived$;

CREATE OR REPLACE FUNCTION finalize_push_semantic_clustering_retention()
RETURNS trigger
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, pg_temp
AS $finalize_push_semantic_clustering_retention$
BEGIN
    IF NEW.status NOT IN ('COMPLETED', 'FAILED', 'CANCELLED')
        OR NEW.source_expires_at IS NULL
    THEN
        RETURN NEW;
    END IF;

    IF EXISTS (
        SELECT 1
          FROM push_semantic_clustering_runs receipt
         WHERE receipt.project_id = NEW.project_id
           AND receipt.run_id = NEW.id
           AND receipt.retention_deadline IS NOT NULL
           AND receipt.retention_deadline
               IS DISTINCT FROM NEW.source_expires_at
    )
        OR EXISTS (
            SELECT 1
              FROM push_semantic_content_embeddings embedding
             WHERE embedding.project_id = NEW.project_id
               AND embedding.run_id = NEW.id
               AND embedding.retention_deadline IS NOT NULL
               AND embedding.retention_deadline
                   IS DISTINCT FROM NEW.source_expires_at
        )
    THEN
        RAISE EXCEPTION
            'semantic clustering retention deadline diverges from source'
            USING ERRCODE = '23514';
    END IF;

    UPDATE push_semantic_clustering_runs receipt
       SET retention_deadline = NEW.source_expires_at
     WHERE receipt.project_id = NEW.project_id
       AND receipt.run_id = NEW.id
       AND receipt.retention_deadline IS NULL;

    UPDATE push_semantic_content_embeddings embedding
       SET retention_deadline = NEW.source_expires_at
     WHERE embedding.project_id = NEW.project_id
       AND embedding.run_id = NEW.id
       AND embedding.retention_deadline IS NULL;

    IF EXISTS (
        SELECT 1
          FROM push_semantic_clustering_runs receipt
         WHERE receipt.project_id = NEW.project_id
           AND receipt.run_id = NEW.id
           AND receipt.retention_deadline
               IS DISTINCT FROM NEW.source_expires_at
    )
        OR EXISTS (
            SELECT 1
              FROM push_semantic_content_embeddings embedding
             WHERE embedding.project_id = NEW.project_id
               AND embedding.run_id = NEW.id
               AND embedding.retention_deadline
                   IS DISTINCT FROM NEW.source_expires_at
        )
    THEN
        RAISE EXCEPTION
            'semantic clustering retention finalization was incomplete'
            USING ERRCODE = '55000';
    END IF;

    RETURN NEW;
END
$finalize_push_semantic_clustering_retention$;

DROP TRIGGER IF EXISTS
    trg_push_semantic_clustering_retention_finalized
    ON push_evaluation_runs;
CREATE TRIGGER trg_push_semantic_clustering_retention_finalized
    AFTER UPDATE OF status, source_expires_at ON push_evaluation_runs
    FOR EACH ROW
    EXECUTE FUNCTION finalize_push_semantic_clustering_retention();

REVOKE ALL ON FUNCTION
    finalize_push_semantic_clustering_retention()
FROM PUBLIC;

DO $push_semantic_clustering_finalizer_acl$
DECLARE
    protected_role TEXT;
BEGIN
    FOREACH protected_role IN ARRAY ARRAY[
        'qa_runtime',
        'qa_audit_query',
        'qa_audit_retention',
        'qa_audit_retention_operator'
    ] LOOP
        IF EXISTS (
            SELECT 1
              FROM pg_roles
             WHERE rolname = protected_role
        ) THEN
            EXECUTE format(
                'REVOKE ALL ON FUNCTION '
                    || 'finalize_push_semantic_clustering_retention() '
                    || 'FROM %I',
                protected_role
            );
        END IF;
    END LOOP;
END
$push_semantic_clustering_finalizer_acl$;

COMMENT ON FUNCTION finalize_push_semantic_clustering_retention() IS
    'Owner-only trigger finalizer: provisional semantic deadlines become the exact terminal source deadline.';
