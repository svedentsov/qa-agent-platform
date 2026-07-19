CREATE TABLE IF NOT EXISTS agent_context_packet_consumptions
(
    packet_id       UUID PRIMARY KEY,
    packet_digest   CHAR(64)                 NOT NULL,
    key_id          VARCHAR(160)             NOT NULL,
    schema_version  VARCHAR(32)              NOT NULL,
    purpose         VARCHAR(32)              NOT NULL,
    consumer_type   VARCHAR(64)              NOT NULL,
    consumer_id     UUID                     NOT NULL,
    handle_id       UUID                     NOT NULL,
    operation       VARCHAR(255)             NOT NULL,
    issued_at       TIMESTAMP WITH TIME ZONE NOT NULL,
    expires_at      TIMESTAMP WITH TIME ZONE NOT NULL,
    consumed_at     TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT clock_timestamp(),
    CONSTRAINT chk_agent_context_packet_digest
        CHECK (packet_digest ~ '^[0-9a-f]{64}$'),
    CONSTRAINT chk_agent_context_packet_key_id
        CHECK (NULLIF(BTRIM(key_id), '') IS NOT NULL),
    CONSTRAINT chk_agent_context_packet_schema
        CHECK (NULLIF(BTRIM(schema_version), '') IS NOT NULL),
    CONSTRAINT chk_agent_context_packet_purpose
        CHECK (purpose IN ('DELEGATION', 'APPROVAL_RESUME', 'RECOVERY_RESUME')),
    CONSTRAINT chk_agent_context_packet_consumer
        CHECK (consumer_type ~ '^[A-Z0-9_:-]+$'),
    CONSTRAINT chk_agent_context_packet_operation
        CHECK (NULLIF(BTRIM(operation), '') IS NOT NULL),
    CONSTRAINT chk_agent_context_packet_database_time
        CHECK (issued_at < expires_at AND consumed_at < expires_at)
);

CREATE INDEX IF NOT EXISTS idx_agent_context_packet_consumptions_consumer
    ON agent_context_packet_consumptions(consumer_type, consumer_id, handle_id);

CREATE OR REPLACE FUNCTION claim_agent_context_packet_consumption(
    p_packet_id UUID,
    p_packet_digest VARCHAR,
    p_key_id VARCHAR,
    p_schema_version VARCHAR,
    p_purpose VARCHAR,
    p_consumer_type VARCHAR,
    p_consumer_id UUID,
    p_handle_id UUID,
    p_operation VARCHAR,
    p_issued_at TIMESTAMP WITH TIME ZONE,
    p_expires_at TIMESTAMP WITH TIME ZONE
)
RETURNS TABLE(claimed_new BOOLEAN, consumed_at TIMESTAMP WITH TIME ZONE)
LANGUAGE plpgsql
AS $$
DECLARE
    existing agent_context_packet_consumptions%ROWTYPE;
    database_now TIMESTAMP WITH TIME ZONE := clock_timestamp();
BEGIN
    IF p_issued_at IS NULL
       OR p_expires_at IS NULL
       OR p_expires_at <= p_issued_at
       OR p_issued_at > database_now + INTERVAL '30 seconds'
       OR p_expires_at <= database_now THEN
        RAISE EXCEPTION 'ContextPacket % expired according to database clock', p_packet_id
            USING ERRCODE = '22023';
    END IF;

    -- The transaction-scoped lock makes the first claim and all concurrent retries one decision.
    PERFORM pg_advisory_xact_lock(hashtextextended(p_packet_id::TEXT, 355));

    SELECT * INTO existing
    FROM agent_context_packet_consumptions receipt
    WHERE receipt.packet_id = p_packet_id;

    IF NOT FOUND THEN
        INSERT INTO agent_context_packet_consumptions(
            packet_id, packet_digest, key_id, schema_version, purpose,
            consumer_type, consumer_id, handle_id, operation, issued_at, expires_at, consumed_at
        ) VALUES (
            p_packet_id, p_packet_digest, p_key_id, p_schema_version, p_purpose,
            p_consumer_type, p_consumer_id, p_handle_id, p_operation, p_issued_at, p_expires_at, database_now
        );
        RETURN QUERY SELECT TRUE, database_now;
        RETURN;
    END IF;

    IF existing.packet_digest = p_packet_digest
       AND existing.key_id = p_key_id
       AND existing.schema_version = p_schema_version
       AND existing.purpose = p_purpose
       AND existing.consumer_type = p_consumer_type
       AND existing.consumer_id = p_consumer_id
       AND existing.handle_id = p_handle_id
       AND existing.operation = p_operation
       AND existing.issued_at = p_issued_at
       AND existing.expires_at = p_expires_at THEN
        RETURN QUERY SELECT FALSE, existing.consumed_at;
        RETURN;
    END IF;

    RAISE EXCEPTION 'ContextPacket % is already bound to another exact consumption identity', p_packet_id
        USING ERRCODE = '23505';
END;
$$;

CREATE OR REPLACE FUNCTION reject_agent_context_packet_consumption_mutation()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    RAISE EXCEPTION 'agent_context_packet_consumptions is append-only'
        USING ERRCODE = '23514';
END;
$$;

DROP TRIGGER IF EXISTS trg_reject_agent_context_packet_consumption_update
    ON agent_context_packet_consumptions;
CREATE TRIGGER trg_reject_agent_context_packet_consumption_update
    BEFORE UPDATE ON agent_context_packet_consumptions
    FOR EACH ROW EXECUTE FUNCTION reject_agent_context_packet_consumption_mutation();

DROP TRIGGER IF EXISTS trg_reject_agent_context_packet_consumption_delete
    ON agent_context_packet_consumptions;
CREATE TRIGGER trg_reject_agent_context_packet_consumption_delete
    BEFORE DELETE ON agent_context_packet_consumptions
    FOR EACH ROW EXECUTE FUNCTION reject_agent_context_packet_consumption_mutation();

COMMENT ON TABLE agent_context_packet_consumptions IS
    'Append-only exact receipts preventing a signed ContextPacket from being rebound to another logical consumer.';
COMMENT ON COLUMN agent_context_packet_consumptions.consumed_at IS
    'Authoritative PostgreSQL clock time of the first exact process-boundary claim.';
