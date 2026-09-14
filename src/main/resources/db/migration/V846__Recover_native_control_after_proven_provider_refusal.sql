SET LOCAL lock_timeout='2s';
SET LOCAL statement_timeout='30s';

-- Every attempt is immutable history. A successor reuses the same ordinary dataset
-- and accepted item identities; it never revives a FAILED attempt or inference.
ALTER TABLE push_quality_golden_native_controls
    DROP CONSTRAINT push_quality_golden_native_controls_candidate_id_key,
    DROP CONSTRAINT push_quality_golden_native_controls_dataset_id_key,
    ADD COLUMN previous_control_id UUID UNIQUE REFERENCES push_quality_golden_native_controls(id) ON DELETE RESTRICT,
    ADD COLUMN recovery_operation_id UUID UNIQUE REFERENCES push_quality_golden_inference_operations(id) ON DELETE RESTRICT,
    ADD COLUMN recovery_response_hash CHAR(64),
    ADD COLUMN recovery_reason TEXT,
    ADD COLUMN attempt_number INTEGER NOT NULL DEFAULT 1 CHECK(attempt_number BETWEEN 1 AND 5),
    ADD CONSTRAINT native_control_recovery_shape_v846 CHECK(
        (previous_control_id IS NULL AND recovery_operation_id IS NULL AND recovery_response_hash IS NULL
            AND recovery_reason IS NULL AND attempt_number=1)
        OR (previous_control_id IS NOT NULL AND recovery_operation_id IS NOT NULL AND recovery_response_hash IS NOT NULL
            AND recovery_response_hash ~ '^[0-9a-f]{64}$' AND recovery_reason IS NOT NULL AND recovery_reason='PROVIDER_SCHEMA_REJECTED' AND attempt_number>1));
CREATE UNIQUE INDEX uq_native_control_candidate_active_v846 ON push_quality_golden_native_controls(candidate_id) WHERE state<>'FAILED';
CREATE UNIQUE INDEX uq_native_control_dataset_active_v846 ON push_quality_golden_native_controls(dataset_id) WHERE state<>'FAILED';
ALTER TABLE push_quality_golden_native_control_members
    DROP CONSTRAINT push_quality_golden_native_control_members_item_id_key,
    ADD COLUMN response_attempts INTEGER NOT NULL DEFAULT 0 CHECK(response_attempts BETWEEN 0 AND 5),
    ADD CONSTRAINT native_control_member_item_v846 UNIQUE(control_id,item_id);

-- A transport timeout, arbitrary HTTP 500, invalid JSON or negative quality
-- result is not proof that inference never ran. Only this precise pre-generation
-- provider refusal and the offending request schema allow automatic recovery.
CREATE FUNCTION native_control_recovery_proven_v846(previous_id UUID) RETURNS BOOLEAN LANGUAGE plpgsql STABLE AS $$
DECLARE request_body BYTEA; response_body BYTEA;
BEGIN
    SELECT q.body,s.body INTO request_body,response_body
    FROM push_quality_golden_native_controls c
    JOIN push_quality_golden_native_admissions a ON a.run_id=c.run_id
    JOIN push_quality_golden_pipeline_runs r ON r.id=c.run_id AND r.project_id=a.project_id AND r.program_id=a.program_id
    JOIN push_quality_golden_native_control_packets p ON p.control_id=c.id AND NOT p.applied AND p.attempt<a.maximum_attempts
    JOIN push_quality_golden_inference_operations o ON o.id=p.operation_id AND o.original_run_id=c.run_id
        AND o.golden_dataset_id=c.golden_dataset_id AND o.project_id=a.project_id AND o.program_id=a.program_id
        AND o.stage='CONTROL' AND o.role='QA_LEAD' AND o.provider='LOCAL_AI' AND o.state='UNKNOWN'
    JOIN push_quality_golden_inference_requests q ON q.operation_id=o.id AND q.body_sha256=encode(digest(q.body,'sha256'),'hex')
    JOIN push_quality_golden_inference_responses s ON s.operation_id=o.id AND s.outcome='UNKNOWN' AND s.http_status=500
        AND s.dispatch_token=o.dispatch_token AND s.body IS NOT NULL AND s.body_sha256=encode(digest(s.body,'sha256'),'hex')
    WHERE c.id=previous_id AND c.state='FAILED' AND c.failure_code='GOLDEN_INFERENCE_UNKNOWN_IN_FLIGHT'
        AND c.revision_id IS NULL AND c.test_run_id IS NULL AND c.attempt_number<a.maximum_attempts
        AND r.status IN ('FAILED','COMPLETED_WITH_REJECTIONS','CANCELLED') AND r.completed_at IS NOT NULL
        AND NOT EXISTS(SELECT 1 FROM push_quality_golden_native_control_members m WHERE m.control_id=c.id
            AND p.ordinals @> to_jsonb(m.ordinal) AND m.response_attempts+p.attempt>=a.maximum_attempts);
    IF request_body IS NULL OR response_body IS NULL THEN RETURN FALSE; END IF;
    RETURN convert_from(response_body,'UTF8')::JSONB=jsonb_build_object('error','failed to load model vocabulary required for format')
        AND jsonb_path_exists(convert_from(request_body,'UTF8')::JSONB->'format','$.**.maxLength ? (@ > 2000)');
