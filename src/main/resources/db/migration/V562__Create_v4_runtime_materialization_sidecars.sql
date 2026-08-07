-- Forward-only runtime authority for historical V4 publications that were
-- backfilled with exact evaluator pins before V560 existed.  Publication rows
-- stay immutable; a sidecar can only be appended after it proves the exact
-- project/publication/digest identity it materializes.

ALTER TABLE push_evaluator_profile_v4_publications
    ADD CONSTRAINT uq_push_evaluator_profile_v4_publication_runtime_identity
        UNIQUE (id, project_id, execution_plan_digest);

CREATE TABLE push_evaluator_profile_v4_runtime_materializations
(
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL,
    publication_id UUID NOT NULL,
    execution_plan_digest CHAR(64) NOT NULL,
    runtime_configuration_json JSONB NOT NULL,
    materialized_by VARCHAR(255) NOT NULL,
    materialized_at TIMESTAMPTZ NOT NULL,

    CONSTRAINT uq_push_evaluator_profile_v4_runtime_materialization_publication
        UNIQUE (publication_id),
    CONSTRAINT fk_push_evaluator_profile_v4_runtime_materialization_publication
        FOREIGN KEY (publication_id, project_id, execution_plan_digest)
        REFERENCES push_evaluator_profile_v4_publications(
            id, project_id, execution_plan_digest
        )
        ON DELETE RESTRICT,
    CONSTRAINT chk_push_evaluator_profile_v4_runtime_materialization_shape
        CHECK (
            jsonb_typeof(runtime_configuration_json) = 'object'
            AND execution_plan_digest ~ '^[0-9a-f]{64}$'
            AND btrim(materialized_by) <> ''
            AND pg_column_size(runtime_configuration_json) <= 262144
        )
);

CREATE TRIGGER trg_push_evaluator_profile_v4_runtime_materializations_append_only
    BEFORE UPDATE OR DELETE ON push_evaluator_profile_v4_runtime_materializations
    FOR EACH ROW
    EXECUTE FUNCTION reject_pushquality_append_only_mutation();

REVOKE ALL ON TABLE push_evaluator_profile_v4_runtime_materializations FROM PUBLIC;

DO $push_evaluator_profile_v4_runtime_materialization_acl$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_runtime') THEN
        GRANT SELECT, INSERT
            ON TABLE push_evaluator_profile_v4_runtime_materializations
            TO qa_runtime;
    END IF;
END
$push_evaluator_profile_v4_runtime_materialization_acl$;

COMMENT ON TABLE push_evaluator_profile_v4_runtime_materializations IS
    'Append-only raw-text-free V4 runtime authority sidecars for exact legacy-pin publications; absence blocks legacy retirement.';
