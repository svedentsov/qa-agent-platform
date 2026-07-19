-- Durable chat branch/turn lineage. The server owns branch selection; client-side message trees
-- and attachment caches are compatibility hints only and never runtime authority.

-- V328 required a FORK parent to remain active on every update. That made a fork impossible to
-- activate after atomically deactivating its parent and made an older fork impossible to select.
-- Parent activity is an INSERT-time fork precondition; persisted lineage remains valid afterwards.
CREATE OR REPLACE FUNCTION enforce_agent_chat_branch_lineage_and_cas()
RETURNS trigger
LANGUAGE plpgsql
AS $$
DECLARE
    fork_role VARCHAR(50);
    parent_active BOOLEAN;
BEGIN
    IF NEW.branch_kind = 'FORK' THEN
        SELECT message.role
          INTO fork_role
          FROM chat_messages message
         WHERE message.session_id = NEW.session_id
           AND message.id = NEW.fork_point_turn_id
         FOR KEY SHARE;
        IF NOT FOUND OR fork_role <> 'USER' THEN
            RAISE EXCEPTION 'fork point must be an accepted USER message in the same session'
                USING ERRCODE = '23514';
        END IF;

        SELECT branch.active
          INTO parent_active
          FROM agent_chat_branches branch
         WHERE branch.session_id = NEW.session_id
           AND branch.branch_id = NEW.parent_branch_id
         FOR KEY SHARE;
        IF NOT FOUND OR (TG_OP = 'INSERT' AND NOT parent_active) THEN
            RAISE EXCEPTION 'fork parent must be a registered active branch in the same session at fork creation'
                USING ERRCODE = '23514';
        END IF;
    END IF;

    IF TG_OP = 'UPDATE' AND (
        NEW.active IS DISTINCT FROM OLD.active
        OR NEW.updated_at IS DISTINCT FROM OLD.updated_at
        OR NEW.optimistic_version IS DISTINCT FROM OLD.optimistic_version
    ) THEN
        IF NEW.optimistic_version <> OLD.optimistic_version + 1
            OR NEW.updated_at <= OLD.updated_at THEN
            RAISE EXCEPTION 'agent chat branch state update requires optimistic_version CAS and a newer updated_at'
                USING ERRCODE = '23514';
        END IF;
    END IF;
    RETURN NEW;
END $$;

-- Every pre-existing session receives its deterministic default branch. A session that already
-- has an active durable fork keeps that fork active.
INSERT INTO agent_chat_branches(
    branch_id,
    session_id,
    branch_kind,
    parent_branch_id,
    fork_point_turn_id,
    active,
    created_by,
    created_at,
    updated_at,
    optimistic_version
)
SELECT
    agent_default_branch_id(session.session_id),
    session.session_id,
    'DEFAULT',
    NULL,
    NULL,
    NOT EXISTS (
        SELECT 1
          FROM agent_chat_branches active_branch
         WHERE active_branch.session_id = session.session_id
           AND active_branch.active = TRUE
    ),
    'v331-backfill',
    COALESCE(session.created_at, now()),
    GREATEST(COALESCE(session.updated_at, session.created_at, now()), COALESCE(session.created_at, now())),
    0
FROM chat_sessions session
WHERE NOT EXISTS (
    SELECT 1
      FROM agent_chat_branches existing
     WHERE existing.session_id = session.session_id
       AND existing.branch_kind = 'DEFAULT'
)
ON CONFLICT (branch_id) DO NOTHING;

-- Normalize transitional data before installing the at-most-one guard. The newest state wins;
-- the canonical default wins deterministic ties.
WITH ranked_active AS (
    SELECT branch.branch_id,
           row_number() OVER (
               PARTITION BY branch.session_id
               ORDER BY branch.updated_at DESC,
                        (branch.branch_kind = 'DEFAULT') DESC,
                        branch.branch_id
           ) AS ordinal
      FROM agent_chat_branches branch
     WHERE branch.active = TRUE
)
UPDATE agent_chat_branches branch
   SET active = FALSE,
       updated_at = GREATEST(clock_timestamp(), branch.updated_at + interval '1 microsecond'),
       optimistic_version = branch.optimistic_version + 1
  FROM ranked_active ranked
 WHERE ranked.branch_id = branch.branch_id
   AND ranked.ordinal > 1;

