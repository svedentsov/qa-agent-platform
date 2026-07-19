CREATE TABLE IF NOT EXISTS agent_improvement_canary_rollback_commands
(
    rollback_id      UUID PRIMARY KEY,
    plan_id          UUID                     NOT NULL
        REFERENCES agent_improvement_canary_plans(plan_id) ON DELETE RESTRICT,
    command_hash     CHAR(64)                 NOT NULL UNIQUE,
    idempotency_key  VARCHAR(220)             NOT NULL UNIQUE,
    document_hash    CHAR(64)                 NOT NULL,
    command_json     TEXT                     NOT NULL,
    requested_at     TIMESTAMP WITH TIME ZONE NOT NULL,
    recorded_at      TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT clock_timestamp(),
    CONSTRAINT chk_agent_canary_rollback_command_hashes CHECK (
        command_hash ~ '^[0-9a-f]{64}$' AND document_hash ~ '^[0-9a-f]{64}$'
    ),
    CONSTRAINT chk_agent_canary_rollback_command_document CHECK (
        document_hash = encode(digest(convert_to(command_json, 'UTF8'), 'sha256'), 'hex')
        AND command_json::JSONB ->> 'rollbackId' = rollback_id::TEXT
        AND command_json::JSONB ->> 'planId' = plan_id::TEXT
        AND command_json::JSONB ->> 'commandHash' = command_hash
        AND command_json::JSONB ->> 'idempotencyKey' = idempotency_key
    )
);

ALTER TABLE agent_improvement_canary_route_outcomes
    ADD COLUMN IF NOT EXISTS selected_version_ref VARCHAR(300)
        GENERATED ALWAYS AS (outcome_json::JSONB ->> 'selectedVersionRef') STORED;

ALTER TABLE agent_improvement_canary_route_outcomes
    DROP CONSTRAINT IF EXISTS chk_agent_canary_route_selected_version;
ALTER TABLE agent_improvement_canary_route_outcomes
    ADD CONSTRAINT chk_agent_canary_route_selected_version CHECK (
        selected_version_ref IS NOT NULL
        AND selected_version_ref ~ '^[a-z][a-z0-9+.-]*://[^[:space:]]+$'
    );

CREATE INDEX IF NOT EXISTS idx_agent_canary_route_selected_version
    ON agent_improvement_canary_route_outcomes(plan_id, selected_version_ref, recorded_at);

CREATE TABLE IF NOT EXISTS agent_improvement_canary_skill_executions
(
    plan_id                    UUID PRIMARY KEY
        REFERENCES agent_improvement_canary_plans(plan_id) ON DELETE RESTRICT,
    plan_hash                  CHAR(64)                 NOT NULL,
    candidate_id               UUID                     NOT NULL,
    skill_id                   UUID                     NOT NULL REFERENCES skills(id) ON DELETE RESTRICT,
    baseline_skill_version_id  UUID                     NOT NULL REFERENCES skill_versions(id) ON DELETE RESTRICT,
    candidate_skill_version_id UUID                     NOT NULL REFERENCES skill_versions(id) ON DELETE RESTRICT,
    candidate_artifact_hash    CHAR(64)                 NOT NULL,
    execution_hash             CHAR(64)                 NOT NULL UNIQUE,
    document_hash              CHAR(64)                 NOT NULL,
    execution_json             TEXT                     NOT NULL,
    recorded_at                TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT clock_timestamp(),
    CONSTRAINT chk_agent_canary_skill_execution_versions CHECK (
        baseline_skill_version_id <> candidate_skill_version_id
    ),
    CONSTRAINT chk_agent_canary_skill_execution_hashes CHECK (
        plan_hash ~ '^[0-9a-f]{64}$'
        AND candidate_artifact_hash ~ '^[0-9a-f]{64}$'
        AND execution_hash ~ '^[0-9a-f]{64}$'
        AND document_hash ~ '^[0-9a-f]{64}$'
    ),
    CONSTRAINT chk_agent_canary_skill_execution_document CHECK (
        document_hash = encode(digest(convert_to(execution_json, 'UTF8'), 'sha256'), 'hex')
        AND execution_json::JSONB ->> 'planId' = plan_id::TEXT
        AND execution_json::JSONB ->> 'planHash' = plan_hash
        AND execution_json::JSONB ->> 'candidateId' = candidate_id::TEXT
        AND execution_json::JSONB ->> 'skillId' = skill_id::TEXT
        AND execution_json::JSONB ->> 'baselineVersionId' = baseline_skill_version_id::TEXT
        AND execution_json::JSONB ->> 'candidateVersionId' = candidate_skill_version_id::TEXT
        AND execution_json::JSONB ->> 'candidateArtifactHash' = candidate_artifact_hash
        AND execution_json::JSONB ->> 'executionHash' = execution_hash
    )
);

