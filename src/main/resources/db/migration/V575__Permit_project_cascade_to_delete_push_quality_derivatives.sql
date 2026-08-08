-- The project DELETE endpoint uses the restricted runtime database role.
-- The V574 trigger must therefore delete its owned projections with the
-- migration owner's privileges while retaining a fixed search path.
CREATE OR REPLACE FUNCTION delete_project_owned_push_quality_derivatives()
RETURNS TRIGGER
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public
AS $$
BEGIN
    DELETE FROM public.agent_alerts
     WHERE project_id = OLD.id;

    DELETE FROM public.agentops_scorecards
     WHERE project_id = OLD.id;

    DELETE FROM public.push_semantic_artifact_manifests
     WHERE project_id = OLD.id;

    RETURN OLD;
END;
$$;

REVOKE ALL ON FUNCTION delete_project_owned_push_quality_derivatives()
    FROM PUBLIC;

COMMENT ON FUNCTION delete_project_owned_push_quality_derivatives() IS
    'Privileged trigger-only cleanup for Push Quality and AgentOps projections owned by a deleted TMS project.';
