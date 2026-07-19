CREATE TABLE IF NOT EXISTS agent_runtime_evidence
(
    evidence_id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    run_id UUID NOT NULL,
    session_id UUID,
    branch_id UUID,
    turn_id UUID,
    tool_call_id UUID NOT NULL,
    iteration INTEGER NOT NULL,
    source_id UUID NOT NULL,
    version_id UUID NOT NULL,
    chunk_id VARCHAR(1024) NOT NULL,
    content_hash VARCHAR(64) NOT NULL,
    excerpt TEXT NOT NULL,
    excerpt_hash VARCHAR(64) NOT NULL,
    retrieval_method VARCHAR(32) NOT NULL,
    score DOUBLE PRECISION,
    acl_decision VARCHAR(16) NOT NULL DEFAULT 'ALLOWED',
    metadata JSONB NOT NULL DEFAULT '{}'::jsonb,
    recorded_at TIMESTAMPTZ NOT NULL DEFAULT now(),

    CONSTRAINT fk_agent_runtime_evidence_source_version
        FOREIGN KEY (source_id, version_id)
        REFERENCES agent_source_versions(source_id, version_id)
        ON DELETE RESTRICT,
    CONSTRAINT uq_agent_runtime_evidence_fact
        UNIQUE (run_id, tool_call_id, source_id, version_id, chunk_id, excerpt_hash),
    CONSTRAINT chk_agent_runtime_evidence_chat_coordinates CHECK (
        (session_id IS NULL AND branch_id IS NULL AND turn_id IS NULL)
        OR (session_id IS NOT NULL AND branch_id IS NOT NULL AND turn_id IS NOT NULL)
    ),
    CONSTRAINT chk_agent_runtime_evidence_distinct_coordinates CHECK (
        run_id <> tool_call_id
        AND (session_id IS NULL OR (
            session_id <> branch_id
            AND session_id <> turn_id
            AND session_id <> run_id
            AND session_id <> tool_call_id
            AND branch_id <> turn_id
            AND branch_id <> run_id
            AND branch_id <> tool_call_id
            AND turn_id <> run_id
            AND turn_id <> tool_call_id
        ))
    ),
    CONSTRAINT chk_agent_runtime_evidence_iteration CHECK (iteration >= 0),
    CONSTRAINT chk_agent_runtime_evidence_chunk CHECK (btrim(chunk_id) <> ''),
    CONSTRAINT chk_agent_runtime_evidence_content_hash
        CHECK (content_hash ~ '^[0-9a-f]{64}$'),
    CONSTRAINT chk_agent_runtime_evidence_excerpt
        CHECK (btrim(excerpt) <> '' AND char_length(excerpt) <= 4000),
    CONSTRAINT chk_agent_runtime_evidence_excerpt_hash
        CHECK (excerpt_hash ~ '^[0-9a-f]{64}$'),
    CONSTRAINT chk_agent_runtime_evidence_method CHECK (
        retrieval_method IN ('RAW', 'FTS', 'VECTOR', 'SOURCE_READ', 'SOURCE_SEARCH', 'CHILD')
    ),
    CONSTRAINT chk_agent_runtime_evidence_score CHECK (
        score IS NULL OR (score <> 'NaN'::double precision AND score >= 0.0)
    ),
    CONSTRAINT chk_agent_runtime_evidence_acl CHECK (acl_decision = 'ALLOWED'),
    CONSTRAINT chk_agent_runtime_evidence_metadata CHECK (jsonb_typeof(metadata) = 'object')
);

CREATE INDEX IF NOT EXISTS idx_agent_runtime_evidence_run
    ON agent_runtime_evidence(run_id, iteration, recorded_at, evidence_id);

CREATE INDEX IF NOT EXISTS idx_agent_runtime_evidence_source_version
    ON agent_runtime_evidence(source_id, version_id, recorded_at DESC);

CREATE INDEX IF NOT EXISTS idx_agent_runtime_evidence_turn
    ON agent_runtime_evidence(session_id, turn_id, recorded_at)
    WHERE session_id IS NOT NULL AND turn_id IS NOT NULL;

CREATE TABLE IF NOT EXISTS agent_runtime_citation_links
(
    citation_id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    assistant_message_id UUID NOT NULL REFERENCES chat_messages(id) ON DELETE CASCADE,
    evidence_id UUID NOT NULL REFERENCES agent_runtime_evidence(evidence_id) ON DELETE RESTRICT,
    ordinal INTEGER NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),

    CONSTRAINT uq_agent_runtime_citation_message_evidence
        UNIQUE (assistant_message_id, evidence_id),
    CONSTRAINT uq_agent_runtime_citation_message_ordinal
        UNIQUE (assistant_message_id, ordinal),
    CONSTRAINT chk_agent_runtime_citation_ordinal CHECK (ordinal >= 0)
);

CREATE INDEX IF NOT EXISTS idx_agent_runtime_citation_evidence
    ON agent_runtime_citation_links(evidence_id, assistant_message_id);