EXCEPTION WHEN data_exception THEN RETURN FALSE;
END $$;

CREATE FUNCTION guard_native_control_recovery_v846() RETURNS TRIGGER LANGUAGE plpgsql AS $$
DECLARE previous push_quality_golden_native_controls%ROWTYPE;
BEGIN
    IF TG_OP='UPDATE' THEN
        IF (NEW.previous_control_id,NEW.recovery_operation_id,NEW.recovery_response_hash,NEW.recovery_reason,NEW.attempt_number)
            IS DISTINCT FROM (OLD.previous_control_id,OLD.recovery_operation_id,OLD.recovery_response_hash,OLD.recovery_reason,OLD.attempt_number) THEN
            RAISE EXCEPTION 'GOLDEN_NATIVE_CONTROL_RECOVERY_IMMUTABLE' USING ERRCODE='23514';
        END IF;
        RETURN NEW;
    END IF;
    IF NEW.previous_control_id IS NULL THEN
        IF EXISTS(SELECT 1 FROM push_quality_golden_native_controls WHERE candidate_id=NEW.candidate_id OR dataset_id=NEW.dataset_id) THEN
            RAISE EXCEPTION 'GOLDEN_NATIVE_CONTROL_RECOVERY_REQUIRED' USING ERRCODE='23514';
        END IF;
        RETURN NEW;
    END IF;
    SELECT * INTO previous FROM push_quality_golden_native_controls WHERE id=NEW.previous_control_id FOR UPDATE;
    IF previous.id IS NULL OR NEW.run_id=previous.run_id
        OR (NEW.candidate_id,NEW.dataset_id,NEW.golden_dataset_id,NEW.required_count,NEW.attempt_number)
            IS DISTINCT FROM (previous.candidate_id,previous.dataset_id,previous.golden_dataset_id,previous.required_count,previous.attempt_number+1)
        OR NEW.state<>'GENERATING' OR NEW.revision_id IS NOT NULL OR NEW.test_run_id IS NOT NULL
        OR NOT native_control_recovery_proven_v846(previous.id)
        OR NOT EXISTS(SELECT 1 FROM push_quality_golden_native_control_packets p JOIN push_quality_golden_inference_responses s ON s.operation_id=p.operation_id
            WHERE p.control_id=previous.id AND NOT p.applied AND p.operation_id=NEW.recovery_operation_id AND s.body_sha256=NEW.recovery_response_hash)
        OR EXISTS(SELECT 1 FROM push_quality_golden_native_controls c WHERE c.previous_control_id=previous.id) THEN
        RAISE EXCEPTION 'GOLDEN_NATIVE_CONTROL_RECOVERY_NOT_PROVEN' USING ERRCODE='23514';
    END IF;
    IF NOT EXISTS(SELECT 1 FROM push_quality_golden_native_admissions a
        JOIN push_quality_golden_native_admissions b ON b.run_id=previous.run_id AND b.project_id=a.project_id AND b.program_id=a.program_id
        JOIN push_quality_golden_native_targets t ON t.run_id=a.run_id AND t.golden_dataset_id=NEW.golden_dataset_id
        JOIN push_quality_golden_native_targets u ON u.run_id=b.run_id AND u.golden_dataset_id=t.golden_dataset_id
        WHERE a.run_id=NEW.run_id AND (a.context_tokens,a.maximum_output_tokens,a.timeout_seconds,a.packet_size,a.maximum_attempts)
            =(b.context_tokens,b.maximum_output_tokens,b.timeout_seconds,b.packet_size,b.maximum_attempts)
            AND (t.source_manifest_hash,t.authority_manifest_hash,t.source_count)=(u.source_manifest_hash,u.authority_manifest_hash,u.source_count)
            AND 5=(SELECT count(*) FROM push_quality_golden_inference_settings s
                JOIN push_quality_golden_inference_settings old_s ON old_s.run_id=b.run_id AND old_s.golden_dataset_id=s.golden_dataset_id
                    AND old_s.role=s.role AND old_s.principal_grant_id=s.principal_grant_id AND old_s.settings_hash=s.settings_hash
                JOIN push_quality_golden_native_setting_origins origin ON origin.run_id=s.run_id AND origin.golden_dataset_id=s.golden_dataset_id AND origin.role=s.role
                JOIN push_quality_golden_native_setting_origins old_origin ON old_origin.run_id=old_s.run_id
                    AND old_origin.golden_dataset_id=s.golden_dataset_id AND old_origin.role=s.role
                    AND (old_origin.settings_source,old_origin.project_revision,old_origin.evaluator_revision)
                        =(origin.settings_source,origin.project_revision,origin.evaluator_revision)
                WHERE s.run_id=a.run_id AND s.golden_dataset_id=t.golden_dataset_id)) THEN
        RAISE EXCEPTION 'GOLDEN_NATIVE_CONTROL_RECOVERY_IDENTITY_DRIFT' USING ERRCODE='23514';
    END IF;
    RETURN NEW;
