CREATE TABLE IF NOT EXISTS agent_task_workspace_scm_snapshots
(
    sequence_no            BIGSERIAL PRIMARY KEY,
    snapshot_id            UUID                     NOT NULL UNIQUE,
    workspace_id           UUID                     NOT NULL
        REFERENCES agent_task_workspaces(id) ON DELETE RESTRICT,
    snapshot_hash          CHAR(64)                 NOT NULL UNIQUE,
    repo_root              TEXT                     NOT NULL,
    worktree_path          TEXT                     NOT NULL,
    base_commit            VARCHAR(64),
    head_commit            VARCHAR(64),
    upstream_ref           TEXT,
    upstream_status        VARCHAR(16)              NOT NULL,
    upstream_reason        VARCHAR(80)              NOT NULL,
    uncommitted_status     VARCHAR(16)              NOT NULL,
    uncommitted_reason     VARCHAR(80)              NOT NULL,
    unpushed_status        VARCHAR(16)              NOT NULL,
    unpushed_reason        VARCHAR(80)              NOT NULL,
    diff_hash              CHAR(64),
    git_version            VARCHAR(160),
    snapshot_json          JSONB                    NOT NULL,
    observed_at            TIMESTAMP WITH TIME ZONE NOT NULL,
    created_at             TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT clock_timestamp(),
    CONSTRAINT chk_workspace_scm_snapshot_hash
        CHECK (snapshot_hash ~ '^[0-9a-f]{64}$'),
    CONSTRAINT chk_workspace_scm_diff_hash
        CHECK (diff_hash IS NULL OR diff_hash ~ '^[0-9a-f]{64}$'),
    CONSTRAINT chk_workspace_scm_base_commit
        CHECK (base_commit IS NULL OR base_commit ~ '^([0-9a-f]{40}|[0-9a-f]{64})$'),
    CONSTRAINT chk_workspace_scm_head_commit
        CHECK (head_commit IS NULL OR head_commit ~ '^([0-9a-f]{40}|[0-9a-f]{64})$'),
    CONSTRAINT chk_workspace_scm_upstream_status
        CHECK (upstream_status IN ('TRUE', 'FALSE', 'UNKNOWN')),
    CONSTRAINT chk_workspace_scm_uncommitted_status
        CHECK (uncommitted_status IN ('TRUE', 'FALSE', 'UNKNOWN')),
    CONSTRAINT chk_workspace_scm_unpushed_status
        CHECK (unpushed_status IN ('TRUE', 'FALSE', 'UNKNOWN')),
    CONSTRAINT chk_workspace_scm_reasons_present
        CHECK (
            NULLIF(BTRIM(upstream_reason), '') IS NOT NULL
            AND NULLIF(BTRIM(uncommitted_reason), '') IS NOT NULL
            AND NULLIF(BTRIM(unpushed_reason), '') IS NOT NULL
        ),
    CONSTRAINT chk_workspace_scm_paths_present
        CHECK (
            NULLIF(BTRIM(repo_root), '') IS NOT NULL
            AND NULLIF(BTRIM(worktree_path), '') IS NOT NULL
        ),
    CONSTRAINT chk_workspace_scm_snapshot_document
        CHECK (
            jsonb_typeof(snapshot_json) = 'object'
            AND snapshot_json ->> 'workspaceId' = workspace_id::TEXT
            AND snapshot_json ->> 'snapshotHash' = snapshot_hash
            AND snapshot_json #>> '{upstreamConfigured,status}' = upstream_status
            AND snapshot_json #>> '{upstreamConfigured,reasonCode}' = upstream_reason
            AND snapshot_json #>> '{uncommittedChanges,status}' = uncommitted_status
            AND snapshot_json #>> '{uncommittedChanges,reasonCode}' = uncommitted_reason
            AND snapshot_json #>> '{unpushedCommits,status}' = unpushed_status
            AND snapshot_json #>> '{unpushedCommits,reasonCode}' = unpushed_reason
        )
);

CREATE INDEX IF NOT EXISTS idx_workspace_scm_snapshots_workspace_time
    ON agent_task_workspace_scm_snapshots(workspace_id, observed_at DESC, sequence_no DESC);

CREATE OR REPLACE FUNCTION reject_agent_task_workspace_scm_snapshot_mutation()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    RAISE EXCEPTION 'agent_task_workspace_scm_snapshots is append-only'
        USING ERRCODE = '23514';
END;
$$;

DROP TRIGGER IF EXISTS trg_workspace_scm_snapshots_append_only_update
    ON agent_task_workspace_scm_snapshots;
CREATE TRIGGER trg_workspace_scm_snapshots_append_only_update
    BEFORE UPDATE ON agent_task_workspace_scm_snapshots
    FOR EACH ROW
    EXECUTE FUNCTION reject_agent_task_workspace_scm_snapshot_mutation();

DROP TRIGGER IF EXISTS trg_workspace_scm_snapshots_append_only_delete
    ON agent_task_workspace_scm_snapshots;
CREATE TRIGGER trg_workspace_scm_snapshots_append_only_delete
    BEFORE DELETE ON agent_task_workspace_scm_snapshots
    FOR EACH ROW
    EXECUTE FUNCTION reject_agent_task_workspace_scm_snapshot_mutation();

COMMENT ON TABLE agent_task_workspace_scm_snapshots IS
    'Неизменяемые снимки локально наблюдаемых Git/SCM-фактов рабочего окружения.';
COMMENT ON COLUMN agent_task_workspace_scm_snapshots.snapshot_hash IS
    'SHA-256 полного канонического снимка; защищает доказательство от незаметной подмены.';
COMMENT ON COLUMN agent_task_workspace_scm_snapshots.upstream_status IS
    'Трёхзначный факт наличия upstream: TRUE, FALSE или UNKNOWN.';
COMMENT ON COLUMN agent_task_workspace_scm_snapshots.uncommitted_status IS
    'Трёхзначный факт наличия незакоммиченных изменений.';
COMMENT ON COLUMN agent_task_workspace_scm_snapshots.unpushed_status IS
    'Трёхзначный факт наличия неотправленных коммитов.';
