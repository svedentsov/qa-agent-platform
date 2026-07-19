CREATE EXTENSION IF NOT EXISTS pgcrypto;

CREATE TABLE IF NOT EXISTS agent_legacy_retirement_registries
(
    registry_hash    CHAR(64) PRIMARY KEY,
    registry_version VARCHAR(120)             NOT NULL,
    completeness     VARCHAR(24)              NOT NULL,
    document_hash    CHAR(64)                 NOT NULL UNIQUE,
    registry_json    TEXT                     NOT NULL,
    created_at       TIMESTAMP WITH TIME ZONE NOT NULL,
    recorded_at      TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT clock_timestamp(),
    CONSTRAINT chk_agent_legacy_registry_hashes CHECK (
        registry_hash ~ '^[0-9a-f]{64}$' AND document_hash ~ '^[0-9a-f]{64}$'
    ),
    CONSTRAINT chk_agent_legacy_registry_completeness CHECK (
        completeness IN ('INCOMPLETE', 'COMPLETE')
    ),
    CONSTRAINT chk_agent_legacy_registry_document CHECK (
        document_hash = encode(digest(convert_to(registry_json, 'UTF8'), 'sha256'), 'hex')
    ),
    CONSTRAINT chk_agent_legacy_registry_binding CHECK (
        registry_json::JSONB ->> 'manifestHash' = registry_hash
        AND registry_json::JSONB ->> 'version' = registry_version
        AND registry_json::JSONB ->> 'completeness' = completeness
        AND (registry_json::JSONB ->> 'createdAt')::TIMESTAMP WITH TIME ZONE = created_at
        AND jsonb_typeof(registry_json::JSONB -> 'entries') = 'array'
        AND jsonb_array_length(registry_json::JSONB -> 'entries') > 0
    )
);

CREATE TABLE IF NOT EXISTS agent_legacy_traffic_events
(
    event_id         UUID PRIMARY KEY,
    registry_hash    CHAR(64)                 NOT NULL
        REFERENCES agent_legacy_retirement_registries(registry_hash) ON DELETE RESTRICT,
    entrypoint_id    VARCHAR(180)              NOT NULL,
    probe_id         VARCHAR(180)              NOT NULL,
    consumer_hash    CHAR(64)                 NOT NULL,
    correlation_hash CHAR(64)                 NOT NULL,
    occurred_at      TIMESTAMP WITH TIME ZONE NOT NULL,
    idempotency_key  VARCHAR(220)              NOT NULL,
    recorded_at      TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT clock_timestamp(),
    CONSTRAINT uq_agent_legacy_traffic_replay UNIQUE (registry_hash, idempotency_key),
    CONSTRAINT chk_agent_legacy_traffic_hashes CHECK (
        registry_hash ~ '^[0-9a-f]{64}$'
        AND consumer_hash ~ '^[0-9a-f]{64}$'
        AND correlation_hash ~ '^[0-9a-f]{64}$'
    ),
    CONSTRAINT chk_agent_legacy_traffic_time CHECK (
        occurred_at <= recorded_at + INTERVAL '5 seconds'
        AND occurred_at >= recorded_at - INTERVAL '10 minutes'
    )
);

CREATE TABLE IF NOT EXISTS agent_legacy_traffic_coverage
(
    interval_id      UUID PRIMARY KEY,
    registry_hash    CHAR(64)                 NOT NULL
        REFERENCES agent_legacy_retirement_registries(registry_hash) ON DELETE RESTRICT,
    entrypoint_id    VARCHAR(180)              NOT NULL,
    probe_id         VARCHAR(180)              NOT NULL,
    probe_version    VARCHAR(120)              NOT NULL,
    started_at       TIMESTAMP WITH TIME ZONE NOT NULL,
    ended_at         TIMESTAMP WITH TIME ZONE NOT NULL,
    coverage_status  VARCHAR(24)              NOT NULL,
    failed_event_count BIGINT                 NOT NULL,
    idempotency_key  VARCHAR(220)              NOT NULL,
    recorded_at      TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT clock_timestamp(),
    CONSTRAINT uq_agent_legacy_coverage_replay UNIQUE (registry_hash, idempotency_key),
    CONSTRAINT chk_agent_legacy_coverage_hash CHECK (registry_hash ~ '^[0-9a-f]{64}$'),
    CONSTRAINT chk_agent_legacy_coverage_status CHECK (
        coverage_status IN ('COMPLETE', 'INCOMPLETE', 'UNKNOWN')
        AND failed_event_count >= 0
        AND (coverage_status <> 'COMPLETE' OR failed_event_count = 0)
    ),
    CONSTRAINT chk_agent_legacy_coverage_interval CHECK (
        ended_at > started_at
        AND ended_at - started_at <= INTERVAL '10 minutes'
        AND ended_at <= recorded_at + INTERVAL '5 seconds'
        AND ended_at >= recorded_at - INTERVAL '10 minutes'
        AND started_at >= recorded_at - INTERVAL '20 minutes'
    )
);