CREATE OR REPLACE FUNCTION validate_agent_runtime_evidence()
RETURNS trigger
LANGUAGE plpgsql
AS $$
DECLARE
    registered_hash VARCHAR(64);
    registered_status VARCHAR(32);
    accepted_turn_role VARCHAR(50);
BEGIN
    SELECT version.content_hash, version.status
    INTO registered_hash, registered_status
    FROM agent_source_versions version
    WHERE version.source_id = NEW.source_id
      AND version.version_id = NEW.version_id
    FOR SHARE;

    IF NOT FOUND THEN
        RAISE EXCEPTION 'source version is not registered for evidence'
            USING ERRCODE = '23503';
    END IF;
    IF registered_status <> 'READY' THEN
        RAISE EXCEPTION 'source version is not READY for evidence'
            USING ERRCODE = '23514';
    END IF;
    IF NEW.content_hash IS DISTINCT FROM registered_hash THEN
        RAISE EXCEPTION 'evidence content hash does not match immutable source version'
            USING ERRCODE = '23514';
    END IF;
    IF NEW.excerpt_hash IS DISTINCT FROM encode(digest(convert_to(NEW.excerpt, 'UTF8'), 'sha256'), 'hex') THEN
        RAISE EXCEPTION 'evidence excerpt hash does not match excerpt bytes'
            USING ERRCODE = '23514';
    END IF;
    IF NEW.session_id IS NOT NULL THEN
        SELECT message.role
        INTO accepted_turn_role
        FROM chat_messages message
        WHERE message.id = NEW.turn_id
          AND message.session_id = NEW.session_id
        FOR KEY SHARE;

        IF NOT FOUND OR accepted_turn_role <> 'USER' THEN
            RAISE EXCEPTION 'evidence turn must be an accepted USER message in the same chat session'
                USING ERRCODE = '23514';
        END IF;
    END IF;
    RETURN NEW;
END $$;

DROP TRIGGER IF EXISTS trg_agent_runtime_evidence_validate ON agent_runtime_evidence;
CREATE TRIGGER trg_agent_runtime_evidence_validate
    BEFORE INSERT ON agent_runtime_evidence
    FOR EACH ROW
    EXECUTE FUNCTION validate_agent_runtime_evidence();

CREATE OR REPLACE FUNCTION reject_agent_runtime_evidence_mutation()
RETURNS trigger
LANGUAGE plpgsql
AS $$
BEGIN
    RAISE EXCEPTION 'agent runtime evidence is append-only'
        USING ERRCODE = '23514';
END $$;

DROP TRIGGER IF EXISTS trg_agent_runtime_evidence_append_only ON agent_runtime_evidence;
CREATE TRIGGER trg_agent_runtime_evidence_append_only
    BEFORE UPDATE OR DELETE ON agent_runtime_evidence
    FOR EACH ROW
    EXECUTE FUNCTION reject_agent_runtime_evidence_mutation();

CREATE OR REPLACE FUNCTION validate_agent_runtime_citation_link()
RETURNS trigger
LANGUAGE plpgsql
AS $$
DECLARE
    message_role VARCHAR(50);
    message_session_id UUID;
    evidence_session_id UUID;
BEGIN
    SELECT message.role, message.session_id
    INTO message_role, message_session_id
    FROM chat_messages message
    WHERE message.id = NEW.assistant_message_id
    FOR KEY SHARE;

    IF NOT FOUND OR message_role <> 'ASSISTANT' THEN
        RAISE EXCEPTION 'citation target must be an assistant message'
            USING ERRCODE = '23514';
    END IF;

    SELECT evidence.session_id
    INTO evidence_session_id
    FROM agent_runtime_evidence evidence
    WHERE evidence.evidence_id = NEW.evidence_id
    FOR SHARE;

    IF NOT FOUND THEN
        RAISE EXCEPTION 'citation evidence does not exist'
            USING ERRCODE = '23503';
    END IF;
    IF evidence_session_id IS NOT NULL AND evidence_session_id IS DISTINCT FROM message_session_id THEN
        RAISE EXCEPTION 'citation evidence belongs to another chat session'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END $$;

DROP TRIGGER IF EXISTS trg_agent_runtime_citation_validate ON agent_runtime_citation_links;
CREATE TRIGGER trg_agent_runtime_citation_validate
    BEFORE INSERT OR UPDATE ON agent_runtime_citation_links
    FOR EACH ROW
    EXECUTE FUNCTION validate_agent_runtime_citation_link();

COMMENT ON TABLE agent_runtime_evidence IS
    'Append-only, ACL-approved evidence pinned to an immutable Source Registry version and runtime tool call.';
COMMENT ON COLUMN agent_runtime_evidence.excerpt IS
    'Bounded excerpt actually supplied to the model or child agent; never raw forbidden content.';
COMMENT ON TABLE agent_runtime_citation_links IS
    'Durable ordered links from assistant messages to the exact evidence records used for their citations.';
