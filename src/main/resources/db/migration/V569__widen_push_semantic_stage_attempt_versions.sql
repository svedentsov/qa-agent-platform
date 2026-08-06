ALTER TABLE push_semantic_stage_attempts
    ALTER COLUMN prompt_version TYPE VARCHAR(160),
    ALTER COLUMN rubric_version TYPE VARCHAR(160),
    ALTER COLUMN output_schema_version TYPE VARCHAR(160),
    ALTER COLUMN calibration_profile_version TYPE VARCHAR(160);
