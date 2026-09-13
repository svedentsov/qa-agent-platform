-- Native review membership and application receipts, not a file-shaped artifact store.
SET LOCAL lock_timeout = '2s';
SET LOCAL statement_timeout = '30s';

CREATE TABLE push_quality_golden_review_packets (
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL REFERENCES test_case_projects(id) ON DELETE RESTRICT,
    program_id UUID NOT NULL,
    golden_dataset_id UUID NOT NULL,
    wave_id UUID NOT NULL REFERENCES push_quality_golden_dataset_waves(id) ON DELETE RESTRICT,
    role VARCHAR(24) NOT NULL CHECK (role IN ('REVIEWER_A','REVIEWER_B','ADJUDICATOR')),
    principal_grant_id UUID NOT NULL REFERENCES push_quality_golden_ai_principal_grants(id) ON DELETE RESTRICT,
    initiated_by_user_id UUID NOT NULL REFERENCES iam_users(id) ON DELETE RESTRICT,
    context_hash CHAR(64) NOT NULL CHECK (context_hash ~ '^[0-9a-f]{64}$'),
    member_count INTEGER NOT NULL CHECK (member_count BETWEEN 1 AND 100),
    created_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    UNIQUE (id, project_id),
    FOREIGN KEY (program_id,project_id) REFERENCES push_quality_golden_programs(id,project_id) ON DELETE RESTRICT,
    FOREIGN KEY (golden_dataset_id) REFERENCES push_quality_golden_datasets(id) ON DELETE RESTRICT
);

CREATE TABLE push_quality_golden_review_packet_members (
    packet_id UUID NOT NULL REFERENCES push_quality_golden_review_packets(id) ON DELETE RESTRICT,
    ordinal INTEGER NOT NULL CHECK (ordinal BETWEEN 1 AND 100),
    assignment_id UUID NOT NULL UNIQUE REFERENCES push_quality_golden_dataset_assignments(id) ON DELETE RESTRICT,
    unit_id UUID NOT NULL REFERENCES push_quality_golden_dataset_annotation_units(id) ON DELETE RESTRICT,
    case_id VARCHAR(40) NOT NULL CHECK (case_id ~ '^case_[0-9a-f]{32}$'),
    input_hash CHAR(64) NOT NULL CHECK (input_hash ~ '^[0-9a-f]{64}$'),
    PRIMARY KEY (packet_id,ordinal),
    UNIQUE (packet_id,case_id),
    UNIQUE (packet_id,unit_id)
);

CREATE TABLE push_quality_golden_review_packet_attempts (
    packet_id UUID NOT NULL REFERENCES push_quality_golden_review_packets(id) ON DELETE RESTRICT,
    attempt SMALLINT NOT NULL CHECK (attempt BETWEEN 1 AND 5),
    operation_id UUID NOT NULL UNIQUE REFERENCES push_quality_golden_inference_operations(id) ON DELETE RESTRICT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    PRIMARY KEY (packet_id,attempt),
    UNIQUE (packet_id,operation_id)
);

CREATE TABLE push_quality_golden_review_packet_applications (
    packet_id UUID NOT NULL,
    ordinal INTEGER NOT NULL,
    operation_id UUID NOT NULL,
    vote_id UUID NOT NULL UNIQUE REFERENCES push_quality_golden_dataset_votes(id) ON DELETE RESTRICT,
    execution_receipt_id UUID NOT NULL UNIQUE REFERENCES push_quality_golden_ai_execution_receipts(id) ON DELETE RESTRICT,
    applied_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    PRIMARY KEY (packet_id,ordinal),
    FOREIGN KEY (packet_id,ordinal) REFERENCES push_quality_golden_review_packet_members(packet_id,ordinal) ON DELETE RESTRICT,
    FOREIGN KEY (packet_id,operation_id) REFERENCES push_quality_golden_review_packet_attempts(packet_id,operation_id) ON DELETE RESTRICT
);

CREATE INDEX ix_golden_review_packets_program_v833 ON push_quality_golden_review_packets(project_id,program_id,created_at,id);

