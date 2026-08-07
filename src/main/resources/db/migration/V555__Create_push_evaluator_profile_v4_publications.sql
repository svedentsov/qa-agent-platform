-- Immutable schema-v4 publication lineage. Legacy profile and v3 snapshot
-- records remain authoritative for their original executions.

CREATE TABLE push_evaluator_profile_v4_publications
(
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL,
    profile_id UUID NOT NULL,
    profile_version BIGINT NOT NULL,
    publication_version VARCHAR(80) NOT NULL,
    evaluator_bindings_json JSONB NOT NULL,
    execution_plan_digest CHAR(64) NOT NULL,
    published_by VARCHAR(255) NOT NULL,
    published_at TIMESTAMPTZ NOT NULL,

    CONSTRAINT fk_push_evaluator_profile_v4_publication_project
        FOREIGN KEY (project_id)
        REFERENCES test_case_projects(id)
        ON DELETE RESTRICT,
    CONSTRAINT fk_push_evaluator_profile_v4_publication_profile
        FOREIGN KEY (profile_id)
        REFERENCES push_evaluation_profiles(id)
        ON DELETE RESTRICT,
    CONSTRAINT uq_push_evaluator_profile_v4_publication_profile_version
        UNIQUE (project_id, profile_id, profile_version),
    CONSTRAINT chk_push_evaluator_profile_v4_publication_shape
        CHECK (
            publication_version = 'push-evaluator-profile-v4-publication-v1'
            AND profile_version > 0
            AND jsonb_typeof(evaluator_bindings_json) = 'array'
            AND jsonb_array_length(evaluator_bindings_json) > 0
            AND execution_plan_digest ~ '^[0-9a-f]{64}$'
            AND btrim(published_by) <> ''
        )
);

CREATE INDEX idx_push_evaluator_profile_v4_publications_project_time
    ON push_evaluator_profile_v4_publications(
        project_id, published_at DESC, profile_id, profile_version DESC
    );

CREATE TRIGGER trg_push_evaluator_profile_v4_publications_append_only
    BEFORE UPDATE OR DELETE ON push_evaluator_profile_v4_publications
    FOR EACH ROW
    EXECUTE FUNCTION reject_pushquality_append_only_mutation();

REVOKE ALL ON TABLE push_evaluator_profile_v4_publications FROM PUBLIC;

DO $push_evaluator_profile_v4_publication_acl$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_runtime') THEN
        RETURN;
    END IF;

    REVOKE ALL PRIVILEGES ON TABLE push_evaluator_profile_v4_publications
    FROM qa_runtime;
    GRANT SELECT, INSERT ON TABLE push_evaluator_profile_v4_publications
    TO qa_runtime;
END
$push_evaluator_profile_v4_publication_acl$;

COMMENT ON TABLE push_evaluator_profile_v4_publications IS
    'Append-only v4 evaluator binding and execution-plan lineage; it never overwrites v1-v3 profile history.';
