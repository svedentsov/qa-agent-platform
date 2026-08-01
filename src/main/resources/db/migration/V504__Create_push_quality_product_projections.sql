-- Canonical, versioned Push Quality PRODUCT read policy.
--
-- Audit, retention and command adapters intentionally continue to address the
-- base tables. User-visible reads must use these projections so deletion and
-- source-retention boundaries cannot drift between endpoints.

CREATE VIEW push_quality_product_runs_v1
WITH (security_invoker = true)
AS
WITH db_time AS MATERIALIZED (
    SELECT statement_timestamp() AS observed_at
)
SELECT run.*,
       db_time.observed_at,
       CASE
           WHEN run.source_state <> 'AVAILABLE'
           THEN run.source_state
           WHEN run.source_artifact_uri IS NULL
             OR btrim(run.source_artifact_uri) = ''
           THEN 'EXPIRED'
           WHEN run.started_at IS NULL
            AND COALESCE(
                    run.draft_expires_at,
                    run.retention_deadline
                ) <= db_time.observed_at
           THEN 'EXPIRED'
           WHEN run.started_at IS NOT NULL
            AND run.status IN ('COMPLETED', 'FAILED', 'CANCELLED')
            AND (
                run.source_expires_at IS NULL
                OR run.source_expires_at <= db_time.observed_at
            )
           THEN 'EXPIRED'
           ELSE 'AVAILABLE'
       END::varchar(24) AS effective_source_state
  FROM push_evaluation_runs run
 CROSS JOIN db_time
 WHERE run.deleted_at IS NULL;

CREATE FUNCTION push_quality_product_row_snapshots_v1(
    p_project_id UUID,
    p_run_id UUID,
    p_review_cutoff TIMESTAMPTZ DEFAULT NULL
)
RETURNS TABLE (
    project_id UUID,
    run_id UUID,
    row_id UUID,
    origin_row_id UUID,
    initial_row_evaluation_id UUID,
    latest_row_evaluation_id UUID,
    row_number INTEGER,
    user_id_hmac TEXT,
    content_hash TEXT,
    system_verdict TEXT,
    effective_verdict TEXT,
    quality_score NUMERIC,
    max_severity TEXT,
    cluster_id UUID,
    requires_human_review BOOLEAN,
    semantic_state TEXT,
    review_state TEXT,
    source_state TEXT,
    content_visibility TEXT,
    row_version BIGINT,
    review_version BIGINT,
    display_metrics_json JSONB,
    row_updated_at TIMESTAMPTZ,
    row_evaluation_id UUID,
    revision_number INTEGER,
    evaluation_status TEXT,
    profile_version INTEGER,
    rule_version TEXT,
    model_capability_profile_version TEXT,
    model_fingerprint TEXT,
    calibration_profile_version TEXT,
    recommendation_policy_version TEXT,
    improvement_plan_json JSONB,
    run_status TEXT,
    effective_source_state TEXT,
    observed_at TIMESTAMPTZ
)
LANGUAGE sql
STABLE
SECURITY INVOKER
SET search_path = pg_catalog, public
AS $product_row_snapshots$
    SELECT row.project_id,
           row.run_id,
           row.id,
           row.origin_row_id,
           row.initial_row_evaluation_id,
           row.latest_row_evaluation_id,
           row.row_number,
           row.user_id_hmac::text,
           row.content_hash::text,
           row.system_verdict::text,
           COALESCE(
               latest_review.new_effective_verdict,
               evaluation.system_verdict
           )::text AS effective_verdict,
           row.quality_score,
           row.max_severity::text,
           row.cluster_id,
           row.requires_human_review,
           row.semantic_state::text,
           CASE latest_review.action
               WHEN 'APPROVE_ROW' THEN 'APPROVED'
               WHEN 'BLOCK_ROW' THEN 'OVERRIDDEN'
               WHEN 'ACCEPT_FINDING' THEN 'PENDING'
               WHEN 'DISMISS_FINDING' THEN 'PENDING'
               ELSE CASE
                   WHEN row.requires_human_review THEN 'PENDING'
                   ELSE 'UNREVIEWED'
               END
           END::text AS review_state,
           CASE
               WHEN run.effective_source_state <> 'AVAILABLE'
               THEN run.effective_source_state
               ELSE row.source_state
           END::text AS source_state,
           CASE
               WHEN run.effective_source_state = 'DELETED' THEN 'DELETED'
               WHEN run.effective_source_state <> 'AVAILABLE' THEN 'EXPIRED'
               ELSE row.content_visibility
           END::text AS content_visibility,
           row.row_version,
           COALESCE(latest_review.decision_version, 0),
           row.display_metrics_json,
           row.updated_at,
           evaluation.id,
           evaluation.revision_number,
           evaluation.status::text,
           evaluation.profile_version,
           evaluation.rule_version::text,
           evaluation.model_capability_profile_version::text,
           evaluation.model_fingerprint::text,
           evaluation.calibration_profile_version::text,
           evaluation.recommendation_policy_version::text,
           evaluation.improvement_plan_json,
           run.status::text,
           run.effective_source_state::text,
           run.observed_at
      FROM push_evaluation_rows row
      JOIN push_quality_product_runs_v1 run
        ON run.id = row.run_id
       AND run.project_id = row.project_id
      JOIN push_row_evaluations evaluation
        ON evaluation.id = row.initial_row_evaluation_id
       AND evaluation.project_id = row.project_id
       AND evaluation.source_run_id = row.run_id
       AND evaluation.source_row_id = row.id
       AND evaluation.contributes_to_batch_verdict
      LEFT JOIN LATERAL (
          SELECT decision.action,
                 decision.new_effective_verdict,
                 decision.decision_version
            FROM push_row_review_decisions decision
           WHERE decision.project_id = row.project_id
             AND decision.row_evaluation_id = evaluation.id
             AND (
                 p_review_cutoff IS NULL
                 OR decision.created_at <= p_review_cutoff
             )
           ORDER BY decision.created_at DESC,
                    decision.decision_version DESC
           LIMIT 1
      ) latest_review ON TRUE
     WHERE row.project_id = p_project_id
       AND row.run_id = p_run_id;
$product_row_snapshots$;

REVOKE ALL ON TABLE push_quality_product_runs_v1 FROM PUBLIC;
REVOKE ALL ON FUNCTION push_quality_product_row_snapshots_v1(
    UUID,
    UUID,
    TIMESTAMPTZ
) FROM PUBLIC;

DO $push_quality_product_projection_acl$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_runtime') THEN
        REVOKE ALL ON TABLE push_quality_product_runs_v1 FROM qa_runtime;
        GRANT SELECT ON TABLE push_quality_product_runs_v1 TO qa_runtime;
        GRANT EXECUTE ON FUNCTION push_quality_product_row_snapshots_v1(
            UUID,
            UUID,
            TIMESTAMPTZ
        ) TO qa_runtime;
    END IF;
END
$push_quality_product_projection_acl$;

COMMENT ON VIEW push_quality_product_runs_v1 IS
    'Versioned PRODUCT-only active-run and DB-clock source-availability policy.';
COMMENT ON FUNCTION push_quality_product_row_snapshots_v1(
    UUID,
    UUID,
    TIMESTAMPTZ
) IS
    'Versioned PRODUCT row snapshot at an optional review cutoff; excludes run tombstones.';