CREATE FUNCTION guard_golden_review_binding_v833() RETURNS TRIGGER LANGUAGE plpgsql AS $$
DECLARE packet push_quality_golden_review_packets%ROWTYPE;
BEGIN
    SELECT * INTO packet FROM push_quality_golden_review_packets WHERE id=NEW.packet_id FOR UPDATE;
    IF NOT FOUND THEN
        RAISE EXCEPTION 'GOLDEN_REVIEW_PACKET_NOT_FOUND' USING ERRCODE='23514';
    END IF;
    IF TG_TABLE_NAME='push_quality_golden_review_packet_members' THEN
        IF NEW.ordinal>packet.member_count
            OR EXISTS(SELECT 1 FROM push_quality_golden_review_packet_attempts WHERE packet_id=packet.id)
            OR NOT EXISTS(
                SELECT 1 FROM push_quality_golden_dataset_assignments a
                JOIN push_quality_golden_dataset_annotation_units u ON u.id=a.unit_id AND u.wave_id=a.wave_id
                JOIN push_quality_golden_datasets d ON d.id=a.golden_dataset_id AND d.project_id=a.project_id
                JOIN push_quality_golden_ai_principal_grants g ON g.principal_user_id=a.participant_user_id
                    AND g.project_id=a.project_id AND g.workflow_role=a.assignment_role
                WHERE a.id=NEW.assignment_id AND a.unit_id=NEW.unit_id AND a.wave_id=packet.wave_id
                    AND a.project_id=packet.project_id AND a.golden_dataset_id=packet.golden_dataset_id
                    AND d.program_id=packet.program_id AND d.authority_model='AI_OPERATED'
                    AND a.assignment_role=packet.role AND g.id=packet.principal_grant_id
                    AND g.revoked_at IS NULL AND u.frozen_input_hash=NEW.input_hash
                    AND public.push_quality_golden_curator_allowed_v761(packet.initiated_by_user_id,packet.project_id)
            ) THEN
            RAISE EXCEPTION 'GOLDEN_REVIEW_PACKET_MEMBERSHIP_INVALID' USING ERRCODE='23514';
        END IF;
    ELSIF TG_TABLE_NAME='push_quality_golden_review_packet_attempts' THEN
        -- An exact retry of the INSERT is a read-only replay, not another attempt.
        IF EXISTS(SELECT 1 FROM push_quality_golden_review_packet_attempts
            WHERE packet_id=NEW.packet_id AND attempt=NEW.attempt AND operation_id=NEW.operation_id) THEN
            RETURN NEW;
        END IF;
        IF NOT EXISTS(
            SELECT 1 FROM push_quality_golden_inference_operations o
            WHERE o.id=NEW.operation_id AND o.attempt=NEW.attempt AND o.state='PREPARED'
                AND o.project_id=packet.project_id AND o.program_id=packet.program_id
                AND o.golden_dataset_id=packet.golden_dataset_id AND o.role=packet.role
                AND o.principal_grant_id=packet.principal_grant_id
                AND o.stage=CASE WHEN packet.role='ADJUDICATOR' THEN 'ADJUDICATION' ELSE 'ANNOTATION' END
        ) OR EXISTS(SELECT 1 FROM push_quality_golden_review_packet_applications WHERE packet_id=packet.id)
            OR (NEW.attempt>1 AND NOT EXISTS(
                SELECT 1 FROM push_quality_golden_review_packet_attempts a
                JOIN push_quality_golden_inference_operations previous ON previous.id=a.operation_id
                JOIN push_quality_golden_inference_operations current ON current.id=NEW.operation_id
                JOIN push_quality_golden_inference_requests old_request ON old_request.operation_id=previous.id
                JOIN push_quality_golden_inference_requests new_request ON new_request.operation_id=current.id
                WHERE a.packet_id=packet.id AND a.attempt=NEW.attempt-1 AND previous.state='REJECTED'
                    AND previous.packet_key=current.packet_key
                    AND previous.evaluator_version_id=current.evaluator_version_id
                    AND previous.authority_manifest_hash=current.authority_manifest_hash
                    AND previous.references_hash=current.references_hash
                    AND old_request.body_sha256=new_request.body_sha256
            )) THEN
            RAISE EXCEPTION 'GOLDEN_REVIEW_PACKET_ATTEMPT_INVALID' USING ERRCODE='23514';
        END IF;
    ELSIF TG_TABLE_NAME='push_quality_golden_review_packet_applications' THEN
        IF NOT EXISTS(
            SELECT 1 FROM push_quality_golden_review_packet_members m
            JOIN push_quality_golden_dataset_votes v ON v.assignment_id=m.assignment_id AND v.unit_id=m.unit_id
            JOIN push_quality_golden_ai_execution_receipts r ON r.subject_id=v.id
            JOIN push_quality_golden_inference_operations o ON o.id=NEW.operation_id
            JOIN push_quality_golden_inference_responses response ON response.operation_id=o.id
            WHERE m.packet_id=packet.id AND m.ordinal=NEW.ordinal AND v.id=NEW.vote_id
                AND v.project_id=packet.project_id AND v.golden_dataset_id=packet.golden_dataset_id
                AND v.wave_id=packet.wave_id AND v.reviewer_role=packet.role
                AND r.id=NEW.execution_receipt_id AND r.principal_grant_id=packet.principal_grant_id
                AND r.principal_user_id=v.reviewer_id AND r.input_hash=m.input_hash
                AND r.initiated_by_user_id=packet.initiated_by_user_id AND r.attestation_strength='RUNTIME_VERIFIED'
                AND r.operation_type=CASE WHEN packet.role='ADJUDICATOR' THEN 'ADJUDICATE' ELSE 'SUBMIT_VOTE' END
                AND r.trace_id='platform-golden-inference:'||o.id::TEXT
                AND r.provider=o.provider AND r.model=o.model
                AND o.state='SUCCEEDED' AND response.outcome='SUCCEEDED'
        ) THEN
            RAISE EXCEPTION 'GOLDEN_REVIEW_PACKET_APPLICATION_INVALID' USING ERRCODE='23514';
        END IF;
    END IF;
    RETURN NEW;
END;
$$;

