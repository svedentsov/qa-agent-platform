CREATE OR REPLACE FUNCTION audit_jsonb_contains_forbidden_key(payload JSONB)
RETURNS BOOLEAN
LANGUAGE plpgsql
IMMUTABLE
STRICT
AS $$
DECLARE
    entry RECORD;
    normalized_key TEXT;
BEGIN
    IF jsonb_typeof(payload) = 'object' THEN
        FOR entry IN SELECT key, value FROM jsonb_each(payload)
        LOOP
            normalized_key := lower(regexp_replace(entry.key, '[-_]', '', 'g'));
            IF normalized_key IN (
                'content', 'rawcontent', 'prompt', 'rawprompt', 'response', 'answer',
                'password', 'passwd', 'secret', 'credential', 'authorization', 'apikey',
                'accesstoken', 'refreshtoken', 'idtoken', 'cookie', 'setcookie', 'csrf',
                'connectionstring'
            )
                OR normalized_key LIKE '%password%'
                OR normalized_key LIKE '%secret%'
                OR normalized_key LIKE '%credential%'
                OR normalized_key ~ '(access|refresh|id)?token$'
            THEN
                RETURN TRUE;
            END IF;
            IF jsonb_typeof(entry.value) IN ('object', 'array')
                AND audit_jsonb_contains_forbidden_key(entry.value)
            THEN
                RETURN TRUE;
            END IF;
        END LOOP;
    ELSIF jsonb_typeof(payload) = 'array' THEN
        FOR entry IN SELECT value FROM jsonb_array_elements(payload)
        LOOP
            IF jsonb_typeof(entry.value) IN ('object', 'array')
                AND audit_jsonb_contains_forbidden_key(entry.value)
            THEN
                RETURN TRUE;
            END IF;
        END LOOP;
    END IF;
    RETURN FALSE;
END;
$$;