WITH selected AS (
    SELECT DISTINCT ON (branch.session_id)
           branch.branch_id
      FROM agent_chat_branches branch
     WHERE NOT EXISTS (
         SELECT 1
           FROM agent_chat_branches active_branch
          WHERE active_branch.session_id = branch.session_id
            AND active_branch.active = TRUE
     )
     ORDER BY branch.session_id,
              (branch.branch_kind = 'DEFAULT') DESC,
              branch.updated_at DESC,
              branch.branch_id
)
UPDATE agent_chat_branches branch
   SET active = TRUE,
       updated_at = GREATEST(clock_timestamp(), branch.updated_at + interval '1 microsecond'),
       optimistic_version = branch.optimistic_version + 1
  FROM selected
 WHERE selected.branch_id = branch.branch_id;

-- V328 installed deferred foreign keys on agent_chat_branches. Backfilling a non-empty deployment
-- therefore leaves pending constraint-trigger events until transaction commit, and PostgreSQL
-- refuses to build an index on a table with such pending events. Flush the already-normalized
-- branch rows before installing the uniqueness guard, then restore deferred semantics for the
-- remainder of this migration.
SET CONSTRAINTS ALL IMMEDIATE;
SET CONSTRAINTS ALL DEFERRED;

CREATE UNIQUE INDEX IF NOT EXISTS uq_agent_chat_branches_one_active_session
    ON agent_chat_branches(session_id)
    WHERE active = TRUE;

CREATE OR REPLACE FUNCTION enforce_exactly_one_active_agent_chat_branch()
RETURNS trigger
LANGUAGE plpgsql
AS $$
DECLARE
    checked_session_id UUID := COALESCE(NEW.session_id, OLD.session_id);
    active_count BIGINT;
BEGIN
    -- A cascading chat-session delete intentionally removes every branch.
    IF NOT EXISTS (
        SELECT 1 FROM chat_sessions session WHERE session.session_id = checked_session_id
    ) THEN
        IF TG_OP = 'DELETE' THEN
            RETURN OLD;
        END IF;
        RETURN NEW;
    END IF;
    SELECT count(*)
      INTO active_count
      FROM agent_chat_branches branch
     WHERE branch.session_id = checked_session_id
       AND branch.active = TRUE;
    IF active_count <> 1 THEN
        RAISE EXCEPTION 'chat session must have exactly one active durable branch'
            USING ERRCODE = '23514';
    END IF;
    IF TG_OP = 'DELETE' THEN
        RETURN OLD;
    END IF;
    RETURN NEW;
END $$;

DROP TRIGGER IF EXISTS trg_agent_chat_branch_exactly_one_active
    ON agent_chat_branches;
CREATE CONSTRAINT TRIGGER trg_agent_chat_branch_exactly_one_active
    AFTER INSERT OR UPDATE OR DELETE ON agent_chat_branches
    DEFERRABLE INITIALLY DEFERRED
    FOR EACH ROW
    EXECUTE FUNCTION enforce_exactly_one_active_agent_chat_branch();

-- The branch invariant starts when the chat session is created, not only after its first
-- message. This closes the empty-session window and makes activeBranchId immediately durable.
CREATE OR REPLACE FUNCTION create_default_agent_chat_branch_for_session()
RETURNS trigger
LANGUAGE plpgsql
AS $$
BEGIN
    INSERT INTO agent_chat_branches(
        branch_id,
        session_id,
        branch_kind,
        parent_branch_id,
        fork_point_turn_id,
        active,
        created_by,
        created_at,
        updated_at,
        optimistic_version
    ) VALUES (
        agent_default_branch_id(NEW.session_id),
        NEW.session_id,
        'DEFAULT',
        NULL,
        NULL,
        TRUE,
        'database-session-create',
        COALESCE(NEW.created_at, clock_timestamp()),
        GREATEST(
            COALESCE(NEW.updated_at, NEW.created_at, clock_timestamp()),
            COALESCE(NEW.created_at, clock_timestamp())
        ),
        0
    )
    ON CONFLICT (branch_id) DO NOTHING;
    RETURN NEW;