CREATE TABLE IF NOT EXISTS agent_legacy_consumer_inventories
(
    snapshot_id       UUID PRIMARY KEY,
    registry_hash     CHAR(64)                 NOT NULL
        REFERENCES agent_legacy_retirement_registries(registry_hash) ON DELETE RESTRICT,
    source_revision   VARCHAR(180)              NOT NULL,
    inventory_status  VARCHAR(24)              NOT NULL,
    observed_at       TIMESTAMP WITH TIME ZONE NOT NULL,
    snapshot_hash     CHAR(64)                 NOT NULL UNIQUE,
    document_hash     CHAR(64)                 NOT NULL UNIQUE,
    inventory_json    TEXT                     NOT NULL,
    recorded_at       TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT clock_timestamp(),
    CONSTRAINT chk_agent_legacy_inventory_status CHECK (
        inventory_status IN ('UNKNOWN', 'INCOMPLETE', 'COMPLETE')
    ),
    CONSTRAINT chk_agent_legacy_inventory_hashes CHECK (
        registry_hash ~ '^[0-9a-f]{64}$'
        AND snapshot_hash ~ '^[0-9a-f]{64}$'
        AND document_hash ~ '^[0-9a-f]{64}$'
    ),
    CONSTRAINT chk_agent_legacy_inventory_time CHECK (
        observed_at <= recorded_at + INTERVAL '5 minutes'
        AND observed_at >= recorded_at - INTERVAL '24 hours'
    ),
    CONSTRAINT chk_agent_legacy_inventory_document CHECK (
        document_hash = encode(digest(convert_to(inventory_json, 'UTF8'), 'sha256'), 'hex')
    ),
    CONSTRAINT chk_agent_legacy_inventory_binding CHECK (
        inventory_json::JSONB ->> 'snapshotId' = snapshot_id::TEXT
        AND inventory_json::JSONB ->> 'registryHash' = registry_hash
        AND inventory_json::JSONB ->> 'sourceRevision' = source_revision
        AND inventory_json::JSONB ->> 'status' = inventory_status
        AND inventory_json::JSONB ->> 'snapshotHash' = snapshot_hash
        AND (inventory_json::JSONB ->> 'observedAt')::TIMESTAMP WITH TIME ZONE = observed_at
        AND jsonb_typeof(inventory_json::JSONB -> 'coveredEntrypointIds') = 'array'
        AND jsonb_typeof(inventory_json::JSONB -> 'consumers') = 'array'
    )
);

CREATE TABLE IF NOT EXISTS agent_legacy_closure_evidence
(
    closure_id          UUID PRIMARY KEY,
    registry_hash       CHAR(64)                 NOT NULL
        REFERENCES agent_legacy_retirement_registries(registry_hash) ON DELETE RESTRICT,
    compatibility_state VARCHAR(24)              NOT NULL,
    rollback_state      VARCHAR(24)              NOT NULL,
    decision_reference  VARCHAR(300)             NOT NULL,
    decision_hash       CHAR(64)                 NOT NULL,
    decided_at          TIMESTAMP WITH TIME ZONE NOT NULL,
    evidence_hash       CHAR(64)                 NOT NULL UNIQUE,
    idempotency_key     VARCHAR(220)              NOT NULL,
    document_hash       CHAR(64)                 NOT NULL UNIQUE,
    closure_json        TEXT                     NOT NULL,
    recorded_at         TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT clock_timestamp(),
    CONSTRAINT uq_agent_legacy_closure_replay UNIQUE (registry_hash, idempotency_key),
    CONSTRAINT chk_agent_legacy_closure_states CHECK (
        compatibility_state IN ('UNKNOWN', 'OPEN', 'CLOSED')
        AND rollback_state IN ('UNKNOWN', 'OPEN', 'CLOSED')
    ),
    CONSTRAINT chk_agent_legacy_closure_hashes CHECK (
        registry_hash ~ '^[0-9a-f]{64}$'
        AND decision_hash ~ '^[0-9a-f]{64}$'
        AND evidence_hash ~ '^[0-9a-f]{64}$'
        AND document_hash ~ '^[0-9a-f]{64}$'
    ),
    CONSTRAINT chk_agent_legacy_closure_document CHECK (
        document_hash = encode(digest(convert_to(closure_json, 'UTF8'), 'sha256'), 'hex')
    ),
    CONSTRAINT chk_agent_legacy_closure_binding CHECK (
        closure_json::JSONB ->> 'closureId' = closure_id::TEXT
        AND closure_json::JSONB ->> 'registryHash' = registry_hash
        AND closure_json::JSONB ->> 'compatibilityWindow' = compatibility_state
        AND closure_json::JSONB ->> 'rollbackWindow' = rollback_state
        AND closure_json::JSONB ->> 'decisionReference' = decision_reference
        AND closure_json::JSONB ->> 'decisionHash' = decision_hash
        AND closure_json::JSONB ->> 'evidenceHash' = evidence_hash
        AND closure_json::JSONB ->> 'idempotencyKey' = idempotency_key
        AND (closure_json::JSONB ->> 'decidedAt')::TIMESTAMP WITH TIME ZONE = decided_at
    )
);

