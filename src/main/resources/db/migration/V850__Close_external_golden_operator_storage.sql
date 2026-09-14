-- The native worker and project-scoped domain reads are the only execution path.
-- Preserve readable historical records until the separately verified normalization.
-- This is an access cutover, not a claim that historical payload migration is complete.
SET LOCAL lock_timeout = '2s';
SET LOCAL statement_timeout = '30s';

REVOKE ALL ON push_quality_golden_operator_artifact_versions,
    push_quality_golden_operator_artifact_heads FROM PUBLIC;
DO $acl$
DECLARE protected_role TEXT;
BEGIN
    FOREACH protected_role IN ARRAY ARRAY[
        'qa_runtime', 'qa_audit_query', 'qa_audit_retention', 'qa_audit_retention_operator'
    ] LOOP
        IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = protected_role) THEN
            EXECUTE format('REVOKE ALL ON public.push_quality_golden_operator_artifact_versions, public.push_quality_golden_operator_artifact_heads FROM %I', protected_role);
        END IF;
    END LOOP;
END;
$acl$;