CREATE TABLE audit_events (
    event_id                     UUID PRIMARY KEY,
    event_type                   VARCHAR(160) NOT NULL,
    schema_version               SMALLINT NOT NULL,
    category                     VARCHAR(40) NOT NULL,
    occurred_at                  TIMESTAMPTZ NOT NULL,
    observed_at                  TIMESTAMPTZ NOT NULL,
    recorded_at                  TIMESTAMPTZ NOT NULL DEFAULT now(),
    environment                  VARCHAR(40) NOT NULL,
    action                       VARCHAR(100) NOT NULL,
    outcome                      VARCHAR(20) NOT NULL,
    severity                     VARCHAR(16) NOT NULL,
    summary_code                 VARCHAR(160) NOT NULL,
    reason_code                  VARCHAR(160),
    diagnostic_ref               VARCHAR(160),
    actor_type                   VARCHAR(20) NOT NULL,
    actor_id                     VARCHAR(200) NOT NULL,
    actor_display_snapshot       VARCHAR(255),
    initiator_type               VARCHAR(20),
    initiator_id                 VARCHAR(200),
    initiator_display_snapshot   VARCHAR(255),
    parent_actor_type            VARCHAR(20),
    parent_actor_id              VARCHAR(200),
    parent_actor_display_snapshot VARCHAR(255),
    impersonator_user_id         UUID,
    auth_type                    VARCHAR(40),
    token_fingerprint            VARCHAR(64),
    remote_address               VARCHAR(64),
    user_agent                   VARCHAR(512),
    target_type                  VARCHAR(100),
    target_id                    VARCHAR(200),
    target_display_snapshot      VARCHAR(255),
    tenant_id                    UUID,
    project_id                   UUID,
    resource_scope_type          VARCHAR(40) NOT NULL,
    resource_scope_id            VARCHAR(200),
    request_id                   VARCHAR(100),
    correlation_id               VARCHAR(100),
    causation_event_id           UUID,
    trace_id                     VARCHAR(64),
    span_id                      VARCHAR(32),
    parent_span_id               VARCHAR(32),
    session_id                   UUID,
    branch_id                    UUID,
    turn_id                      UUID,
    task_id                      UUID,
    run_id                       UUID,
    execution_id                 UUID,
    workspace_id                 UUID,
    tool_call_id                 UUID,
    parent_run_id                UUID,
    source_system                VARCHAR(80) NOT NULL,
    source_record_type           VARCHAR(100) NOT NULL,
    source_record_id             VARCHAR(200) NOT NULL,
    source_sequence              BIGINT NOT NULL DEFAULT 0,
    provenance                   VARCHAR(32) NOT NULL,
    changes                      JSONB NOT NULL DEFAULT '[]'::jsonb,
    metadata                     JSONB NOT NULL DEFAULT '{}'::jsonb,
    data_classification          VARCHAR(20) NOT NULL,
    redaction_status             VARCHAR(20) NOT NULL,
    retention_class              VARCHAR(80) NOT NULL,
    canonical_payload            TEXT NOT NULL,
    integrity_hash               CHAR(64) NOT NULL,

    CONSTRAINT uq_audit_events_source_identity UNIQUE (
        source_system, source_record_type, source_record_id, source_sequence
    ),
    CONSTRAINT ck_audit_event_type CHECK (event_type ~ '^[a-z][a-z0-9_]*(\.[a-z][a-z0-9_]*){2,}$'),
    CONSTRAINT ck_audit_schema_version CHECK (schema_version > 0),
    CONSTRAINT ck_audit_category CHECK (category IN (
        'SECURITY_ACCESS', 'CONTROL_PLANE', 'USER_ACTIVITY',
        'AGENT_LIFECYCLE', 'SYSTEM_OPERATION', 'INTEGRATION'
    )),
    CONSTRAINT ck_audit_environment CHECK (environment ~ '^[a-z][a-z0-9_-]{0,39}$'),
    CONSTRAINT ck_audit_source_system CHECK (source_system ~ '^[a-z][a-z0-9_-]{0,79}$'),
    CONSTRAINT ck_audit_source_record_type CHECK (
        source_record_type ~ '^[A-Za-z0-9][A-Za-z0-9_.:-]{0,99}$'
    ),
    CONSTRAINT ck_audit_outcome CHECK (outcome IN (
        'SUCCESS', 'DENIED', 'FAILURE', 'CANCELLED', 'TIMEOUT', 'PARTIAL', 'UNKNOWN'
    )),
    CONSTRAINT ck_audit_severity CHECK (severity IN ('INFO', 'WARNING', 'ERROR', 'CRITICAL')),
    CONSTRAINT ck_audit_actor_type CHECK (actor_type IN (
        'HUMAN', 'AGENT', 'SERVICE', 'SYSTEM', 'INTEGRATION', 'API_KEY', 'RECOVERY'
    )),
    CONSTRAINT ck_audit_initiator_type CHECK (initiator_type IS NULL OR initiator_type IN (
        'HUMAN', 'AGENT', 'SERVICE', 'SYSTEM', 'INTEGRATION', 'API_KEY', 'RECOVERY'
    )),
    CONSTRAINT ck_audit_parent_actor_type CHECK (parent_actor_type IS NULL OR parent_actor_type IN (
        'HUMAN', 'AGENT', 'SERVICE', 'SYSTEM', 'INTEGRATION', 'API_KEY', 'RECOVERY'
    )),
    CONSTRAINT ck_audit_initiator_pair CHECK ((initiator_type IS NULL) = (initiator_id IS NULL)),
    CONSTRAINT ck_audit_parent_actor_pair CHECK ((parent_actor_type IS NULL) = (parent_actor_id IS NULL)),
    CONSTRAINT ck_audit_agent_initiator CHECK (actor_type <> 'AGENT' OR initiator_type IS NOT NULL),
    CONSTRAINT ck_audit_target_pair CHECK ((target_type IS NULL) = (target_id IS NULL)),
    CONSTRAINT ck_audit_scope_type CHECK (resource_scope_type IN (
        'INSTANCE', 'TENANT', 'PROJECT', 'SESSION', 'RESOURCE'
    )),
    CONSTRAINT ck_audit_scope_id CHECK (
        (resource_scope_type = 'INSTANCE' AND resource_scope_id IS NULL)
        OR (resource_scope_type <> 'INSTANCE' AND btrim(resource_scope_id) <> '')
    ),
    CONSTRAINT ck_audit_project_scope CHECK (resource_scope_type <> 'PROJECT' OR project_id IS NOT NULL),
    CONSTRAINT ck_audit_tenant_scope CHECK (resource_scope_type <> 'TENANT' OR tenant_id IS NOT NULL),
    CONSTRAINT ck_audit_trace_id CHECK (trace_id IS NULL OR trace_id ~ '^[0-9a-fA-F]{32}$'),
    CONSTRAINT ck_audit_span_id CHECK (span_id IS NULL OR span_id ~ '^[0-9a-fA-F]{16}$'),
    CONSTRAINT ck_audit_parent_span_id CHECK (parent_span_id IS NULL OR parent_span_id ~ '^[0-9a-fA-F]{16}$'),
    CONSTRAINT ck_audit_source_sequence CHECK (source_sequence >= 0),
    CONSTRAINT ck_audit_provenance CHECK (provenance IN (
        'NATIVE', 'BACKFILLED_VERIFIED', 'LEGACY_UNVERIFIED'
    )),
    CONSTRAINT ck_audit_changes_shape CHECK (jsonb_typeof(changes) IN ('array', 'object')),
    CONSTRAINT ck_audit_metadata_shape CHECK (jsonb_typeof(metadata) = 'object'),
    CONSTRAINT ck_audit_payload_size CHECK (
        octet_length(changes::text) + octet_length(metadata::text) <= 65536
    ),
    CONSTRAINT ck_audit_changes_forbidden_keys CHECK (NOT audit_jsonb_contains_forbidden_key(changes)),
    CONSTRAINT ck_audit_metadata_forbidden_keys CHECK (NOT audit_jsonb_contains_forbidden_key(metadata)),
    CONSTRAINT ck_audit_classification CHECK (data_classification IN ('INTERNAL', 'SENSITIVE', 'RESTRICTED')),
    CONSTRAINT ck_audit_redaction_status CHECK (redaction_status IN ('NOT_REQUIRED', 'REDACTED', 'REJECTED')),
    CONSTRAINT ck_audit_integrity_hash CHECK (integrity_hash ~ '^[0-9a-f]{64}$'),
    CONSTRAINT ck_audit_canonical_payload_object CHECK (jsonb_typeof(canonical_payload::jsonb) = 'object'),
    CONSTRAINT ck_audit_canonical_payload_size CHECK (octet_length(canonical_payload) <= 65536),
    CONSTRAINT ck_audit_canonical_payload_forbidden_keys CHECK (
        NOT audit_jsonb_contains_forbidden_key(canonical_payload::jsonb)
    ),
    CONSTRAINT ck_audit_canonical_hash_matches CHECK (
        encode(digest(convert_to(canonical_payload, 'UTF8'), 'sha256'), 'hex') = integrity_hash
    )
);

