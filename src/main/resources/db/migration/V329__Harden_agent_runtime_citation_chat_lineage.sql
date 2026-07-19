-- A durable assistant citation is valid only when its evidence belongs to the exact accepted
-- USER turn that is the assistant message parent.  V325 checked only the message role and, when
-- present, the session id; NULL chat coordinates and evidence from another turn in the same
-- session could therefore be linked accidentally.

CREATE OR REPLACE FUNCTION validate_agent_runtime_citation_link()
RETURNS trigger
LANGUAGE plpgsql
AS $$
DECLARE
    message_role VARCHAR(50);
    message_session_id UUID;
    message_parent_id UUID;
    evidence_session_id UUID;
    evidence_branch_id UUID;
    evidence_turn_id UUID;
BEGIN
    SELECT message.role, message.session_id, message.parent_id
    INTO message_role, message_session_id, message_parent_id
    FROM chat_messages message
    WHERE message.id = NEW.assistant_message_id
    FOR KEY SHARE;

    IF NOT FOUND OR message_role <> 'ASSISTANT' THEN
        RAISE EXCEPTION 'citation target must be an assistant message'
            USING ERRCODE = '23514';
    END IF;

    SELECT evidence.session_id, evidence.branch_id, evidence.turn_id
    INTO evidence_session_id, evidence_branch_id, evidence_turn_id
    FROM agent_runtime_evidence evidence
    WHERE evidence.evidence_id = NEW.evidence_id
    FOR SHARE;

    IF NOT FOUND THEN
        RAISE EXCEPTION 'citation evidence does not exist'
            USING ERRCODE = '23503';
    END IF;
    IF evidence_session_id IS NULL
        OR evidence_branch_id IS NULL
        OR evidence_turn_id IS NULL THEN
        RAISE EXCEPTION 'citation evidence must have complete chat coordinates'
            USING ERRCODE = '23514';
    END IF;
    IF evidence_session_id IS DISTINCT FROM message_session_id THEN
        RAISE EXCEPTION 'citation evidence belongs to another chat session'
            USING ERRCODE = '23514';
    END IF;
    IF message_parent_id IS NULL OR evidence_turn_id IS DISTINCT FROM message_parent_id THEN
        RAISE EXCEPTION 'citation evidence belongs to another accepted chat turn'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END $$;

COMMENT ON FUNCTION validate_agent_runtime_citation_link() IS
    'Rejects citation links unless evidence has complete chat coordinates and belongs to the assistant parent USER turn.';