CREATE TABLE IF NOT EXISTS agent_legacy_retirement_assessments
(
    assessment_id         UUID PRIMARY KEY,
    registry_hash         CHAR(64)                 NOT NULL
        REFERENCES agent_legacy_retirement_registries(registry_hash) ON DELETE RESTRICT,
    source_revision       VARCHAR(180)              NOT NULL,
    consumer_snapshot_hash CHAR(64),
    closure_evidence_hash CHAR(64),
    evidence_cutoff       TIMESTAMP WITH TIME ZONE NOT NULL,
    evaluated_at          TIMESTAMP WITH TIME ZONE NOT NULL,
    verdict               VARCHAR(40)              NOT NULL,
    assessment_hash       CHAR(64)                 NOT NULL UNIQUE,
    document_hash         CHAR(64)                 NOT NULL UNIQUE,
    assessment_json       TEXT                     NOT NULL,
    recorded_at           TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT clock_timestamp(),
    CONSTRAINT chk_agent_legacy_assessment_verdict CHECK (
        verdict IN ('BLOCKED', 'READY_FOR_HUMAN_REVIEW')
    ),
    CONSTRAINT chk_agent_legacy_assessment_hashes CHECK (
        registry_hash ~ '^[0-9a-f]{64}$'
        AND (consumer_snapshot_hash IS NULL OR consumer_snapshot_hash ~ '^[0-9a-f]{64}$')
        AND (closure_evidence_hash IS NULL OR closure_evidence_hash ~ '^[0-9a-f]{64}$')
        AND assessment_hash ~ '^[0-9a-f]{64}$'
        AND document_hash ~ '^[0-9a-f]{64}$'
    ),
    CONSTRAINT chk_agent_legacy_assessment_time CHECK (
        evaluated_at >= evidence_cutoff + INTERVAL '11 minutes'
        AND evaluated_at <= evidence_cutoff + INTERVAL '15 minutes'
        AND evaluated_at <= recorded_at + INTERVAL '5 minutes'
        AND evaluated_at >= recorded_at - INTERVAL '10 minutes'
    ),
    CONSTRAINT chk_agent_legacy_assessment_document CHECK (
        document_hash = encode(digest(convert_to(assessment_json, 'UTF8'), 'sha256'), 'hex')
    ),
    CONSTRAINT chk_agent_legacy_assessment_binding CHECK (
        assessment_json::JSONB ->> 'assessmentId' = assessment_id::TEXT
        AND assessment_json::JSONB ->> 'registryHash' = registry_hash
        AND assessment_json::JSONB ->> 'sourceRevision' = source_revision
        AND NULLIF(assessment_json::JSONB ->> 'consumerSnapshotHash', '')
            IS NOT DISTINCT FROM consumer_snapshot_hash
        AND NULLIF(assessment_json::JSONB ->> 'closureEvidenceHash', '')
            IS NOT DISTINCT FROM closure_evidence_hash
        AND assessment_json::JSONB ->> 'verdict' = verdict
        AND assessment_json::JSONB ->> 'assessmentHash' = assessment_hash
        AND (assessment_json::JSONB ->> 'evidenceCutoff')::TIMESTAMP WITH TIME ZONE = evidence_cutoff
        AND (assessment_json::JSONB ->> 'evaluatedAt')::TIMESTAMP WITH TIME ZONE = evaluated_at
        AND (verdict <> 'READY_FOR_HUMAN_REVIEW'
            OR COALESCE(assessment_json::JSONB -> 'blockers' = '[]'::JSONB, FALSE))
    )
);

CREATE INDEX IF NOT EXISTS idx_agent_legacy_traffic_window
    ON agent_legacy_traffic_events(entrypoint_id, probe_id, occurred_at DESC);
CREATE INDEX IF NOT EXISTS idx_agent_legacy_coverage_window
    ON agent_legacy_traffic_coverage(registry_hash, entrypoint_id, started_at, ended_at);
CREATE INDEX IF NOT EXISTS idx_agent_legacy_inventory_latest
    ON agent_legacy_consumer_inventories(registry_hash, observed_at DESC);
CREATE INDEX IF NOT EXISTS idx_agent_legacy_closure_latest
    ON agent_legacy_closure_evidence(registry_hash, decided_at DESC);

CREATE OR REPLACE FUNCTION append_agent_legacy_retirement_registry(
    p_registry_json TEXT,
    p_document_hash CHAR(64)
)
RETURNS TABLE(stored_hash CHAR(64), created_new BOOLEAN)
LANGUAGE plpgsql
AS $$
DECLARE
    payload JSONB := p_registry_json::JSONB;
    registry_hash_value CHAR(64) := payload ->> 'manifestHash';
    existing agent_legacy_retirement_registries%ROWTYPE;
