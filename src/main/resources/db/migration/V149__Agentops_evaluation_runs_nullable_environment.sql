ALTER TABLE agentops_evaluation_runs
    ALTER COLUMN environment DROP DEFAULT,
    ALTER COLUMN environment DROP NOT NULL;
