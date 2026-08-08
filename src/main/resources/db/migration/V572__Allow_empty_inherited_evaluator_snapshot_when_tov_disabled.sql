-- A profile without Tone of Voice still uses the inherited pinned snapshot
-- format, but legitimately resolves no Tone-of-Voice evaluators. Keep the
-- exact pins requirement for enabled Tone of Voice and allow an empty array
-- only when that evaluation is explicitly disabled in the frozen form.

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
            )
            OR (
                snapshot_version = 'push-profile-v3-publication-snapshot-v3'
                AND form_schema_version = 'push-profile-builder-form-v3.1'
                AND jsonb_typeof(
                    publication_snapshot_json -> 'resolvedEvaluators'
                ) = 'array'
                AND jsonb_array_length(
                    publication_snapshot_json -> 'resolvedEvaluators'
                ) > 0
                AND NOT jsonb_path_exists(
                    publication_snapshot_json,
                    '$.resolvedEvaluators[*] ? (!exists(@.versionBinding))'
                )
                AND NOT jsonb_path_exists(
                    publication_snapshot_json,
                    '$.resolvedEvaluators[*].versionBinding ? '
                    '(@.type() != "object")'
                )
            )
            OR (
                snapshot_version = 'push-profile-v3-publication-snapshot-v4'
                AND form_schema_version = 'push-profile-builder-form-v3'
                AND jsonb_typeof(
                    publication_snapshot_json -> 'resolvedEvaluators'
                ) = 'array'
                AND (
                    jsonb_array_length(
                        publication_snapshot_json -> 'resolvedEvaluators'
                    ) > 0
                    OR jsonb_path_exists(
                        publication_snapshot_json,
                        '$.form.evaluations[*] ? '
                        '(@.code == "toneOfVoice" && @.enabled == false)'
                    )
                )
                AND NOT jsonb_path_exists(
                    publication_snapshot_json,
                    '$.resolvedEvaluators[*] ? (!exists(@.versionBinding))'
                )
                AND NOT jsonb_path_exists(
                    publication_snapshot_json,
                    '$.resolvedEvaluators[*].versionBinding ? '
                    '(@.type() != "object")'
                )
            ))
            AND profile_schema_version = 'push-evaluation-profile-v3'
            AND btrim(policy_version) <> ''
            AND btrim(score_definition_version) <> ''
        )
        NOT VALID;

ALTER TABLE push_profile_v3_publication_snapshots
    VALIDATE CONSTRAINT chk_push_profile_v3_snapshot_versions;
