-- Keep immutable V4-era records readable while making V1 the only value
-- emitted for newly published configurable evaluator plans.
ALTER TABLE push_evaluator_profile_v4_publications
    DROP CONSTRAINT chk_push_evaluator_profile_v4_publication_shape;

ALTER TABLE push_evaluator_profile_v4_publications
    ADD CONSTRAINT chk_push_evaluator_profile_v4_publication_shape
        CHECK (
            publication_version IN (
                'push-evaluator-profile-v1-publication-v1',
                'push-evaluator-profile-v4-publication-v1'
            )
            AND profile_version > 0
            AND jsonb_typeof(evaluator_bindings_json) = 'array'
            AND jsonb_array_length(evaluator_bindings_json) > 0
            AND execution_plan_digest ~ '^[0-9a-f]{64}$'
            AND btrim(published_by) <> ''
        );
