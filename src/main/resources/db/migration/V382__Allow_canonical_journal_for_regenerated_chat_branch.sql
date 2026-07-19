-- A regenerated answer is written to a new active branch, while its accepted USER turn remains
-- immutable in an ancestor branch. V346 required both rows to have the same branch_id and therefore
-- rejected every legitimate regeneration before the provider could run. Keep the exact-turn proof,
-- but also accept a registered fork whose declared fork point is that exact USER turn.
CREATE OR REPLACE FUNCTION validate_turn_journal_head_coordinates()
RETURNS trigger
LANGUAGE plpgsql
AS $$
DECLARE
    session_owner TEXT;
    accepted_role VARCHAR(50);
    accepted_branch UUID;
    accepted_turn UUID;
    accepted_on_journal_branch BOOLEAN;
    assistant_role VARCHAR(50);
    assistant_session UUID;
    assistant_branch UUID;
    assistant_turn UUID;
    native_session UUID;
    native_branch UUID;
    native_turn UUID;
    native_task UUID;
BEGIN
    IF TG_OP = 'INSERT' AND EXISTS (
        SELECT 1
          FROM turn_journal_cursor_tombstones tombstone
         WHERE tombstone.journal_id = NEW.journal_id
            OR tombstone.command_id = NEW.command_id
            OR (tombstone.session_id = NEW.session_id
                AND tombstone.branch_id = NEW.branch_id
                AND tombstone.turn_id = NEW.turn_id)
    ) THEN
        RAISE EXCEPTION 'retained turn journal cursor is gone and cannot be recreated'
            USING ERRCODE = '23514';
    END IF;

    SELECT session.user_name
      INTO session_owner
      FROM chat_sessions session
     WHERE session.session_id = NEW.session_id
     FOR KEY SHARE;
    IF NOT FOUND OR session_owner IS DISTINCT FROM NEW.owner_user_id THEN
        RAISE EXCEPTION 'turn journal owner does not own the exact session'
            USING ERRCODE = '23514';
    END IF;

    SELECT message.role, message.branch_id, message.turn_id
      INTO accepted_role, accepted_branch, accepted_turn
      FROM chat_messages message
     WHERE message.session_id = NEW.session_id
       AND message.id = NEW.turn_id
     FOR KEY SHARE;

    accepted_on_journal_branch := accepted_branch IS NOT DISTINCT FROM NEW.branch_id;
    IF NOT accepted_on_journal_branch THEN
        SELECT EXISTS (
            SELECT 1
              FROM agent_chat_branches branch
             WHERE branch.session_id = NEW.session_id
               AND branch.branch_id = NEW.branch_id
               AND branch.branch_kind = 'FORK'
               AND branch.fork_point_turn_id = NEW.turn_id
        ) INTO accepted_on_journal_branch;
    END IF;

    IF NOT FOUND OR accepted_role <> 'USER'
        OR NOT COALESCE(accepted_on_journal_branch, FALSE)
        OR accepted_turn IS DISTINCT FROM NEW.turn_id THEN
        RAISE EXCEPTION 'turn journal requires one exact accepted USER turn or its exact regeneration fork'
            USING ERRCODE = '23514';
    END IF;

    IF NEW.assistant_message_id IS NOT NULL THEN
        SELECT message.role, message.session_id, message.branch_id, message.turn_id
          INTO assistant_role, assistant_session, assistant_branch, assistant_turn
          FROM chat_messages message
         WHERE message.id = NEW.assistant_message_id
         FOR KEY SHARE;
        IF NOT FOUND OR assistant_role <> 'ASSISTANT'
            OR assistant_session IS DISTINCT FROM NEW.session_id
            OR assistant_branch IS DISTINCT FROM NEW.branch_id
            OR assistant_turn IS DISTINCT FROM NEW.turn_id THEN
            RAISE EXCEPTION 'turn journal assistant correlation has different coordinates'
                USING ERRCODE = '23514';
        END IF;
    END IF;

    IF NEW.runtime_run_id IS NOT NULL THEN
        IF NEW.task_id IS NULL THEN
            RAISE EXCEPTION 'runtime run correlation requires task_id'
                USING ERRCODE = '23514';
        END IF;
        SELECT native_run.session_id, native_run.branch_id, native_run.turn_id, native_run.task_id
          INTO native_session, native_branch, native_turn, native_task
          FROM agent_runtime_native_runs native_run
         WHERE native_run.run_id = NEW.runtime_run_id
         FOR KEY SHARE;
        IF NOT FOUND
            OR native_session IS DISTINCT FROM NEW.session_id
            OR native_branch IS DISTINCT FROM NEW.branch_id
            OR native_turn IS DISTINCT FROM NEW.turn_id
            OR native_task IS DISTINCT FROM NEW.task_id THEN
            RAISE EXCEPTION 'turn journal runtime correlation has different coordinates'
                USING ERRCODE = '23514';
        END IF;
    END IF;
    RETURN NEW;
END;
$$;