BEGIN
    IF p_document_hash <> encode(digest(convert_to(p_registry_json, 'UTF8'), 'sha256'), 'hex') THEN
        RAISE EXCEPTION 'Legacy registry document hash mismatch' USING ERRCODE = '23514';
    END IF;
    SELECT item.* INTO existing
    FROM agent_legacy_retirement_registries item
    WHERE item.registry_hash = registry_hash_value
    FOR SHARE;
    IF existing.registry_hash IS NOT NULL THEN
        IF existing.document_hash <> p_document_hash THEN
            RAISE EXCEPTION 'Legacy registry replay payload mismatch' USING ERRCODE = '23505';
        END IF;
        RETURN QUERY SELECT existing.registry_hash, FALSE;
        RETURN;
    END IF;
    INSERT INTO agent_legacy_retirement_registries(
        registry_hash, registry_version, completeness, document_hash, registry_json, created_at
    ) VALUES (
        registry_hash_value,
        payload ->> 'version',
        payload ->> 'completeness',
        p_document_hash,
        p_registry_json,
        (payload ->> 'createdAt')::TIMESTAMP WITH TIME ZONE
    );
    RETURN QUERY SELECT registry_hash_value, TRUE;
END;
$$;

CREATE OR REPLACE FUNCTION append_agent_legacy_traffic_event(
    p_event_id UUID,
    p_registry_hash CHAR(64),
    p_entrypoint_id VARCHAR,
    p_probe_id VARCHAR,
    p_consumer_hash CHAR(64),
    p_correlation_hash CHAR(64),
    p_occurred_at TIMESTAMP WITH TIME ZONE,
    p_idempotency_key VARCHAR
)
RETURNS TABLE(stored_event_id UUID, created_new BOOLEAN)
LANGUAGE plpgsql
AS $$
DECLARE
    existing agent_legacy_traffic_events%ROWTYPE;
    registered_entry JSONB;
BEGIN
    PERFORM pg_advisory_xact_lock(
        hashtextextended('legacy-retirement-entry:' || BTRIM(p_entrypoint_id), 603));
    SELECT item.* INTO existing
    FROM agent_legacy_traffic_events item
    WHERE item.registry_hash = p_registry_hash
      AND item.idempotency_key = BTRIM(p_idempotency_key)
    FOR SHARE;
    IF existing.event_id IS NOT NULL THEN
        IF existing.entrypoint_id <> BTRIM(p_entrypoint_id)
            OR existing.probe_id <> BTRIM(p_probe_id)
            OR existing.consumer_hash <> p_consumer_hash
            OR existing.correlation_hash <> p_correlation_hash
            OR existing.occurred_at <> p_occurred_at THEN
            RAISE EXCEPTION 'Legacy traffic idempotency payload mismatch' USING ERRCODE = '23505';
        END IF;
        RETURN QUERY SELECT existing.event_id, FALSE;
        RETURN;
    END IF;
    SELECT entry INTO registered_entry
    FROM agent_legacy_retirement_registries registry,
         LATERAL jsonb_array_elements(registry.registry_json::JSONB -> 'entries') entry
    WHERE registry.registry_hash = p_registry_hash
      AND entry ->> 'id' = BTRIM(p_entrypoint_id);
    IF registered_entry IS NULL THEN
        RAISE EXCEPTION 'Unknown legacy entrypoint' USING ERRCODE = '23514';
    END IF;
    IF registered_entry ->> 'probeStatus' <> 'CONNECTED'
        OR NOT COALESCE((registered_entry -> 'requiredProbeIds') ? BTRIM(p_probe_id), FALSE) THEN
        RAISE EXCEPTION 'Traffic call probe is not connected and declared for this legacy entrypoint'
            USING ERRCODE = '23514';
    END IF;
    INSERT INTO agent_legacy_traffic_events(
        event_id, registry_hash, entrypoint_id, probe_id, consumer_hash,
        correlation_hash, occurred_at, idempotency_key
    ) VALUES (
        p_event_id, p_registry_hash, BTRIM(p_entrypoint_id), BTRIM(p_probe_id), p_consumer_hash,
        p_correlation_hash, p_occurred_at, BTRIM(p_idempotency_key)
    );
    RETURN QUERY SELECT p_event_id, TRUE;
END;
$$;

CREATE OR REPLACE FUNCTION append_agent_legacy_traffic_coverage(
    p_interval_id UUID,
    p_registry_hash CHAR(64),
    p_entrypoint_id VARCHAR,
    p_probe_id VARCHAR,
    p_probe_version VARCHAR,
    p_started_at TIMESTAMP WITH TIME ZONE,
    p_ended_at TIMESTAMP WITH TIME ZONE,
    p_coverage_status VARCHAR,
    p_failed_event_count BIGINT,
    p_idempotency_key VARCHAR
)
RETURNS TABLE(stored_interval_id UUID, created_new BOOLEAN)
LANGUAGE plpgsql
AS $$
DECLARE
    existing agent_legacy_traffic_coverage%ROWTYPE;
    registered_entry JSONB;
