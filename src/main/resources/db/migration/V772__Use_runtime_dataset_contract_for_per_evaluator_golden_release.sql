-- Materialized per-evaluator Golden revisions are executable dataset
-- revisions.  Keep immutable annotation lineage in the Golden tables and
-- oracle manifest, while requiring the public revision payload to use the
-- same PushInput/Oracle shape as every dataset test run.

CREATE OR REPLACE FUNCTION validate_push_quality_golden_ds_release_v769()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
DECLARE
    expected_oracle_manifest_hash CHAR(64);
BEGIN
    expected_oracle_manifest_hash := encode(digest(convert_to(
        push_quality_golden_ds_oracle_manifest_v769(
            NEW.golden_dataset_id
        )::TEXT,
        'UTF8'
    ), 'sha256'), 'hex');
    IF NOT EXISTS (
        SELECT 1
          FROM push_quality_golden_datasets golden
          JOIN push_quality_golden_dataset_participants curator
            ON curator.golden_dataset_id = golden.id
           AND curator.project_id = golden.project_id
           AND curator.evaluator_code = golden.evaluator_code
           AND curator.participant_role = 'CURATOR'
           AND curator.participant_user_id = NEW.created_by_user_id
           AND curator.revoked_at IS NULL
          JOIN push_quality_datasets dataset
            ON dataset.id = NEW.dataset_id
           AND dataset.project_id = NEW.project_id
           AND dataset.purpose = 'HELD_OUT'
          JOIN push_quality_dataset_revisions revision
            ON revision.id = NEW.revision_id
           AND revision.project_id = NEW.project_id
           AND revision.dataset_id = dataset.id
           AND revision.purpose = 'HELD_OUT'
         WHERE golden.id = NEW.golden_dataset_id
           AND golden.project_id = NEW.project_id
           AND golden.evaluator_code = NEW.evaluator_code
           AND golden.anchor_evaluator_version_id
               = NEW.anchor_evaluator_version_id
           AND golden.status = 'READY_TO_PUBLISH'
           AND golden.contamination_status = 'CLEAN'
           AND golden.readiness_hash IS NOT NULL
           AND golden.labeled_count = NEW.item_count
           AND NEW.oracle_manifest_hash = expected_oracle_manifest_hash
           AND revision.item_count = NEW.item_count
           AND revision.content_sha256 = NEW.revision_content_hash
           AND NEW.created_by IN (
               NEW.created_by_user_id::TEXT,
               (SELECT username FROM iam_users
                 WHERE id = NEW.created_by_user_id)
           )
    ) OR (
        SELECT count(*)
          FROM push_quality_dataset_revision_items item
         WHERE item.revision_id = NEW.revision_id
           AND item.project_id = NEW.project_id
           AND item.dataset_id = NEW.dataset_id
    ) <> NEW.item_count OR EXISTS (
        SELECT 1
          FROM push_quality_dataset_revision_items item
     LEFT JOIN push_quality_dataset_items runtime_item
            ON runtime_item.id = item.item_id
           AND runtime_item.project_id = item.project_id
           AND runtime_item.dataset_id = item.dataset_id
     LEFT JOIN push_quality_golden_dataset_annotation_units unit
            ON unit.source_item_id = item.item_id
           AND unit.golden_dataset_id = NEW.golden_dataset_id
           AND unit.project_id = NEW.project_id
           AND unit.evaluator_code = NEW.evaluator_code
     LEFT JOIN push_quality_golden_dataset_source_items source
            ON source.id = unit.source_item_id
           AND source.golden_dataset_id = unit.golden_dataset_id
           AND source.project_id = unit.project_id
           AND source.evaluator_code = unit.evaluator_code
     LEFT JOIN push_quality_golden_dataset_oracles oracle
            ON oracle.unit_id = unit.id
           AND oracle.wave_id = unit.wave_id
           AND oracle.golden_dataset_id = unit.golden_dataset_id
         WHERE item.revision_id = NEW.revision_id
           AND item.project_id = NEW.project_id
           AND item.dataset_id = NEW.dataset_id
           AND (
               runtime_item.id IS NULL
               OR unit.id IS NULL
               OR source.id IS NULL
               OR oracle.id IS NULL
               OR source.eligibility_status <> 'ELIGIBLE'
               OR unit.ordinal <> item.ordinal
               OR unit.frozen_input_hash IS DISTINCT FROM source.content_sha256
               OR unit.slice_codes IS DISTINCT FROM source.slice_codes
               OR unit.assignment_state <> 'ADJUDICATED'
               OR item.label_status <> 'ADJUDICATED'
               OR jsonb_typeof(item.input_snapshot) <> 'object'
               OR (SELECT count(*)
                     FROM jsonb_object_keys(item.input_snapshot)) <> 11
               OR item.input_snapshot ->> 'title'
                    IS DISTINCT FROM runtime_item.push_title
               OR item.input_snapshot ->> 'body'
                    IS DISTINCT FROM runtime_item.push_body
               OR item.input_snapshot ->> 'locale'
                    IS DISTINCT FROM runtime_item.locale
               OR item.input_snapshot ->> 'platform'
                    IS DISTINCT FROM runtime_item.platform
               OR item.input_snapshot ->> 'campaignType'
                    IS DISTINCT FROM runtime_item.campaign_type
               OR item.input_snapshot ->> 'id'
                    IS DISTINCT FROM runtime_item.user_id
               OR item.input_snapshot ->> 'insightTitle'
                    IS DISTINCT FROM runtime_item.insight_title
               OR item.input_snapshot ->> 'insightDescription'
                    IS DISTINCT FROM runtime_item.insight_description
               OR item.input_snapshot ->> 'subjectGroupKey'
                    IS DISTINCT FROM runtime_item.subject_group_key
               OR NOT (item.input_snapshot ? 'sourceRunId')
               OR jsonb_typeof(item.input_snapshot -> 'sourceRunId') <> 'null'
               OR NOT (item.input_snapshot ? 'encryptedArtifactLocator')
               OR jsonb_typeof(
                    item.input_snapshot -> 'encryptedArtifactLocator'
                  ) <> 'null'
               OR jsonb_typeof(item.oracle_snapshot) <> 'object'
               OR (SELECT count(*)
                     FROM jsonb_object_keys(item.oracle_snapshot)) <> 2
               OR item.oracle_snapshot ->> 'overallVerdict'
                    IS DISTINCT FROM CASE oracle.final_label
                        WHEN 'PASS' THEN 'PASS'
                        WHEN 'FAIL' THEN 'BLOCK'
                        ELSE 'ABSTAIN'
                    END
               OR jsonb_typeof(
                    item.oracle_snapshot -> 'evaluatorExpectations'
                  ) <> 'object'
               OR NOT ((
                    item.oracle_snapshot -> 'evaluatorExpectations'
                  ) ? NEW.evaluator_code)
               OR (SELECT count(*) FROM jsonb_object_keys(
                    item.oracle_snapshot -> 'evaluatorExpectations'
                  )) <> 1
               OR jsonb_typeof(
                    item.oracle_snapshot -> 'evaluatorExpectations'
                        -> NEW.evaluator_code
                  ) <> 'object'
               OR (SELECT count(*) FROM jsonb_object_keys(
                    item.oracle_snapshot -> 'evaluatorExpectations'
                        -> NEW.evaluator_code
                  )) <> 4
               OR item.oracle_snapshot -> 'evaluatorExpectations'
                    -> NEW.evaluator_code ->> 'decision'
                    IS DISTINCT FROM CASE oracle.final_label
                        WHEN 'PASS' THEN 'PASS'
                        WHEN 'FAIL' THEN 'BLOCK'
                        ELSE 'ABSTAIN'
                    END
               OR jsonb_typeof(
                    item.oracle_snapshot -> 'evaluatorExpectations'
                        -> NEW.evaluator_code -> 'minimumScore'
                  ) <> 'null'
               OR jsonb_typeof(
                    item.oracle_snapshot -> 'evaluatorExpectations'
                        -> NEW.evaluator_code -> 'maximumScore'
                  ) <> 'null'
               OR item.oracle_snapshot -> 'evaluatorExpectations'
                    -> NEW.evaluator_code -> 'findingCodes'
                    IS DISTINCT FROM '[]'::JSONB
           )
    ) THEN
        RAISE EXCEPTION
            'Golden release must preserve exact oracle lineage in one executable dataset contract'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

COMMENT ON FUNCTION validate_push_quality_golden_ds_release_v769() IS
    'Validates executable PushInput/Oracle snapshots while binding their PASS/BLOCK decision to immutable per-evaluator Golden oracle lineage.';