END $$;

DROP TRIGGER IF EXISTS trg_chat_session_default_agent_branch
    ON chat_sessions;
CREATE TRIGGER trg_chat_session_default_agent_branch
    AFTER INSERT ON chat_sessions
    FOR EACH ROW
    EXECUTE FUNCTION create_default_agent_chat_branch_for_session();

-- Binding rows describe immutable accepted-turn history. New-turn APIs still require the current
-- active branch before insert, while migration/backfill and an already accepted run may address a
-- registered branch that became inactive after a user switch.
CREATE OR REPLACE FUNCTION enforce_agent_session_binding_coordinates()
RETURNS trigger
LANGUAGE plpgsql
AS $$
DECLARE
    registered_branch BOOLEAN;
    accepted_role VARCHAR(50);
BEGIN
    SELECT TRUE
      INTO registered_branch
      FROM agent_chat_branches branch
     WHERE branch.session_id = NEW.session_id
       AND branch.branch_id = NEW.branch_id
     FOR KEY SHARE;
    IF NOT FOUND OR NOT registered_branch THEN
        RAISE EXCEPTION 'binding branch is not registered in the same session'
            USING ERRCODE = '23514';
    END IF;

    SELECT message.role
      INTO accepted_role
      FROM chat_messages message
     WHERE message.session_id = NEW.session_id
       AND message.id = NEW.turn_id
     FOR KEY SHARE;
    IF NOT FOUND OR accepted_role <> 'USER' THEN
        RAISE EXCEPTION 'binding turn must be an accepted USER message in the same session'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END $$;

ALTER TABLE chat_messages
    ADD COLUMN IF NOT EXISTS branch_id UUID,
    ADD COLUMN IF NOT EXISTS turn_id UUID;

-- Backfill every valid historical USER/ASSISTANT pair onto the canonical default branch. The
-- nullable pair remains backward compatible for malformed historical assistant rows whose parent
-- no longer exists; all new valid rows are populated by the INSERT trigger below.
UPDATE chat_messages message
   SET branch_id = agent_default_branch_id(message.session_id),
       turn_id = message.id
 WHERE message.role = 'USER'
   AND message.branch_id IS NULL
   AND message.turn_id IS NULL;

UPDATE chat_messages assistant
   SET branch_id = agent_default_branch_id(assistant.session_id),
       turn_id = accepted_user.id
  FROM chat_messages accepted_user
 WHERE assistant.role = 'ASSISTANT'
   AND assistant.branch_id IS NULL
   AND assistant.turn_id IS NULL
   AND accepted_user.session_id = assistant.session_id
   AND accepted_user.id = assistant.parent_id
   AND accepted_user.role = 'USER';

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint WHERE conname = 'fk_chat_messages_registered_branch'
    ) THEN
        ALTER TABLE chat_messages
            ADD CONSTRAINT fk_chat_messages_registered_branch
            FOREIGN KEY (session_id, branch_id)
            REFERENCES agent_chat_branches(session_id, branch_id)
            ON DELETE RESTRICT
            DEFERRABLE INITIALLY DEFERRED;
    END IF;
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint WHERE conname = 'fk_chat_messages_accepted_turn'
    ) THEN
        ALTER TABLE chat_messages
            ADD CONSTRAINT fk_chat_messages_accepted_turn
            FOREIGN KEY (session_id, turn_id)
            REFERENCES chat_messages(session_id, id)
            ON DELETE RESTRICT
            DEFERRABLE INITIALLY DEFERRED;
    END IF;
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint WHERE conname = 'chk_chat_messages_branch_turn_pair'
    ) THEN
        ALTER TABLE chat_messages
            ADD CONSTRAINT chk_chat_messages_branch_turn_pair CHECK (
                (branch_id IS NULL AND turn_id IS NULL)
                OR (branch_id IS NOT NULL AND turn_id IS NOT NULL)
            );
    END IF;
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint WHERE conname = 'chk_chat_messages_turn_shape'
    ) THEN
        ALTER TABLE chat_messages
            ADD CONSTRAINT chk_chat_messages_turn_shape CHECK (
                branch_id IS NULL
                OR (role = 'USER' AND turn_id = id)
                OR (role = 'ASSISTANT' AND turn_id = parent_id)
            );
    END IF;
