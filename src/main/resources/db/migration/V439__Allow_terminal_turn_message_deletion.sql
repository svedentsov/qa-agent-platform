-- Deleting an individual chat turn must retire its fully projected canonical journal first.
-- The journal's retention trigger writes cursor tombstones before the cascading delete, while
-- non-terminal or incompletely projected journals remain protected by that trigger.

ALTER TABLE turn_journal_heads
    DROP CONSTRAINT IF EXISTS fk_turn_journal_turn;

ALTER TABLE turn_journal_heads
    ADD CONSTRAINT fk_turn_journal_turn
        FOREIGN KEY (session_id, turn_id)
        REFERENCES chat_messages(session_id, id)
        ON DELETE CASCADE;