CREATE TABLE IF NOT EXISTS agent_improvement_canary_rollback_recovery_claims
(
    claim_id       UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    rollback_id    UUID                     NOT NULL
        REFERENCES agent_improvement_canary_rollback_commands(rollback_id) ON DELETE RESTRICT,
    owner_id       VARCHAR(160)             NOT NULL,
    claimed_at     TIMESTAMP WITH TIME ZONE NOT NULL,
    lease_until    TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT chk_agent_canary_recovery_claim_time CHECK (lease_until > claimed_at)
);

CREATE INDEX IF NOT EXISTS idx_agent_canary_rollback_commands_pending
    ON agent_improvement_canary_rollback_commands(requested_at, rollback_id);
CREATE INDEX IF NOT EXISTS idx_agent_canary_recovery_claims_active
    ON agent_improvement_canary_rollback_recovery_claims(rollback_id, lease_until DESC);

CREATE OR REPLACE FUNCTION append_agent_improvement_canary_skill_execution(
    p_document_json TEXT,
    p_document_hash CHAR(64)
)
RETURNS TABLE(stored_hash CHAR(64), created_new BOOLEAN)
LANGUAGE plpgsql
AS $$
DECLARE
    document JSONB;
    plan agent_improvement_canary_plans%ROWTYPE;
    existing agent_improvement_canary_skill_executions%ROWTYPE;
    baseline_skill UUID;
    candidate_skill UUID;