CREATE FUNCTION guard_golden_review_complete_v833() RETURNS TRIGGER LANGUAGE plpgsql AS $$
DECLARE checked_packet_id UUID; expected_count INTEGER; applied_count INTEGER; applied_operations INTEGER;
BEGIN
    IF TG_TABLE_NAME='push_quality_golden_review_packets' THEN checked_packet_id:=NEW.id;
    ELSE checked_packet_id:=NEW.packet_id; END IF;
    SELECT member_count INTO expected_count FROM push_quality_golden_review_packets WHERE id=checked_packet_id;
    SELECT count(*),count(DISTINCT a.operation_id) INTO applied_count,applied_operations
        FROM push_quality_golden_review_packet_applications a WHERE a.packet_id=checked_packet_id;
    IF expected_count<>(SELECT count(*) FROM push_quality_golden_review_packet_members m
            WHERE m.packet_id=checked_packet_id)
        OR NOT EXISTS(SELECT 1 FROM push_quality_golden_review_packet_attempts a
            WHERE a.packet_id=checked_packet_id AND a.attempt=1)
        OR applied_count NOT IN (0,expected_count) OR applied_operations>1 THEN
        RAISE EXCEPTION 'GOLDEN_REVIEW_PACKET_INCOMPLETE' USING ERRCODE='23514';
    END IF;
    RETURN NULL;
END;
$$;

CREATE TRIGGER trg_golden_review_member_binding_v833 BEFORE INSERT
ON push_quality_golden_review_packet_members FOR EACH ROW EXECUTE FUNCTION guard_golden_review_binding_v833();
CREATE TRIGGER trg_golden_review_attempt_binding_v833 BEFORE INSERT
ON push_quality_golden_review_packet_attempts FOR EACH ROW EXECUTE FUNCTION guard_golden_review_binding_v833();
CREATE TRIGGER trg_golden_review_application_binding_v833 BEFORE INSERT
ON push_quality_golden_review_packet_applications FOR EACH ROW EXECUTE FUNCTION guard_golden_review_binding_v833();
CREATE CONSTRAINT TRIGGER trg_golden_review_packet_complete_v833 AFTER INSERT
ON push_quality_golden_review_packets DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION guard_golden_review_complete_v833();
CREATE CONSTRAINT TRIGGER trg_golden_review_member_complete_v833 AFTER INSERT
ON push_quality_golden_review_packet_members DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION guard_golden_review_complete_v833();
CREATE CONSTRAINT TRIGGER trg_golden_review_application_complete_v833 AFTER INSERT
ON push_quality_golden_review_packet_applications DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION guard_golden_review_complete_v833();

CREATE FUNCTION guard_golden_review_fact_v833() RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN
    RAISE EXCEPTION 'Native Golden review facts are immutable' USING ERRCODE='23514';
END;
$$;

CREATE TRIGGER trg_golden_review_packet_immutable_v833 BEFORE UPDATE OR DELETE
ON push_quality_golden_review_packets FOR EACH ROW EXECUTE FUNCTION guard_golden_review_fact_v833();
CREATE TRIGGER trg_golden_review_member_immutable_v833 BEFORE UPDATE OR DELETE
ON push_quality_golden_review_packet_members FOR EACH ROW EXECUTE FUNCTION guard_golden_review_fact_v833();
CREATE TRIGGER trg_golden_review_attempt_immutable_v833 BEFORE UPDATE OR DELETE
ON push_quality_golden_review_packet_attempts FOR EACH ROW EXECUTE FUNCTION guard_golden_review_fact_v833();
CREATE TRIGGER trg_golden_review_application_immutable_v833 BEFORE UPDATE OR DELETE
ON push_quality_golden_review_packet_applications FOR EACH ROW EXECUTE FUNCTION guard_golden_review_fact_v833();

REVOKE ALL ON FUNCTION guard_golden_review_fact_v833() FROM PUBLIC;
REVOKE ALL ON FUNCTION guard_golden_review_binding_v833() FROM PUBLIC;
REVOKE ALL ON FUNCTION guard_golden_review_complete_v833() FROM PUBLIC;
REVOKE ALL ON push_quality_golden_review_packets,push_quality_golden_review_packet_members,
    push_quality_golden_review_packet_attempts,push_quality_golden_review_packet_applications FROM PUBLIC;
DO $$ DECLARE role_name TEXT; BEGIN
    FOR role_name IN SELECT rolname FROM pg_roles WHERE rolname IN ('qa_runtime','qa_readonly','qa_read_only') LOOP
        EXECUTE format('REVOKE ALL ON public.push_quality_golden_review_packets,public.push_quality_golden_review_packet_members,public.push_quality_golden_review_packet_attempts,public.push_quality_golden_review_packet_applications FROM %I',role_name);
    END LOOP;
    IF EXISTS(SELECT 1 FROM pg_roles WHERE rolname='qa_runtime') THEN
        GRANT SELECT,INSERT ON push_quality_golden_review_packets,push_quality_golden_review_packet_members,
            push_quality_golden_review_packet_attempts,push_quality_golden_review_packet_applications TO qa_runtime;
    END IF;
END $$;
