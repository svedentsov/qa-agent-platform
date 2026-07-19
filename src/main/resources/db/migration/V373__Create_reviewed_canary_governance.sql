CREATE EXTENSION IF NOT EXISTS pgcrypto;

CREATE TABLE IF NOT EXISTS agent_improvement_canary_plans
(
    plan_id                    UUID PRIMARY KEY,
    tenant_id                  VARCHAR(120)             NOT NULL,
    project_id                 UUID                     NOT NULL,
    candidate_id               UUID                     NOT NULL,
    candidate_version_ref      VARCHAR(300)             NOT NULL,
    candidate_artifact_hash    CHAR(64)                 NOT NULL,
    evaluation_id              UUID                     NOT NULL,
    evaluation_hash            CHAR(64)                 NOT NULL,
    approval_id                UUID                     NOT NULL,
    approval_hash              CHAR(64)                 NOT NULL,
    cohort_id                  UUID                     NOT NULL,
    cohort_hash                CHAR(64)                 NOT NULL,
    bucket_start_inclusive     INTEGER                  NOT NULL,
    bucket_end_exclusive       INTEGER                  NOT NULL,
    max_subjects               INTEGER                  NOT NULL,
    cohort_starts_at           TIMESTAMP WITH TIME ZONE NOT NULL,
    cohort_ends_at             TIMESTAMP WITH TIME ZONE NOT NULL,
    rollback_policy_hash       CHAR(64)                 NOT NULL,
    baseline_version_ref       VARCHAR(300)             NOT NULL,
    plan_hash                  CHAR(64)                 NOT NULL UNIQUE,
    idempotency_key            VARCHAR(220)             NOT NULL UNIQUE,
    document_hash              CHAR(64)                 NOT NULL,
    plan_json                  TEXT                     NOT NULL,
    created_at                 TIMESTAMP WITH TIME ZONE NOT NULL,
    recorded_at                TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT clock_timestamp(),
    CONSTRAINT chk_agent_improvement_canary_plan_hashes CHECK (
        candidate_artifact_hash ~ '^[0-9a-f]{64}$'
        AND evaluation_hash ~ '^[0-9a-f]{64}$'
        AND approval_hash ~ '^[0-9a-f]{64}$'
        AND cohort_hash ~ '^[0-9a-f]{64}$'
        AND rollback_policy_hash ~ '^[0-9a-f]{64}$'
        AND plan_hash ~ '^[0-9a-f]{64}$'
        AND document_hash ~ '^[0-9a-f]{64}$'
    ),
    CONSTRAINT chk_agent_improvement_canary_plan_cohort CHECK (
        bucket_start_inclusive >= 0
        AND bucket_end_exclusive <= 10000
        AND bucket_end_exclusive - bucket_start_inclusive BETWEEN 1 AND 1000
        AND max_subjects BETWEEN 1 AND 5000
        AND cohort_ends_at > cohort_starts_at
        AND cohort_ends_at <= cohort_starts_at + INTERVAL '7 days'
    ),
    CONSTRAINT chk_agent_improvement_canary_plan_document_hash CHECK (
        document_hash = encode(digest(convert_to(plan_json, 'UTF8'), 'sha256'), 'hex')
    ),
    CONSTRAINT chk_agent_improvement_canary_plan_binding CHECK (
        plan_json::JSONB ->> 'planId' = plan_id::TEXT
        AND plan_json::JSONB #>> '{scope,tenantId}' = tenant_id
        AND plan_json::JSONB #>> '{scope,projectId}' = project_id::TEXT
        AND plan_json::JSONB #>> '{candidate,candidateId}' = candidate_id::TEXT
        AND plan_json::JSONB #>> '{candidate,versionRef}' = candidate_version_ref
        AND plan_json::JSONB #>> '{candidate,artifactHash}' = candidate_artifact_hash
        AND plan_json::JSONB #>> '{evaluation,evaluationId}' = evaluation_id::TEXT
        AND plan_json::JSONB #>> '{evaluation,snapshotHash}' = evaluation_hash
        AND plan_json::JSONB #>> '{approval,claim,approvalId}' = approval_id::TEXT
        AND plan_json::JSONB #>> '{approval,verificationHash}' = approval_hash
        AND plan_json::JSONB #>> '{cohort,cohortId}' = cohort_id::TEXT
        AND plan_json::JSONB #>> '{cohort,cohortHash}' = cohort_hash
        AND (plan_json::JSONB #>> '{cohort,bucketStartInclusive}')::INTEGER = bucket_start_inclusive
        AND (plan_json::JSONB #>> '{cohort,bucketEndExclusive}')::INTEGER = bucket_end_exclusive
        AND (plan_json::JSONB #>> '{cohort,maxSubjects}')::INTEGER = max_subjects
        AND plan_json::JSONB #>> '{rollbackPolicy,policyHash}' = rollback_policy_hash
        AND plan_json::JSONB #>> '{evaluation,baselineVersionRef}' = baseline_version_ref
        AND plan_json::JSONB ->> 'planHash' = plan_hash
        AND plan_json::JSONB ->> 'idempotencyKey' = idempotency_key
    )
);

CREATE TABLE IF NOT EXISTS agent_improvement_canary_journal
(
    event_id            UUID PRIMARY KEY,
    plan_id             UUID                     NOT NULL
        REFERENCES agent_improvement_canary_plans(plan_id) ON DELETE RESTRICT,
    sequence_no         BIGINT                   NOT NULL,
    event_type          VARCHAR(48)              NOT NULL,
    reason_code         VARCHAR(120)             NOT NULL,
    source_ref          VARCHAR(300)             NOT NULL,
    source_hash         CHAR(64)                 NOT NULL,
    previous_event_hash CHAR(64)                 NOT NULL,
    event_hash          CHAR(64)                 NOT NULL UNIQUE,
    occurred_at         TIMESTAMP WITH TIME ZONE NOT NULL,
    idempotency_key     VARCHAR(220)             NOT NULL,
    recorded_at         TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT clock_timestamp(),
    CONSTRAINT uq_agent_improvement_canary_journal_sequence UNIQUE (plan_id, sequence_no),
    CONSTRAINT uq_agent_improvement_canary_journal_replay UNIQUE (plan_id, idempotency_key),
    CONSTRAINT chk_agent_improvement_canary_journal_type CHECK (event_type IN (
        'EVALUATION_BOUND', 'HUMAN_APPROVAL_VERIFIED', 'CANARY_STARTED',
        'EXPOSURE_ADMITTED', 'OBSERVATION_RECORDED', 'PROMOTION_READY',
        'ROLLBACK_REQUESTED', 'ROLLBACK_COMPLETED', 'ROLLBACK_FAILED'
    )),
    CONSTRAINT chk_agent_improvement_canary_journal_hashes CHECK (
        source_hash ~ '^[0-9a-f]{64}$'
        AND previous_event_hash ~ '^[0-9a-f]{64}$'
        AND event_hash ~ '^[0-9a-f]{64}$'
    )
);

CREATE TABLE IF NOT EXISTS agent_improvement_canary_exposures
(
    exposure_id        UUID PRIMARY KEY,
    plan_id            UUID                     NOT NULL
        REFERENCES agent_improvement_canary_plans(plan_id) ON DELETE RESTRICT,
    subject_stable_hash CHAR(64)                NOT NULL,
    routing_bucket     INTEGER                  NOT NULL,
    request_hash       CHAR(64)                 NOT NULL,
    receipt_hash       CHAR(64)                 NOT NULL UNIQUE,
    idempotency_key    VARCHAR(220)             NOT NULL,
    document_hash      CHAR(64)                 NOT NULL,
    exposure_json      TEXT                     NOT NULL,
    admitted_at        TIMESTAMP WITH TIME ZONE NOT NULL,
    recorded_at        TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT clock_timestamp(),
    CONSTRAINT uq_agent_improvement_canary_exposure_replay UNIQUE (plan_id, idempotency_key),
    CONSTRAINT chk_agent_improvement_canary_exposure_bucket CHECK (routing_bucket BETWEEN 0 AND 9999),
    CONSTRAINT chk_agent_improvement_canary_exposure_hashes CHECK (
        subject_stable_hash ~ '^[0-9a-f]{64}$'
        AND request_hash ~ '^[0-9a-f]{64}$'
        AND receipt_hash ~ '^[0-9a-f]{64}$'
        AND document_hash ~ '^[0-9a-f]{64}$'
    ),
    CONSTRAINT chk_agent_improvement_canary_exposure_document_hash CHECK (
        document_hash = encode(digest(convert_to(exposure_json, 'UTF8'), 'sha256'), 'hex')
    ),
    CONSTRAINT chk_agent_improvement_canary_exposure_binding CHECK (
        exposure_json::JSONB ->> 'exposureId' = exposure_id::TEXT
        AND exposure_json::JSONB ->> 'planId' = plan_id::TEXT
        AND exposure_json::JSONB ->> 'subjectStableHash' = subject_stable_hash
        AND (exposure_json::JSONB ->> 'routingBucket')::INTEGER = routing_bucket
        AND exposure_json::JSONB ->> 'decision' = 'ADMITTED'
        AND exposure_json::JSONB ->> 'requestHash' = request_hash
        AND exposure_json::JSONB ->> 'receiptHash' = receipt_hash
        AND exposure_json::JSONB ->> 'idempotencyKey' = idempotency_key
    )
);

CREATE TABLE IF NOT EXISTS agent_improvement_canary_monitoring
(
    monitoring_id      UUID PRIMARY KEY,
    plan_id            UUID                     NOT NULL
        REFERENCES agent_improvement_canary_plans(plan_id) ON DELETE RESTRICT,
    read_status        VARCHAR(24)              NOT NULL,
    decision           VARCHAR(32)              NOT NULL,
    reason_code        VARCHAR(48)              NOT NULL,
    observation_hash   CHAR(64),
    record_hash        CHAR(64)                 NOT NULL UNIQUE,
    idempotency_key    VARCHAR(220)             NOT NULL,
    document_hash      CHAR(64)                 NOT NULL,
    monitoring_json    TEXT                     NOT NULL,
    evaluated_at       TIMESTAMP WITH TIME ZONE NOT NULL,
    recorded_at        TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT clock_timestamp(),
    CONSTRAINT uq_agent_improvement_canary_monitor_replay UNIQUE (plan_id, idempotency_key),
    CONSTRAINT chk_agent_improvement_canary_monitor_shape CHECK (
        read_status IN ('PRESENT', 'MISSING', 'UNAVAILABLE')
        AND decision IN ('CONTINUE', 'PROMOTION_READY', 'ROLLBACK_REQUIRED')
        AND ((read_status = 'PRESENT' AND observation_hash ~ '^[0-9a-f]{64}$')
            OR (read_status <> 'PRESENT' AND observation_hash IS NULL
                AND decision = 'ROLLBACK_REQUIRED'))
    ),
    CONSTRAINT chk_agent_improvement_canary_monitor_hashes CHECK (
        record_hash ~ '^[0-9a-f]{64}$' AND document_hash ~ '^[0-9a-f]{64}$'
    ),
    CONSTRAINT chk_agent_improvement_canary_monitor_document_hash CHECK (
        document_hash = encode(digest(convert_to(monitoring_json, 'UTF8'), 'sha256'), 'hex')
    ),
    CONSTRAINT chk_agent_improvement_canary_monitor_binding CHECK (
        monitoring_json::JSONB ->> 'monitoringId' = monitoring_id::TEXT
        AND monitoring_json::JSONB ->> 'planId' = plan_id::TEXT
        AND monitoring_json::JSONB ->> 'readStatus' = read_status
        AND monitoring_json::JSONB ->> 'decision' = decision
        AND monitoring_json::JSONB ->> 'reason' = reason_code
        AND monitoring_json::JSONB ->> 'recordHash' = record_hash
        AND monitoring_json::JSONB ->> 'idempotencyKey' = idempotency_key
    )
);

CREATE TABLE IF NOT EXISTS agent_improvement_canary_rollback_receipts
(
    rollback_id          UUID PRIMARY KEY,
    plan_id              UUID                     NOT NULL
        REFERENCES agent_improvement_canary_plans(plan_id) ON DELETE RESTRICT,
    candidate_id         UUID                     NOT NULL,
    command_hash         CHAR(64)                 NOT NULL,
    restored_version_ref VARCHAR(300)             NOT NULL,
    executor_receipt_ref VARCHAR(300)             NOT NULL,
    executor_receipt_hash CHAR(64)                NOT NULL,
    receipt_hash         CHAR(64)                 NOT NULL UNIQUE,
    idempotency_key      VARCHAR(220)             NOT NULL UNIQUE,
    document_hash        CHAR(64)                 NOT NULL,
    receipt_json         TEXT                     NOT NULL,
    completed_at         TIMESTAMP WITH TIME ZONE NOT NULL,
    recorded_at          TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT clock_timestamp(),
    CONSTRAINT chk_agent_improvement_canary_rollback_hashes CHECK (
        command_hash ~ '^[0-9a-f]{64}$'
        AND executor_receipt_hash ~ '^[0-9a-f]{64}$'
        AND receipt_hash ~ '^[0-9a-f]{64}$'
        AND document_hash ~ '^[0-9a-f]{64}$'
    ),
    CONSTRAINT chk_agent_improvement_canary_rollback_document_hash CHECK (
        document_hash = encode(digest(convert_to(receipt_json, 'UTF8'), 'sha256'), 'hex')
    ),
    CONSTRAINT chk_agent_improvement_canary_rollback_binding CHECK (
        receipt_json::JSONB ->> 'rollbackId' = rollback_id::TEXT
        AND receipt_json::JSONB ->> 'planId' = plan_id::TEXT
        AND receipt_json::JSONB ->> 'candidateId' = candidate_id::TEXT
        AND receipt_json::JSONB ->> 'commandHash' = command_hash
        AND receipt_json::JSONB ->> 'restoredVersionRef' = restored_version_ref
        AND receipt_json::JSONB ->> 'status' = 'COMPLETED'
        AND receipt_json::JSONB ->> 'executorReceiptRef' = executor_receipt_ref
        AND receipt_json::JSONB ->> 'executorReceiptHash' = executor_receipt_hash
        AND receipt_json::JSONB ->> 'receiptHash' = receipt_hash
        AND receipt_json::JSONB ->> 'idempotencyKey' = idempotency_key
    )
);

CREATE TABLE IF NOT EXISTS agent_improvement_canary_rollback_failures
(
    failure_id       UUID PRIMARY KEY,
    rollback_id      UUID                     NOT NULL,
    plan_id          UUID                     NOT NULL
        REFERENCES agent_improvement_canary_plans(plan_id) ON DELETE RESTRICT,
    command_hash     CHAR(64)                 NOT NULL,
    failure_code     VARCHAR(120)             NOT NULL,
    failure_hash     CHAR(64)                 NOT NULL,
    record_hash      CHAR(64)                 NOT NULL UNIQUE,
    idempotency_key  VARCHAR(220)             NOT NULL UNIQUE,
    document_hash    CHAR(64)                 NOT NULL,
    failure_json     TEXT                     NOT NULL,
    failed_at        TIMESTAMP WITH TIME ZONE NOT NULL,
    recorded_at      TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT clock_timestamp(),
    CONSTRAINT chk_agent_improvement_canary_failure_hashes CHECK (
        command_hash ~ '^[0-9a-f]{64}$'
        AND failure_hash ~ '^[0-9a-f]{64}$'
        AND record_hash ~ '^[0-9a-f]{64}$'
        AND document_hash ~ '^[0-9a-f]{64}$'
    ),
    CONSTRAINT chk_agent_improvement_canary_failure_document_hash CHECK (
        document_hash = encode(digest(convert_to(failure_json, 'UTF8'), 'sha256'), 'hex')
    ),
    CONSTRAINT chk_agent_improvement_canary_failure_binding CHECK (
        failure_json::JSONB ->> 'failureId' = failure_id::TEXT
        AND failure_json::JSONB #>> '{command,rollbackId}' = rollback_id::TEXT
        AND failure_json::JSONB #>> '{command,planId}' = plan_id::TEXT
        AND failure_json::JSONB #>> '{command,commandHash}' = command_hash
        AND failure_json::JSONB ->> 'failureCode' = failure_code
        AND failure_json::JSONB ->> 'failureHash' = failure_hash
        AND failure_json::JSONB ->> 'recordHash' = record_hash
        AND failure_json::JSONB ->> 'idempotencyKey' = idempotency_key
    )
);

CREATE TABLE IF NOT EXISTS agent_improvement_canary_emergency_stops
(
    stop_id             UUID PRIMARY KEY,
    scope_type          VARCHAR(24)              NOT NULL,
    tenant_id           VARCHAR(120),
    project_id          UUID,
    candidate_id        UUID,
    admin_subject       VARCHAR(160)             NOT NULL,
    payload_hash        CHAR(64)                 NOT NULL,
    verification_hash   CHAR(64)                 NOT NULL,
    record_hash         CHAR(64)                 NOT NULL UNIQUE,
    idempotency_key     VARCHAR(220)             NOT NULL UNIQUE,
    document_hash       CHAR(64)                 NOT NULL,
    stop_json           TEXT                     NOT NULL,
    effective_at        TIMESTAMP WITH TIME ZONE NOT NULL,
    recorded_at         TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT clock_timestamp(),
    CONSTRAINT chk_agent_improvement_canary_stop_scope CHECK (
        (scope_type = 'GLOBAL' AND tenant_id IS NULL AND project_id IS NULL AND candidate_id IS NULL)
        OR (scope_type = 'TENANT' AND tenant_id IS NOT NULL AND project_id IS NULL AND candidate_id IS NULL)
        OR (scope_type = 'PROJECT' AND tenant_id IS NOT NULL AND project_id IS NOT NULL AND candidate_id IS NULL)
        OR (scope_type = 'CANDIDATE' AND tenant_id IS NOT NULL AND project_id IS NOT NULL AND candidate_id IS NOT NULL)
    ),
    CONSTRAINT chk_agent_improvement_canary_stop_hashes CHECK (
        payload_hash ~ '^[0-9a-f]{64}$'
        AND verification_hash ~ '^[0-9a-f]{64}$'
        AND record_hash ~ '^[0-9a-f]{64}$'
        AND document_hash ~ '^[0-9a-f]{64}$'
    ),
    CONSTRAINT chk_agent_improvement_canary_stop_document_hash CHECK (
        document_hash = encode(digest(convert_to(stop_json, 'UTF8'), 'sha256'), 'hex')
    ),
    CONSTRAINT chk_agent_improvement_canary_stop_binding CHECK (
        stop_json::JSONB #>> '{verified,claim,stopId}' = stop_id::TEXT
        AND stop_json::JSONB #>> '{verified,claim,target,scope}' = scope_type
        AND stop_json::JSONB #>> '{verified,claim,adminSubject}' = admin_subject
        AND stop_json::JSONB #>> '{verified,claim,payloadHash}' = payload_hash
        AND stop_json::JSONB #>> '{verified,verificationHash}' = verification_hash
        AND stop_json::JSONB ->> 'recordHash' = record_hash
        AND stop_json::JSONB ->> 'idempotencyKey' = idempotency_key
    )
);

CREATE INDEX IF NOT EXISTS idx_agent_improvement_canary_plan_scope
    ON agent_improvement_canary_plans(tenant_id, project_id, cohort_ends_at DESC);
CREATE INDEX IF NOT EXISTS idx_agent_improvement_canary_journal_plan
    ON agent_improvement_canary_journal(plan_id, sequence_no);
CREATE INDEX IF NOT EXISTS idx_agent_improvement_canary_exposure_subject
    ON agent_improvement_canary_exposures(plan_id, subject_stable_hash);
CREATE INDEX IF NOT EXISTS idx_agent_improvement_canary_stop_scope
    ON agent_improvement_canary_emergency_stops(scope_type, tenant_id, project_id, candidate_id, effective_at DESC);

CREATE OR REPLACE FUNCTION append_agent_improvement_canary_journal_event(
    p_event_id UUID,
    p_plan_id UUID,
    p_event_type VARCHAR,
    p_reason_code VARCHAR,
    p_source_ref VARCHAR,
    p_source_hash CHAR(64),
    p_occurred_at TIMESTAMP WITH TIME ZONE,
    p_idempotency_key VARCHAR
)
RETURNS TABLE(stored_sequence BIGINT, stored_hash CHAR(64), created_new BOOLEAN)
LANGUAGE plpgsql
AS $$
DECLARE
    existing agent_improvement_canary_journal%ROWTYPE;
    previous agent_improvement_canary_journal%ROWTYPE;
    next_sequence BIGINT;
    previous_hash CHAR(64);
    calculated_hash CHAR(64);
BEGIN
    PERFORM pg_advisory_xact_lock(hashtextextended('canary-plan:' || p_plan_id::TEXT, 503));
    SELECT item.* INTO existing
    FROM agent_improvement_canary_journal item
    WHERE item.plan_id = p_plan_id AND item.idempotency_key = BTRIM(p_idempotency_key)
    FOR SHARE;
    IF existing.event_id IS NOT NULL THEN
        IF existing.event_type <> p_event_type OR existing.reason_code <> p_reason_code
           OR existing.source_ref <> p_source_ref OR existing.source_hash <> p_source_hash
           OR existing.occurred_at <> p_occurred_at THEN
            RAISE EXCEPTION 'Canary journal idempotency payload mismatch' USING ERRCODE = '23505';
        END IF;
        RETURN QUERY SELECT existing.sequence_no, existing.event_hash, FALSE;
        RETURN;
    END IF;
    IF NOT EXISTS (SELECT 1 FROM agent_improvement_canary_plans WHERE plan_id = p_plan_id) THEN
        RAISE EXCEPTION 'Canary plan does not exist' USING ERRCODE = '23514';
    END IF;
    SELECT item.* INTO previous
    FROM agent_improvement_canary_journal item
    WHERE item.plan_id = p_plan_id
    ORDER BY item.sequence_no DESC LIMIT 1 FOR SHARE;
    next_sequence := COALESCE(previous.sequence_no, 0) + 1;
    previous_hash := COALESCE(previous.event_hash, repeat('0', 64)::CHAR(64));
    calculated_hash := encode(digest(convert_to(concat_ws('|',
        p_plan_id::TEXT, next_sequence::TEXT, p_event_type, p_reason_code,
        p_source_ref, p_source_hash, previous_hash,
        to_char(p_occurred_at AT TIME ZONE 'UTC', 'YYYY-MM-DD"T"HH24:MI:SS.US"Z"')
    ), 'UTF8'), 'sha256'), 'hex');
    INSERT INTO agent_improvement_canary_journal(
        event_id, plan_id, sequence_no, event_type, reason_code, source_ref, source_hash,
        previous_event_hash, event_hash, occurred_at, idempotency_key
    ) VALUES (
        p_event_id, p_plan_id, next_sequence, p_event_type, p_reason_code,
        BTRIM(p_source_ref), p_source_hash, previous_hash, calculated_hash,
        p_occurred_at, BTRIM(p_idempotency_key)
    );
    RETURN QUERY SELECT next_sequence, calculated_hash, TRUE;
END;
$$;

CREATE OR REPLACE FUNCTION append_agent_improvement_canary_plan(
    p_document_json TEXT,
    p_document_hash CHAR(64)
)
RETURNS TABLE(stored_hash CHAR(64), created_new BOOLEAN)
LANGUAGE plpgsql
AS $$
DECLARE
    document JSONB;
    existing agent_improvement_canary_plans%ROWTYPE;
    v_plan_id UUID;
    v_tenant_id VARCHAR;
    v_project_id UUID;
    v_candidate_id UUID;
    v_plan_hash CHAR(64);
    v_key VARCHAR;
    v_created TIMESTAMPTZ;
    v_start TIMESTAMPTZ;
    v_end TIMESTAMPTZ;
    signature_roles INTEGER;
    signature_subjects INTEGER;
    owner_subject TEXT;
    owner_signature_subject TEXT;
BEGIN
    IF p_document_json IS NULL
       OR encode(digest(convert_to(p_document_json, 'UTF8'), 'sha256'), 'hex') <> p_document_hash THEN
        RAISE EXCEPTION 'Canary plan document is corrupt' USING ERRCODE = '22023';
    END IF;
    document := p_document_json::JSONB;
    v_plan_id := (document ->> 'planId')::UUID;
    v_tenant_id := document #>> '{scope,tenantId}';
    v_project_id := (document #>> '{scope,projectId}')::UUID;
    v_candidate_id := (document #>> '{candidate,candidateId}')::UUID;
    v_plan_hash := document ->> 'planHash';
    v_key := document ->> 'idempotencyKey';
    v_created := (document ->> 'createdAt')::TIMESTAMPTZ;
    v_start := (document #>> '{cohort,startsAt}')::TIMESTAMPTZ;
    v_end := (document #>> '{cohort,endsAt}')::TIMESTAMPTZ;
    PERFORM pg_advisory_xact_lock(503);
    SELECT item.* INTO existing FROM agent_improvement_canary_plans item
    WHERE item.idempotency_key = v_key FOR SHARE;
    IF existing.plan_id IS NOT NULL THEN
        IF existing.plan_id <> v_plan_id OR existing.plan_hash <> v_plan_hash
           OR existing.document_hash <> p_document_hash THEN
            RAISE EXCEPTION 'Canary plan idempotency payload mismatch' USING ERRCODE = '23505';
        END IF;
        RETURN QUERY SELECT existing.plan_hash, FALSE;
        RETURN;
    END IF;
    SELECT COUNT(DISTINCT signature ->> 'role'), COUNT(DISTINCT signature ->> 'subject')
    INTO signature_roles, signature_subjects
    FROM JSONB_ARRAY_ELEMENTS(document #> '{approval,claim,signatures}') signature
    WHERE signature ->> 'role' IN ('IMPROVEMENT_OWNER', 'INDEPENDENT_QA_REVIEWER')
      AND signature ->> 'payloadHash' = document #>> '{approval,claim,payloadHash}';
    owner_subject := document #>> '{candidate,ownerSubject}';
    SELECT signature ->> 'subject' INTO owner_signature_subject
    FROM JSONB_ARRAY_ELEMENTS(document #> '{approval,claim,signatures}') signature
    WHERE signature ->> 'role' = 'IMPROVEMENT_OWNER';
    IF v_key <> 'canary-plan:' || v_plan_id || ':' || SUBSTRING(v_plan_hash, 1, 16)
       OR document #>> '{evaluation,verdict}' <> 'PASSED'
       OR (document #>> '{evaluation,validUntil}')::TIMESTAMPTZ <= v_end
       OR document #>> '{approval,claim,candidateId}' <> v_candidate_id::TEXT
       OR document #>> '{approval,claim,evaluationHash}' <> document #>> '{evaluation,snapshotHash}'
       OR document #>> '{approval,claim,cohortHash}' <> document #>> '{cohort,cohortHash}'
       OR document #>> '{approval,claim,rollbackPolicyHash}' <> document #>> '{rollbackPolicy,policyHash}'
       OR document #>> '{evaluation,scope,tenantId}' <> v_tenant_id
       OR document #>> '{evaluation,scope,projectId}' <> v_project_id::TEXT
       OR document #>> '{evaluation,candidate,candidateId}' <> v_candidate_id::TEXT
       OR document #>> '{evaluation,candidate,versionRef}' <> document #>> '{candidate,versionRef}'
       OR document #>> '{evaluation,candidate,artifactHash}' <> document #>> '{candidate,artifactHash}'
       OR signature_roles <> 2 OR signature_subjects <> 2 OR owner_signature_subject <> owner_subject
       OR JSONB_ARRAY_LENGTH(document #> '{approval,claim,signatures}') <> 2
       OR (document #>> '{approval,claim,issuedAt}')::TIMESTAMPTZ > v_created
       OR (document #>> '{approval,claim,expiresAt}')::TIMESTAMPTZ <= v_created
       OR (document #>> '{approval,claim,expiresAt}')::TIMESTAMPTZ
            > (document #>> '{approval,claim,issuedAt}')::TIMESTAMPTZ + INTERVAL '24 hours'
       OR (document #>> '{approval,verifiedAt}')::TIMESTAMPTZ
            < (document #>> '{approval,claim,issuedAt}')::TIMESTAMPTZ
       OR (document #>> '{approval,verifiedAt}')::TIMESTAMPTZ
            >= (document #>> '{approval,claim,expiresAt}')::TIMESTAMPTZ
       OR (document #>> '{approval,verifiedAt}')::TIMESTAMPTZ > v_created
       OR EXISTS (
            SELECT 1 FROM JSONB_ARRAY_ELEMENTS(document #> '{approval,claim,signatures}') signature
            WHERE (signature ->> 'signedAt')::TIMESTAMPTZ
                    < (document #>> '{approval,claim,issuedAt}')::TIMESTAMPTZ
               OR (signature ->> 'signedAt')::TIMESTAMPTZ
                    > (document #>> '{approval,claim,expiresAt}')::TIMESTAMPTZ
       )
       OR v_created < v_start OR v_created >= v_end
       OR EXISTS (
            SELECT 1 FROM agent_improvement_canary_emergency_stops stop
            WHERE stop.scope_type = 'GLOBAL'
               OR stop.scope_type = 'TENANT' AND stop.tenant_id = v_tenant_id
               OR stop.scope_type = 'PROJECT' AND stop.tenant_id = v_tenant_id AND stop.project_id = v_project_id
               OR stop.scope_type = 'CANDIDATE' AND stop.tenant_id = v_tenant_id
                    AND stop.project_id = v_project_id AND stop.candidate_id = v_candidate_id
       ) THEN
        RAISE EXCEPTION 'Canary plan is not approved, current or safe' USING ERRCODE = '23514';
    END IF;
    INSERT INTO agent_improvement_canary_plans(
        plan_id, tenant_id, project_id, candidate_id, candidate_version_ref,
        candidate_artifact_hash, evaluation_id, evaluation_hash, approval_id, approval_hash,
        cohort_id, cohort_hash, bucket_start_inclusive, bucket_end_exclusive, max_subjects,
        cohort_starts_at, cohort_ends_at, rollback_policy_hash, baseline_version_ref,
        plan_hash, idempotency_key, document_hash, plan_json, created_at
    ) VALUES (
        v_plan_id, v_tenant_id, v_project_id, v_candidate_id,
        document #>> '{candidate,versionRef}', document #>> '{candidate,artifactHash}',
        (document #>> '{evaluation,evaluationId}')::UUID, document #>> '{evaluation,snapshotHash}',
        (document #>> '{approval,claim,approvalId}')::UUID, document #>> '{approval,verificationHash}',
        (document #>> '{cohort,cohortId}')::UUID, document #>> '{cohort,cohortHash}',
        (document #>> '{cohort,bucketStartInclusive}')::INTEGER,
        (document #>> '{cohort,bucketEndExclusive}')::INTEGER,
        (document #>> '{cohort,maxSubjects}')::INTEGER, v_start, v_end,
        document #>> '{rollbackPolicy,policyHash}', document #>> '{evaluation,baselineVersionRef}',
        v_plan_hash, v_key, p_document_hash, p_document_json, v_created
    );
    PERFORM append_agent_improvement_canary_journal_event(
        gen_random_uuid(), v_plan_id, 'EVALUATION_BOUND', 'PASSED',
        document #>> '{evaluation,immutableResultRef}', document #>> '{evaluation,snapshotHash}',
        v_created, v_key || ':evaluation');
    PERFORM append_agent_improvement_canary_journal_event(
        gen_random_uuid(), v_plan_id, 'HUMAN_APPROVAL_VERIFIED', 'TWO_INDEPENDENT_SIGNERS',
        'approval://verified/' || (document #>> '{approval,claim,approvalId}'),
        document #>> '{approval,verificationHash}', v_created, v_key || ':approval');
    PERFORM append_agent_improvement_canary_journal_event(
        gen_random_uuid(), v_plan_id, 'CANARY_STARTED', 'COHORT_LIMITED',
        'canary://plan/' || v_plan_id, v_plan_hash, v_created, v_key || ':started');
    RETURN QUERY SELECT v_plan_hash, TRUE;
END;
$$;

CREATE OR REPLACE FUNCTION append_agent_improvement_canary_exposure(
    p_document_json TEXT,
    p_document_hash CHAR(64)
)
RETURNS TABLE(stored_hash CHAR(64), created_new BOOLEAN)
LANGUAGE plpgsql
AS $$
DECLARE
    document JSONB;
    existing agent_improvement_canary_exposures%ROWTYPE;
    plan agent_improvement_canary_plans%ROWTYPE;
    v_exposure_id UUID;
    v_plan_id UUID;
    v_key VARCHAR;
    v_subject CHAR(64);
    v_at TIMESTAMPTZ;
    exposure_count BIGINT;
BEGIN
    IF p_document_json IS NULL
       OR encode(digest(convert_to(p_document_json, 'UTF8'), 'sha256'), 'hex') <> p_document_hash THEN
        RAISE EXCEPTION 'Canary exposure document is corrupt' USING ERRCODE = '22023';
    END IF;
    document := p_document_json::JSONB;
    v_exposure_id := (document ->> 'exposureId')::UUID;
    v_plan_id := (document ->> 'planId')::UUID;
    v_key := document ->> 'idempotencyKey';
    v_subject := document ->> 'subjectStableHash';
    v_at := (document ->> 'recordedAt')::TIMESTAMPTZ;
    PERFORM pg_advisory_xact_lock(503);
    SELECT item.* INTO existing FROM agent_improvement_canary_exposures item
    WHERE item.plan_id = v_plan_id AND item.idempotency_key = v_key FOR SHARE;
    IF existing.exposure_id IS NOT NULL THEN
        IF existing.exposure_id <> v_exposure_id
           OR existing.receipt_hash <> document ->> 'receiptHash'
           OR existing.document_hash <> p_document_hash THEN
            RAISE EXCEPTION 'Canary exposure idempotency payload mismatch' USING ERRCODE = '23505';
        END IF;
        RETURN QUERY SELECT existing.receipt_hash, FALSE;
        RETURN;
    END IF;
    SELECT item.* INTO plan FROM agent_improvement_canary_plans item
    WHERE item.plan_id = v_plan_id FOR SHARE;
    SELECT COUNT(DISTINCT subject_stable_hash) INTO exposure_count FROM agent_improvement_canary_exposures
    WHERE plan_id = v_plan_id;
    IF plan.plan_id IS NULL OR document ->> 'decision' <> 'ADMITTED'
       OR document ->> 'planHash' <> plan.plan_hash
       OR document #>> '{scope,tenantId}' <> plan.tenant_id
       OR document #>> '{scope,projectId}' <> plan.project_id::TEXT
       OR (document ->> 'routingBucket')::INTEGER < plan.bucket_start_inclusive
       OR (document ->> 'routingBucket')::INTEGER >= plan.bucket_end_exclusive
       OR v_at < plan.cohort_starts_at OR v_at >= plan.cohort_ends_at
       OR exposure_count >= plan.max_subjects AND NOT EXISTS (
            SELECT 1 FROM agent_improvement_canary_exposures exposure
            WHERE exposure.plan_id = v_plan_id AND exposure.subject_stable_hash = v_subject
       )
       OR EXISTS (SELECT 1 FROM agent_improvement_canary_journal event
            WHERE event.plan_id = v_plan_id AND event.event_type = 'ROLLBACK_REQUESTED')
       OR EXISTS (
            SELECT 1 FROM agent_improvement_canary_emergency_stops stop
            WHERE stop.scope_type = 'GLOBAL'
               OR stop.scope_type = 'TENANT' AND stop.tenant_id = plan.tenant_id
               OR stop.scope_type = 'PROJECT' AND stop.tenant_id = plan.tenant_id AND stop.project_id = plan.project_id
               OR stop.scope_type = 'CANDIDATE' AND stop.tenant_id = plan.tenant_id
                    AND stop.project_id = plan.project_id AND stop.candidate_id = plan.candidate_id
       ) THEN
        RAISE EXCEPTION 'Canary exposure is outside active safe cohort' USING ERRCODE = '23514';
    END IF;
    INSERT INTO agent_improvement_canary_exposures(
        exposure_id, plan_id, subject_stable_hash, routing_bucket, request_hash,
        receipt_hash, idempotency_key, document_hash, exposure_json, admitted_at
    ) VALUES (
        v_exposure_id, v_plan_id, v_subject, (document ->> 'routingBucket')::INTEGER,
        document ->> 'requestHash', document ->> 'receiptHash', v_key,
        p_document_hash, p_document_json, v_at
    );
    PERFORM append_agent_improvement_canary_journal_event(
        gen_random_uuid(), v_plan_id, 'EXPOSURE_ADMITTED', 'COHORT_MATCH',
        'exposure://canary/' || v_exposure_id, document ->> 'receiptHash', v_at, v_key || ':event');
    RETURN QUERY SELECT (document ->> 'receiptHash')::CHAR(64), TRUE;
END;
$$;

CREATE OR REPLACE FUNCTION append_agent_improvement_canary_monitoring(
    p_document_json TEXT,
    p_document_hash CHAR(64)
)
RETURNS TABLE(stored_hash CHAR(64), created_new BOOLEAN)
LANGUAGE plpgsql
AS $$
DECLARE
    document JSONB;
    existing agent_improvement_canary_monitoring%ROWTYPE;
    plan agent_improvement_canary_plans%ROWTYPE;
    v_id UUID;
    v_plan_id UUID;
    v_key VARCHAR;
    v_at TIMESTAMPTZ;
    v_observation_hash CHAR(64);
BEGIN
    IF p_document_json IS NULL
       OR encode(digest(convert_to(p_document_json, 'UTF8'), 'sha256'), 'hex') <> p_document_hash THEN
        RAISE EXCEPTION 'Canary monitoring document is corrupt' USING ERRCODE = '22023';
    END IF;
    document := p_document_json::JSONB;
    v_id := (document ->> 'monitoringId')::UUID;
    v_plan_id := (document ->> 'planId')::UUID;
    v_key := document ->> 'idempotencyKey';
    v_at := (document ->> 'evaluatedAt')::TIMESTAMPTZ;
    v_observation_hash := NULLIF(document #>> '{observation,observationHash}', '');
    PERFORM pg_advisory_xact_lock(hashtextextended('canary-plan:' || v_plan_id::TEXT, 503));
    SELECT item.* INTO existing FROM agent_improvement_canary_monitoring item
    WHERE item.plan_id = v_plan_id AND item.idempotency_key = v_key FOR SHARE;
    IF existing.monitoring_id IS NOT NULL THEN
        IF existing.monitoring_id <> v_id OR existing.record_hash <> document ->> 'recordHash'
           OR existing.document_hash <> p_document_hash THEN
            RAISE EXCEPTION 'Canary monitoring idempotency payload mismatch' USING ERRCODE = '23505';
        END IF;
        RETURN QUERY SELECT existing.record_hash, FALSE;
        RETURN;
    END IF;
    SELECT item.* INTO plan FROM agent_improvement_canary_plans item
    WHERE item.plan_id = v_plan_id FOR SHARE;
    IF plan.plan_id IS NULL OR document ->> 'planHash' <> plan.plan_hash
       OR (document ->> 'readStatus' <> 'PRESENT' AND document ->> 'decision' <> 'ROLLBACK_REQUIRED')
       OR document ->> 'decision' = 'PROMOTION_READY' AND document ->> 'reason' <> 'HEALTHY_WINDOW'
       OR EXISTS (SELECT 1 FROM agent_improvement_canary_journal event
            WHERE event.plan_id = v_plan_id AND event.event_type = 'ROLLBACK_COMPLETED') THEN
        RAISE EXCEPTION 'Canary monitoring is not bound to an active plan' USING ERRCODE = '23514';
    END IF;
    INSERT INTO agent_improvement_canary_monitoring(
        monitoring_id, plan_id, read_status, decision, reason_code, observation_hash,
        record_hash, idempotency_key, document_hash, monitoring_json, evaluated_at
    ) VALUES (
        v_id, v_plan_id, document ->> 'readStatus', document ->> 'decision',
        document ->> 'reason', v_observation_hash, document ->> 'recordHash', v_key,
        p_document_hash, p_document_json, v_at
    );
    PERFORM append_agent_improvement_canary_journal_event(
        gen_random_uuid(), v_plan_id, 'OBSERVATION_RECORDED', document ->> 'reason',
        'observation://canary/' || v_id, document ->> 'recordHash', v_at, v_key || ':observed');
    IF document ->> 'decision' = 'PROMOTION_READY' THEN
        PERFORM append_agent_improvement_canary_journal_event(
            gen_random_uuid(), v_plan_id, 'PROMOTION_READY', 'HEALTHY_WINDOW',
            'monitoring://canary/' || v_id, document ->> 'recordHash', v_at, v_key || ':ready');
    END IF;
    RETURN QUERY SELECT (document ->> 'recordHash')::CHAR(64), TRUE;
END;
$$;

CREATE OR REPLACE FUNCTION reserve_agent_improvement_canary_rollback(
    p_document_json TEXT,
    p_document_hash CHAR(64)
)
RETURNS TABLE(stored_sequence BIGINT, stored_hash CHAR(64), created_new BOOLEAN)
LANGUAGE plpgsql
AS $$
DECLARE
    document JSONB;
    plan agent_improvement_canary_plans%ROWTYPE;
BEGIN
    IF p_document_json IS NULL
       OR encode(digest(convert_to(p_document_json, 'UTF8'), 'sha256'), 'hex') <> p_document_hash THEN
        RAISE EXCEPTION 'Canary rollback command is corrupt' USING ERRCODE = '22023';
    END IF;
    document := p_document_json::JSONB;
    SELECT item.* INTO plan FROM agent_improvement_canary_plans item
    WHERE item.plan_id = (document ->> 'planId')::UUID FOR SHARE;
    IF plan.plan_id IS NULL OR document ->> 'planHash' <> plan.plan_hash
       OR document ->> 'candidateId' <> plan.candidate_id::TEXT
       OR document ->> 'candidateVersionRef' <> plan.candidate_version_ref
       OR document ->> 'baselineVersionRef' <> plan.baseline_version_ref THEN
        RAISE EXCEPTION 'Canary rollback command is not bound to the plan' USING ERRCODE = '23514';
    END IF;
    RETURN QUERY SELECT event.stored_sequence, event.stored_hash, event.created_new
    FROM append_agent_improvement_canary_journal_event(
        (document ->> 'rollbackId')::UUID, plan.plan_id, 'ROLLBACK_REQUESTED',
        document ->> 'reason', 'rollback://command/' || (document ->> 'rollbackId'),
        document ->> 'commandHash', (document ->> 'requestedAt')::TIMESTAMPTZ,
        document ->> 'idempotencyKey'
    ) event;
END;
$$;

CREATE OR REPLACE FUNCTION append_agent_improvement_canary_rollback_receipt(
    p_document_json TEXT,
    p_document_hash CHAR(64)
)
RETURNS TABLE(stored_hash CHAR(64), created_new BOOLEAN)
LANGUAGE plpgsql
AS $$
DECLARE
    document JSONB;
    existing agent_improvement_canary_rollback_receipts%ROWTYPE;
    plan agent_improvement_canary_plans%ROWTYPE;
    v_id UUID;
    v_plan_id UUID;
BEGIN
    IF p_document_json IS NULL
       OR encode(digest(convert_to(p_document_json, 'UTF8'), 'sha256'), 'hex') <> p_document_hash THEN
        RAISE EXCEPTION 'Canary rollback receipt is corrupt' USING ERRCODE = '22023';
    END IF;
    document := p_document_json::JSONB;
    v_id := (document ->> 'rollbackId')::UUID;
    v_plan_id := (document ->> 'planId')::UUID;
    PERFORM pg_advisory_xact_lock(hashtextextended('canary-plan:' || v_plan_id::TEXT, 503));
    SELECT item.* INTO existing FROM agent_improvement_canary_rollback_receipts item
    WHERE item.rollback_id = v_id FOR SHARE;
    IF existing.rollback_id IS NOT NULL THEN
        IF existing.receipt_hash <> document ->> 'receiptHash' OR existing.document_hash <> p_document_hash THEN
            RAISE EXCEPTION 'Canary rollback receipt mismatch' USING ERRCODE = '23505';
        END IF;
        RETURN QUERY SELECT existing.receipt_hash, FALSE;
        RETURN;
    END IF;
    SELECT item.* INTO plan FROM agent_improvement_canary_plans item WHERE item.plan_id = v_plan_id FOR SHARE;
    IF plan.plan_id IS NULL OR document ->> 'candidateId' <> plan.candidate_id::TEXT
       OR document ->> 'restoredVersionRef' <> plan.baseline_version_ref
       OR document ->> 'status' <> 'COMPLETED'
       OR NOT EXISTS (SELECT 1 FROM agent_improvement_canary_journal event
            WHERE event.plan_id = v_plan_id AND event.event_type = 'ROLLBACK_REQUESTED'
              AND event.source_ref = 'rollback://command/' || v_id
              AND event.source_hash = document ->> 'commandHash') THEN
        RAISE EXCEPTION 'Canary rollback receipt does not prove exact restoration' USING ERRCODE = '23514';
    END IF;
    INSERT INTO agent_improvement_canary_rollback_receipts(
        rollback_id, plan_id, candidate_id, command_hash, restored_version_ref,
        executor_receipt_ref, executor_receipt_hash, receipt_hash, idempotency_key,
        document_hash, receipt_json, completed_at
    ) VALUES (
        v_id, v_plan_id, (document ->> 'candidateId')::UUID, document ->> 'commandHash',
        document ->> 'restoredVersionRef', document ->> 'executorReceiptRef',
        document ->> 'executorReceiptHash', document ->> 'receiptHash',
        document ->> 'idempotencyKey', p_document_hash, p_document_json,
        (document ->> 'completedAt')::TIMESTAMPTZ
    );
    PERFORM append_agent_improvement_canary_journal_event(
        gen_random_uuid(), v_plan_id, 'ROLLBACK_COMPLETED', 'BASELINE_RESTORED',
        document ->> 'executorReceiptRef', document ->> 'receiptHash',
        (document ->> 'completedAt')::TIMESTAMPTZ,
        (document ->> 'idempotencyKey') || ':event');
    RETURN QUERY SELECT (document ->> 'receiptHash')::CHAR(64), TRUE;
END;
$$;

CREATE OR REPLACE FUNCTION append_agent_improvement_canary_rollback_failure(
    p_document_json TEXT,
    p_document_hash CHAR(64)
)
RETURNS TABLE(stored_hash CHAR(64), created_new BOOLEAN)
LANGUAGE plpgsql
AS $$
DECLARE
    document JSONB;
    existing agent_improvement_canary_rollback_failures%ROWTYPE;
    v_id UUID;
    v_plan_id UUID;
BEGIN
    IF p_document_json IS NULL
       OR encode(digest(convert_to(p_document_json, 'UTF8'), 'sha256'), 'hex') <> p_document_hash THEN
        RAISE EXCEPTION 'Canary rollback failure is corrupt' USING ERRCODE = '22023';
    END IF;
    document := p_document_json::JSONB;
    v_id := (document ->> 'failureId')::UUID;
    v_plan_id := (document #>> '{command,planId}')::UUID;
    SELECT item.* INTO existing FROM agent_improvement_canary_rollback_failures item
    WHERE item.idempotency_key = document ->> 'idempotencyKey' FOR SHARE;
    IF existing.failure_id IS NOT NULL THEN
        IF existing.failure_id <> v_id OR existing.record_hash <> document ->> 'recordHash'
           OR existing.document_hash <> p_document_hash THEN
            RAISE EXCEPTION 'Canary rollback failure mismatch' USING ERRCODE = '23505';
        END IF;
        RETURN QUERY SELECT existing.record_hash, FALSE;
        RETURN;
    END IF;
    IF NOT EXISTS (SELECT 1 FROM agent_improvement_canary_plans WHERE plan_id = v_plan_id) THEN
        RAISE EXCEPTION 'Canary plan for rollback failure is absent' USING ERRCODE = '23514';
    END IF;
    INSERT INTO agent_improvement_canary_rollback_failures(
        failure_id, rollback_id, plan_id, command_hash, failure_code, failure_hash,
        record_hash, idempotency_key, document_hash, failure_json, failed_at
    ) VALUES (
        v_id, (document #>> '{command,rollbackId}')::UUID, v_plan_id,
        document #>> '{command,commandHash}', document ->> 'failureCode',
        document ->> 'failureHash', document ->> 'recordHash', document ->> 'idempotencyKey',
        p_document_hash, p_document_json, (document ->> 'failedAt')::TIMESTAMPTZ
    );
    PERFORM append_agent_improvement_canary_journal_event(
        gen_random_uuid(), v_plan_id, 'ROLLBACK_FAILED', document ->> 'failureCode',
        'rollback://failure/' || v_id, document ->> 'recordHash',
        (document ->> 'failedAt')::TIMESTAMPTZ, (document ->> 'idempotencyKey') || ':event');
    RETURN QUERY SELECT (document ->> 'recordHash')::CHAR(64), TRUE;
END;
$$;

CREATE OR REPLACE FUNCTION append_agent_improvement_canary_emergency_stop(
    p_document_json TEXT,
    p_document_hash CHAR(64)
)
RETURNS TABLE(stored_hash CHAR(64), created_new BOOLEAN)
LANGUAGE plpgsql
AS $$
DECLARE
    document JSONB;
    existing agent_improvement_canary_emergency_stops%ROWTYPE;
    v_id UUID;
    v_scope VARCHAR;
BEGIN
    IF p_document_json IS NULL
       OR encode(digest(convert_to(p_document_json, 'UTF8'), 'sha256'), 'hex') <> p_document_hash THEN
        RAISE EXCEPTION 'Canary emergency stop is corrupt' USING ERRCODE = '22023';
    END IF;
    document := p_document_json::JSONB;
    v_id := (document #>> '{verified,claim,stopId}')::UUID;
    v_scope := document #>> '{verified,claim,target,scope}';
    PERFORM pg_advisory_xact_lock(503);
    SELECT item.* INTO existing FROM agent_improvement_canary_emergency_stops item
    WHERE item.idempotency_key = document ->> 'idempotencyKey' FOR SHARE;
    IF existing.stop_id IS NOT NULL THEN
        IF existing.stop_id <> v_id OR existing.record_hash <> document ->> 'recordHash'
           OR existing.document_hash <> p_document_hash THEN
            RAISE EXCEPTION 'Canary emergency stop mismatch' USING ERRCODE = '23505';
        END IF;
        RETURN QUERY SELECT existing.record_hash, FALSE;
        RETURN;
    END IF;
    IF document #>> '{verified,claim,authorityRole}' <> 'ORCHESTRATION_ADMIN'
       OR document #>> '{verified,claim,payloadHash}' !~ '^[0-9a-f]{64}$'
       OR document #>> '{verified,verificationHash}' !~ '^[0-9a-f]{64}$'
       OR document ->> 'idempotencyKey' <> 'canary-stop:' || v_id || ':'
            || SUBSTRING(document #>> '{verified,claim,payloadHash}', 1, 16) THEN
        RAISE EXCEPTION 'Canary emergency stop lacks trusted authority' USING ERRCODE = '23514';
    END IF;
    INSERT INTO agent_improvement_canary_emergency_stops(
        stop_id, scope_type, tenant_id, project_id, candidate_id, admin_subject,
        payload_hash, verification_hash, record_hash, idempotency_key,
        document_hash, stop_json, effective_at
    ) VALUES (
        v_id, v_scope, NULLIF(document #>> '{verified,claim,target,tenantId}', ''),
        NULLIF(document #>> '{verified,claim,target,projectId}', '')::UUID,
        NULLIF(document #>> '{verified,claim,target,candidateId}', '')::UUID,
        document #>> '{verified,claim,adminSubject}', document #>> '{verified,claim,payloadHash}',
        document #>> '{verified,verificationHash}', document ->> 'recordHash',
        document ->> 'idempotencyKey', p_document_hash, p_document_json,
        (document ->> 'effectiveAt')::TIMESTAMPTZ
    );
    RETURN QUERY SELECT (document ->> 'recordHash')::CHAR(64), TRUE;
END;
$$;

CREATE OR REPLACE FUNCTION reject_agent_improvement_canary_mutation()
RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN
    RAISE EXCEPTION '% is append-only', TG_TABLE_NAME USING ERRCODE = '23514';
END;
$$;

CREATE TRIGGER trg_agent_improvement_canary_plan_update
BEFORE UPDATE ON agent_improvement_canary_plans
FOR EACH ROW EXECUTE FUNCTION reject_agent_improvement_canary_mutation();
CREATE TRIGGER trg_agent_improvement_canary_plan_delete
BEFORE DELETE ON agent_improvement_canary_plans
FOR EACH ROW EXECUTE FUNCTION reject_agent_improvement_canary_mutation();
CREATE TRIGGER trg_agent_improvement_canary_journal_update
BEFORE UPDATE ON agent_improvement_canary_journal
FOR EACH ROW EXECUTE FUNCTION reject_agent_improvement_canary_mutation();
CREATE TRIGGER trg_agent_improvement_canary_journal_delete
BEFORE DELETE ON agent_improvement_canary_journal
FOR EACH ROW EXECUTE FUNCTION reject_agent_improvement_canary_mutation();
CREATE TRIGGER trg_agent_improvement_canary_exposure_update
BEFORE UPDATE ON agent_improvement_canary_exposures
FOR EACH ROW EXECUTE FUNCTION reject_agent_improvement_canary_mutation();
CREATE TRIGGER trg_agent_improvement_canary_exposure_delete
BEFORE DELETE ON agent_improvement_canary_exposures
FOR EACH ROW EXECUTE FUNCTION reject_agent_improvement_canary_mutation();
CREATE TRIGGER trg_agent_improvement_canary_monitor_update
BEFORE UPDATE ON agent_improvement_canary_monitoring
FOR EACH ROW EXECUTE FUNCTION reject_agent_improvement_canary_mutation();
CREATE TRIGGER trg_agent_improvement_canary_monitor_delete
BEFORE DELETE ON agent_improvement_canary_monitoring
FOR EACH ROW EXECUTE FUNCTION reject_agent_improvement_canary_mutation();
CREATE TRIGGER trg_agent_improvement_canary_receipt_update
BEFORE UPDATE ON agent_improvement_canary_rollback_receipts
FOR EACH ROW EXECUTE FUNCTION reject_agent_improvement_canary_mutation();
CREATE TRIGGER trg_agent_improvement_canary_receipt_delete
BEFORE DELETE ON agent_improvement_canary_rollback_receipts
FOR EACH ROW EXECUTE FUNCTION reject_agent_improvement_canary_mutation();
CREATE TRIGGER trg_agent_improvement_canary_failure_update
BEFORE UPDATE ON agent_improvement_canary_rollback_failures
FOR EACH ROW EXECUTE FUNCTION reject_agent_improvement_canary_mutation();
CREATE TRIGGER trg_agent_improvement_canary_failure_delete
BEFORE DELETE ON agent_improvement_canary_rollback_failures
FOR EACH ROW EXECUTE FUNCTION reject_agent_improvement_canary_mutation();
CREATE TRIGGER trg_agent_improvement_canary_stop_update
BEFORE UPDATE ON agent_improvement_canary_emergency_stops
FOR EACH ROW EXECUTE FUNCTION reject_agent_improvement_canary_mutation();
CREATE TRIGGER trg_agent_improvement_canary_stop_delete
BEFORE DELETE ON agent_improvement_canary_emergency_stops
FOR EACH ROW EXECUTE FUNCTION reject_agent_improvement_canary_mutation();

COMMENT ON TABLE agent_improvement_canary_plans IS
    'Точный план пробного включения кандидата после независимой оценки и двух серверно проверенных подписей людей.';
COMMENT ON TABLE agent_improvement_canary_journal IS
    'Неизменяемая цепочка пути решения: оценка, подтверждение, использование, наблюдение и откат.';
COMMENT ON TABLE agent_improvement_canary_emergency_stops IS
    'Неотменяемые в этом контуре аварийные запреты; возврат требует нового отдельно рассмотренного плана.';
