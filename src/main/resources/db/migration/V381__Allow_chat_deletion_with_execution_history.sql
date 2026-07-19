-- A chat is user-scoped data.  Removing it must also remove the execution records that belong
-- exclusively to that chat; otherwise an ordinary chat deletion is blocked by implementation
-- history that the user can no longer reach.

ALTER TABLE turn_journal_heads
    DROP CONSTRAINT IF EXISTS fk_turn_journal_session;

ALTER TABLE turn_journal_heads
    ADD CONSTRAINT fk_turn_journal_session
        FOREIGN KEY (session_id)
        REFERENCES chat_sessions(session_id)
        ON DELETE CASCADE;

-- A normal journal retention run retains a bounded cursor tombstone.  Deleting the owning chat
-- is different: the user explicitly removes the complete conversation, so no identifier from it
-- must be retained just to support a future resume request.
CREATE OR REPLACE FUNCTION retain_turn_journal_cursor_before_delete()
RETURNS trigger
LANGUAGE plpgsql
AS $$
BEGIN
    IF NOT EXISTS (
        SELECT 1
          FROM chat_sessions session
         WHERE session.session_id = OLD.session_id
    ) THEN
        RETURN OLD;
    END IF;

    IF OLD.status <> 'TERMINAL'
        OR OLD.terminal_event_id IS NULL
        OR OLD.terminal_outcome IS NULL
        OR OLD.terminal_at IS NULL
        OR OLD.next_sequence <= 0
        OR OLD.fully_projected_sequence <> OLD.next_sequence - 1
        OR NOT EXISTS (
            SELECT 1
              FROM turn_journal_events event
             WHERE event.event_id = OLD.terminal_event_id
               AND event.journal_id = OLD.journal_id
               AND event.terminal = TRUE
        ) THEN
        RAISE EXCEPTION 'retention requires a resolved terminal and fully projected turn journal'
            USING ERRCODE = '23514';
    END IF;

    INSERT INTO turn_journal_cursor_tombstones(
        journal_id, command_id, session_id, branch_id, turn_id,
        task_id, runtime_run_id, assistant_message_id, owner_user_id,
        last_sequence, terminal_outcome, terminal_at
    ) VALUES (
        OLD.journal_id, OLD.command_id, OLD.session_id, OLD.branch_id, OLD.turn_id,
        OLD.task_id, OLD.runtime_run_id, OLD.assistant_message_id, OLD.owner_user_id,
        OLD.next_sequence - 1, OLD.terminal_outcome, OLD.terminal_at
    ) ON CONFLICT (journal_id) DO NOTHING;

    INSERT INTO turn_journal_event_cursor_tombstones(
        event_id, journal_id, sequence, owner_user_id
    )
    SELECT event.event_id, event.journal_id, event.sequence, OLD.owner_user_id
      FROM turn_journal_events event
     WHERE event.journal_id = OLD.journal_id
    ON CONFLICT (event_id) DO NOTHING;

    RETURN OLD;
END;
$$;

-- Projection records have no independent meaning after their chat is gone.  NOT VALID keeps the
-- upgrade safe if an older installation already contains an orphaned legacy projection while the
-- constraint still protects all new data and performs cascaded cleanup for deleted chats.
ALTER TABLE conversation_projection_outbox
    DROP CONSTRAINT IF EXISTS fk_conversation_projection_outbox_session;

ALTER TABLE conversation_projection_outbox
    ADD CONSTRAINT fk_conversation_projection_outbox_session
        FOREIGN KEY (session_id)
        REFERENCES chat_sessions(session_id)
        ON DELETE CASCADE
        NOT VALID;

-- A committed agent turn and its delivery outbox are chat-owned records.  They must not prevent
-- either a whole-chat deletion or removal of the corresponding message.
ALTER TABLE agent_turn_commit_outbox
    DROP CONSTRAINT IF EXISTS fk_agent_turn_outbox_commit;

ALTER TABLE agent_turn_commit_outbox
    ADD CONSTRAINT fk_agent_turn_outbox_commit
        FOREIGN KEY (branch_id, turn_id)
        REFERENCES agent_turn_commits(branch_id, turn_id)
        ON DELETE CASCADE;

ALTER TABLE agent_turn_commits
    DROP CONSTRAINT IF EXISTS fk_agent_turn_commit_user;

ALTER TABLE agent_turn_commits
    ADD CONSTRAINT fk_agent_turn_commit_user
        FOREIGN KEY (session_id, turn_id)
        REFERENCES chat_messages(session_id, id)
        ON DELETE CASCADE;

ALTER TABLE agent_turn_commits
    DROP CONSTRAINT IF EXISTS fk_agent_turn_commit_assistant;

ALTER TABLE agent_turn_commits
    ADD CONSTRAINT fk_agent_turn_commit_assistant
        FOREIGN KEY (assistant_message_id)
        REFERENCES chat_messages(id)
        ON DELETE CASCADE;
