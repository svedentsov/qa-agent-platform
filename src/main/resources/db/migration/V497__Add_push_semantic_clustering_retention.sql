-- Source-derived semantic clustering data follows the absolute source
-- deadline from push-retention-v1.  Purge is owned by the already fenced
-- source-retention workflow; callers cannot delete vectors or memberships
-- directly and the safe aggregate cluster facts remain available.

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

    RAISE EXCEPTION
        'semantic source-derived data require fenced retention purge'
        USING ERRCODE = '55000';
END
$guard_push_semantic_source_derived$;

DROP TRIGGER trg_push_semantic_cluster_memberships_append_only
    ON push_semantic_cluster_memberships;
CREATE TRIGGER trg_push_semantic_cluster_memberships_append_only
    BEFORE UPDATE OR DELETE ON push_semantic_cluster_memberships
    FOR EACH ROW
    EXECUTE FUNCTION guard_push_semantic_source_derived_mutation();

DROP TRIGGER trg_push_semantic_content_embeddings_no_update
    ON push_semantic_content_embeddings;
CREATE TRIGGER trg_push_semantic_content_embeddings_no_update
    BEFORE UPDATE OR DELETE ON push_semantic_content_embeddings
    FOR EACH ROW
    EXECUTE FUNCTION guard_push_semantic_source_derived_mutation();

CREATE OR REPLACE FUNCTION purge_push_semantic_clustering_source_data(
    target_work_id UUID,
    target_project_id UUID,
    target_run_id UUID,
    target_lease_owner VARCHAR,
    target_lease_token UUID
)
RETURNS TABLE (
    cleared_row_projections BIGINT,
    purged_memberships BIGINT,
    purged_embeddings BIGINT,
    purged_receipts BIGINT
)
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, pg_temp
AS $purge_push_semantic_clustering_source_data$
DECLARE
    authoritative_deadline TIMESTAMPTZ;
    previous_delete_context TEXT;