CREATE INDEX ix_audit_events_occurred
    ON audit_events (occurred_at DESC, event_id DESC);
CREATE INDEX ix_audit_events_category
    ON audit_events (category, occurred_at DESC, event_id DESC);
CREATE INDEX ix_audit_events_type
    ON audit_events (event_type, occurred_at DESC, event_id DESC);
CREATE INDEX ix_audit_events_outcome
    ON audit_events (outcome, occurred_at DESC, event_id DESC);
CREATE INDEX ix_audit_events_actor
    ON audit_events (actor_type, actor_id, occurred_at DESC, event_id DESC);
CREATE INDEX ix_audit_events_initiator
    ON audit_events (initiator_type, initiator_id, occurred_at DESC, event_id DESC)
    WHERE initiator_type IS NOT NULL;
CREATE INDEX ix_audit_events_project
    ON audit_events (project_id, occurred_at DESC, event_id DESC)
    WHERE project_id IS NOT NULL;
CREATE INDEX ix_audit_events_target
    ON audit_events (target_type, target_id, occurred_at DESC, event_id DESC)
    WHERE target_type IS NOT NULL;
CREATE INDEX ix_audit_events_correlation
    ON audit_events (correlation_id, occurred_at DESC, event_id DESC)
    WHERE correlation_id IS NOT NULL;
