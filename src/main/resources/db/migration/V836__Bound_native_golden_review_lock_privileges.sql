-- Row locking must not require granting UPDATE on immutable packet facts.
SET LOCAL lock_timeout = '2s';
SET LOCAL statement_timeout = '30s';

ALTER FUNCTION guard_golden_review_binding_v833() SECURITY DEFINER;
ALTER FUNCTION guard_golden_review_binding_v833() SET search_path = pg_catalog,public,pg_temp;
REVOKE ALL ON FUNCTION guard_golden_review_binding_v833() FROM PUBLIC;

CREATE FUNCTION lock_native_golden_review_packet_v836(
    target_project UUID,target_program UUID,target_run UUID,target_worker TEXT,
    target_token UUID,target_generation BIGINT,target_packet UUID)
RETURNS TABLE(id UUID) LANGUAGE plpgsql SECURITY DEFINER
SET search_path = pg_catalog,public,pg_temp AS $$
BEGIN
    PERFORM 1 FROM public.push_quality_golden_pipeline_runs r
    WHERE r.id=target_run AND r.project_id=target_project AND r.program_id=target_program
        AND r.worker_id=target_worker AND r.fencing_token=target_token AND r.fence_generation=target_generation
        AND r.status='RUNNING' AND r.lease_until>clock_timestamp() FOR UPDATE;
    IF NOT FOUND THEN
        RAISE EXCEPTION 'GOLDEN_INFERENCE_OWNER_FENCED' USING ERRCODE='23514';
    END IF;
    RETURN QUERY SELECT p.id FROM public.push_quality_golden_review_packets p
        WHERE p.id=target_packet AND p.project_id=target_project AND p.program_id=target_program FOR UPDATE;
END;
$$;
REVOKE ALL ON FUNCTION lock_native_golden_review_packet_v836(UUID,UUID,UUID,TEXT,UUID,BIGINT,UUID) FROM PUBLIC;
DO $$ BEGIN
    IF EXISTS(SELECT 1 FROM pg_roles WHERE rolname='qa_runtime') THEN
        REVOKE ALL ON FUNCTION guard_golden_review_binding_v833() FROM qa_runtime;
        GRANT EXECUTE ON FUNCTION lock_native_golden_review_packet_v836(UUID,UUID,UUID,TEXT,UUID,BIGINT,UUID) TO qa_runtime;
        REVOKE UPDATE,DELETE,TRUNCATE ON push_quality_golden_review_packets FROM qa_runtime;
    END IF;
END $$;
COMMENT ON FUNCTION lock_native_golden_review_packet_v836(UUID,UUID,UUID,TEXT,UUID,BIGINT,UUID) IS
    'Lock only a packet belonging to the exact live run owner/fence. No data mutation, no public execution, no UPDATE grant on immutable facts.';