BEGIN
    IF p_document_json IS NULL
       OR encode(digest(convert_to(p_document_json, 'UTF8'), 'sha256'), 'hex') <> p_document_hash THEN
        RAISE EXCEPTION 'Canary skill execution document is corrupt' USING ERRCODE = '22023';
    END IF;
    document := p_document_json::JSONB;
    PERFORM pg_advisory_xact_lock(hashtextextended(
        'canary-plan:' || (document ->> 'planId'), 503));
    PERFORM pg_advisory_xact_lock(hashtextextended(
        'canary-skill:' || (document ->> 'skillId'), 503));
    SELECT item.* INTO plan FROM agent_improvement_canary_plans item
    WHERE item.plan_id = (document ->> 'planId')::UUID FOR SHARE;
    SELECT version.skill_id INTO baseline_skill FROM skill_versions version
    WHERE version.id = (document ->> 'baselineVersionId')::UUID FOR SHARE;
    SELECT version.skill_id INTO candidate_skill FROM skill_versions version
    WHERE version.id = (document ->> 'candidateVersionId')::UUID FOR SHARE;
    IF plan.plan_id IS NULL OR plan.plan_hash <> document ->> 'planHash'
       OR plan.candidate_id::TEXT <> document ->> 'candidateId'
       OR plan.candidate_artifact_hash <> document ->> 'candidateArtifactHash'
       OR baseline_skill IS NULL OR candidate_skill IS NULL
       OR baseline_skill <> (document ->> 'skillId')::UUID
       OR candidate_skill <> (document ->> 'skillId')::UUID
       OR document ->> 'baselineVersionId' = document ->> 'candidateVersionId' THEN
        RAISE EXCEPTION 'Canary skill execution is not bound to exact artifacts' USING ERRCODE = '23514';
    END IF;
    IF EXISTS (
        SELECT 1
        FROM agent_improvement_canary_skill_executions execution
        JOIN agent_improvement_canary_plans active_plan ON active_plan.plan_id = execution.plan_id
        WHERE execution.skill_id = (document ->> 'skillId')::UUID
          AND execution.plan_id <> plan.plan_id
          AND active_plan.cohort_ends_at > clock_timestamp()
          AND NOT EXISTS (
              SELECT 1 FROM agent_improvement_canary_journal event
              WHERE event.plan_id = active_plan.plan_id
                AND event.event_type IN ('ROLLBACK_REQUESTED', 'ROLLBACK_COMPLETED')
          )
    ) THEN
        RAISE EXCEPTION 'Another active canary already owns this skill' USING ERRCODE = '23505';
    END IF;
    SELECT item.* INTO existing FROM agent_improvement_canary_skill_executions item
    WHERE item.plan_id = plan.plan_id FOR SHARE;
    IF existing.plan_id IS NOT NULL THEN
        IF existing.execution_hash <> document ->> 'executionHash'
           OR existing.document_hash <> p_document_hash THEN
            RAISE EXCEPTION 'Canary skill execution replay mismatch' USING ERRCODE = '23505';
        END IF;
        RETURN QUERY SELECT existing.execution_hash, FALSE;
        RETURN;
    END IF;
    INSERT INTO agent_improvement_canary_skill_executions(
        plan_id, plan_hash, candidate_id, skill_id, baseline_skill_version_id,
        candidate_skill_version_id, candidate_artifact_hash, execution_hash,
        document_hash, execution_json
    ) VALUES (
        plan.plan_id, document ->> 'planHash', (document ->> 'candidateId')::UUID,
        (document ->> 'skillId')::UUID, (document ->> 'baselineVersionId')::UUID,
        (document ->> 'candidateVersionId')::UUID, document ->> 'candidateArtifactHash',
        document ->> 'executionHash', p_document_hash, p_document_json
    );
    RETURN QUERY SELECT (document ->> 'executionHash')::CHAR(64), TRUE;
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
    existing agent_improvement_canary_rollback_commands%ROWTYPE;
    command_created BOOLEAN := FALSE;
BEGIN
    IF p_document_json IS NULL
       OR encode(digest(convert_to(p_document_json, 'UTF8'), 'sha256'), 'hex') <> p_document_hash THEN
        RAISE EXCEPTION 'Canary rollback command is corrupt' USING ERRCODE = '22023';
    END IF;
    document := p_document_json::JSONB;
    PERFORM pg_advisory_xact_lock(hashtextextended(
        'canary-plan:' || (document ->> 'planId'), 503));
    SELECT item.* INTO plan FROM agent_improvement_canary_plans item
    WHERE item.plan_id = (document ->> 'planId')::UUID FOR SHARE;
    IF plan.plan_id IS NULL OR document ->> 'planHash' <> plan.plan_hash
       OR document ->> 'candidateId' <> plan.candidate_id::TEXT
       OR document ->> 'candidateVersionRef' <> plan.candidate_version_ref
       OR document ->> 'baselineVersionRef' <> plan.baseline_version_ref THEN
        RAISE EXCEPTION 'Canary rollback command is not bound to the plan' USING ERRCODE = '23514';
    END IF;

    SELECT item.* INTO existing
    FROM agent_improvement_canary_rollback_commands item
    WHERE item.rollback_id = (document ->> 'rollbackId')::UUID FOR SHARE;
    IF existing.rollback_id IS NOT NULL THEN
        IF existing.command_hash <> document ->> 'commandHash'
           OR existing.document_hash <> p_document_hash
           OR existing.idempotency_key <> document ->> 'idempotencyKey' THEN
            RAISE EXCEPTION 'Canary rollback command replay mismatch' USING ERRCODE = '23505';
        END IF;
    ELSE
        INSERT INTO agent_improvement_canary_rollback_commands(
            rollback_id, plan_id, command_hash, idempotency_key,
            document_hash, command_json, requested_at
        ) VALUES (
            (document ->> 'rollbackId')::UUID, plan.plan_id, document ->> 'commandHash',
            document ->> 'idempotencyKey', p_document_hash, p_document_json,
            (document ->> 'requestedAt')::TIMESTAMPTZ
        );
        INSERT INTO agent_improvement_canary_rollback_recovery_claims(
            rollback_id, owner_id, claimed_at, lease_until
        ) VALUES (
            (document ->> 'rollbackId')::UUID, 'inline-canary-rollback',
            clock_timestamp(), clock_timestamp() + INTERVAL '5 minutes'
        );
        command_created := TRUE;
    END IF;

    RETURN QUERY SELECT event.stored_sequence, event.stored_hash,
        event.created_new OR command_created
    FROM append_agent_improvement_canary_journal_event(
        (document ->> 'rollbackId')::UUID, plan.plan_id, 'ROLLBACK_REQUESTED',
        document ->> 'reason', 'rollback://command/' || (document ->> 'rollbackId'),
        document ->> 'commandHash', (document ->> 'requestedAt')::TIMESTAMPTZ,
        document ->> 'idempotencyKey'
    ) event;