CREATE INDEX ix_audit_events_trace
    ON audit_events (trace_id, occurred_at DESC, event_id DESC)
    WHERE trace_id IS NOT NULL;
CREATE INDEX ix_audit_events_task
    ON audit_events (task_id, occurred_at DESC, event_id DESC)
    WHERE task_id IS NOT NULL;
CREATE INDEX ix_audit_events_run
    ON audit_events (run_id, occurred_at DESC, event_id DESC)
    WHERE run_id IS NOT NULL;
CREATE INDEX ix_audit_events_recorded
    ON audit_events (recorded_at DESC, event_id DESC);
CREATE INDEX ix_audit_events_request
    ON audit_events (request_id, occurred_at DESC, event_id DESC)
    WHERE request_id IS NOT NULL;
CREATE INDEX ix_audit_events_session
    ON audit_events (session_id, occurred_at DESC, event_id DESC)
    WHERE session_id IS NOT NULL;
CREATE INDEX ix_audit_events_execution
    ON audit_events (execution_id, occurred_at DESC, event_id DESC)
    WHERE execution_id IS NOT NULL;
CREATE INDEX ix_audit_events_causation
    ON audit_events (causation_event_id, occurred_at DESC, event_id DESC)
    WHERE causation_event_id IS NOT NULL;
CREATE INDEX ix_audit_events_source
    ON audit_events (source_system, occurred_at DESC, event_id DESC);
CREATE INDEX ix_audit_events_severity
    ON audit_events (severity, occurred_at DESC, event_id DESC);
CREATE INDEX ix_audit_events_classification
    ON audit_events (data_classification, occurred_at DESC, event_id DESC);

CREATE TABLE audit_event_outbox (
    outbox_id          UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    event_id           UUID NOT NULL UNIQUE,
    event_type         VARCHAR(160) NOT NULL,
    payload_json       JSONB NOT NULL,
    status             VARCHAR(20) NOT NULL DEFAULT 'PENDING',
    attempt_count      INTEGER NOT NULL DEFAULT 0,
    available_at       TIMESTAMPTZ NOT NULL DEFAULT now(),
    claim_token        UUID,
    lease_owner        VARCHAR(120),
    lease_until        TIMESTAMPTZ,
    last_error_code    VARCHAR(120),
    created_at         TIMESTAMPTZ NOT NULL DEFAULT now(),
    published_at       TIMESTAMPTZ,
    quarantined_at     TIMESTAMPTZ,
    replay_count       INTEGER NOT NULL DEFAULT 0,
    last_replayed_at   TIMESTAMPTZ,
    last_replayed_by   VARCHAR(200),
    CONSTRAINT ck_audit_outbox_event_type CHECK (event_type ~ '^[a-z][a-z0-9_]*(\.[a-z][a-z0-9_]*){2,}$'),
    CONSTRAINT ck_audit_outbox_payload CHECK (jsonb_typeof(payload_json) = 'object'),
    CONSTRAINT ck_audit_outbox_forbidden_keys CHECK (NOT audit_jsonb_contains_forbidden_key(payload_json)),
    CONSTRAINT ck_audit_outbox_status CHECK (status IN (
        'PENDING', 'PROCESSING', 'RETRY', 'PUBLISHED', 'QUARANTINED'
    )),
    CONSTRAINT ck_audit_outbox_attempts CHECK (attempt_count >= 0),
    CONSTRAINT ck_audit_outbox_replays CHECK (replay_count >= 0),
    CONSTRAINT ck_audit_outbox_lease CHECK (
        (status = 'PROCESSING' AND claim_token IS NOT NULL AND lease_owner IS NOT NULL AND lease_until IS NOT NULL)
        OR status <> 'PROCESSING'
    )
);

CREATE INDEX ix_audit_outbox_claimable
    ON audit_event_outbox (available_at, created_at, outbox_id)
    WHERE status IN ('PENDING', 'RETRY');