BEGIN
    PERFORM pg_advisory_xact_lock(
        hashtextextended('legacy-retirement-entry:' || BTRIM(p_entrypoint_id), 603));
    SELECT item.* INTO existing
    FROM agent_legacy_traffic_coverage item
    WHERE item.registry_hash = p_registry_hash
      AND item.idempotency_key = BTRIM(p_idempotency_key)
    FOR SHARE;
    IF existing.interval_id IS NOT NULL THEN
        IF existing.entrypoint_id <> BTRIM(p_entrypoint_id)
            OR existing.probe_id <> BTRIM(p_probe_id)
            OR existing.probe_version <> BTRIM(p_probe_version)
            OR existing.started_at <> p_started_at
            OR existing.ended_at <> p_ended_at
            OR existing.coverage_status <> p_coverage_status
            OR existing.failed_event_count <> p_failed_event_count THEN
            RAISE EXCEPTION 'Legacy coverage idempotency payload mismatch' USING ERRCODE = '23505';
        END IF;
        RETURN QUERY SELECT existing.interval_id, FALSE;
        RETURN;
    END IF;
    SELECT entry INTO registered_entry
    FROM agent_legacy_retirement_registries registry,
         LATERAL jsonb_array_elements(registry.registry_json::JSONB -> 'entries') entry
    WHERE registry.registry_hash = p_registry_hash
      AND entry ->> 'id' = BTRIM(p_entrypoint_id);
    IF registered_entry IS NULL THEN
        RAISE EXCEPTION 'Unknown legacy entrypoint' USING ERRCODE = '23514';
    END IF;
    IF NOT COALESCE((registered_entry -> 'requiredProbeIds') ? BTRIM(p_probe_id), FALSE) THEN
        RAISE EXCEPTION 'Traffic probe is not declared for this legacy entrypoint'
            USING ERRCODE = '23514';
    END IF;
    IF p_coverage_status = 'COMPLETE' AND registered_entry ->> 'probeStatus' <> 'CONNECTED' THEN
        RAISE EXCEPTION 'Legacy traffic probe is not connected in this registry' USING ERRCODE = '23514';
    END IF;
    INSERT INTO agent_legacy_traffic_coverage(
        interval_id, registry_hash, entrypoint_id, probe_id, probe_version,
        started_at, ended_at, coverage_status, failed_event_count, idempotency_key
    ) VALUES (
        p_interval_id, p_registry_hash, BTRIM(p_entrypoint_id), BTRIM(p_probe_id),
        BTRIM(p_probe_version), p_started_at, p_ended_at, p_coverage_status,
        p_failed_event_count,
        BTRIM(p_idempotency_key)
    );
    RETURN QUERY SELECT p_interval_id, TRUE;
END;
$$;

CREATE OR REPLACE FUNCTION append_agent_legacy_consumer_inventory(
    p_inventory_json TEXT,
    p_document_hash CHAR(64)
)
RETURNS TABLE(stored_hash CHAR(64), created_new BOOLEAN)
LANGUAGE plpgsql
AS $$
DECLARE
    payload JSONB := p_inventory_json::JSONB;
    snapshot_id_value UUID := (payload ->> 'snapshotId')::UUID;
    snapshot_hash_value CHAR(64) := payload ->> 'snapshotHash';
    existing agent_legacy_consumer_inventories%ROWTYPE;
BEGIN
    IF p_document_hash <> encode(digest(convert_to(p_inventory_json, 'UTF8'), 'sha256'), 'hex') THEN
        RAISE EXCEPTION 'Legacy inventory document hash mismatch' USING ERRCODE = '23514';
    END IF;
    SELECT item.* INTO existing
    FROM agent_legacy_consumer_inventories item
    WHERE item.snapshot_id = snapshot_id_value OR item.snapshot_hash = snapshot_hash_value
    LIMIT 1 FOR SHARE;
    IF existing.snapshot_id IS NOT NULL THEN
        IF existing.document_hash <> p_document_hash THEN
            RAISE EXCEPTION 'Legacy inventory replay payload mismatch' USING ERRCODE = '23505';
        END IF;
        RETURN QUERY SELECT existing.snapshot_hash, FALSE;
        RETURN;
    END IF;
    INSERT INTO agent_legacy_consumer_inventories(
        snapshot_id, registry_hash, source_revision, inventory_status, observed_at,
        snapshot_hash, document_hash, inventory_json
    ) VALUES (
        snapshot_id_value,
        payload ->> 'registryHash',
        payload ->> 'sourceRevision',
        payload ->> 'status',
        (payload ->> 'observedAt')::TIMESTAMP WITH TIME ZONE,
        snapshot_hash_value,
        p_document_hash,
        p_inventory_json
    );
    RETURN QUERY SELECT snapshot_hash_value, TRUE;
