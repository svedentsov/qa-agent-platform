-- Native platform inference journal. No paths, script identities or artifact tree.
SET LOCAL lock_timeout = '2s';
SET LOCAL statement_timeout = '30s';

CREATE TABLE push_quality_golden_inference_operations (
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL REFERENCES test_case_projects(id) ON DELETE RESTRICT,
    program_id UUID NOT NULL,
    golden_dataset_id UUID NOT NULL,
    evaluator_code VARCHAR(120) NOT NULL,
    evaluator_version_id UUID NOT NULL,
    stage VARCHAR(24) NOT NULL CHECK (stage IN ('SOURCE','ANNOTATION','ADJUDICATION','READINESS','CONTROL')),
    role VARCHAR(24) NOT NULL CHECK (role IN ('CURATOR','REVIEWER_A','REVIEWER_B','ADJUDICATOR','QA_LEAD')),
    packet_key CHAR(64) NOT NULL CHECK (packet_key ~ '^[0-9a-f]{64}$'),
    attempt SMALLINT NOT NULL CHECK (attempt BETWEEN 1 AND 5),
    principal_grant_id UUID NOT NULL REFERENCES push_quality_golden_ai_principal_grants(id) ON DELETE RESTRICT,
    request_fingerprint CHAR(64) NOT NULL CHECK (request_fingerprint ~ '^[0-9a-f]{64}$'),
    authority_manifest_hash CHAR(64) NOT NULL CHECK (authority_manifest_hash ~ '^[0-9a-f]{64}$'),
    references_hash CHAR(64) NOT NULL CHECK (references_hash ~ '^[0-9a-f]{64}$'),
    provider VARCHAR(24) NOT NULL CHECK (provider IN ('LOCAL_AI','OLLAMA')),
    model VARCHAR(160) NOT NULL CHECK (model ~ '^[A-Za-z0-9][A-Za-z0-9:._/-]{0,159}$'),
    context_tokens INTEGER NOT NULL CHECK (context_tokens BETWEEN 2048 AND 131072),
    maximum_output_tokens INTEGER NOT NULL CHECK (maximum_output_tokens >= 512 AND maximum_output_tokens < context_tokens - 128),
    temperature NUMERIC NOT NULL CHECK (temperature >= 0 AND temperature <= 2),
    timeout_seconds INTEGER NOT NULL CHECK (timeout_seconds BETWEEN 1 AND 3600),
    protocol_version VARCHAR(64) NOT NULL,
    state VARCHAR(16) NOT NULL CHECK (state IN ('PREPARED','IN_FLIGHT','SUCCEEDED','REJECTED','UNKNOWN')),
    original_run_id UUID NOT NULL REFERENCES push_quality_golden_pipeline_runs(id) ON DELETE RESTRICT,
    dispatch_run_id UUID REFERENCES push_quality_golden_pipeline_runs(id) ON DELETE RESTRICT,
    dispatch_fence_generation BIGINT,
    dispatch_token UUID,
    dispatch_deadline TIMESTAMPTZ,
    failure_code VARCHAR(160) CHECK (failure_code IS NULL OR failure_code ~ '^[A-Z][A-Z0-9_]{1,159}$'),
    revision BIGINT NOT NULL DEFAULT 1 CHECK (revision >= 1),
    created_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    UNIQUE (id, project_id),
    UNIQUE (project_id, program_id, golden_dataset_id, stage, role, packet_key, attempt),
    FOREIGN KEY (program_id, project_id) REFERENCES push_quality_golden_programs(id, project_id) ON DELETE RESTRICT,
    FOREIGN KEY (golden_dataset_id, project_id, evaluator_code)
        REFERENCES push_quality_golden_datasets(id, project_id, evaluator_code) ON DELETE RESTRICT,
    CHECK (
        (state = 'PREPARED' AND dispatch_token IS NULL AND dispatch_run_id IS NULL
            AND dispatch_fence_generation IS NULL AND dispatch_deadline IS NULL)
        OR (state <> 'PREPARED' AND dispatch_token IS NOT NULL AND dispatch_run_id IS NOT NULL
            AND dispatch_fence_generation IS NOT NULL AND dispatch_fence_generation >= 1 AND dispatch_deadline IS NOT NULL)
    ),
    CHECK ((state IN ('REJECTED','UNKNOWN') AND failure_code IS NOT NULL)
        OR (state NOT IN ('REJECTED','UNKNOWN') AND failure_code IS NULL))
);

CREATE INDEX ix_golden_inference_dataset_history_v830
    ON push_quality_golden_inference_operations(project_id, golden_dataset_id, created_at DESC, id);
CREATE INDEX ix_golden_inference_pending_v830
    ON push_quality_golden_inference_operations(project_id, program_id, created_at, id)
    WHERE state IN ('PREPARED','IN_FLIGHT');

CREATE TABLE push_quality_golden_inference_requests (
    operation_id UUID PRIMARY KEY REFERENCES push_quality_golden_inference_operations(id) ON DELETE RESTRICT,
    body BYTEA NOT NULL CHECK (octet_length(body) BETWEEN 1 AND 10485760),
    body_sha256 CHAR(64) NOT NULL CHECK (body_sha256 = encode(digest(body,'sha256'),'hex'))
);

