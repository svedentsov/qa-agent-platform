-- Durable identity map and immutable lineage for idempotent legacy Source Registry backfill.
-- A quarantined origin may intentionally have no version: without verified raw bytes there is
-- no content hash and therefore no citable agent_source_versions row to fabricate.

CREATE TABLE IF NOT EXISTS agent_source_legacy_origins
(
    origin_type VARCHAR(32) NOT NULL,
    origin_id UUID NOT NULL,
    source_id UUID NOT NULL REFERENCES agent_sources(source_id) ON DELETE RESTRICT,
    canonical_origin_type VARCHAR(32) NOT NULL,
    canonical_origin_id UUID NOT NULL,
    relation_type VARCHAR(20) NOT NULL,
    state VARCHAR(20) NOT NULL DEFAULT 'DISCOVERED',
    last_observed_content_hash VARCHAR(64),
    last_version_id UUID,
    failure_code VARCHAR(64),
    failure_message TEXT,
    legacy_updated_at TIMESTAMPTZ,
    first_backfill_run_id UUID REFERENCES agent_source_backfill_runs(run_id) ON DELETE SET NULL,
    last_backfill_run_id UUID REFERENCES agent_source_backfill_runs(run_id) ON DELETE SET NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),

    CONSTRAINT pk_agent_source_legacy_origins
        PRIMARY KEY (origin_type, origin_id),
    CONSTRAINT uq_agent_source_legacy_origins_source
        UNIQUE (origin_type, origin_id, source_id),
    CONSTRAINT fk_agent_source_legacy_origins_canonical
        FOREIGN KEY (canonical_origin_type, canonical_origin_id)
        REFERENCES agent_source_legacy_origins(origin_type, origin_id)
        DEFERRABLE INITIALLY DEFERRED,
    CONSTRAINT fk_agent_source_legacy_origins_version
        FOREIGN KEY (source_id, last_version_id)
        REFERENCES agent_source_versions(source_id, version_id)
        DEFERRABLE INITIALLY DEFERRED,
    CONSTRAINT chk_agent_source_legacy_origins_type
        CHECK (origin_type IN ('FILE_METADATA', 'KNOWLEDGE_PAGE')),
    CONSTRAINT chk_agent_source_legacy_origins_canonical_type
        CHECK (canonical_origin_type IN ('FILE_METADATA', 'KNOWLEDGE_PAGE')),
    CONSTRAINT chk_agent_source_legacy_origins_relation
        CHECK (relation_type IN ('CANONICAL', 'DERIVED')),
    CONSTRAINT chk_agent_source_legacy_origins_state
        CHECK (state IN ('DISCOVERED', 'MIGRATED', 'RECONCILED', 'QUARANTINED', 'FAILED')),
    CONSTRAINT chk_agent_source_legacy_origins_shape CHECK (
        (
            origin_type = 'FILE_METADATA'
            AND relation_type = 'CANONICAL'
            AND canonical_origin_type = origin_type
            AND canonical_origin_id = origin_id
            AND state <> 'RECONCILED'
        )
        OR (
            origin_type = 'KNOWLEDGE_PAGE'
            AND relation_type = 'DERIVED'
            AND canonical_origin_type = 'FILE_METADATA'
            AND state = 'RECONCILED'
        )
    ),
    CONSTRAINT chk_agent_source_legacy_origins_hash CHECK (
        last_observed_content_hash IS NULL
        OR last_observed_content_hash ~ '^[0-9a-f]{64}$'
    ),
    CONSTRAINT chk_agent_source_legacy_origins_migrated CHECK (
        state <> 'MIGRATED'
        OR (last_observed_content_hash IS NOT NULL AND last_version_id IS NOT NULL)
    ),
    CONSTRAINT chk_agent_source_legacy_origins_failure_code CHECK (
        failure_code IS NULL OR failure_code IN (
            'SOURCE_NOT_BOUND',
            'SOURCE_NOT_READY',
            'SOURCE_NOT_FOUND',
            'SOURCE_FORBIDDEN',
            'SOURCE_AMBIGUOUS',
            'SOURCE_GONE',
            'EXTRACTION_FAILED',
            'INDEXING_FAILED',
            'NO_RELEVANT_CHUNK',
            'STALE_SOURCE_VERSION',
            'PAYLOAD_TOO_LARGE'
        )
    ),
    CONSTRAINT chk_agent_source_legacy_origins_failure_state CHECK (
        (state IN ('QUARANTINED', 'FAILED') AND failure_code IS NOT NULL)
        OR (state NOT IN ('QUARANTINED', 'FAILED') AND failure_code IS NULL AND failure_message IS NULL)
    ),
    CONSTRAINT chk_agent_source_legacy_origins_failure_message
        CHECK (failure_message IS NULL OR failure_code IS NOT NULL),
    CONSTRAINT chk_agent_source_legacy_origins_timestamps CHECK (
        updated_at >= created_at
    )
);