END;
$$;

CREATE OR REPLACE FUNCTION append_agent_legacy_closure_evidence(
    p_closure_json TEXT,
    p_document_hash CHAR(64)
)
RETURNS TABLE(stored_hash CHAR(64), created_new BOOLEAN)
LANGUAGE plpgsql
AS $$
DECLARE
    payload JSONB := p_closure_json::JSONB;
    closure_id_value UUID := (payload ->> 'closureId')::UUID;
    evidence_hash_value CHAR(64) := payload ->> 'evidenceHash';
    existing agent_legacy_closure_evidence%ROWTYPE;
BEGIN
    IF p_document_hash <> encode(digest(convert_to(p_closure_json, 'UTF8'), 'sha256'), 'hex') THEN
        RAISE EXCEPTION 'Legacy closure document hash mismatch' USING ERRCODE = '23514';
    END IF;
    SELECT item.* INTO existing
    FROM agent_legacy_closure_evidence item
    WHERE item.registry_hash = payload ->> 'registryHash'
      AND item.idempotency_key = payload ->> 'idempotencyKey'
    FOR SHARE;
    IF existing.closure_id IS NOT NULL THEN
        IF existing.document_hash <> p_document_hash THEN
            RAISE EXCEPTION 'Legacy closure idempotency payload mismatch' USING ERRCODE = '23505';
        END IF;
        RETURN QUERY SELECT existing.evidence_hash, FALSE;
        RETURN;
    END IF;
    INSERT INTO agent_legacy_closure_evidence(
        closure_id, registry_hash, compatibility_state, rollback_state,
        decision_reference, decision_hash, decided_at, evidence_hash,
        idempotency_key, document_hash, closure_json
    ) VALUES (
        closure_id_value,
        payload ->> 'registryHash',
        payload ->> 'compatibilityWindow',
        payload ->> 'rollbackWindow',
        payload ->> 'decisionReference',
        payload ->> 'decisionHash',
        (payload ->> 'decidedAt')::TIMESTAMP WITH TIME ZONE,
        evidence_hash_value,
        payload ->> 'idempotencyKey',
        p_document_hash,
        p_closure_json
    );
    RETURN QUERY SELECT evidence_hash_value, TRUE;
END;
$$;

CREATE OR REPLACE FUNCTION append_agent_legacy_retirement_assessment(
    p_assessment_json TEXT,
    p_document_hash CHAR(64)
)
RETURNS TABLE(stored_hash CHAR(64), created_new BOOLEAN)
LANGUAGE plpgsql
AS $$
DECLARE
    payload JSONB := p_assessment_json::JSONB;
    assessment_id_value UUID := (payload ->> 'assessmentId')::UUID;
    assessment_hash_value CHAR(64) := payload ->> 'assessmentHash';
    existing agent_legacy_retirement_assessments%ROWTYPE;
    registry_record agent_legacy_retirement_registries%ROWTYPE;
    inventory_record agent_legacy_consumer_inventories%ROWTYPE;
    closure_record agent_legacy_closure_evidence%ROWTYPE;
    entry JSONB;
    entry_id_value TEXT;
    probe_id_value TEXT;
    required_entry_ids JSONB;
    cutoff_value TIMESTAMP WITH TIME ZONE :=
        (payload ->> 'evidenceCutoff')::TIMESTAMP WITH TIME ZONE;
    window_start_value TIMESTAMP WITH TIME ZONE :=
        (payload ->> 'evidenceCutoff')::TIMESTAMP WITH TIME ZONE - INTERVAL '30 days';
    coverage_bounds_complete BOOLEAN;
