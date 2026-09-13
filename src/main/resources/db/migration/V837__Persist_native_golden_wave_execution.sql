SET LOCAL lock_timeout = '2s';
SET LOCAL statement_timeout = '30s';

CREATE TABLE push_quality_golden_wave_executions (
    wave_id UUID PRIMARY KEY REFERENCES push_quality_golden_dataset_waves(id) ON DELETE RESTRICT,
    run_id UUID NOT NULL REFERENCES push_quality_golden_pipeline_runs(id) ON DELETE RESTRICT,
    project_id UUID NOT NULL REFERENCES test_case_projects(id) ON DELETE RESTRICT,
    program_id UUID NOT NULL REFERENCES push_quality_golden_programs(id) ON DELETE RESTRICT,
    golden_dataset_id UUID NOT NULL REFERENCES push_quality_golden_datasets(id) ON DELETE RESTRICT,
    initiated_by_user_id UUID NOT NULL REFERENCES iam_users(id) ON DELETE RESTRICT,
    packet_size INTEGER NOT NULL CHECK (packet_size BETWEEN 1 AND 100),
    maximum_attempts INTEGER NOT NULL CHECK (maximum_attempts BETWEEN 1 AND 5),
    state VARCHAR(16) NOT NULL DEFAULT 'ACTIVE' CHECK (state IN ('ACTIVE','ANNOTATED','FAILED')),
    failure_operation_id UUID REFERENCES push_quality_golden_inference_operations(id) ON DELETE RESTRICT,
    failure_code VARCHAR(120),
    created_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    completed_at TIMESTAMPTZ,
    CHECK ((state='ACTIVE' AND completed_at IS NULL AND failure_operation_id IS NULL AND failure_code IS NULL)
        OR (state='ANNOTATED' AND completed_at IS NOT NULL AND failure_operation_id IS NULL AND failure_code IS NULL)
        OR (state='FAILED' AND completed_at IS NOT NULL AND failure_operation_id IS NOT NULL
            AND failure_code IN ('GOLDEN_INFERENCE_UNKNOWN_IN_FLIGHT','GOLDEN_REVIEW_ATTEMPTS_EXHAUSTED')))
);

CREATE FUNCTION guard_native_golden_wave_execution_v837() RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN
    IF TG_OP='DELETE' OR (TG_OP='UPDATE' AND (
        OLD.state<>'ACTIVE' OR NEW.wave_id<>OLD.wave_id OR NEW.run_id<>OLD.run_id OR NEW.project_id<>OLD.project_id OR NEW.program_id<>OLD.program_id
        OR NEW.golden_dataset_id<>OLD.golden_dataset_id OR NEW.initiated_by_user_id<>OLD.initiated_by_user_id
        OR NEW.packet_size<>OLD.packet_size OR NEW.maximum_attempts<>OLD.maximum_attempts OR NEW.created_at<>OLD.created_at
        OR NEW.state='ACTIVE')) THEN
        RAISE EXCEPTION 'GOLDEN_WAVE_EXECUTION_IMMUTABLE' USING ERRCODE='23514';
    END IF;
    IF NOT EXISTS(SELECT 1 FROM push_quality_golden_dataset_waves w
        JOIN push_quality_golden_datasets d ON d.id=w.golden_dataset_id AND d.project_id=w.project_id
        JOIN push_quality_golden_pipeline_runs r ON r.id=NEW.run_id AND r.project_id=d.project_id AND r.program_id=d.program_id
        WHERE w.id=NEW.wave_id AND w.project_id=NEW.project_id AND d.program_id=NEW.program_id
            AND d.id=NEW.golden_dataset_id AND d.authority_model='AI_OPERATED'
            AND public.push_quality_golden_curator_allowed_v761(NEW.initiated_by_user_id,NEW.project_id)) THEN
        RAISE EXCEPTION 'GOLDEN_WAVE_EXECUTION_SCOPE_INVALID' USING ERRCODE='23514';
    END IF;
    IF NEW.state='ANNOTATED' AND NOT EXISTS(
        SELECT 1 FROM push_quality_golden_dataset_waves w WHERE w.id=NEW.wave_id AND w.selected_size>0
            AND w.selected_size=(SELECT count(*) FROM push_quality_golden_dataset_annotation_units u
                WHERE u.wave_id=w.id AND u.assignment_state='ADJUDICATED')
            AND w.selected_size=(SELECT count(*) FROM push_quality_golden_dataset_votes v
                WHERE v.wave_id=w.id AND v.reviewer_role='REVIEWER_A' AND v.vote_revision=1)
            AND w.selected_size=(SELECT count(*) FROM push_quality_golden_dataset_votes v
                WHERE v.wave_id=w.id AND v.reviewer_role='REVIEWER_B' AND v.vote_revision=1)
            AND NOT EXISTS(SELECT 1 FROM push_quality_golden_review_packets p WHERE p.wave_id=w.id
                AND p.member_count<>(SELECT count(*) FROM push_quality_golden_review_packet_applications a WHERE a.packet_id=p.id))
    ) THEN
        RAISE EXCEPTION 'GOLDEN_WAVE_ANNOTATION_INCOMPLETE' USING ERRCODE='23514';
    END IF;
    IF NEW.state='FAILED' AND NOT EXISTS(
        SELECT 1 FROM push_quality_golden_review_packets p
        JOIN push_quality_golden_review_packet_attempts a ON a.packet_id=p.id
        JOIN push_quality_golden_inference_operations o ON o.id=a.operation_id
        WHERE p.wave_id=NEW.wave_id AND o.id=NEW.failure_operation_id
            AND a.attempt=(SELECT max(x.attempt) FROM push_quality_golden_review_packet_attempts x WHERE x.packet_id=p.id)
            AND ((o.state='UNKNOWN' AND NEW.failure_code='GOLDEN_INFERENCE_UNKNOWN_IN_FLIGHT')
                OR (o.state='REJECTED' AND a.attempt>=NEW.maximum_attempts AND NEW.failure_code='GOLDEN_REVIEW_ATTEMPTS_EXHAUSTED'))
    ) THEN
        RAISE EXCEPTION 'GOLDEN_WAVE_FAILURE_EVIDENCE_INVALID' USING ERRCODE='23514';
    END IF;
    RETURN NEW;
