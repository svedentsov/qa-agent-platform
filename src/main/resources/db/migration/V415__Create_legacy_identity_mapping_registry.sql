-- Explicit, operator-approved aliases used only by the offline legacy identity
-- backfill. Runtime code must never guess that an arbitrary legacy string is a
-- human account or silently map it to the bootstrap administrator.

CREATE TABLE iam_legacy_identity_mappings (
    source_relation            VARCHAR(255) NOT NULL DEFAULT '*',
    source_column              VARCHAR(63)  NOT NULL DEFAULT '*',
    legacy_identity            VARCHAR(320) NOT NULL,
    normalized_legacy_identity VARCHAR(320)
        GENERATED ALWAYS AS (lower(btrim(legacy_identity))) STORED,
    user_id                    UUID         NOT NULL REFERENCES iam_users(id) ON DELETE RESTRICT,
    approved_by                UUID         NOT NULL REFERENCES iam_users(id) ON DELETE RESTRICT,
    reason                     VARCHAR(1000) NOT NULL,
    created_at                 TIMESTAMPTZ  NOT NULL DEFAULT now(),
    PRIMARY KEY (source_relation, source_column, normalized_legacy_identity),
    CONSTRAINT ck_iam_legacy_mapping_relation CHECK (
        source_relation = '*'
        OR source_relation ~ '^[a-z_][a-z0-9_]*\.[a-z_][a-z0-9_]*$'
    ),
    CONSTRAINT ck_iam_legacy_mapping_column CHECK (
        source_column = '*'
        OR source_column ~ '^[a-z_][a-z0-9_]*$'
    ),
    CONSTRAINT ck_iam_legacy_mapping_identity_not_blank CHECK (
        btrim(legacy_identity) <> ''
    ),
    CONSTRAINT ck_iam_legacy_mapping_reason_not_blank CHECK (
        btrim(reason) <> ''
    )
);

CREATE INDEX ix_iam_legacy_identity_mappings_user
    ON iam_legacy_identity_mappings (user_id);

DO $legacy_mapping_privileges$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_runtime') THEN
        REVOKE ALL ON TABLE iam_legacy_identity_mappings FROM qa_runtime;
    END IF;
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_audit_retention') THEN
        REVOKE ALL ON TABLE iam_legacy_identity_mappings FROM qa_audit_retention;
    END IF;
END;
$legacy_mapping_privileges$;

COMMENT ON TABLE iam_legacy_identity_mappings IS
    'Offline-only approved mappings for converting legacy textual actors/owners to stable IAM UUID values.';
COMMENT ON COLUMN iam_legacy_identity_mappings.source_relation IS
    'Exact schema.table or *; exact relation mappings take precedence over wildcard mappings.';
COMMENT ON COLUMN iam_legacy_identity_mappings.source_column IS
    'Exact actor/owner column or *; exact column mappings take precedence over wildcard mappings.';
