-- Every Golden lifecycle owns an ordinary, editable dataset from creation.
-- Its UUID is the canonical UI/API UUID. Certification still references its
-- own immutable sources, oracles and release revision, never this working head.
SET LOCAL lock_timeout = '2s';
SET LOCAL statement_timeout = '5min';

-- Test inputs deliberately include invalid/oversized pushes. Dataset storage
-- must retain them exactly so the evaluator, not the editor, can judge them.
ALTER TABLE push_quality_dataset_items
    ALTER COLUMN item_name TYPE VARCHAR(32768),
    ALTER COLUMN push_title TYPE VARCHAR(32768),
    ALTER COLUMN push_body TYPE VARCHAR(32768),
    ALTER COLUMN insight_title TYPE VARCHAR(32768),
    ALTER COLUMN insight_description TYPE VARCHAR(32768);

CREATE FUNCTION push_quality_normalized_dataset_payload_v818(payload BYTEA)
RETURNS TEXT[] LANGUAGE plpgsql IMMUTABLE STRICT
SET search_path = pg_catalog, public
AS $$
DECLARE
    cursor_position INTEGER := 5;
    field_length BIGINT;
    fields TEXT[] := ARRAY[]::TEXT[];
    field_number INTEGER;
BEGIN
    IF substring(payload FROM 1 FOR 5) <> decode('50514e5202', 'hex') THEN
        RAISE EXCEPTION 'Unsupported normalized dataset payload';
    END IF;
    FOR field_number IN 1..4 LOOP
        IF cursor_position + 4 > octet_length(payload) THEN
            RAISE EXCEPTION 'Truncated normalized dataset field length';
        END IF;
        field_length := get_byte(payload, cursor_position)::BIGINT * 16777216
            + get_byte(payload, cursor_position + 1)::BIGINT * 65536
            + get_byte(payload, cursor_position + 2)::BIGINT * 256
            + get_byte(payload, cursor_position + 3);
        cursor_position := cursor_position + 4;
        IF field_length > octet_length(payload) - cursor_position THEN
            RAISE EXCEPTION 'Truncated normalized dataset field';
        END IF;
        fields := array_append(fields, convert_from(
            substring(payload FROM cursor_position + 1 FOR field_length::INTEGER),
            'UTF8'
        ));
        cursor_position := cursor_position + field_length::INTEGER;
    END LOOP;
    IF cursor_position <> octet_length(payload) THEN
        RAISE EXCEPTION 'Trailing normalized dataset payload';
    END IF;
    RETURN fields;
END;
$$;

CREATE FUNCTION push_quality_create_golden_working_dataset_v818()
RETURNS TRIGGER LANGUAGE plpgsql
SET search_path = pg_catalog, public
AS $$
BEGIN
    INSERT INTO push_quality_datasets (
        id, project_id, name, description, purpose, status, revision,
        created_by, created_at, updated_by, updated_at
    ) VALUES (
        NEW.id, NEW.project_id,
        concat('Golden · ', left(NEW.evaluator_code, 100), ' · ', NEW.id),
        concat('Рабочие значения проверки ', NEW.evaluator_code,
               '. Изменения не меняют зафиксированные результаты разметки и прогонов.'),
        'CALIBRATION', 'ACTIVE', 1,
        NEW.created_by, NEW.created_at, NEW.created_by, NEW.created_at
    );
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_push_quality_golden_working_dataset_v818
AFTER INSERT ON push_quality_golden_datasets
FOR EACH ROW EXECUTE FUNCTION push_quality_create_golden_working_dataset_v818();

INSERT INTO push_quality_datasets (
    id, project_id, name, description, purpose, status, revision,
    created_by, created_at, updated_by, updated_at
)
SELECT golden.id, golden.project_id,
       concat('Golden · ', left(golden.evaluator_code, 100), ' · ', golden.id),
       concat('Рабочие значения проверки ', golden.evaluator_code,
              '. Изменения не меняют зафиксированные результаты разметки и прогонов.'),
       'CALIBRATION', 'ACTIVE', 1,
       golden.created_by, golden.created_at, golden.created_by, golden.created_at
  FROM push_quality_golden_datasets golden;

CREATE FUNCTION push_quality_sync_golden_working_value_v818(
    scoped_project_id UUID, scoped_dataset_id UUID, scoped_source_id UUID
) RETURNS VOID LANGUAGE plpgsql
SET search_path = pg_catalog, public
AS $$
DECLARE
    source_value RECORD;
    input_fields TEXT[];
    decision TEXT;
    changed_count INTEGER;
