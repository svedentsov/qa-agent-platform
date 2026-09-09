-- Explicit ACLs must not depend on the installation's default privileges.
-- These metadata tables are accessed by invoker repositories. Immutable rows
-- require INSERT/SELECT only; candidate status transitions also require UPDATE.
REVOKE ALL ON TABLE
    public.push_semantic_cache_call_lineage,
    public.push_quality_golden_execution_candidate_intakes,
    public.push_quality_golden_execution_candidates,
    public.push_quality_golden_regression_revisions
FROM PUBLIC, qa_runtime;

GRANT SELECT, INSERT ON TABLE
    public.push_semantic_cache_call_lineage,
    public.push_quality_golden_execution_candidate_intakes,
    public.push_quality_golden_execution_candidates,
    public.push_quality_golden_regression_revisions
TO qa_runtime;

-- FOR UPDATE and the guarded status/revision transition in finalization.
GRANT UPDATE ON TABLE public.push_quality_golden_execution_candidates TO qa_runtime;