BEGIN
    SELECT CASE work.work_type
               WHEN 'DRAFT_SOURCE' THEN run.draft_expires_at
               WHEN 'TERMINAL_SOURCE' THEN run.source_expires_at
           END
      INTO authoritative_deadline
      FROM push_retention_work work
      JOIN push_evaluation_runs run
        ON run.id = work.run_id
       AND run.project_id = work.project_id
     WHERE work.id = target_work_id
       AND work.project_id = target_project_id
       AND work.resource_id = target_run_id
       AND work.run_id = target_run_id
       AND work.work_type IN ('DRAFT_SOURCE', 'TERMINAL_SOURCE')
       AND work.status = 'CLAIMED'
       AND work.phase IN ('DISCOVERED', 'SOURCE_EXPIRED')
       AND work.lease_owner = target_lease_owner
       AND work.lease_token = target_lease_token
       AND work.lease_expires_at > clock_timestamp()
       AND run.source_state IN ('EXPIRED', 'DELETED')
       AND (
           (
               work.work_type = 'DRAFT_SOURCE'
               AND run.started_at IS NULL
               AND run.draft_expires_at <= clock_timestamp()
           )
           OR (
               work.work_type = 'TERMINAL_SOURCE'
               AND run.started_at IS NOT NULL
               AND run.source_expires_at <= clock_timestamp()
           )
       )
     FOR UPDATE OF work, run;

    IF NOT FOUND OR authoritative_deadline IS NULL THEN
        RAISE EXCEPTION
            'semantic clustering retention fence or deadline is invalid'
            USING ERRCODE = '55000';
    END IF;

    IF EXISTS (
        SELECT 1
          FROM push_semantic_clustering_runs receipt
         WHERE receipt.run_id = target_run_id
           AND (
               receipt.project_id IS DISTINCT FROM target_project_id
               OR receipt.retention_deadline
                   IS DISTINCT FROM authoritative_deadline
           )
    )
        OR EXISTS (
            SELECT 1
              FROM push_semantic_content_embeddings embedding
             WHERE embedding.run_id = target_run_id
               AND (
                   embedding.project_id IS DISTINCT FROM target_project_id
                   OR embedding.retention_deadline
                       IS DISTINCT FROM authoritative_deadline
               )
        )
        OR EXISTS (
            SELECT 1
              FROM push_semantic_cluster_memberships membership
             WHERE membership.run_id = target_run_id
               AND membership.project_id
                   IS DISTINCT FROM target_project_id
        )
    THEN
        RAISE EXCEPTION
            'semantic clustering retention scope or deadline diverges'
            USING ERRCODE = '55000';
    END IF;

    previous_delete_context := current_setting(
        'qa.push_semantic_retention_run_id',
        TRUE
    );
    PERFORM set_config(
        'qa.push_semantic_retention_run_id',
        target_run_id::text,
        TRUE
    );

    UPDATE push_evaluation_rows evaluation_row
       SET cluster_id = NULL,
           row_version = evaluation_row.row_version + 1,
           updated_at = GREATEST(
               evaluation_row.updated_at,
               clock_timestamp()
           )
     WHERE evaluation_row.project_id = target_project_id
       AND evaluation_row.run_id = target_run_id
       AND evaluation_row.cluster_id IS NOT NULL;
    GET DIAGNOSTICS cleared_row_projections = ROW_COUNT;

    DELETE FROM push_semantic_cluster_memberships membership
     WHERE membership.project_id = target_project_id
       AND membership.run_id = target_run_id;
    GET DIAGNOSTICS purged_memberships = ROW_COUNT;

    DELETE FROM push_semantic_content_embeddings embedding
     WHERE embedding.project_id = target_project_id
       AND embedding.run_id = target_run_id;
    GET DIAGNOSTICS purged_embeddings = ROW_COUNT;

    DELETE FROM push_semantic_clustering_runs receipt
     WHERE receipt.project_id = target_project_id
       AND receipt.run_id = target_run_id;
    GET DIAGNOSTICS purged_receipts = ROW_COUNT;

    IF EXISTS (
        SELECT 1
          FROM push_semantic_clustering_runs receipt
         WHERE receipt.run_id = target_run_id
    )
        OR EXISTS (
            SELECT 1
              FROM push_semantic_content_embeddings embedding
             WHERE embedding.run_id = target_run_id
        )
        OR EXISTS (
            SELECT 1
              FROM push_semantic_cluster_memberships membership
             WHERE membership.run_id = target_run_id
        )
    THEN
        RAISE EXCEPTION
            'semantic clustering source-derived purge was incomplete'
            USING ERRCODE = '55000';
    END IF;

    PERFORM set_config(
        'qa.push_semantic_retention_run_id',
        COALESCE(previous_delete_context, ''),
        TRUE
    );
    RETURN NEXT;
END
$purge_push_semantic_clustering_source_data$;

REVOKE ALL ON FUNCTION
    guard_push_semantic_clustering_run_mutation()
FROM PUBLIC;
REVOKE ALL ON FUNCTION
    guard_push_semantic_source_derived_mutation()
FROM PUBLIC;
REVOKE ALL ON FUNCTION
    purge_push_semantic_clustering_source_data(
        UUID,
        UUID,
        UUID,
        VARCHAR,
        UUID
    )
FROM PUBLIC;

DO $push_semantic_retention_acl$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_runtime') THEN
        REVOKE DELETE ON TABLE
            push_semantic_content_embeddings
        FROM qa_runtime;
        GRANT EXECUTE ON FUNCTION
            purge_push_semantic_clustering_source_data(
                UUID,
                UUID,
                UUID,
                VARCHAR,
                UUID
            )
        TO qa_runtime;
    END IF;
END
$push_semantic_retention_acl$;

COMMENT ON FUNCTION purge_push_semantic_clustering_source_data(
    UUID,
    UUID,
    UUID,
    VARCHAR,
    UUID
) IS
    'Fenced source-retention purge; returns bounded counts and never vector or content material.';
