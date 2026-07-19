CREATE TABLE IF NOT EXISTS agent_improvement_canary_authority_receipts
(
    receipt_id       VARCHAR(200) PRIMARY KEY,
    receipt_kind     VARCHAR(32)              NOT NULL,
    operation_id     UUID                     NOT NULL,
    candidate_id     UUID,
    tenant_id        VARCHAR(120),
    project_id       UUID,
    authority_role   VARCHAR(80)              NOT NULL,
    subject_id       VARCHAR(160)             NOT NULL,
    payload_hash     CHAR(64)                 NOT NULL,
    issued_at        TIMESTAMP WITH TIME ZONE NOT NULL,
    expires_at       TIMESTAMP WITH TIME ZONE,
    receipt_hash     CHAR(64)                 NOT NULL UNIQUE,
    document_hash    CHAR(64)                 NOT NULL,
    receipt_json     TEXT                     NOT NULL,
    created_at       TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_agent_canary_authority_subject
        UNIQUE (receipt_kind, operation_id, authority_role, subject_id),
    CONSTRAINT chk_agent_canary_authority_kind
        CHECK (receipt_kind IN ('HUMAN_APPROVAL', 'EMERGENCY_STOP')),
    CONSTRAINT chk_agent_canary_authority_hashes
        CHECK (payload_hash ~ '^[0-9a-f]{64}$'
            AND receipt_hash ~ '^[0-9a-f]{64}$'
            AND document_hash ~ '^[0-9a-f]{64}$'),
    CONSTRAINT chk_agent_canary_authority_time
        CHECK (expires_at IS NULL OR expires_at > issued_at),
    CONSTRAINT chk_agent_canary_authority_document_hash
        CHECK (document_hash = encode(digest(convert_to(receipt_json, 'UTF8'), 'sha256'), 'hex')),
    CONSTRAINT chk_agent_canary_authority_binding CHECK (
        receipt_json::JSONB ->> 'receiptId' = receipt_id
        AND receipt_json::JSONB ->> 'kind' = receipt_kind
        AND receipt_json::JSONB ->> 'operationId' = operation_id::TEXT
        AND receipt_json::JSONB ->> 'authorityRole' = authority_role
        AND receipt_json::JSONB ->> 'subject' = subject_id
        AND receipt_json::JSONB ->> 'payloadHash' = payload_hash
        AND receipt_json::JSONB ->> 'receiptHash' = receipt_hash
    )
);

CREATE TABLE IF NOT EXISTS agent_improvement_canary_route_outcomes
(
    outcome_id          UUID PRIMARY KEY,
    exposure_id         UUID                     NOT NULL UNIQUE,
    plan_id             UUID                     NOT NULL REFERENCES agent_improvement_canary_plans (plan_id),
    plan_hash           CHAR(64)                 NOT NULL,
    route_arm           VARCHAR(16)              NOT NULL,
    admission_decision  VARCHAR(40)              NOT NULL,
    successful          BOOLEAN                  NOT NULL,
    latency_millis      BIGINT                   NOT NULL,
    quality_basis_points INTEGER                 NOT NULL,
    critical_incident   BOOLEAN                  NOT NULL,
    started_at          TIMESTAMP WITH TIME ZONE NOT NULL,
    completed_at        TIMESTAMP WITH TIME ZONE NOT NULL,
    recorded_at         TIMESTAMP WITH TIME ZONE NOT NULL,
    outcome_hash        CHAR(64)                 NOT NULL UNIQUE,
    document_hash       CHAR(64)                 NOT NULL,
    outcome_json        TEXT                     NOT NULL,
    CONSTRAINT chk_agent_canary_route_arm CHECK (route_arm IN ('CONTROL', 'CANARY')),
    CONSTRAINT chk_agent_canary_route_metrics CHECK (
        latency_millis BETWEEN 0 AND 86400000
        AND quality_basis_points BETWEEN 0 AND 10000
        AND completed_at >= started_at
        AND recorded_at >= completed_at
    ),
    CONSTRAINT chk_agent_canary_route_hashes CHECK (
        plan_hash ~ '^[0-9a-f]{64}$'
        AND outcome_hash ~ '^[0-9a-f]{64}$'
        AND document_hash ~ '^[0-9a-f]{64}$'
    ),
    CONSTRAINT chk_agent_canary_route_document_hash
        CHECK (document_hash = encode(digest(convert_to(outcome_json, 'UTF8'), 'sha256'), 'hex')),
    CONSTRAINT chk_agent_canary_route_binding CHECK (
        outcome_json::JSONB ->> 'outcomeId' = outcome_id::TEXT
        AND outcome_json::JSONB ->> 'exposureId' = exposure_id::TEXT
        AND outcome_json::JSONB ->> 'planId' = plan_id::TEXT
        AND outcome_json::JSONB ->> 'planHash' = plan_hash
        AND outcome_json::JSONB ->> 'arm' = route_arm
        AND outcome_json::JSONB ->> 'admissionDecision' = admission_decision
        AND outcome_json::JSONB ->> 'outcomeHash' = outcome_hash
    )
);

