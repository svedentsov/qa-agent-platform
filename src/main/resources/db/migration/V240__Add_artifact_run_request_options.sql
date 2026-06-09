ALTER TABLE artifact_runs
    ADD COLUMN IF NOT EXISTS request_options_json JSONB NOT NULL DEFAULT '{}'::jsonb;
