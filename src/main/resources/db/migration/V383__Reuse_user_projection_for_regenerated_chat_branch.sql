-- Regeneration opens a new journal and branch for a new ASSISTANT answer, but it deliberately
-- reuses the immutable USER message at the fork point. Its USER projection already exists under
-- the original message branch and must be verified, not rewritten with the fork coordinates.
CREATE OR REPLACE FUNCTION enqueue_canonical_turn_journal_projection()
RETURNS trigger
LANGUAGE plpgsql
AS $$
DECLARE
    affected_rows BIGINT;
    accepted_user_branch UUID;
    regeneration_fork BOOLEAN;
BEGIN
    IF NEW.event_kind = 'TURN_ACCEPTED' THEN
        SELECT message.branch_id
          INTO accepted_user_branch
          FROM chat_messages message
         WHERE message.session_id = NEW.session_id
           AND message.id = NEW.turn_id
           AND message.role = 'USER';

        regeneration_fork := accepted_user_branch IS DISTINCT FROM NEW.branch_id
            AND EXISTS (
                SELECT 1
                  FROM agent_chat_branches branch
                 WHERE branch.session_id = NEW.session_id
                   AND branch.branch_id = NEW.branch_id
                   AND branch.branch_kind = 'FORK'
                   AND branch.fork_point_turn_id = NEW.turn_id
            );

        IF regeneration_fork THEN
            PERFORM 1
              FROM conversation_projection_outbox projection
             WHERE projection.event_key = 'USER_TURN_ACCEPTED_V1:' || NEW.turn_id
               AND projection.event_type = 'USER_TURN_ACCEPTED_V1'
               AND projection.session_id = NEW.session_id
               AND projection.branch_id = accepted_user_branch
               AND projection.turn_id = NEW.turn_id
               AND projection.user_message_id = NEW.turn_id
               AND projection.assistant_message_id IS NULL;
            IF NOT FOUND THEN
                RAISE EXCEPTION 'regeneration requires the canonical projection of its inherited USER turn'
                    USING ERRCODE = '23514';
            END IF;
            RETURN NEW;
        END IF;

        INSERT INTO conversation_projection_outbox(
            event_key, event_type, session_id, branch_id, turn_id,
            user_message_id, task_id, payload_json, created_at, updated_at
        ) VALUES (
            'USER_TURN_ACCEPTED_V1:' || NEW.turn_id,
            'USER_TURN_ACCEPTED_V1', NEW.session_id, NEW.branch_id, NEW.turn_id,
            NEW.turn_id, NEW.task_id,
            jsonb_build_object(
                'schemaVersion', 1,
                'eventType', 'USER_TURN_ACCEPTED_V1',
                'sessionId', NEW.session_id,
                'branchId', NEW.branch_id,
                'turnId', NEW.turn_id,
                'userMessageId', NEW.turn_id,
                'taskId', NEW.task_id,
                'canonicalJournalId', NEW.journal_id,
                'canonicalJournalEventId', NEW.event_id
            ),
            NEW.occurred_at, now()
        ) ON CONFLICT (event_key) DO UPDATE
            SET payload_json = conversation_projection_outbox.payload_json || jsonb_build_object(
                    'canonicalJournalId', NEW.journal_id,
                    'canonicalJournalEventId', NEW.event_id
                ),
                task_id = COALESCE(conversation_projection_outbox.task_id, NEW.task_id),
                updated_at = now()
            WHERE conversation_projection_outbox.event_type = 'USER_TURN_ACCEPTED_V1'
              AND conversation_projection_outbox.session_id = NEW.session_id
              AND conversation_projection_outbox.branch_id = NEW.branch_id
              AND conversation_projection_outbox.turn_id = NEW.turn_id
              AND conversation_projection_outbox.user_message_id = NEW.turn_id
              AND conversation_projection_outbox.assistant_message_id IS NULL;
        GET DIAGNOSTICS affected_rows = ROW_COUNT;
        IF affected_rows <> 1 THEN
            RAISE EXCEPTION 'canonical USER projection key has different coordinates'
                USING ERRCODE = '23514';
        END IF;
    ELSIF NEW.event_kind = 'ASSISTANT_COMMITTED' THEN
        INSERT INTO conversation_projection_outbox(
            event_key, event_type, session_id, branch_id, turn_id,
            user_message_id, assistant_message_id, task_id,
            payload_json, created_at, updated_at
        ) VALUES (
            'ASSISTANT_TURN_COMMITTED_V1:' || NEW.assistant_message_id,
            'ASSISTANT_TURN_COMMITTED_V1', NEW.session_id, NEW.branch_id, NEW.turn_id,
            NEW.turn_id, NEW.assistant_message_id, NEW.task_id,
            jsonb_strip_nulls(jsonb_build_object(
                'schemaVersion', 1,
                'eventType', 'ASSISTANT_TURN_COMMITTED_V1',
                'sessionId', NEW.session_id,
                'branchId', NEW.branch_id,
                'turnId', NEW.turn_id,
                'userMessageId', NEW.turn_id,
                'assistantMessageId', NEW.assistant_message_id,
                'taskId', NEW.task_id,
                'outcome', NEW.outcome,
                'canonicalJournalId', NEW.journal_id,
                'canonicalJournalEventId', NEW.event_id
            )),
            NEW.occurred_at, now()
        ) ON CONFLICT (event_key) DO UPDATE
            SET payload_json = conversation_projection_outbox.payload_json
                    || jsonb_strip_nulls(jsonb_build_object(
                        'outcome', NEW.outcome,
                        'canonicalJournalId', NEW.journal_id,
                        'canonicalJournalEventId', NEW.event_id
                    )),
                task_id = COALESCE(conversation_projection_outbox.task_id, NEW.task_id),
                updated_at = now()
            WHERE conversation_projection_outbox.event_type = 'ASSISTANT_TURN_COMMITTED_V1'
              AND conversation_projection_outbox.session_id = NEW.session_id
              AND conversation_projection_outbox.branch_id = NEW.branch_id
              AND conversation_projection_outbox.turn_id = NEW.turn_id
              AND conversation_projection_outbox.user_message_id = NEW.turn_id
              AND conversation_projection_outbox.assistant_message_id = NEW.assistant_message_id;
        GET DIAGNOSTICS affected_rows = ROW_COUNT;
        IF affected_rows <> 1 THEN
            RAISE EXCEPTION 'canonical ASSISTANT projection key has different coordinates'
                USING ERRCODE = '23514';
        END IF;
    ELSIF NEW.event_kind = 'TURN_TERMINAL' AND NEW.assistant_message_id IS NOT NULL THEN
        UPDATE conversation_projection_outbox
           SET payload_json = payload_json || jsonb_build_object(
                   'outcome', NEW.outcome,
                   'terminalJournalEventId', NEW.event_id
               ),
               updated_at = now()
         WHERE event_key = 'ASSISTANT_TURN_COMMITTED_V1:' || NEW.assistant_message_id
           AND event_type = 'ASSISTANT_TURN_COMMITTED_V1'
           AND session_id = NEW.session_id
           AND branch_id = NEW.branch_id
           AND turn_id = NEW.turn_id
           AND assistant_message_id = NEW.assistant_message_id;
        GET DIAGNOSTICS affected_rows = ROW_COUNT;
        IF affected_rows <> 1 THEN
            RAISE EXCEPTION 'terminal journal event requires its canonical assistant projection'
                USING ERRCODE = '23514';
        END IF;
    END IF;
    RETURN NEW;
END;
$$;