END $$;

CREATE INDEX IF NOT EXISTS idx_chat_messages_session_branch_created
    ON chat_messages(session_id, branch_id, created_at, id);
CREATE INDEX IF NOT EXISTS idx_chat_messages_session_turn
    ON chat_messages(session_id, turn_id, created_at, id);

CREATE OR REPLACE FUNCTION populate_and_validate_chat_message_coordinates()
RETURNS trigger
LANGUAGE plpgsql
AS $$
DECLARE
    selected_branch_id UUID;
    selected_branch_active BOOLEAN;
    accepted_role VARCHAR(50);
BEGIN
    IF (NEW.branch_id IS NULL) <> (NEW.turn_id IS NULL) THEN
        RAISE EXCEPTION 'chat message branch_id and turn_id must be supplied together'
            USING ERRCODE = '23514';
    END IF;

    IF NEW.branch_id IS NULL AND NEW.role IN ('USER', 'ASSISTANT') THEN
        IF NEW.role = 'ASSISTANT' AND NEW.parent_id IS NULL THEN
            RETURN NEW;
        END IF;
        SELECT branch.branch_id
          INTO selected_branch_id
          FROM agent_chat_branches branch
         WHERE branch.session_id = NEW.session_id
           AND branch.active = TRUE
         FOR KEY SHARE;
        IF NOT FOUND THEN
            selected_branch_id := agent_default_branch_id(NEW.session_id);
            INSERT INTO agent_chat_branches(
                branch_id, session_id, branch_kind, active, created_by, created_at, updated_at
            ) VALUES (
                selected_branch_id, NEW.session_id, 'DEFAULT', TRUE, 'database-default', now(), now()
            )
            ON CONFLICT (branch_id) DO NOTHING;
        END IF;
        NEW.branch_id := selected_branch_id;
        NEW.turn_id := CASE WHEN NEW.role = 'USER' THEN NEW.id ELSE NEW.parent_id END;
    END IF;

    IF NEW.branch_id IS NULL THEN
        RETURN NEW;
    END IF;

    SELECT branch.active
      INTO selected_branch_active
      FROM agent_chat_branches branch
     WHERE branch.session_id = NEW.session_id
       AND branch.branch_id = NEW.branch_id
     FOR KEY SHARE;
    IF NOT FOUND OR (NEW.role = 'USER' AND NOT selected_branch_active) THEN
        RAISE EXCEPTION 'USER message must be accepted on the session active branch'
            USING ERRCODE = '23514';
    END IF;

    IF NEW.role = 'USER' AND NEW.turn_id <> NEW.id THEN
        RAISE EXCEPTION 'USER message turn_id must equal its durable message id'
            USING ERRCODE = '23514';
    END IF;
    IF NEW.role = 'ASSISTANT' THEN
        SELECT message.role
          INTO accepted_role
          FROM chat_messages message
         WHERE message.session_id = NEW.session_id
           AND message.id = NEW.turn_id
         FOR KEY SHARE;
        IF NOT FOUND OR accepted_role <> 'USER' OR NEW.parent_id IS DISTINCT FROM NEW.turn_id THEN
            RAISE EXCEPTION 'ASSISTANT message must reference an accepted USER turn in the same session'
                USING ERRCODE = '23514';
        END IF;
    END IF;
    RETURN NEW;
END $$;

DROP TRIGGER IF EXISTS trg_chat_message_populate_coordinates
    ON chat_messages;
CREATE TRIGGER trg_chat_message_populate_coordinates
    BEFORE INSERT ON chat_messages
    FOR EACH ROW
    EXECUTE FUNCTION populate_and_validate_chat_message_coordinates();