BEGIN
    IF p_document_hash <> encode(digest(convert_to(p_assessment_json, 'UTF8'), 'sha256'), 'hex') THEN
        RAISE EXCEPTION 'Legacy assessment document hash mismatch' USING ERRCODE = '23514';
    END IF;
    SELECT item.* INTO existing
    FROM agent_legacy_retirement_assessments item
    WHERE item.assessment_id = assessment_id_value
       OR item.assessment_hash = assessment_hash_value
    LIMIT 1 FOR SHARE;
    IF existing.assessment_id IS NOT NULL THEN
        IF existing.document_hash <> p_document_hash THEN
            RAISE EXCEPTION 'Legacy assessment replay payload mismatch' USING ERRCODE = '23505';
        END IF;
        RETURN QUERY SELECT existing.assessment_hash, FALSE;
        RETURN;
    END IF;
    IF payload ->> 'verdict' = 'READY_FOR_HUMAN_REVIEW' THEN
        SELECT item.* INTO registry_record
        FROM agent_legacy_retirement_registries item
        WHERE item.registry_hash = payload ->> 'registryHash'
        FOR SHARE;
        IF registry_record.registry_hash IS NULL
            OR registry_record.completeness <> 'COMPLETE'
            OR COALESCE(jsonb_array_length(
                registry_record.registry_json::JSONB -> 'blockers'), -1) <> 0
            OR COALESCE(jsonb_array_length(payload -> 'blockers'), -1) <> 0 THEN
            RAISE EXCEPTION 'Complete legacy registry proof is missing' USING ERRCODE = '23514';
        END IF;

        SELECT COALESCE(jsonb_agg(candidate ->> 'id' ORDER BY candidate ->> 'id'), '[]'::JSONB)
        INTO required_entry_ids
        FROM jsonb_array_elements(registry_record.registry_json::JSONB -> 'entries') candidate
        WHERE candidate ->> 'stage' = 'ORCH_603';

        FOR entry IN
            SELECT candidate
            FROM jsonb_array_elements(registry_record.registry_json::JSONB -> 'entries') candidate
            WHERE candidate ->> 'stage' = 'ORCH_603'
              AND candidate ->> 'evidenceRequirement' = 'TRAFFIC_AND_CONSUMERS'
            ORDER BY candidate ->> 'id'
        LOOP
            PERFORM pg_advisory_xact_lock(hashtextextended(
                'legacy-retirement-entry:' || (entry ->> 'id'), 603));
        END LOOP;

        SELECT item.* INTO inventory_record
        FROM agent_legacy_consumer_inventories item
        WHERE item.snapshot_hash = NULLIF(payload ->> 'consumerSnapshotHash', '')
        FOR SHARE;
        IF inventory_record.snapshot_id IS NULL
            OR inventory_record.registry_hash <> registry_record.registry_hash
            OR inventory_record.source_revision <> payload ->> 'sourceRevision'
            OR inventory_record.inventory_status <> 'COMPLETE'
            OR COALESCE(jsonb_array_length(
                inventory_record.inventory_json::JSONB -> 'scanErrors'), -1) <> 0
            OR COALESCE(jsonb_array_length(
                inventory_record.inventory_json::JSONB -> 'unregisteredLegacySymbols'), -1) <> 0
            OR COALESCE(jsonb_array_length(
                inventory_record.inventory_json::JSONB -> 'consumers'), -1) <> 0
            OR NOT COALESCE((inventory_record.inventory_json::JSONB -> 'scannedRoots')
                @> (registry_record.registry_json::JSONB -> 'requiredScanRoots'), FALSE)
            OR NOT COALESCE((inventory_record.inventory_json::JSONB -> 'coveredEntrypointIds')
                @> required_entry_ids, FALSE) THEN
            RAISE EXCEPTION 'Zero-consumer proof is missing or incomplete' USING ERRCODE = '23514';
        END IF;

        SELECT item.* INTO closure_record
        FROM agent_legacy_closure_evidence item
        WHERE item.evidence_hash = NULLIF(payload ->> 'closureEvidenceHash', '')
        FOR SHARE;
        IF closure_record.closure_id IS NULL
            OR closure_record.registry_hash <> registry_record.registry_hash
            OR closure_record.compatibility_state <> 'CLOSED'
            OR closure_record.rollback_state <> 'CLOSED' THEN
            RAISE EXCEPTION 'Compatibility or rollback window is not closed' USING ERRCODE = '23514';
        END IF;

        FOR entry IN
            SELECT candidate
            FROM jsonb_array_elements(registry_record.registry_json::JSONB -> 'entries') candidate
            WHERE candidate ->> 'stage' = 'ORCH_603'
              AND candidate ->> 'evidenceRequirement' = 'TRAFFIC_AND_CONSUMERS'
            ORDER BY candidate ->> 'id'
        LOOP
            entry_id_value := entry ->> 'id';
            IF entry ->> 'probeStatus' <> 'CONNECTED' THEN
                RAISE EXCEPTION 'Legacy traffic probe is not connected: %', entry_id_value
                    USING ERRCODE = '23514';
            END IF;
            IF COALESCE(jsonb_array_length(entry -> 'requiredProbeIds'), 0) = 0 THEN
                RAISE EXCEPTION 'Required traffic probes are not declared: %', entry_id_value
                    USING ERRCODE = '23514';
            END IF;
            IF EXISTS (
                SELECT 1 FROM agent_legacy_traffic_events traffic
                WHERE traffic.entrypoint_id = entry_id_value
                  AND traffic.occurred_at >= window_start_value
                  AND traffic.occurred_at <= clock_timestamp() + INTERVAL '5 seconds'
            ) THEN
                RAISE EXCEPTION 'Legacy traffic exists in the protected window: %', entry_id_value
                    USING ERRCODE = '23514';
            END IF;

            FOR probe_id_value IN
                SELECT jsonb_array_elements_text(entry -> 'requiredProbeIds')
            LOOP
                SELECT COUNT(*) > 0
                    AND MIN(coverage.started_at) <= window_start_value
                    AND MAX(coverage.ended_at) >= cutoff_value
                INTO coverage_bounds_complete
                FROM agent_legacy_traffic_coverage coverage
                WHERE coverage.registry_hash = registry_record.registry_hash
                  AND coverage.entrypoint_id = entry_id_value
                  AND coverage.probe_id = probe_id_value
                  AND coverage.coverage_status = 'COMPLETE'
                  AND coverage.ended_at > window_start_value
                  AND coverage.started_at < cutoff_value;
                IF NOT COALESCE(coverage_bounds_complete, FALSE)
                    OR EXISTS (
                        SELECT 1
                        FROM (
                            SELECT coverage.started_at,
                                   MAX(coverage.ended_at) OVER (
                                       ORDER BY coverage.started_at, coverage.ended_at
                                       ROWS BETWEEN UNBOUNDED PRECEDING AND 1 PRECEDING
                                   ) AS previous_end
                            FROM agent_legacy_traffic_coverage coverage
                            WHERE coverage.registry_hash = registry_record.registry_hash
                              AND coverage.entrypoint_id = entry_id_value
                              AND coverage.probe_id = probe_id_value
                              AND coverage.coverage_status = 'COMPLETE'
                              AND coverage.ended_at > window_start_value
                              AND coverage.started_at < cutoff_value
                        ) ordered_coverage
                        WHERE ordered_coverage.previous_end IS NOT NULL
                          AND ordered_coverage.started_at > ordered_coverage.previous_end
                    )
                    OR EXISTS (
                        SELECT 1 FROM agent_legacy_traffic_coverage coverage
                        WHERE coverage.registry_hash = registry_record.registry_hash
                          AND coverage.entrypoint_id = entry_id_value
                          AND coverage.probe_id = probe_id_value
                          AND coverage.coverage_status <> 'COMPLETE'
                          AND coverage.ended_at > window_start_value
                          AND coverage.started_at < cutoff_value
                    ) THEN
                    RAISE EXCEPTION 'Continuous 30-day coverage is missing: % / %',
                        entry_id_value, probe_id_value USING ERRCODE = '23514';
                END IF;
            END LOOP;
        END LOOP;
    END IF;
    INSERT INTO agent_legacy_retirement_assessments(
        assessment_id, registry_hash, source_revision,
        consumer_snapshot_hash, closure_evidence_hash,
        evidence_cutoff, evaluated_at, verdict, assessment_hash,
        document_hash, assessment_json
    ) VALUES (
        assessment_id_value,
        payload ->> 'registryHash',
        payload ->> 'sourceRevision',
        NULLIF(payload ->> 'consumerSnapshotHash', ''),
        NULLIF(payload ->> 'closureEvidenceHash', ''),
        (payload ->> 'evidenceCutoff')::TIMESTAMP WITH TIME ZONE,
        (payload ->> 'evaluatedAt')::TIMESTAMP WITH TIME ZONE,
        payload ->> 'verdict',
        assessment_hash_value,
        p_document_hash,
        p_assessment_json
    );
    RETURN QUERY SELECT assessment_hash_value, TRUE;
