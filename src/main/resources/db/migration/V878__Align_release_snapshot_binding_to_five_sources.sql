-- V878: align the release snapshot binding with the post-V873/V876 five-source contract.
-- Historical J4 snapshots remain readable and unchanged; NOT VALID preserves them
-- while enforcing the corrected binding for new rows and future updates.

ALTER TABLE agent_release_evidence_snapshots
    DROP CONSTRAINT IF EXISTS chk_agent_release_snapshot_binding;

ALTER TABLE agent_release_evidence_snapshots
    ADD CONSTRAINT chk_agent_release_snapshot_binding_v878 CHECK (
        snapshot_json::JSONB ->> 'snapshotId' = snapshot_id::TEXT
        AND snapshot_json::JSONB #>> '{scope,workspaceId}' = workspace_id::TEXT
        AND snapshot_json::JSONB #>> '{scope,taskBoardId}' = task_board_id::TEXT
        AND snapshot_json::JSONB #>> '{scope,taskId}' = task_id::TEXT
        AND snapshot_json::JSONB #>> '{scope,tenantId}' = tenant_id
        AND snapshot_json::JSONB #>> '{scope,projectId}' = project_id::TEXT
        AND snapshot_json::JSONB #>> '{scope,releaseId}' = release_id
        AND snapshot_json::JSONB #>> '{scope,releaseVersion}' = release_version
        AND snapshot_json::JSONB #>> '{scope,candidateId}' = candidate_id
        AND snapshot_json::JSONB #>> '{scope,environment}' = environment
        AND snapshot_json::JSONB #>> '{scope,sourceRevision}' = source_revision
        AND snapshot_json::JSONB ->> 'policyVersion' = policy_version
        AND snapshot_json::JSONB ->> 'snapshotHash' = snapshot_hash
        AND snapshot_json::JSONB ->> 'idempotencyKey' = idempotency_key
        AND JSONB_ARRAY_LENGTH(snapshot_json::JSONB -> 'issues') = issue_count
        AND JSONB_ARRAY_LENGTH(snapshot_json::JSONB -> 'contradictions') = contradiction_count
        AND JSONB_ARRAY_LENGTH(snapshot_json::JSONB -> 'reads') = 5
    ) NOT VALID;
