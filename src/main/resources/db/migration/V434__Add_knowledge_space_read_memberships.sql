CREATE TABLE knowledge_space_memberships
(
    membership_id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    space_id UUID NOT NULL REFERENCES knowledge_spaces (id) ON DELETE CASCADE,
    user_id UUID NOT NULL REFERENCES iam_users (id) ON DELETE RESTRICT,
    permission VARCHAR(16) NOT NULL DEFAULT 'READ',
    granted_by UUID NOT NULL REFERENCES iam_users (id) ON DELETE RESTRICT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    revoked_at TIMESTAMPTZ,
    revoked_by UUID REFERENCES iam_users (id) ON DELETE RESTRICT,

    CONSTRAINT ck_knowledge_space_membership_permission CHECK (permission = 'READ'),
    CONSTRAINT ck_knowledge_space_membership_revocation CHECK (
        (revoked_at IS NULL AND revoked_by IS NULL)
        OR (revoked_at IS NOT NULL AND revoked_by IS NOT NULL AND revoked_at >= created_at)
    ),
    CONSTRAINT ck_knowledge_space_membership_not_self_granted CHECK (user_id <> granted_by)
);

CREATE UNIQUE INDEX uq_knowledge_space_memberships_active_read
    ON knowledge_space_memberships (space_id, user_id, permission)
    WHERE revoked_at IS NULL;

CREATE INDEX ix_knowledge_space_memberships_user_active
    ON knowledge_space_memberships (user_id, space_id)
    WHERE revoked_at IS NULL;

CREATE INDEX ix_knowledge_space_memberships_space_history
    ON knowledge_space_memberships (space_id, created_at DESC);

COMMENT ON TABLE knowledge_space_memberships IS
    'Durable, revocable READ capabilities for knowledge spaces. Historical rows are retained for audit.';

-- Existing canonical sources inherit the space coordinate of their durable legacy origin.
UPDATE agent_sources source
   SET space_id = origin_space.space_id,
       updated_at = now()
  FROM (
      SELECT origin.source_id, page.space_id
        FROM agent_source_legacy_origins origin
        JOIN knowledge_pages page
          ON origin.origin_type = 'KNOWLEDGE_PAGE'
         AND origin.origin_id = page.id
       WHERE origin.state IN ('MIGRATED', 'RECONCILED')
         AND page.space_id IS NOT NULL
      UNION
      SELECT origin.source_id, file.space_id
        FROM agent_source_legacy_origins origin
        JOIN file_metadata file
          ON origin.origin_type = 'FILE_METADATA'
         AND origin.origin_id = file.id
       WHERE origin.state IN ('MIGRATED', 'RECONCILED')
         AND file.space_id IS NOT NULL
  ) origin_space
 WHERE source.source_id = origin_space.source_id
   AND source.space_id IS DISTINCT FROM origin_space.space_id;

CREATE OR REPLACE FUNCTION agent_source_effective_reader_ids(requested_source_id UUID)
RETURNS JSONB
LANGUAGE sql
STABLE
SECURITY INVOKER
SET search_path = pg_catalog, public
AS $$
    SELECT COALESCE(jsonb_agg(reader.user_id::TEXT ORDER BY reader.user_id), '[]'::JSONB)
      FROM (
          SELECT grant_row.grantee_user_id AS user_id
            FROM agent_source_grants grant_row
           WHERE grant_row.source_id = requested_source_id
             AND grant_row.permission = 'READ'
             AND grant_row.revoked_at IS NULL
          UNION
          SELECT membership.user_id
            FROM agent_sources source
            JOIN knowledge_space_memberships membership
              ON membership.space_id = source.space_id
             AND membership.permission = 'READ'
             AND membership.revoked_at IS NULL
           WHERE source.source_id = requested_source_id
             AND source.deleted_at IS NULL
      ) reader;
$$;

COMMENT ON FUNCTION agent_source_effective_reader_ids(UUID) IS
    'Returns current immutable IAM readers from explicit source grants and live knowledge-space memberships.';