END;
$$;

CREATE OR REPLACE FUNCTION claim_pending_agent_improvement_canary_rollbacks(
    p_owner_id VARCHAR,
    p_limit INTEGER,
    p_lease_seconds INTEGER
)
RETURNS TABLE(command_json TEXT)
LANGUAGE plpgsql
AS $$
DECLARE
    pending agent_improvement_canary_rollback_commands%ROWTYPE;
    claimed_at TIMESTAMP WITH TIME ZONE := clock_timestamp();
BEGIN
    IF p_owner_id IS NULL OR btrim(p_owner_id) = '' OR length(p_owner_id) > 160
       OR p_limit < 1 OR p_limit > 200
       OR p_lease_seconds < 5 OR p_lease_seconds > 3600 THEN
        RAISE EXCEPTION 'Invalid canary rollback recovery claim' USING ERRCODE = '22023';
    END IF;
    FOR pending IN
        SELECT command.*
        FROM agent_improvement_canary_rollback_commands command
        WHERE NOT EXISTS (
            SELECT 1 FROM agent_improvement_canary_rollback_receipts receipt
            WHERE receipt.rollback_id = command.rollback_id
        )
          AND NOT EXISTS (
            SELECT 1 FROM agent_improvement_canary_rollback_recovery_claims claim
            WHERE claim.rollback_id = command.rollback_id AND claim.lease_until > claimed_at
        )
        ORDER BY command.requested_at, command.rollback_id
        LIMIT p_limit
        FOR UPDATE SKIP LOCKED
    LOOP
        INSERT INTO agent_improvement_canary_rollback_recovery_claims(
            rollback_id, owner_id, claimed_at, lease_until
        ) VALUES (
            pending.rollback_id, btrim(p_owner_id), claimed_at,
            claimed_at + make_interval(secs => p_lease_seconds)
        );
        command_json := pending.command_json;
        RETURN NEXT;
    END LOOP;
END;
$$;

CREATE OR REPLACE FUNCTION ensure_skill_runtime_candidate_version(
    p_version_id UUID,
    p_skill_id UUID,
    p_baseline_version_id UUID,
    p_summary VARCHAR,
    p_skill_md TEXT,
    p_content_hash VARCHAR,
    p_validation_status VARCHAR,
    p_validation_errors TEXT,
    p_source_snapshot TEXT
)
RETURNS TABLE(version_id UUID)
LANGUAGE plpgsql
AS $$
DECLARE
    current_version UUID;
    existing skill_versions%ROWTYPE;
    next_version INTEGER;
