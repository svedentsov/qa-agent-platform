-- A queued human command must retain who prepared it and which access decision
-- has to be repeated before execution. Existing/service tasks remain nullable.
ALTER TABLE async_tasks
    ADD COLUMN IF NOT EXISTS actor_user_id UUID,
    ADD COLUMN IF NOT EXISTS authorization_stamp VARCHAR(128),
    ADD COLUMN IF NOT EXISTS required_permission VARCHAR(100),
    ADD COLUMN IF NOT EXISTS resource_scope_type VARCHAR(20),
    ADD COLUMN IF NOT EXISTS resource_scope_id VARCHAR(512),
    ADD COLUMN IF NOT EXISTS authorization_captured_at TIMESTAMP WITH TIME ZONE;

ALTER TABLE async_tasks
    ADD CONSTRAINT fk_async_tasks_actor_user
        FOREIGN KEY (actor_user_id) REFERENCES iam_users (id) ON DELETE RESTRICT,
    ADD CONSTRAINT fk_async_tasks_required_permission
        FOREIGN KEY (required_permission) REFERENCES iam_permissions (code) ON DELETE RESTRICT,
    ADD CONSTRAINT chk_async_tasks_authorization_snapshot_complete CHECK (
        (actor_user_id IS NULL
            AND authorization_stamp IS NULL
            AND required_permission IS NULL
            AND resource_scope_type IS NULL
            AND resource_scope_id IS NULL
            AND authorization_captured_at IS NULL)
        OR
        (actor_user_id IS NOT NULL
            AND NULLIF(BTRIM(authorization_stamp), '') IS NOT NULL
            AND NULLIF(BTRIM(required_permission), '') IS NOT NULL
            AND resource_scope_type IN ('INSTANCE', 'OWNER', 'PROJECT', 'TENANT')
            AND NULLIF(BTRIM(resource_scope_id), '') IS NOT NULL
            AND authorization_captured_at IS NOT NULL)
    );

CREATE INDEX IF NOT EXISTS idx_async_tasks_actor_open
    ON async_tasks (actor_user_id, status, created_at DESC)
    WHERE actor_user_id IS NOT NULL;

COMMENT ON COLUMN async_tasks.actor_user_id IS
    'Human actor to re-authorize before queued execution; null for typed service/legacy tasks.';
COMMENT ON COLUMN async_tasks.authorization_stamp IS
    'Non-authoritative IAM stamp captured at submission and compared with current effective access.';
COMMENT ON COLUMN async_tasks.required_permission IS
    'Permission that must still be effective before task start and sensitive side effects.';
COMMENT ON COLUMN async_tasks.resource_scope_type IS
    'Independent resource-scope dimension: INSTANCE, OWNER, PROJECT, or TENANT.';
COMMENT ON COLUMN async_tasks.resource_scope_id IS
    'Resource coordinate checked independently from the global permission.';