END $$;
CREATE TRIGGER trg_native_control_recovery_v846 BEFORE INSERT OR UPDATE ON push_quality_golden_native_controls
FOR EACH ROW EXECUTE FUNCTION guard_native_control_recovery_v846();

CREATE FUNCTION guard_native_control_member_recovery_v846() RETURNS TRIGGER LANGUAGE plpgsql AS $$
DECLARE parent push_quality_golden_native_controls%ROWTYPE;
BEGIN
    SELECT * INTO parent FROM push_quality_golden_native_controls WHERE id=NEW.control_id;
    IF parent.state<>'GENERATING' THEN
        RAISE EXCEPTION 'GOLDEN_NATIVE_CONTROL_MEMBER_IMMUTABLE' USING ERRCODE='23514';
    END IF;
    IF TG_OP='UPDATE' THEN
        IF NEW.response_attempts<>0 THEN RAISE EXCEPTION 'GOLDEN_NATIVE_CONTROL_RESPONSE_BUDGET_INVALID' USING ERRCODE='23514'; END IF;
        RETURN NEW;
    END IF;
    IF parent.previous_control_id IS NULL THEN
        IF NEW.item_id IS NOT NULL OR NEW.attempts<>0 OR NEW.response_attempts<>0 THEN
            RAISE EXCEPTION 'GOLDEN_NATIVE_CONTROL_MEMBER_RECOVERY_REQUIRED' USING ERRCODE='23514';
        END IF;
    ELSIF NOT EXISTS(SELECT 1 FROM push_quality_golden_native_control_members m
        JOIN push_quality_golden_native_control_packets p ON p.control_id=m.control_id AND NOT p.applied
        WHERE m.control_id=parent.previous_control_id AND m.ordinal=NEW.ordinal
            AND (m.expected_label,m.attempts,m.item_id,m.input_hash,m.rationale,m.failure_code,
                CASE WHEN p.ordinals @> to_jsonb(m.ordinal) THEN p.attempt+m.response_attempts ELSE m.response_attempts END)
                IS NOT DISTINCT FROM (NEW.expected_label,NEW.attempts,NEW.item_id,NEW.input_hash,NEW.rationale,NEW.failure_code,NEW.response_attempts)) THEN
        RAISE EXCEPTION 'GOLDEN_NATIVE_CONTROL_MEMBER_RECOVERY_DRIFT' USING ERRCODE='23514';
    END IF;
    RETURN NEW;
END $$;
CREATE TRIGGER trg_native_control_member_recovery_v846 BEFORE INSERT OR UPDATE ON push_quality_golden_native_control_members
FOR EACH ROW EXECUTE FUNCTION guard_native_control_member_recovery_v846();

