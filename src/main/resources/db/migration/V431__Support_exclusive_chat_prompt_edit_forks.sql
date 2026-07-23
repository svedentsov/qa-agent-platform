-- Prompt editing is not an in-place mutation of an accepted USER turn.  An edited prompt starts
-- a new durable branch whose ancestor transcript stops immediately before the edited turn.  The
-- existing inclusive mode remains the default for assistant regeneration, where the original
-- USER turn is intentionally shared by both assistant alternatives.
ALTER TABLE agent_chat_branches
    ADD COLUMN IF NOT EXISTS fork_point_inclusive BOOLEAN NOT NULL DEFAULT TRUE;

COMMENT ON COLUMN agent_chat_branches.fork_point_inclusive IS
    'TRUE for assistant regeneration (share the fork USER turn); FALSE for edited-prompt replacement (exclude it).';

ALTER TABLE agent_chat_branches
    DROP CONSTRAINT IF EXISTS chk_agent_chat_branches_fork_point_mode;

ALTER TABLE agent_chat_branches
    ADD CONSTRAINT chk_agent_chat_branches_fork_point_mode CHECK (
        branch_kind = 'FORK' OR fork_point_inclusive = TRUE
    );

-- Preserve the public shape of the view while making the ancestor cutoff mode branch-specific.
CREATE OR REPLACE VIEW agent_active_chat_messages AS
WITH RECURSIVE branch_lineage AS (
    SELECT branch.session_id,
           branch.branch_id,
           branch.parent_branch_id,
           branch.fork_point_turn_id,
           branch.fork_point_inclusive,
           NULL::UUID AS cutoff_turn_id,
           NULL::BOOLEAN AS cutoff_inclusive,
           0 AS depth
      FROM agent_chat_branches branch
     WHERE branch.active = TRUE
    UNION ALL
    SELECT parent.session_id,
           parent.branch_id,
           parent.parent_branch_id,
           parent.fork_point_turn_id,
           parent.fork_point_inclusive,
           child.fork_point_turn_id AS cutoff_turn_id,
           child.fork_point_inclusive AS cutoff_inclusive,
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
    OR (lineage.cutoff_inclusive = TRUE AND message.id = lineage.cutoff_turn_id)
    OR (message.created_at, message.id) < (cutoff.created_at, cutoff.id);

COMMENT ON VIEW agent_active_chat_messages IS
    'Server-authoritative transcript for the active branch; inclusive regeneration shares the fork USER, exclusive prompt edits replace it.';