CREATE TABLE IF NOT EXISTS agent_source_legacy_version_lineage
(
    lineage_id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    origin_type VARCHAR(32) NOT NULL,
    origin_id UUID NOT NULL,
    source_id UUID NOT NULL,
    version_id UUID NOT NULL,
    previous_version_id UUID,
    version_number BIGINT NOT NULL,
    content_hash VARCHAR(64) NOT NULL,
    storage_uri TEXT NOT NULL,
    raw_size_bytes BIGINT NOT NULL,
    legacy_updated_at TIMESTAMPTZ,
    backfill_run_id UUID NOT NULL REFERENCES agent_source_backfill_runs(run_id) ON DELETE RESTRICT,
    observed_at TIMESTAMPTZ NOT NULL DEFAULT now(),

    CONSTRAINT fk_agent_source_legacy_lineage_origin
        FOREIGN KEY (origin_type, origin_id, source_id)
        REFERENCES agent_source_legacy_origins(origin_type, origin_id, source_id)
        ON DELETE RESTRICT,
    CONSTRAINT fk_agent_source_legacy_lineage_version
        FOREIGN KEY (source_id, version_id)
        REFERENCES agent_source_versions(source_id, version_id)
        ON DELETE RESTRICT,
    CONSTRAINT fk_agent_source_legacy_lineage_previous_version
        FOREIGN KEY (source_id, previous_version_id)
        REFERENCES agent_source_versions(source_id, version_id)
        ON DELETE RESTRICT,
    CONSTRAINT uq_agent_source_legacy_lineage_version
        UNIQUE (source_id, version_id),
    CONSTRAINT chk_agent_source_legacy_lineage_origin_type
        CHECK (origin_type = 'FILE_METADATA'),
    CONSTRAINT chk_agent_source_legacy_lineage_version_number
        CHECK (version_number > 0),
    CONSTRAINT chk_agent_source_legacy_lineage_hash
        CHECK (content_hash ~ '^[0-9a-f]{64}$'),
    CONSTRAINT chk_agent_source_legacy_lineage_storage_uri
        CHECK (btrim(storage_uri) <> '' AND storage_uri ~ '^[A-Za-z][A-Za-z0-9+.-]*://[^[:space:]]+$'),
    CONSTRAINT chk_agent_source_legacy_lineage_size
        CHECK (raw_size_bytes >= 0)
);

CREATE INDEX IF NOT EXISTS idx_agent_source_legacy_origins_source
    ON agent_source_legacy_origins(source_id, origin_type, updated_at DESC);

CREATE INDEX IF NOT EXISTS idx_agent_source_legacy_origins_canonical
    ON agent_source_legacy_origins(canonical_origin_type, canonical_origin_id, origin_type);

CREATE INDEX IF NOT EXISTS idx_agent_source_legacy_origins_state
    ON agent_source_legacy_origins(state, updated_at DESC);

CREATE INDEX IF NOT EXISTS idx_agent_source_legacy_lineage_origin
    ON agent_source_legacy_version_lineage(origin_type, origin_id, version_number DESC);

CREATE INDEX IF NOT EXISTS idx_agent_source_legacy_lineage_run
    ON agent_source_legacy_version_lineage(backfill_run_id, observed_at DESC);

COMMENT ON TABLE agent_source_legacy_origins IS
    'Stable legacy-origin to logical-source identity map. A linked knowledge page is DERIVED from its FILE_METADATA canonical origin.';
COMMENT ON COLUMN agent_source_legacy_origins.last_observed_content_hash IS
    'SHA-256 of bytes actually read through ArtifactStorage. It is NULL when raw bytes could not be verified.';
COMMENT ON TABLE agent_source_legacy_version_lineage IS
    'Append-only observation lineage for every immutable source version produced from verified legacy raw bytes.';
COMMENT ON COLUMN agent_source_legacy_version_lineage.previous_version_id IS
    'Previous observed version for this legacy origin, preserving A-to-B-to-A history without content-hash deduplication.';