CREATE INDEX ix_audit_outbox_expired_lease
    ON audit_event_outbox (lease_until, outbox_id)
    WHERE status = 'PROCESSING';
CREATE INDEX ix_audit_outbox_quarantine
    ON audit_event_outbox (quarantined_at DESC, outbox_id)
    WHERE status = 'QUARANTINED';

CREATE TABLE audit_retention_policies (
    retention_class    VARCHAR(80) PRIMARY KEY,
    retain_for         INTERVAL NOT NULL,
    enabled            BOOLEAN NOT NULL DEFAULT FALSE,
    updated_at         TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_by         VARCHAR(200) NOT NULL,
    CONSTRAINT ck_audit_retention_positive CHECK (retain_for > INTERVAL '0 seconds')
);

CREATE OR REPLACE FUNCTION audit_reject_event_mutation()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
DECLARE
    policy audit_retention_policies%ROWTYPE;
BEGIN
    IF TG_OP = 'DELETE' AND current_user = 'qa_audit_retention' THEN
        SELECT * INTO policy
          FROM audit_retention_policies
         WHERE retention_class = OLD.retention_class
           AND enabled;
        IF FOUND AND OLD.recorded_at < now() - policy.retain_for THEN
            RETURN OLD;
        END IF;
        RAISE EXCEPTION 'Audit event is not eligible for approved retention purge' USING ERRCODE = '55000';
    END IF;
    RAISE EXCEPTION 'Canonical Audit events are append-only' USING ERRCODE = '55000';
END;
$$;

CREATE TRIGGER trg_audit_events_append_only
BEFORE UPDATE OR DELETE ON audit_events
FOR EACH ROW EXECUTE FUNCTION audit_reject_event_mutation();

DO $audit_privileges$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_runtime') THEN
        GRANT SELECT, INSERT ON TABLE audit_events TO qa_runtime;
        REVOKE UPDATE, DELETE, TRUNCATE ON TABLE audit_events FROM qa_runtime;
        GRANT SELECT, INSERT, UPDATE ON TABLE audit_event_outbox TO qa_runtime;
        REVOKE DELETE, TRUNCATE ON TABLE audit_event_outbox FROM qa_runtime;
        REVOKE INSERT, UPDATE, DELETE, TRUNCATE ON TABLE audit_retention_policies FROM qa_runtime;
        GRANT SELECT ON TABLE audit_retention_policies TO qa_runtime;
    END IF;

    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_audit_query') THEN
        GRANT USAGE ON SCHEMA public TO qa_audit_query;
        REVOKE CREATE ON SCHEMA public FROM qa_audit_query;
        GRANT SELECT ON TABLE audit_events TO qa_audit_query;
        REVOKE INSERT, UPDATE, DELETE, TRUNCATE ON TABLE audit_events FROM qa_audit_query;
        REVOKE ALL ON TABLE audit_event_outbox, audit_retention_policies FROM qa_audit_query;
    END IF;

    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_audit_retention') THEN
        GRANT USAGE ON SCHEMA public TO qa_audit_retention;
        REVOKE CREATE ON SCHEMA public FROM qa_audit_retention;
        REVOKE ALL ON TABLE audit_events FROM qa_audit_retention;
        GRANT SELECT, DELETE ON TABLE audit_events TO qa_audit_retention;
        REVOKE ALL ON TABLE audit_event_outbox FROM qa_audit_retention;
        GRANT SELECT ON TABLE audit_retention_policies TO qa_audit_retention;
    END IF;
END;
$audit_privileges$;

COMMENT ON TABLE audit_events IS
    'Canonical append-only Audit event store. Detailed prompts, responses, tool payloads and stack traces are forbidden.';
COMMENT ON TABLE audit_event_outbox IS
    'Leased at-least-once delivery queue for canonical Audit envelopes; terminal failures remain quarantined.';
COMMENT ON TABLE audit_retention_policies IS
    'Owner-approved retention classes. Empty by default so no canonical event is eligible for deletion.';
COMMENT ON FUNCTION audit_jsonb_contains_forbidden_key(JSONB) IS
    'Recursive DB backstop for forbidden secret and raw AI-content keys.';