CREATE TABLE push_quality_golden_inference_responses (
    operation_id UUID PRIMARY KEY REFERENCES push_quality_golden_inference_operations(id) ON DELETE RESTRICT,
    dispatch_token UUID NOT NULL,
    outcome VARCHAR(16) NOT NULL CHECK (outcome IN ('SUCCEEDED','REJECTED','UNKNOWN')),
    failure_code VARCHAR(160) CHECK (failure_code IS NULL OR failure_code ~ '^[A-Z][A-Z0-9_]{1,159}$'),
    http_status INTEGER CHECK (http_status BETWEEN 100 AND 599),
    body BYTEA CHECK (octet_length(body) <= 10485760),
    body_sha256 CHAR(64),
    duration_millis BIGINT NOT NULL CHECK (duration_millis >= 0),
    received_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    CHECK ((body IS NULL AND body_sha256 IS NULL) OR
        (body IS NOT NULL AND body_sha256 IS NOT NULL AND body_sha256 = encode(digest(body,'sha256'),'hex'))),
    CHECK ((outcome = 'SUCCEEDED' AND failure_code IS NULL AND http_status = 200 AND body IS NOT NULL)
        OR (outcome <> 'SUCCEEDED' AND failure_code IS NOT NULL))
);

CREATE TABLE push_quality_golden_inference_events (
    operation_id UUID NOT NULL REFERENCES push_quality_golden_inference_operations(id) ON DELETE RESTRICT,
    revision BIGINT NOT NULL,
    state VARCHAR(16) NOT NULL,
    failure_code VARCHAR(160),
    occurred_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    PRIMARY KEY (operation_id, revision)
);

CREATE FUNCTION guard_golden_inference_operation_v830() RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN
    IF TG_OP = 'DELETE' THEN
        RAISE EXCEPTION 'Golden inference operations are durable' USING ERRCODE='23514';
    END IF;
    IF (to_jsonb(NEW) - ARRAY['state','dispatch_run_id','dispatch_fence_generation','dispatch_token',
            'dispatch_deadline','failure_code','revision','updated_at'])
       IS DISTINCT FROM
       (to_jsonb(OLD) - ARRAY['state','dispatch_run_id','dispatch_fence_generation','dispatch_token',
            'dispatch_deadline','failure_code','revision','updated_at'])
       OR NEW.revision <> OLD.revision + 1 OR NEW.updated_at < OLD.updated_at
       OR NOT ((OLD.state = 'PREPARED' AND NEW.state = 'IN_FLIGHT')
            OR (OLD.state = 'IN_FLIGHT' AND NEW.state IN ('SUCCEEDED','REJECTED','UNKNOWN'))
            OR (OLD.state = 'UNKNOWN' AND NEW.state IN ('SUCCEEDED','REJECTED','UNKNOWN')))
       OR (OLD.state <> 'PREPARED' AND
           (NEW.dispatch_run_id, NEW.dispatch_fence_generation, NEW.dispatch_token, NEW.dispatch_deadline)
           IS DISTINCT FROM
           (OLD.dispatch_run_id, OLD.dispatch_fence_generation, OLD.dispatch_token, OLD.dispatch_deadline)) THEN
        RAISE EXCEPTION 'Golden inference identity or transition is immutable' USING ERRCODE='23514';
    END IF;
    RETURN NEW;
END;
$$;
CREATE TRIGGER trg_guard_golden_inference_v830 BEFORE UPDATE OR DELETE
    ON push_quality_golden_inference_operations FOR EACH ROW EXECUTE FUNCTION guard_golden_inference_operation_v830();

CREATE FUNCTION immutable_golden_inference_payload_v830() RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN
    RAISE EXCEPTION 'Golden inference evidence is immutable' USING ERRCODE='23514';
END;
$$;
CREATE TRIGGER trg_golden_request_immutable_v830 BEFORE UPDATE OR DELETE
    ON push_quality_golden_inference_requests FOR EACH ROW EXECUTE FUNCTION immutable_golden_inference_payload_v830();
CREATE TRIGGER trg_golden_response_immutable_v830 BEFORE UPDATE OR DELETE
    ON push_quality_golden_inference_responses FOR EACH ROW EXECUTE FUNCTION immutable_golden_inference_payload_v830();
CREATE TRIGGER trg_golden_inference_event_immutable_v830 BEFORE UPDATE OR DELETE
    ON push_quality_golden_inference_events FOR EACH ROW EXECUTE FUNCTION immutable_golden_inference_payload_v830();

REVOKE ALL ON push_quality_golden_inference_operations, push_quality_golden_inference_requests,
    push_quality_golden_inference_responses, push_quality_golden_inference_events FROM PUBLIC;
DO $acl$
DECLARE protected_role TEXT;
BEGIN
    FOREACH protected_role IN ARRAY ARRAY['qa_runtime','qa_audit_query','qa_audit_retention','qa_audit_retention_operator'] LOOP
        IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname=protected_role) THEN
            EXECUTE format('REVOKE ALL ON public.push_quality_golden_inference_operations, public.push_quality_golden_inference_requests, public.push_quality_golden_inference_responses, public.push_quality_golden_inference_events FROM %I', protected_role);
        END IF;
    END LOOP;
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_runtime') THEN
        GRANT SELECT, INSERT, UPDATE ON push_quality_golden_inference_operations TO qa_runtime;
        GRANT SELECT, INSERT ON push_quality_golden_inference_requests,
            push_quality_golden_inference_responses, push_quality_golden_inference_events TO qa_runtime;
    END IF;
END;
$acl$;
