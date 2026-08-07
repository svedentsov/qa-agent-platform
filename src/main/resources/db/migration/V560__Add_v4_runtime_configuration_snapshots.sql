-- V4 publications created after this expansion own a raw-text-free runtime
-- authority snapshot. Existing pin-only publications retain JSON null as an
-- explicit, bounded compatibility state and are not eligible for retirement.

ALTER TABLE push_evaluator_profile_v4_publications
    ADD COLUMN runtime_configuration_json JSONB NOT NULL
        DEFAULT 'null'::jsonb;

ALTER TABLE push_evaluator_profile_v4_publications
    ADD CONSTRAINT chk_push_evaluator_profile_v4_runtime_configuration_shape
        CHECK (
            runtime_configuration_json = 'null'::jsonb
            OR jsonb_typeof(runtime_configuration_json) = 'object'
        );

COMMENT ON COLUMN push_evaluator_profile_v4_publications
    .runtime_configuration_json IS
    'Raw-text-free V4-owned runtime authority snapshot. JSON null means a pre-V560 compatibility publication and blocks legacy retirement.';
