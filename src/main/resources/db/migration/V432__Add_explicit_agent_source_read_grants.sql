ALTER TABLE knowledge_pages
    ADD COLUMN owner_user_id UUID REFERENCES iam_users (id) ON DELETE RESTRICT;

UPDATE knowledge_pages page
   SET owner_user_id = iam_user.id
  FROM iam_users iam_user
 WHERE page.owner_user_id IS NULL
   AND page.source_owner_id IS NOT NULL
   AND iam_user.normalized_username = lower(btrim(page.source_owner_id));

CREATE INDEX ix_knowledge_pages_owner_user_id
    ON knowledge_pages (owner_user_id)
    WHERE owner_user_id IS NOT NULL;

COMMENT ON COLUMN knowledge_pages.owner_user_id IS
    'Immutable owner of user-created private page content; NULL is retained only for legacy global pages.';

CREATE TABLE agent_source_grants
(
    grant_id         UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    source_id        UUID        NOT NULL REFERENCES agent_sources (source_id) ON DELETE CASCADE,
    grantee_user_id  UUID        NOT NULL REFERENCES iam_users (id) ON DELETE RESTRICT,
    permission       VARCHAR(16) NOT NULL DEFAULT 'READ',
    granted_by       UUID        NOT NULL REFERENCES iam_users (id) ON DELETE RESTRICT,
    created_at       TIMESTAMPTZ NOT NULL DEFAULT now(),
    revoked_at       TIMESTAMPTZ,
    revoked_by       UUID REFERENCES iam_users (id) ON DELETE RESTRICT,

    CONSTRAINT ck_agent_source_grants_permission CHECK (permission IN ('READ')),
    CONSTRAINT ck_agent_source_grants_revocation CHECK (
        (revoked_at IS NULL AND revoked_by IS NULL)
        OR (revoked_at IS NOT NULL AND revoked_by IS NOT NULL AND revoked_at >= created_at)
    ),
    CONSTRAINT ck_agent_source_grants_not_self_granted CHECK (grantee_user_id <> granted_by)
);

CREATE UNIQUE INDEX uq_agent_source_grants_active_read
    ON agent_source_grants (source_id, grantee_user_id, permission)
    WHERE revoked_at IS NULL;

CREATE INDEX ix_agent_source_grants_grantee_active
    ON agent_source_grants (grantee_user_id, source_id)
    WHERE revoked_at IS NULL;

CREATE INDEX ix_agent_source_grants_source_history
    ON agent_source_grants (source_id, created_at DESC);

COMMENT ON TABLE agent_source_grants IS
    'Explicit, revocable read capabilities for canonical agent sources. Historical rows are retained for audit.';
COMMENT ON COLUMN agent_source_grants.grantee_user_id IS
    'Immutable IAM subject identifier; usernames, email addresses and display names are never used as grants.';
