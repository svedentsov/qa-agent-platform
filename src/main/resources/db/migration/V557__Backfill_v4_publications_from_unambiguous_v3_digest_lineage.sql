-- Snapshot-v2 did not store evaluatorVersionId.  It may be migrated only
-- when the same project has exactly one immutable v3 binding for the same
-- evaluator code and definition digest.  This never resolves a "latest"
-- version, and leaves absent or ambiguous lineage untouched for review.

WITH exact_v3_identities AS (
    SELECT DISTINCT
        snapshot.project_id,
        evaluator.value ->> 'evaluatorCode' AS evaluator_code,
        evaluator.value ->> 'definitionDigest' AS definition_digest,
        (evaluator.value -> 'versionBinding' ->> 'evaluatorVersionId')::uuid
            AS evaluator_version_id,
        (evaluator.value -> 'versionBinding' ->> 'evaluatorVersion')::integer
            AS evaluator_version
    FROM push_profile_v3_publication_snapshots snapshot
    CROSS JOIN LATERAL jsonb_array_elements(
        snapshot.publication_snapshot_json -> 'resolvedEvaluators'
    ) evaluator(value)
    WHERE snapshot.snapshot_version = 'push-profile-v3-publication-snapshot-v3'
      AND NULLIF(evaluator.value ->> 'evaluatorCode', '') IS NOT NULL
      AND NULLIF(evaluator.value ->> 'definitionDigest', '') IS NOT NULL
      AND NULLIF(
          evaluator.value -> 'versionBinding' ->> 'evaluatorVersionId', ''
      ) IS NOT NULL
      AND NULLIF(
          evaluator.value -> 'versionBinding' ->> 'evaluatorVersion', ''
      ) IS NOT NULL
), unambiguous_v3_identities AS (
    SELECT
        project_id,
        evaluator_code,
        definition_digest,
        (array_agg(evaluator_version_id ORDER BY evaluator_version_id))[1]
            AS evaluator_version_id,
        (array_agg(evaluator_version ORDER BY evaluator_version))[1]
            AS evaluator_version
    FROM exact_v3_identities
    GROUP BY project_id, evaluator_code, definition_digest
    HAVING COUNT(*) = 1
), v2_evaluators AS (
    SELECT
        snapshot.project_id,
        snapshot.profile_id,
        profile.version AS profile_version,
        snapshot.created_at,
        evaluator.value,
        COUNT(*) OVER (
            PARTITION BY snapshot.project_id, snapshot.profile_id
        ) AS evaluator_count
    FROM push_profile_v3_publication_snapshots snapshot
    JOIN push_evaluation_profiles profile
      ON profile.id = snapshot.profile_id
     AND profile.project_id = snapshot.project_id
    CROSS JOIN LATERAL jsonb_array_elements(
        snapshot.publication_snapshot_json -> 'resolvedEvaluators'
    ) evaluator(value)
    WHERE snapshot.snapshot_version = 'push-profile-v3-publication-snapshot-v2'
      AND jsonb_typeof(
          snapshot.publication_snapshot_json -> 'resolvedEvaluators'
      ) = 'array'
      AND jsonb_array_length(
          snapshot.publication_snapshot_json -> 'resolvedEvaluators'
      ) > 0
      AND NULLIF(evaluator.value ->> 'evaluatorCode', '') IS NOT NULL
      AND NULLIF(evaluator.value ->> 'definitionDigest', '') IS NOT NULL
), exact_snapshots AS (
    SELECT
        v2.project_id,
        v2.profile_id,
        v2.profile_version,
        v2.created_at,
        jsonb_agg(
            jsonb_build_object(
                'evaluatorCode', v2.value ->> 'evaluatorCode',
                'familyCode', 'TONE_OF_VOICE',
                'taskType', 'TONE_OF_VOICE_EVALUATE',
                'evaluatorVersionId', identity.evaluator_version_id::text,
                'evaluatorVersion', identity.evaluator_version,
                'definitionDigest', v2.value ->> 'definitionDigest'
            )
            ORDER BY v2.value ->> 'evaluatorCode'
        ) AS evaluator_bindings_json,
        string_agg(
            (v2.value ->> 'evaluatorCode') || ':TONE_OF_VOICE_EVALUATE',
            E'\n' ORDER BY v2.value ->> 'evaluatorCode'
        ) AS plan_lines,
        MAX(v2.evaluator_count) AS evaluator_count,
        COUNT(*) AS resolved_count
    FROM v2_evaluators v2
    JOIN unambiguous_v3_identities identity
      ON identity.project_id = v2.project_id
     AND identity.evaluator_code = v2.value ->> 'evaluatorCode'
     AND identity.definition_digest = v2.value ->> 'definitionDigest'
    GROUP BY v2.project_id, v2.profile_id, v2.profile_version, v2.created_at
    HAVING COUNT(*) = MAX(v2.evaluator_count)
)
INSERT INTO push_evaluator_profile_v4_publications (
    id, project_id, profile_id, profile_version, publication_version,
    evaluator_bindings_json, execution_plan_digest, published_by, published_at
)
SELECT
    (
        substr(md5('pcqg-e9-v3-digest-lineage-backfill|' || profile_id::text), 1, 8)
        || '-' || substr(md5('pcqg-e9-v3-digest-lineage-backfill|' || profile_id::text), 9, 4)
        || '-' || substr(md5('pcqg-e9-v3-digest-lineage-backfill|' || profile_id::text), 13, 4)
        || '-' || substr(md5('pcqg-e9-v3-digest-lineage-backfill|' || profile_id::text), 17, 4)
        || '-' || substr(md5('pcqg-e9-v3-digest-lineage-backfill|' || profile_id::text), 21, 12)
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
    'pcqg-e9-v3-digest-lineage-backfill',
    created_at
FROM exact_snapshots
ON CONFLICT (project_id, profile_id, profile_version) DO NOTHING;

COMMENT ON TABLE push_evaluator_profile_v4_publications IS
    'Append-only v4 evaluator binding and execution-plan lineage; v3 v2-snapshot rows are backfilled only from a unique same-project code+definitionDigest v3 identity.';
