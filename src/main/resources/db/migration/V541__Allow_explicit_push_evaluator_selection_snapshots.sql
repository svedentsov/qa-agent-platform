-- Additive publication contract for exact atomic evaluator selection.
-- Existing immutable v1 snapshots remain untouched and readable.

ALTER TABLE push_profile_v3_publication_snapshots
    DROP CONSTRAINT chk_push_profile_v3_snapshot_versions;

ALTER TABLE push_profile_v3_publication_snapshots
    ADD CONSTRAINT chk_push_profile_v3_snapshot_versions
        CHECK (
            ((
                snapshot_version = 'push-profile-v3-publication-snapshot-v1'
                AND form_schema_version = 'push-profile-builder-form-v3'
            )
            OR (
                snapshot_version = 'push-profile-v3-publication-snapshot-v2'
                AND form_schema_version = 'push-profile-builder-form-v3.1'
                AND jsonb_typeof(
                    publication_snapshot_json -> 'resolvedEvaluators'
                ) = 'array'
            ))
            AND profile_schema_version = 'push-evaluation-profile-v3'
            AND btrim(policy_version) <> ''
            AND btrim(score_definition_version) <> ''
        )
        NOT VALID;

ALTER TABLE push_profile_v3_publication_snapshots
    VALIDATE CONSTRAINT chk_push_profile_v3_snapshot_versions;
