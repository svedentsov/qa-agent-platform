ALTER TABLE scheduled_jobs
    ADD COLUMN IF NOT EXISTS execution_mode VARCHAR(50),
    ADD COLUMN IF NOT EXISTS deterministic_handler_class VARCHAR(512),
    ADD COLUMN IF NOT EXISTS deterministic_parameters TEXT,
    ADD COLUMN IF NOT EXISTS gate_handler_class VARCHAR(512),
    ADD COLUMN IF NOT EXISTS gate_parameters TEXT;

CREATE INDEX IF NOT EXISTS idx_scheduled_jobs_execution_mode
    ON scheduled_jobs(execution_mode);

CREATE INDEX IF NOT EXISTS idx_scheduled_jobs_deterministic_handler_class
    ON scheduled_jobs(deterministic_handler_class);

CREATE INDEX IF NOT EXISTS idx_scheduled_jobs_gate_handler_class
    ON scheduled_jobs(gate_handler_class);
