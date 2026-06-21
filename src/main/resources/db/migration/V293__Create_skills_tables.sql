CREATE TABLE IF NOT EXISTS skills
(
    id                 UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    slug               VARCHAR(120)                NOT NULL,
    name               VARCHAR(160)                NOT NULL,
    description        VARCHAR(500)                NOT NULL DEFAULT '',
    status             VARCHAR(20)                 NOT NULL DEFAULT 'active',
    visibility         VARCHAR(20)                 NOT NULL DEFAULT 'workspace',
    source_type        VARCHAR(20)                 NOT NULL DEFAULT 'manual',
    source_url         TEXT,
    source_host        VARCHAR(255),
    current_version_id UUID,
    created_by         VARCHAR(255),
    created_at         TIMESTAMP WITH TIME ZONE    NOT NULL DEFAULT NOW(),
    updated_by         VARCHAR(255),
    updated_at         TIMESTAMP WITH TIME ZONE    NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_skills_slug UNIQUE (slug),
    CONSTRAINT chk_skills_status CHECK (status IN ('active', 'archived', 'disabled')),
    CONSTRAINT chk_skills_visibility CHECK (visibility IN ('workspace', 'private')),
    CONSTRAINT chk_skills_source_type CHECK (source_type IN ('manual', 'url', 'runtime'))
);

CREATE TABLE IF NOT EXISTS skill_versions
(
    id                UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    skill_id          UUID                        NOT NULL REFERENCES skills (id) ON DELETE CASCADE,
    version_number    INTEGER                     NOT NULL,
    summary           VARCHAR(500)                NOT NULL DEFAULT '',
    skill_md          TEXT                        NOT NULL,
    content_hash      VARCHAR(128)                NOT NULL,
    validation_status VARCHAR(20)                 NOT NULL,
    validation_errors JSONB                       NOT NULL DEFAULT '[]'::jsonb,
    source_snapshot   JSONB                       NOT NULL DEFAULT '{}'::jsonb,
    created_by        VARCHAR(255),
    created_at        TIMESTAMP WITH TIME ZONE    NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_skill_versions_number UNIQUE (skill_id, version_number),
    CONSTRAINT chk_skill_versions_validation CHECK (validation_status IN ('valid', 'warning', 'invalid'))
);

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1
        FROM pg_constraint
        WHERE conname = 'fk_skills_current_version'
    ) THEN
        ALTER TABLE skills
            ADD CONSTRAINT fk_skills_current_version
                FOREIGN KEY (current_version_id) REFERENCES skill_versions (id) ON DELETE SET NULL;
    END IF;
END $$;

CREATE TABLE IF NOT EXISTS skill_files
(
    id               UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    skill_version_id UUID                        NOT NULL REFERENCES skill_versions (id) ON DELETE CASCADE,
    path             VARCHAR(512)                NOT NULL,
    mime_type        VARCHAR(120)                NOT NULL DEFAULT 'text/plain',
    size_bytes       BIGINT                      NOT NULL DEFAULT 0,
    sha256           VARCHAR(64)                 NOT NULL,
    content_text     TEXT,
    content_blob_id  UUID,
    is_executable    BOOLEAN                     NOT NULL DEFAULT FALSE,
    created_at       TIMESTAMP WITH TIME ZONE    NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_skill_files_path UNIQUE (skill_version_id, path)
);

CREATE TABLE IF NOT EXISTS custom_agent_skill_bindings
(
    id                UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    custom_agent_id   VARCHAR(160)                NOT NULL,
    skill_id          UUID                        NOT NULL REFERENCES skills (id) ON DELETE CASCADE,
    pinned_version_id UUID REFERENCES skill_versions (id) ON DELETE SET NULL,
    sort_order        INTEGER                     NOT NULL DEFAULT 0,
    enabled           BOOLEAN                     NOT NULL DEFAULT TRUE,
    created_at        TIMESTAMP WITH TIME ZONE    NOT NULL DEFAULT NOW(),
    updated_at        TIMESTAMP WITH TIME ZONE    NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_agent_skill_binding UNIQUE (custom_agent_id, skill_id)
);

CREATE TABLE IF NOT EXISTS agent_skill_run_snapshots
(
    id               UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    run_id           UUID                        NOT NULL,
    custom_agent_id  VARCHAR(160),
    skill_id         UUID                        NOT NULL REFERENCES skills (id) ON DELETE CASCADE,
    skill_version_id UUID                        NOT NULL REFERENCES skill_versions (id) ON DELETE RESTRICT,
    content_hash     VARCHAR(128)                NOT NULL,
    truncated        BOOLEAN                     NOT NULL DEFAULT FALSE,
    applied_at       TIMESTAMP WITH TIME ZONE    NOT NULL DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS skill_audit_events
(
    id              UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    event_type      VARCHAR(80)                 NOT NULL,
    skill_id        UUID REFERENCES skills (id) ON DELETE SET NULL,
    skill_version_id UUID REFERENCES skill_versions (id) ON DELETE SET NULL,
    custom_agent_id VARCHAR(160),
    run_id          UUID,
    details         JSONB                       NOT NULL DEFAULT '{}'::jsonb,
    created_at      TIMESTAMP WITH TIME ZONE    NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_skills_status_updated ON skills (status, updated_at DESC);
CREATE INDEX IF NOT EXISTS idx_skills_source_type ON skills (source_type);
CREATE INDEX IF NOT EXISTS idx_skill_versions_skill ON skill_versions (skill_id, version_number DESC);
CREATE INDEX IF NOT EXISTS idx_skill_files_version_path ON skill_files (skill_version_id, path);
CREATE INDEX IF NOT EXISTS idx_agent_skill_bindings_agent ON custom_agent_skill_bindings (custom_agent_id, sort_order);
CREATE INDEX IF NOT EXISTS idx_agent_skill_snapshots_run ON agent_skill_run_snapshots (run_id);
CREATE INDEX IF NOT EXISTS idx_skill_audit_skill ON skill_audit_events (skill_id, created_at DESC);