CREATE OR REPLACE FUNCTION reject_chat_message_coordinate_mutation()
RETURNS trigger
LANGUAGE plpgsql
AS $$
BEGIN
    IF NEW.session_id IS DISTINCT FROM OLD.session_id
        OR NEW.branch_id IS DISTINCT FROM OLD.branch_id
        OR NEW.turn_id IS DISTINCT FROM OLD.turn_id
        OR NEW.role IS DISTINCT FROM OLD.role
        OR NEW.parent_id IS DISTINCT FROM OLD.parent_id THEN
        RAISE EXCEPTION 'chat message session, branch, turn, role and parent coordinates are immutable'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END $$;

DROP TRIGGER IF EXISTS trg_chat_message_coordinates_immutable
    ON chat_messages;
CREATE TRIGGER trg_chat_message_coordinates_immutable
    BEFORE UPDATE ON chat_messages
    FOR EACH ROW
    EXECUTE FUNCTION reject_chat_message_coordinate_mutation();

-- V329 predates message.branch_id. Complete the database proof so an evidence record from another
-- branch at the same USER fork point cannot be attached to this assistant.
CREATE OR REPLACE FUNCTION validate_agent_runtime_citation_link()
RETURNS trigger
LANGUAGE plpgsql
AS $$
DECLARE
    message_role VARCHAR(50);
    message_session_id UUID;
    message_branch_id UUID;
    message_turn_id UUID;
    evidence_session_id UUID;
    evidence_branch_id UUID;
    evidence_turn_id UUID;
BEGIN
    SELECT message.role, message.session_id, message.branch_id, message.turn_id
      INTO message_role, message_session_id, message_branch_id, message_turn_id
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
    IF message_session_id IS NULL OR message_branch_id IS NULL OR message_turn_id IS NULL
        OR evidence_session_id IS NULL OR evidence_branch_id IS NULL OR evidence_turn_id IS NULL THEN
        RAISE EXCEPTION 'citation message and evidence must have complete chat coordinates'
            USING ERRCODE = '23514';
    END IF;
    IF evidence_session_id IS DISTINCT FROM message_session_id
        OR evidence_branch_id IS DISTINCT FROM message_branch_id
        OR evidence_turn_id IS DISTINCT FROM message_turn_id THEN
        RAISE EXCEPTION 'citation evidence belongs to another accepted chat branch or turn'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END $$;

-- A server-side active transcript projection. For every ancestor branch it includes messages only
-- through the child fork-point USER turn, so sibling assistants and later inactive-branch turns
-- cannot leak into history, memory, prompts or UI reloads.
CREATE OR REPLACE VIEW agent_active_chat_messages AS
WITH RECURSIVE branch_lineage AS (
    SELECT branch.session_id,
           branch.branch_id,
           branch.parent_branch_id,
           branch.fork_point_turn_id,
           NULL::UUID AS cutoff_turn_id,
           0 AS depth
      FROM agent_chat_branches branch
     WHERE branch.active = TRUE
    UNION ALL
    SELECT parent.session_id,
           parent.branch_id,
           parent.parent_branch_id,
           parent.fork_point_turn_id,
           child.fork_point_turn_id AS cutoff_turn_id,
           child.depth + 1
      FROM branch_lineage child
      JOIN agent_chat_branches parent
        ON parent.session_id = child.session_id
       AND parent.branch_id = child.parent_branch_id
)
SELECT message.*
  FROM branch_lineage lineage
  JOIN chat_messages message
    ON message.session_id = lineage.session_id
   AND message.branch_id = lineage.branch_id
  LEFT JOIN chat_messages cutoff
    ON cutoff.session_id = lineage.session_id
   AND cutoff.id = lineage.cutoff_turn_id
 WHERE lineage.depth = 0
    OR message.id = lineage.cutoff_turn_id
    OR (message.created_at, message.id) < (cutoff.created_at, cutoff.id);

COMMENT ON VIEW agent_active_chat_messages IS
    'Server-authoritative transcript for the exactly-one active branch and its cutoff ancestor lineage.';
COMMENT ON COLUMN chat_messages.branch_id IS
    'Server-selected durable branch accepted for this message; nullable only for malformed legacy rows.';
COMMENT ON COLUMN chat_messages.turn_id IS
    'Durable USER turn coordinate. USER rows reference themselves; ASSISTANT rows reference parent USER.';
