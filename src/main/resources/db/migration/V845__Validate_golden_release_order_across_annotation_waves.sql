-- Annotation ordinals are local to a wave; executable revision ordinals span
-- all adjudicated independent sources in the exact order used by the platform.
-- Keep the complete lineage/input/oracle validation; change only its ordering rule.
SET LOCAL lock_timeout='2s';
SET LOCAL statement_timeout='30s';
DO $migration$
DECLARE
    definition TEXT;
    join_anchor TEXT := 'LEFT JOIN push_quality_golden_dataset_annotation_units unit';
    ordinal_anchor TEXT := 'OR unit.ordinal <> item.ordinal';
    message_anchor TEXT := quote_literal('Golden release must preserve exact oracle lineage in one executable dataset contract');
    ordered_join TEXT := $join$LEFT JOIN (
        SELECT ordered_unit.*,
               row_number() OVER (
                   ORDER BY ordered_wave.wave_number, ordered_unit.ordinal, ordered_unit.id
               ) AS release_ordinal
          FROM push_quality_golden_dataset_annotation_units ordered_unit
          JOIN push_quality_golden_dataset_waves ordered_wave
            ON ordered_wave.id = ordered_unit.wave_id
           AND ordered_wave.golden_dataset_id = ordered_unit.golden_dataset_id
          JOIN push_quality_golden_dataset_oracles ordered_oracle
            ON ordered_oracle.unit_id = ordered_unit.id
           AND ordered_oracle.wave_id = ordered_unit.wave_id
           AND ordered_oracle.golden_dataset_id = ordered_unit.golden_dataset_id
         WHERE ordered_oracle.project_id = NEW.project_id
           AND ordered_oracle.golden_dataset_id = NEW.golden_dataset_id
           AND ordered_unit.assignment_state = 'ADJUDICATED'
    ) unit$join$;
BEGIN
    SELECT pg_get_functiondef('public.validate_push_quality_golden_ds_release_v769()'::regprocedure)
      INTO definition;
    IF definition IS NULL
        OR (length(definition)-length(replace(definition,join_anchor,'')))/length(join_anchor)<>1
        OR (length(definition)-length(replace(definition,ordinal_anchor,'')))/length(ordinal_anchor)<>1
        OR (length(definition)-length(replace(definition,message_anchor,'')))/length(message_anchor)<>1 THEN
        RAISE EXCEPTION 'GOLDEN_RELEASE_ORDER_VALIDATOR_SHAPE_CHANGED' USING ERRCODE='23514';
    END IF;
    definition := replace(definition,join_anchor,ordered_join);
    definition := replace(definition,ordinal_anchor,'OR unit.release_ordinal IS DISTINCT FROM item.ordinal');
    definition := replace(definition,message_anchor,quote_literal('GOLDEN_RELEASE_EXECUTABLE_LINEAGE_MISMATCH'));
    EXECUTE definition;
END $migration$;
COMMENT ON FUNCTION public.validate_push_quality_golden_ds_release_v769() IS
    'Validates exact executable snapshots and immutable oracle lineage, with contiguous release ordinals across all adjudicated annotation waves.';
