-- Backfill only profile-v3 snapshots that already freeze every evaluator
-- version.  v1/v2 and v3 snapshot-v1 stay untouched for characterization;
-- this migration never invents a "latest" evaluator version.

WITH exact_snapshots AS (
    SELECT
        snapshot.project_id,
        snapshot.profile_id,
        profile.version AS profile_version,
        snapshot.created_at,
        jsonb_agg(
            jsonb_build_object(
                'evaluatorCode', evaluator.value ->> 'evaluatorCode',
                'familyCode', 'TONE_OF_VOICE',
                'taskType', 'TONE_OF_VOICE_EVALUATE',
                'evaluatorVersionId', evaluator.value
                    -> 'versionBinding' ->> 'evaluatorVersionId',
                'evaluatorVersion', (evaluator.value
                    -> 'versionBinding' ->> 'evaluatorVersion')::integer,
                'definitionDigest', evaluator.value ->> 'definitionDigest'
            )
            ORDER BY evaluator.value ->> 'evaluatorCode'
        ) AS evaluator_bindings_json,
        string_agg(
            (evaluator.value ->> 'evaluatorCode')
                || ':TONE_OF_VOICE_EVALUATE',
            E'\n' ORDER BY evaluator.value ->> 'evaluatorCode'
        ) AS plan_lines
    FROM push_profile_v3_publication_snapshots snapshot
    JOIN push_evaluation_profiles profile
        ON profile.id = snapshot.profile_id
        AND profile.project_id = snapshot.project_id
    CROSS JOIN LATERAL jsonb_array_elements(
        snapshot.publication_snapshot_json -> 'resolvedEvaluators'
    ) evaluator(value)
    WHERE snapshot.snapshot_version IN (
            'push-profile-v3-publication-snapshot-v2',
            'push-profile-v3-publication-snapshot-v3'
        )
        AND jsonb_typeof(
            snapshot.publication_snapshot_json -> 'resolvedEvaluators'
        ) = 'array'
        AND jsonb_array_length(
            snapshot.publication_snapshot_json -> 'resolvedEvaluators'
        ) > 0
        AND NOT jsonb_path_exists(
            snapshot.publication_snapshot_json,
            '$.resolvedEvaluators[*] ? (!exists(@.versionBinding.evaluatorVersionId) || !exists(@.versionBinding.evaluatorVersion) || !exists(@.definitionDigest))'
        )
    GROUP BY snapshot.project_id, snapshot.profile_id, profile.version,
             snapshot.created_at
)
INSERT INTO push_evaluator_profile_v4_publications (
    id,
    project_id,
    profile_id,
    profile_version,
    publication_version,
    evaluator_bindings_json,
    execution_plan_digest,
    published_by,
    published_at
)
SELECT
    (
        substr(md5('pcqg-e9-v3-backfill|' || profile_id::text), 1, 8)
        || '-' || substr(md5('pcqg-e9-v3-backfill|' || profile_id::text), 9, 4)
        || '-' || substr(md5('pcqg-e9-v3-backfill|' || profile_id::text), 13, 4)
        || '-' || substr(md5('pcqg-e9-v3-backfill|' || profile_id::text), 17, 4)
        || '-' || substr(md5('pcqg-e9-v3-backfill|' || profile_id::text), 21, 12)
    )::uuid,
    project_id,
    profile_id,
    profile_version,
    'push-evaluator-profile-v4-publication-v1',
    evaluator_bindings_json,
    encode(digest(
        'push-packaged-evaluator-registry-v1' || E'\n' || plan_lines,
        'sha256'
    ), 'hex'),
    'pcqg-e9-v3-backfill',
    created_at
FROM exact_snapshots
ON CONFLICT (project_id, profile_id, profile_version) DO NOTHING;

COMMENT ON TABLE push_evaluator_profile_v4_publications IS
    'Append-only v4 evaluator binding and execution-plan lineage; v3 exact-pin backfill is provenance-preserving and never overwrites v1-v3 history.';