BEGIN
    IF p_version_id IS NULL OR p_skill_id IS NULL OR p_baseline_version_id IS NULL
       OR p_skill_md IS NULL OR p_content_hash !~ '^[0-9a-f]{64}$'
       OR p_validation_status NOT IN ('valid', 'warning')
       OR jsonb_typeof(p_validation_errors::JSONB) <> 'array'
       OR jsonb_typeof(p_source_snapshot::JSONB) <> 'object' THEN
        RAISE EXCEPTION 'Invalid runtime candidate skill version' USING ERRCODE = '22023';
    END IF;
    PERFORM pg_advisory_xact_lock(hashtextextended('skill:' || p_skill_id::TEXT, 503));
    SELECT skill.current_version_id INTO current_version
    FROM skills skill WHERE skill.id = p_skill_id FOR SHARE;
    IF current_version IS NULL OR current_version <> p_baseline_version_id THEN
        RAISE EXCEPTION 'Runtime candidate baseline is stale' USING ERRCODE = '23514';
    END IF;
    SELECT item.* INTO existing FROM skill_versions item WHERE item.id = p_version_id FOR SHARE;
    IF existing.id IS NOT NULL THEN
        IF existing.skill_id <> p_skill_id OR existing.skill_md <> p_skill_md
           OR existing.content_hash <> p_content_hash
           OR existing.validation_status <> p_validation_status
           OR existing.validation_errors <> p_validation_errors::JSONB
           OR existing.source_snapshot <> p_source_snapshot::JSONB THEN
            RAISE EXCEPTION 'Runtime candidate skill version replay mismatch' USING ERRCODE = '23505';
        END IF;
        RETURN QUERY SELECT existing.id;
        RETURN;
    END IF;
    SELECT COALESCE(MAX(item.version_number), 0) + 1 INTO next_version
    FROM skill_versions item WHERE item.skill_id = p_skill_id;
    INSERT INTO skill_versions(
        id, skill_id, version_number, summary, skill_md, content_hash,
        validation_status, validation_errors, source_snapshot, created_by
    ) VALUES (
        p_version_id, p_skill_id, next_version, left(COALESCE(p_summary, ''), 500),
        p_skill_md, p_content_hash, p_validation_status, p_validation_errors::JSONB,
        p_source_snapshot::JSONB, 'agent-learning-canary'
    );
    RETURN QUERY SELECT p_version_id;
END;
$$;

CREATE OR REPLACE FUNCTION reject_agent_improvement_canary_recovery_mutation()
RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN
    RAISE EXCEPTION 'Canary rollback recovery evidence is append-only' USING ERRCODE = '55000';
END;
$$;

CREATE TRIGGER trg_agent_canary_rollback_command_update
BEFORE UPDATE ON agent_improvement_canary_rollback_commands
FOR EACH ROW EXECUTE FUNCTION reject_agent_improvement_canary_recovery_mutation();
CREATE TRIGGER trg_agent_canary_skill_execution_update
BEFORE UPDATE ON agent_improvement_canary_skill_executions
FOR EACH ROW EXECUTE FUNCTION reject_agent_improvement_canary_recovery_mutation();
CREATE TRIGGER trg_agent_canary_skill_execution_delete
BEFORE DELETE ON agent_improvement_canary_skill_executions
FOR EACH ROW EXECUTE FUNCTION reject_agent_improvement_canary_recovery_mutation();
CREATE TRIGGER trg_agent_canary_rollback_command_delete
BEFORE DELETE ON agent_improvement_canary_rollback_commands
FOR EACH ROW EXECUTE FUNCTION reject_agent_improvement_canary_recovery_mutation();
CREATE TRIGGER trg_agent_canary_recovery_claim_update
BEFORE UPDATE ON agent_improvement_canary_rollback_recovery_claims
FOR EACH ROW EXECUTE FUNCTION reject_agent_improvement_canary_recovery_mutation();
CREATE TRIGGER trg_agent_canary_recovery_claim_delete
BEFORE DELETE ON agent_improvement_canary_rollback_recovery_claims
FOR EACH ROW EXECUTE FUNCTION reject_agent_improvement_canary_recovery_mutation();

COMMENT ON TABLE agent_improvement_canary_rollback_commands IS
    'Полные неизменяемые команды отката, достаточные для восстановления после перезапуска.';
COMMENT ON TABLE agent_improvement_canary_rollback_recovery_claims IS
    'Неизменяемые ограниченные по времени права одного восстановителя на повтор команды отката.';
COMMENT ON TABLE agent_improvement_canary_skill_executions IS
    'Точное соответствие проверяемого плана двум неизменяемым версиям исполняемого навыка.';