END;
$$;
CREATE TRIGGER trg_native_golden_wave_execution_v837 BEFORE INSERT OR UPDATE OR DELETE
ON push_quality_golden_wave_executions FOR EACH ROW EXECUTE FUNCTION guard_native_golden_wave_execution_v837();

CREATE FUNCTION require_native_golden_wave_policy_v837() RETURNS TRIGGER LANGUAGE plpgsql AS $$
DECLARE execution push_quality_golden_wave_executions%ROWTYPE;
BEGIN
    IF TG_TABLE_NAME='push_quality_golden_review_packets' THEN
        SELECT * INTO execution FROM push_quality_golden_wave_executions WHERE wave_id=NEW.wave_id FOR SHARE;
        IF NOT FOUND OR execution.state<>'ACTIVE' OR execution.project_id<>NEW.project_id OR execution.program_id<>NEW.program_id
            OR execution.golden_dataset_id<>NEW.golden_dataset_id OR execution.initiated_by_user_id<>NEW.initiated_by_user_id
            OR NEW.member_count>execution.packet_size THEN
            RAISE EXCEPTION 'GOLDEN_WAVE_POLICY_MISMATCH' USING ERRCODE='23514';
        END IF;
    ELSE
        SELECT e.* INTO execution FROM push_quality_golden_wave_executions e
            JOIN push_quality_golden_review_packets p ON p.wave_id=e.wave_id WHERE p.id=NEW.packet_id FOR SHARE OF e;
        IF NOT FOUND OR execution.state<>'ACTIVE' OR NEW.attempt>execution.maximum_attempts
            OR NOT EXISTS(SELECT 1 FROM push_quality_golden_inference_operations o
                WHERE o.id=NEW.operation_id AND o.original_run_id=execution.run_id) THEN
            RAISE EXCEPTION 'GOLDEN_WAVE_ATTEMPT_NOT_ADMISSIBLE' USING ERRCODE='23514';
        END IF;
    END IF;
    RETURN NEW;
END;
$$;
CREATE TRIGGER trg_native_golden_packet_policy_v837 BEFORE INSERT ON push_quality_golden_review_packets
FOR EACH ROW EXECUTE FUNCTION require_native_golden_wave_policy_v837();
CREATE TRIGGER trg_native_golden_attempt_policy_v837 BEFORE INSERT ON push_quality_golden_review_packet_attempts
FOR EACH ROW EXECUTE FUNCTION require_native_golden_wave_policy_v837();

REVOKE ALL ON push_quality_golden_wave_executions FROM PUBLIC;
REVOKE ALL ON FUNCTION guard_native_golden_wave_execution_v837() FROM PUBLIC;
REVOKE ALL ON FUNCTION require_native_golden_wave_policy_v837() FROM PUBLIC;
DO $$ DECLARE role_name TEXT; BEGIN
    FOR role_name IN SELECT rolname FROM pg_roles WHERE rolname IN ('qa_runtime','qa_readonly','qa_read_only') LOOP
        EXECUTE format('REVOKE ALL ON public.push_quality_golden_wave_executions FROM %I',role_name);
    END LOOP;
    IF EXISTS(SELECT 1 FROM pg_roles WHERE rolname='qa_runtime') THEN
        GRANT SELECT,INSERT,UPDATE ON push_quality_golden_wave_executions TO qa_runtime;
    END IF;
END $$;
COMMENT ON TABLE push_quality_golden_wave_executions IS
    'Native annotation coordinator policy and terminal evidence. ANNOTATED is not readiness, control approval, or publication. No script checkpoint.';