CREATE INDEX IF NOT EXISTS idx_agent_canary_route_outcomes_window
    ON agent_improvement_canary_route_outcomes (plan_id, recorded_at, outcome_id);

CREATE OR REPLACE FUNCTION append_agent_improvement_canary_authority_receipt(
    p_receipt_json TEXT,
    p_document_hash CHAR(64)
)
RETURNS TABLE (receipt_json TEXT)
LANGUAGE plpgsql
AS
$$
DECLARE
    document JSONB;
    existing agent_improvement_canary_authority_receipts%ROWTYPE;
BEGIN
    IF p_receipt_json IS NULL OR p_document_hash !~ '^[0-9a-f]{64}$'
       OR p_document_hash <> encode(digest(convert_to(p_receipt_json, 'UTF8'), 'sha256'), 'hex') THEN
        RAISE EXCEPTION 'Canary authority receipt document is corrupt' USING ERRCODE = '22023';
    END IF;
    document := p_receipt_json::JSONB;

    SELECT item.* INTO existing
    FROM agent_improvement_canary_authority_receipts item
    WHERE item.receipt_kind = document ->> 'kind'
      AND item.operation_id = (document ->> 'operationId')::UUID
      AND item.authority_role = document ->> 'authorityRole'
      AND item.subject_id = document ->> 'subject'
    FOR SHARE;

    IF existing.receipt_id IS NOT NULL THEN
        IF existing.payload_hash <> document ->> 'payloadHash'
           OR existing.receipt_hash <> document ->> 'receiptHash' THEN
            RAISE EXCEPTION 'Canary authority receipt replay mismatch' USING ERRCODE = '23505';
        END IF;
        RETURN QUERY SELECT existing.receipt_json;
        RETURN;
    END IF;

    INSERT INTO agent_improvement_canary_authority_receipts(
        receipt_id, receipt_kind, operation_id, candidate_id, tenant_id, project_id,
        authority_role, subject_id, payload_hash, issued_at, expires_at,
        receipt_hash, document_hash, receipt_json
    ) VALUES (
        document ->> 'receiptId', document ->> 'kind', (document ->> 'operationId')::UUID,
        NULLIF(document ->> 'candidateId', '')::UUID, NULLIF(document ->> 'tenantId', ''),
        NULLIF(document ->> 'projectId', '')::UUID, document ->> 'authorityRole',
        document ->> 'subject', document ->> 'payloadHash',
        (document ->> 'issuedAt')::TIMESTAMPTZ, NULLIF(document ->> 'expiresAt', '')::TIMESTAMPTZ,
        document ->> 'receiptHash', p_document_hash, p_receipt_json
    );
    RETURN QUERY SELECT p_receipt_json;
END;
$$;

CREATE OR REPLACE FUNCTION append_agent_improvement_canary_route_outcome(
    p_outcome_json TEXT,
    p_document_hash CHAR(64)
)
RETURNS TABLE (outcome_json TEXT)
LANGUAGE plpgsql
AS
$$
DECLARE
    document JSONB;
    existing agent_improvement_canary_route_outcomes%ROWTYPE;
    expected_plan_hash CHAR(64);