-- New packets cannot reset response attempts carried from the failed packet.
CREATE FUNCTION guard_native_control_response_budget_v846() RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN
    IF NOT NEW.applied AND EXISTS(SELECT 1 FROM push_quality_golden_native_control_members m
        JOIN push_quality_golden_native_controls c ON c.id=m.control_id
        JOIN push_quality_golden_native_admissions a ON a.run_id=c.run_id
        WHERE m.control_id=NEW.control_id AND NEW.ordinals @> to_jsonb(m.ordinal)
            AND (m.item_id IS NOT NULL OR m.response_attempts+NEW.attempt>a.maximum_attempts)) THEN
        RAISE EXCEPTION 'GOLDEN_NATIVE_CONTROL_RESPONSE_BUDGET_INVALID' USING ERRCODE='23514';
    END IF;
    RETURN NEW;
END $$;
CREATE TRIGGER trg_native_control_response_budget_v846 BEFORE INSERT OR UPDATE ON push_quality_golden_native_control_packets
FOR EACH ROW EXECUTE FUNCTION guard_native_control_response_budget_v846();

CREATE TABLE push_quality_golden_native_control_recovery_blocks (
    run_id UUID NOT NULL,
    golden_dataset_id UUID NOT NULL,
    previous_control_id UUID NOT NULL REFERENCES push_quality_golden_native_controls(id) ON DELETE RESTRICT,
    reason TEXT NOT NULL DEFAULT 'RECOVERY_NOT_PROVEN' CHECK(reason='RECOVERY_NOT_PROVEN'),
    recorded_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    PRIMARY KEY(run_id,golden_dataset_id),
    FOREIGN KEY(run_id,golden_dataset_id) REFERENCES push_quality_golden_native_targets(run_id,golden_dataset_id) ON DELETE RESTRICT
);
CREATE FUNCTION guard_native_control_recovery_block_v846() RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN
    IF TG_OP<>'INSERT' THEN RAISE EXCEPTION 'GOLDEN_NATIVE_CONTROL_RECOVERY_BLOCK_IMMUTABLE' USING ERRCODE='23514'; END IF;
    IF NOT EXISTS(SELECT 1 FROM push_quality_golden_native_controls c
        JOIN push_quality_golden_pipeline_runs old_run ON old_run.id=c.run_id AND old_run.completed_at IS NOT NULL
        JOIN push_quality_golden_pipeline_run_datasets p ON p.run_id=c.run_id AND p.golden_dataset_id=c.golden_dataset_id AND p.status='FAILED'
        JOIN push_quality_golden_pipeline_runs new_run ON new_run.id=NEW.run_id AND new_run.project_id=old_run.project_id
            AND new_run.program_id=old_run.program_id AND new_run.status='RUNNING' AND new_run.lease_until>clock_timestamp()
        WHERE c.id=NEW.previous_control_id AND c.golden_dataset_id=NEW.golden_dataset_id AND c.run_id<>NEW.run_id AND c.state='FAILED'
            AND NOT native_control_recovery_proven_v846(c.id)
            AND NOT EXISTS(SELECT 1 FROM push_quality_golden_native_controls next WHERE next.previous_control_id=c.id)) THEN
        RAISE EXCEPTION 'GOLDEN_NATIVE_CONTROL_RECOVERY_BLOCK_INVALID' USING ERRCODE='23514';
    END IF;
    RETURN NEW;
END $$;
CREATE TRIGGER trg_native_control_recovery_block_v846 BEFORE INSERT OR UPDATE OR DELETE ON push_quality_golden_native_control_recovery_blocks
FOR EACH ROW EXECUTE FUNCTION guard_native_control_recovery_block_v846();
REVOKE ALL ON push_quality_golden_native_control_recovery_blocks FROM PUBLIC;
REVOKE ALL ON FUNCTION native_control_recovery_proven_v846(UUID),guard_native_control_recovery_v846(),
    guard_native_control_member_recovery_v846(),guard_native_control_response_budget_v846(),guard_native_control_recovery_block_v846() FROM PUBLIC;
DO $$ BEGIN
    IF EXISTS(SELECT 1 FROM pg_roles WHERE rolname='qa_runtime') THEN
        GRANT EXECUTE ON FUNCTION native_control_recovery_proven_v846(UUID) TO qa_runtime;
        GRANT SELECT,INSERT ON push_quality_golden_native_control_recovery_blocks TO qa_runtime;
    END IF;
END $$;