END;
$$;

CREATE OR REPLACE FUNCTION reject_agent_legacy_retirement_mutation()
RETURNS trigger
LANGUAGE plpgsql
AS $$
BEGIN
    RAISE EXCEPTION 'Legacy retirement evidence is append-only' USING ERRCODE = '23514';
END;
$$;

CREATE TRIGGER trg_agent_legacy_registry_immutable
    BEFORE UPDATE OR DELETE OR TRUNCATE ON agent_legacy_retirement_registries
    FOR EACH STATEMENT EXECUTE FUNCTION reject_agent_legacy_retirement_mutation();
CREATE TRIGGER trg_agent_legacy_traffic_immutable
    BEFORE UPDATE OR DELETE OR TRUNCATE ON agent_legacy_traffic_events
    FOR EACH STATEMENT EXECUTE FUNCTION reject_agent_legacy_retirement_mutation();
CREATE TRIGGER trg_agent_legacy_coverage_immutable
    BEFORE UPDATE OR DELETE OR TRUNCATE ON agent_legacy_traffic_coverage
    FOR EACH STATEMENT EXECUTE FUNCTION reject_agent_legacy_retirement_mutation();
CREATE TRIGGER trg_agent_legacy_inventory_immutable
    BEFORE UPDATE OR DELETE OR TRUNCATE ON agent_legacy_consumer_inventories
    FOR EACH STATEMENT EXECUTE FUNCTION reject_agent_legacy_retirement_mutation();
CREATE TRIGGER trg_agent_legacy_closure_immutable
    BEFORE UPDATE OR DELETE OR TRUNCATE ON agent_legacy_closure_evidence
    FOR EACH STATEMENT EXECUTE FUNCTION reject_agent_legacy_retirement_mutation();
CREATE TRIGGER trg_agent_legacy_assessment_immutable
    BEFORE UPDATE OR DELETE OR TRUNCATE ON agent_legacy_retirement_assessments
    FOR EACH STATEMENT EXECUTE FUNCTION reject_agent_legacy_retirement_mutation();