BEGIN
    SELECT source.ordinal, source.evaluator_code, source.created_at,
           artifact.payload, oracle.final_label
      INTO source_value
      FROM push_quality_golden_dataset_source_items source
      JOIN push_quality_dataset_artifacts artifact
        ON artifact.project_id = source.project_id
       AND artifact.scope_id = source.golden_dataset_id
       AND artifact.artifact_id = source.id
       AND artifact.artifact_kind = 'GOLDEN_DATASET_SOURCE'
      LEFT JOIN push_quality_golden_dataset_annotation_units unit
        ON unit.project_id = source.project_id
       AND unit.golden_dataset_id = source.golden_dataset_id
       AND unit.source_item_id = source.id
      LEFT JOIN push_quality_golden_dataset_oracles oracle
        ON oracle.project_id = unit.project_id
       AND oracle.golden_dataset_id = unit.golden_dataset_id
       AND oracle.unit_id = unit.id
     WHERE source.project_id = scoped_project_id
       AND source.golden_dataset_id = scoped_dataset_id
       AND source.id = scoped_source_id;
    -- Either arrival order is supported: the source and its DB payload are
    -- persisted separately. The second arrival projects the complete value.
    IF NOT FOUND THEN RETURN; END IF;
    input_fields := push_quality_normalized_dataset_payload_v818(source_value.payload);
    decision := CASE source_value.final_label
        WHEN 'PASS' THEN 'PASS' WHEN 'FAIL' THEN 'BLOCK' ELSE 'REVIEW' END;

    INSERT INTO push_quality_dataset_items AS working (
        id, project_id, dataset_id, item_name, push_title, push_body,
        user_id, insight_title, insight_description, subject_group_key,
        locale, platform, campaign_type, overall_verdict,
        evaluator_expectations, label_status, lifecycle, revision,
        created_by, created_at, updated_by, updated_at
    ) VALUES (
        md5('golden-working-item-v1:' || scoped_source_id::TEXT)::UUID,
        scoped_project_id, scoped_dataset_id,
        concat('Значение ', source_value.ordinal), input_fields[1], input_fields[2],
        scoped_source_id::TEXT, nullif(input_fields[3], ''),
        nullif(input_fields[4], ''), scoped_source_id::TEXT,
        'ru-RU', 'PUSH', 'GOLDEN_WORKING', decision,
        CASE WHEN source_value.final_label IS NULL THEN '{}'::JSONB
             ELSE jsonb_build_object(source_value.evaluator_code, jsonb_build_object(
                 'decision', decision, 'minimumScore', NULL, 'maximumScore', NULL,
                 'findingCodes', '[]'::JSONB)) END,
        CASE WHEN source_value.final_label IS NULL THEN 'UNLABELED' ELSE 'ADJUDICATED' END,
        'ACTIVE', 1, 'golden-working-sync', source_value.created_at,
        'golden-working-sync', clock_timestamp()
    ) ON CONFLICT (id) DO UPDATE
        SET overall_verdict = EXCLUDED.overall_verdict,
            evaluator_expectations = EXCLUDED.evaluator_expectations,
            label_status = EXCLUDED.label_status,
            revision = working.revision + 1,
            updated_at = greatest(working.updated_at, clock_timestamp())
      WHERE working.project_id = EXCLUDED.project_id
        AND working.dataset_id = EXCLUDED.dataset_id
        AND working.lifecycle = 'ACTIVE'
        AND working.updated_by = 'golden-working-sync'
        AND working.label_status = 'UNLABELED'
        AND EXCLUDED.label_status = 'ADJUDICATED';
    -- No input overwrite, no resurrection, no overwrite of manually edited
    -- expectations. Replays do not advance the dataset revision.
    GET DIAGNOSTICS changed_count = ROW_COUNT;
    IF changed_count > 0 THEN
        UPDATE push_quality_datasets
           SET revision = revision + 1,
               updated_at = greatest(updated_at, clock_timestamp()),
               updated_by = 'golden-working-sync'
         WHERE id = scoped_dataset_id AND project_id = scoped_project_id;
    END IF;
END;
$$;

CREATE FUNCTION push_quality_golden_working_value_arrived_v818()
RETURNS TRIGGER LANGUAGE plpgsql
SET search_path = pg_catalog, public
AS $$
DECLARE source_id UUID;
BEGIN
    IF TG_TABLE_NAME = 'push_quality_dataset_artifacts' THEN
        IF NEW.artifact_kind = 'GOLDEN_DATASET_SOURCE' THEN
            PERFORM push_quality_sync_golden_working_value_v818(
                NEW.project_id, NEW.scope_id, NEW.artifact_id);
        END IF;
    ELSIF TG_TABLE_NAME = 'push_quality_golden_dataset_oracles' THEN
        SELECT unit.source_item_id INTO source_id
          FROM push_quality_golden_dataset_annotation_units unit
         WHERE unit.id = NEW.unit_id AND unit.project_id = NEW.project_id
           AND unit.golden_dataset_id = NEW.golden_dataset_id;
        PERFORM push_quality_sync_golden_working_value_v818(
            NEW.project_id, NEW.golden_dataset_id, source_id);
    ELSE
        PERFORM push_quality_sync_golden_working_value_v818(
            NEW.project_id, NEW.golden_dataset_id, NEW.id);
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_push_quality_golden_working_source_v818
AFTER INSERT ON push_quality_golden_dataset_source_items
FOR EACH ROW EXECUTE FUNCTION push_quality_golden_working_value_arrived_v818();

CREATE TRIGGER trg_push_quality_golden_working_payload_v818
AFTER INSERT ON push_quality_dataset_artifacts
FOR EACH ROW EXECUTE FUNCTION push_quality_golden_working_value_arrived_v818();

CREATE TRIGGER trg_push_quality_golden_working_oracle_v818
AFTER INSERT ON push_quality_golden_dataset_oracles
FOR EACH ROW EXECUTE FUNCTION push_quality_golden_working_value_arrived_v818();

DO $$
DECLARE source RECORD;
BEGIN
    FOR source IN SELECT project_id, golden_dataset_id, id
                    FROM push_quality_golden_dataset_source_items
                   ORDER BY golden_dataset_id, ordinal LOOP
        PERFORM push_quality_sync_golden_working_value_v818(
            source.project_id, source.golden_dataset_id, source.id);
    END LOOP;
END;
$$;

COMMENT ON FUNCTION push_quality_sync_golden_working_value_v818(UUID, UUID, UUID) IS
    'Projects immutable DB sources and final oracles into ordinary editable dataset items without overwriting user changes or certified evidence.';
