-- Complete the legacy active-run backfill before workers are scheduled.
-- The run deadline is authoritative for the first terminal transition; its
-- clustering receipt and embeddings must already carry the same value so the
-- terminal trigger performs validation instead of a 100k-row write.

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
                           AND run.draft_expires_at <= clock_timestamp()
                       )
                       OR (
                           run.started_at IS NOT NULL
                           AND run.source_expires_at <= clock_timestamp()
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
               AND run.status IN ('VALIDATING', 'EVALUATING', 'AGGREGATING')
               AND run.deleted_at IS NULL
               AND run.retention_deadline = NEW.retention_deadline
        )
    THEN
        RETURN NEW;
    END IF;

    IF current_user = pg_get_userbyid((
            SELECT relation.relowner
              FROM pg_class relation
             WHERE relation.oid = TG_RELID
        ))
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
               AND (
                   OLD.retention_deadline IS NULL
                   OR (
                       run.deleted_at IS NOT NULL
                       AND NEW.retention_deadline < OLD.retention_deadline
                   )
               )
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
                       AND run.draft_expires_at <= clock_timestamp()
                   )
                   OR (
                       run.started_at IS NOT NULL
                       AND run.source_expires_at <= clock_timestamp()
                   )
               )
        )
    THEN
        RETURN OLD;
    END IF;

    IF TG_OP = 'UPDATE'
        AND TG_RELID =
            'public.push_semantic_content_embeddings'::regclass
        AND current_user = pg_get_userbyid((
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
               AND run.status IN ('VALIDATING', 'EVALUATING', 'AGGREGATING')
               AND run.deleted_at IS NULL
               AND run.retention_deadline = NEW.retention_deadline
        )
    THEN
        RETURN NEW;
    END IF;

    IF TG_OP = 'UPDATE'
        AND TG_RELID =
            'public.push_semantic_content_embeddings'::regclass
        AND current_user = pg_get_userbyid((
            SELECT relation.relowner
              FROM pg_class relation
             WHERE relation.oid = TG_RELID
        ))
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
               AND (
                   OLD.retention_deadline IS NULL
                   OR (
                       run.deleted_at IS NOT NULL
                       AND NEW.retention_deadline < OLD.retention_deadline
                   )
               )
        )
    THEN
        RETURN NEW;
    END IF;

    RAISE EXCEPTION
        'semantic source-derived data require fenced retention purge'
        USING ERRCODE = '55000';
END
$guard_push_semantic_source_derived$;

UPDATE push_evaluation_runs run
   SET retention_deadline = run.uploaded_at + interval '7 days',
       updated_at = clock_timestamp(),
       version = run.version + 1
 WHERE run.status IN ('VALIDATING', 'EVALUATING', 'AGGREGATING')
   AND run.deleted_at IS NULL
   AND run.retention_deadline IS NULL;

UPDATE push_semantic_clustering_runs receipt
   SET retention_deadline = run.retention_deadline
  FROM push_evaluation_runs run
 WHERE run.project_id = receipt.project_id
   AND run.id = receipt.run_id
   AND run.status IN ('VALIDATING', 'EVALUATING', 'AGGREGATING')
   AND run.deleted_at IS NULL
   AND run.retention_deadline IS NOT NULL
   AND receipt.retention_deadline IS NULL;

UPDATE push_semantic_content_embeddings embedding
   SET retention_deadline = run.retention_deadline
  FROM push_evaluation_runs run
 WHERE run.project_id = embedding.project_id
   AND run.id = embedding.run_id
   AND run.status IN ('VALIDATING', 'EVALUATING', 'AGGREGATING')
   AND run.deleted_at IS NULL
   AND run.retention_deadline IS NOT NULL
   AND embedding.retention_deadline IS NULL;
