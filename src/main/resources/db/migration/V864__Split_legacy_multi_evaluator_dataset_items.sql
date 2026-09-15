-- Every current dataset item has one (or zero while it is being prepared)
-- evaluator expectation.  Older editable calibration data could contain a
-- map of several expectations.  Preserve those immutable historical rows as
-- archived records and project one active row per expectation.  The input and
-- all non-oracle fields are copied verbatim; only the expectation and the
-- derived overall verdict are made evaluator-specific.
SET LOCAL lock_timeout = '2s';
SET LOCAL statement_timeout = '5min';

DO $$
DECLARE
    source RECORD;
    expectation RECORD;
    clone_id UUID;
    changed INTEGER;
BEGIN
    -- A certified/released dataset is immutable.  Do not bypass its guard in
    -- a migration: it must be repaired through its own successor contract.
    -- V864 runs after the legacy release relation was removed; the active
    -- per-evaluator candidate relation is the only release relation here.
    IF EXISTS (
        SELECT 1
          FROM push_quality_dataset_items item
         WHERE item.lifecycle = 'ACTIVE'
           AND (SELECT count(*) FROM jsonb_each(item.evaluator_expectations)) > 1
           AND EXISTS (SELECT 1 FROM push_quality_golden_dataset_release_candidates candidate
                        WHERE candidate.dataset_id = item.dataset_id)
    ) THEN
        RAISE EXCEPTION
            'PUSH_DATASET_EXPECTATION_MIGRATION_REQUIRES_SUCCESSOR: certified multi-expectation item'
            USING ERRCODE = '23514';
    END IF;

    FOR source IN
        SELECT item.*
          FROM push_quality_dataset_items item
         WHERE item.lifecycle = 'ACTIVE'
           AND jsonb_typeof(item.evaluator_expectations) = 'object'
           AND (SELECT count(*) FROM jsonb_each(item.evaluator_expectations)) > 1
         ORDER BY item.project_id, item.dataset_id, item.created_at, item.id
    LOOP
        FOR expectation IN
            SELECT pair.key AS evaluator_code, pair.value AS oracle
              FROM jsonb_each(source.evaluator_expectations) pair
             ORDER BY pair.key
        LOOP
            clone_id := md5(
                'single-evaluator-dataset-item-v864:'
                || source.project_id::text || ':'
                || source.id::text || ':'
                || expectation.evaluator_code
            )::uuid;

            INSERT INTO push_quality_dataset_items (
                id, project_id, dataset_id, item_name, push_title, push_body,
                user_id, insight_title, insight_description, subject_group_key,
                locale, platform, campaign_type, campaign_context, overall_verdict,
                evaluator_expectations, label_status, lifecycle, revision,
                created_by, created_at, updated_by, updated_at
            ) VALUES (
                clone_id, source.project_id, source.dataset_id,
                left(source.item_name || ' · ' || expectation.evaluator_code, 32768),
                source.push_title, source.push_body, source.user_id,
                source.insight_title, source.insight_description,
                source.subject_group_key, source.locale, source.platform,
                source.campaign_type, source.campaign_context,
                expectation.oracle ->> 'decision',
                jsonb_build_object(expectation.evaluator_code, expectation.oracle),
                source.label_status, 'ACTIVE', 1,
                'golden-single-expectation-migration-v864', source.created_at,
                'golden-single-expectation-migration-v864', clock_timestamp()
            ) ON CONFLICT (id) DO NOTHING;

            -- Idempotent replays must not silently accept a different clone.
            IF NOT EXISTS (
                SELECT 1
                  FROM push_quality_dataset_items item
                 WHERE item.id = clone_id
                   AND item.project_id = source.project_id
                   AND item.dataset_id = source.dataset_id
                   AND item.item_name = left(source.item_name || ' · ' || expectation.evaluator_code, 32768)
                   AND item.push_title IS NOT DISTINCT FROM source.push_title
                   AND item.push_body IS NOT DISTINCT FROM source.push_body
                   AND item.user_id IS NOT DISTINCT FROM source.user_id
                   AND item.insight_title IS NOT DISTINCT FROM source.insight_title
                   AND item.insight_description IS NOT DISTINCT FROM source.insight_description
                   AND item.subject_group_key IS NOT DISTINCT FROM source.subject_group_key
                   AND item.locale = source.locale
                   AND item.platform = source.platform
                   AND item.campaign_type = source.campaign_type
                   AND item.campaign_context IS NOT DISTINCT FROM source.campaign_context
                   AND item.overall_verdict = expectation.oracle ->> 'decision'
                   AND item.evaluator_expectations = jsonb_build_object(expectation.evaluator_code, expectation.oracle)
                   AND item.label_status = source.label_status
                   AND item.lifecycle = 'ACTIVE'
            ) THEN
                RAISE EXCEPTION
                    'PUSH_DATASET_EXPECTATION_MIGRATION_CLONE_MISMATCH: %', clone_id
                    USING ERRCODE = '23514';
            END IF;
        END LOOP;

        UPDATE push_quality_dataset_items
           SET lifecycle = 'ARCHIVED',
               revision = revision + 1,
               updated_by = 'golden-single-expectation-migration-v864',
               updated_at = clock_timestamp()
         WHERE id = source.id
           AND project_id = source.project_id
           AND dataset_id = source.dataset_id
           AND lifecycle = 'ACTIVE';
        GET DIAGNOSTICS changed = ROW_COUNT;
        IF changed <> 1 THEN
            RAISE EXCEPTION
                'PUSH_DATASET_EXPECTATION_MIGRATION_SOURCE_STATE_CHANGED: %', source.id
                USING ERRCODE = '23514';
        END IF;
    END LOOP;
END;
$$;

COMMENT ON FUNCTION push_quality_validate_single_evaluator_expectation_v863() IS
    'Rejects ambiguous dataset items with multiple evaluator expectations; V864 split active legacy rows and archived their immutable originals.';
