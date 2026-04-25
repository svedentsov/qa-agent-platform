DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_extension WHERE extname = 'pgcrypto') THEN
        CREATE EXTENSION "pgcrypto";
    END IF;
END $$;

CREATE TABLE IF NOT EXISTS jira_sync_records (
                                                 id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    test_case_id UUID NOT NULL REFERENCES test_cases(id) ON DELETE CASCADE,
    jira_issue_key VARCHAR(50) NOT NULL,
    jira_issue_id VARCHAR(50),
    project_key VARCHAR(50) NOT NULL,
    last_sync_status VARCHAR(20) NOT NULL DEFAULT 'NOT_LINKED',
    last_sync_time TIMESTAMP WITH TIME ZONE,
    last_sync_message TEXT,
    local_modified_at TIMESTAMP WITH TIME ZONE,
    remote_modified_at TIMESTAMP WITH TIME ZONE,
    created_at TIMESTAMP WITH TIME ZONE DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE DEFAULT CURRENT_TIMESTAMP
                                                             );

CREATE INDEX IF NOT EXISTS idx_jira_sync_test_case_id ON jira_sync_records(test_case_id);
CREATE INDEX IF NOT EXISTS idx_jira_sync_jira_issue_key ON jira_sync_records(jira_issue_key);
CREATE INDEX IF NOT EXISTS idx_jira_sync_project_key ON jira_sync_records(project_key);

CREATE INDEX IF NOT EXISTS idx_jira_sync_status ON jira_sync_records(last_sync_status);

CREATE UNIQUE INDEX IF NOT EXISTS idx_jira_sync_unique_test_case
    ON jira_sync_records(test_case_id)
    WHERE last_sync_status != 'NOT_LINKED';
