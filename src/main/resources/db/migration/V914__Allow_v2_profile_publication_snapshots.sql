-- PCQG-REF-LANG-03: publication of a current default successor uses the
-- active profile schema while earlier immutable snapshots retain v1.
ALTER TABLE push_profile_publication_snapshots
    DROP CONSTRAINT chk_push_profile_snapshot_versions;

ALTER TABLE push_profile_publication_snapshots
    ADD CONSTRAINT chk_push_profile_snapshot_versions
        CHECK (
            snapshot_version = 'push-profile-publication-snapshot-v1'
            AND form_schema_version = 'push-profile-builder-form-v1'
            AND profile_schema_version IN (
                'push-evaluation-profile-v1',
                'push-evaluation-profile-v2'
            )
            AND jsonb_typeof(
                    publication_snapshot_json -> 'resolvedEvaluators'
                ) = 'array'
            AND jsonb_array_length(
                    publication_snapshot_json -> 'resolvedEvaluators'
                ) > 0
            AND NOT jsonb_path_exists(
                publication_snapshot_json,
                '$."resolvedEvaluators"[*]?(!(exists (@."versionBinding")))'
            )
            AND NOT jsonb_path_exists(
                publication_snapshot_json,
                '$."resolvedEvaluators"[*]."versionBinding"?(@.type() != "object")'
            )
            AND btrim(policy_version) <> ''
            AND btrim(score_definition_version) <> ''
        );
