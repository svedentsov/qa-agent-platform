-- Some Push Quality projections are intentionally stored outside the push_*
-- table family. They must still disappear with their owning TMS project.
-- Canonical audit remains governed by its separate retention policy and is
-- therefore not changed by this migration.

-- Repair rows left behind by project deletions that happened before this
-- migration. Limit AgentOps cleanup to scorecards derived from a Push Quality
-- run so independent AgentOps project namespaces remain untouched.
DELETE FROM agent_alerts alert
USING agentops_scorecards scorecard
WHERE alert.scorecard_id = scorecard.id
  AND scorecard.run_id IS NOT NULL
  AND NOT EXISTS (
        SELECT 1
          FROM push_evaluation_runs run
         WHERE run.id = scorecard.run_id
           AND run.project_id = scorecard.project_id
  );

DELETE FROM agentops_scorecards scorecard
WHERE scorecard.run_id IS NOT NULL
  AND NOT EXISTS (
        SELECT 1
          FROM push_evaluation_runs run
         WHERE run.id = scorecard.run_id
           AND run.project_id = scorecard.project_id
  );

-- V573 keeps the semantic manifest append-only guard for direct user-issued
-- deletes. Migration-owned orphan repair is an explicit maintenance action.
ALTER TABLE push_semantic_artifact_manifests
    DISABLE TRIGGER trg_push_direct_delete_guard;

DELETE FROM push_semantic_artifact_manifests manifest
WHERE NOT EXISTS (
        SELECT 1
          FROM test_case_projects project
         WHERE project.id = manifest.project_id
);

ALTER TABLE push_semantic_artifact_manifests
    ENABLE TRIGGER trg_push_direct_delete_guard;

CREATE OR REPLACE FUNCTION delete_project_owned_push_quality_derivatives()
RETURNS TRIGGER
LANGUAGE plpgsql
SET search_path = pg_catalog, public
AS $$
BEGIN
    -- Alerts use ON DELETE SET NULL for scorecards, so remove the project-owned
    -- alerts first. Deleting the scorecard then cascades metric and lineage rows.
    DELETE FROM public.agent_alerts
     WHERE project_id = OLD.id;

    DELETE FROM public.agentops_scorecards
     WHERE project_id = OLD.id;

    -- The V573 direct-delete guard is skipped for this nested project cascade
    -- because pg_trigger_depth() is greater than zero.
    DELETE FROM public.push_semantic_artifact_manifests
     WHERE project_id = OLD.id;

    RETURN OLD;
END;
$$;

DROP TRIGGER IF EXISTS trg_delete_project_owned_push_quality_derivatives
    ON test_case_projects;

CREATE TRIGGER trg_delete_project_owned_push_quality_derivatives
BEFORE DELETE ON test_case_projects
FOR EACH ROW
EXECUTE FUNCTION delete_project_owned_push_quality_derivatives();

COMMENT ON FUNCTION delete_project_owned_push_quality_derivatives() IS
    'Deletes Push Quality semantic manifests and AgentOps projections owned by a TMS project before the project aggregate is removed.';