BEGIN
    IF p_outcome_json IS NULL OR p_document_hash !~ '^[0-9a-f]{64}$'
       OR p_document_hash <> encode(digest(convert_to(p_outcome_json, 'UTF8'), 'sha256'), 'hex') THEN
        RAISE EXCEPTION 'Canary route outcome document is corrupt' USING ERRCODE = '22023';
    END IF;
    document := p_outcome_json::JSONB;

    SELECT item.* INTO existing FROM agent_improvement_canary_route_outcomes item
    WHERE item.exposure_id = (document ->> 'exposureId')::UUID FOR SHARE;
    IF existing.outcome_id IS NOT NULL THEN
        IF existing.outcome_hash <> document ->> 'outcomeHash' THEN
            RAISE EXCEPTION 'Canary route outcome replay mismatch' USING ERRCODE = '23505';
        END IF;
        RETURN QUERY SELECT existing.outcome_json;
        RETURN;
    END IF;

    SELECT plan.plan_hash INTO expected_plan_hash
    FROM agent_improvement_canary_plans plan
    WHERE plan.plan_id = (document ->> 'planId')::UUID FOR SHARE;
    IF expected_plan_hash IS NULL OR expected_plan_hash <> document ->> 'planHash' THEN
        RAISE EXCEPTION 'Canary route outcome is not bound to its plan' USING ERRCODE = '23514';
    END IF;
    IF document ->> 'arm' = 'CANARY' AND NOT EXISTS (
        SELECT 1 FROM agent_improvement_canary_exposures exposure
        WHERE exposure.exposure_id = (document ->> 'exposureId')::UUID
          AND exposure.plan_id = (document ->> 'planId')::UUID
          AND exposure.decision = 'ADMITTED'
    ) THEN
        RAISE EXCEPTION 'Canary arm lacks an admitted exposure receipt' USING ERRCODE = '23514';
    END IF;

    INSERT INTO agent_improvement_canary_route_outcomes(
        outcome_id, exposure_id, plan_id, plan_hash, route_arm, admission_decision,
        successful, latency_millis, quality_basis_points, critical_incident,
        started_at, completed_at, recorded_at, outcome_hash, document_hash, outcome_json
    ) VALUES (
        (document ->> 'outcomeId')::UUID, (document ->> 'exposureId')::UUID,
        (document ->> 'planId')::UUID, document ->> 'planHash', document ->> 'arm',
        document ->> 'admissionDecision', (document ->> 'successful')::BOOLEAN,
        (document ->> 'latencyMillis')::BIGINT, (document ->> 'qualityBasisPoints')::INTEGER,
        (document ->> 'criticalIncident')::BOOLEAN, (document ->> 'startedAt')::TIMESTAMPTZ,
        (document ->> 'completedAt')::TIMESTAMPTZ, (document ->> 'recordedAt')::TIMESTAMPTZ,
        document ->> 'outcomeHash', p_document_hash, p_outcome_json
    );
    RETURN QUERY SELECT p_outcome_json;
END;
$$;

CREATE OR REPLACE FUNCTION reject_agent_improvement_canary_operational_mutation()
RETURNS TRIGGER LANGUAGE plpgsql AS
$$
BEGIN
    RAISE EXCEPTION 'Operational canary evidence is append-only' USING ERRCODE = '55000';
END;
$$;

CREATE TRIGGER trg_agent_canary_authority_update
BEFORE UPDATE ON agent_improvement_canary_authority_receipts
FOR EACH ROW EXECUTE FUNCTION reject_agent_improvement_canary_operational_mutation();
CREATE TRIGGER trg_agent_canary_authority_delete
BEFORE DELETE ON agent_improvement_canary_authority_receipts
FOR EACH ROW EXECUTE FUNCTION reject_agent_improvement_canary_operational_mutation();
CREATE TRIGGER trg_agent_canary_route_outcome_update
BEFORE UPDATE ON agent_improvement_canary_route_outcomes
FOR EACH ROW EXECUTE FUNCTION reject_agent_improvement_canary_operational_mutation();
CREATE TRIGGER trg_agent_canary_route_outcome_delete
BEFORE DELETE ON agent_improvement_canary_route_outcomes
FOR EACH ROW EXECUTE FUNCTION reject_agent_improvement_canary_operational_mutation();
