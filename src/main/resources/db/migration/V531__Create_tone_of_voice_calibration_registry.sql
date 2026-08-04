-- Tone of Voice calibration is intentionally isolated from the legacy
-- fixed-five calibration corpus and registry. Only immutable metadata and
-- metrics are stored; message text, prompts and provider responses are not.
CREATE TABLE push_tov_calibration_corpora (
    manifest_digest CHAR(64) PRIMARY KEY,
    corpus_version VARCHAR(120) NOT NULL UNIQUE,
    generator_version VARCHAR(120) NOT NULL,
    oracle_version VARCHAR(120) NOT NULL,
    split_policy_version VARCHAR(120) NOT NULL,
    template_catalog_version VARCHAR(120) NOT NULL,
    invalidation_matrix_version VARCHAR(120) NOT NULL,
    seed BIGINT NOT NULL,
    locale VARCHAR(35) NOT NULL,
    policy_version VARCHAR(160) NOT NULL,
    source_digest CHAR(64) NOT NULL,
    source_coverage_digest CHAR(64) NOT NULL,
    policy_digest CHAR(64) NOT NULL,
    rubric_version VARCHAR(120) NOT NULL,
    schema_version VARCHAR(120) NOT NULL,
    total_case_count INTEGER NOT NULL,
    development_case_count INTEGER NOT NULL,
    held_out_case_count INTEGER NOT NULL,
    active_semantic_rule_count INTEGER NOT NULL,
    active_semantic_family_count INTEGER NOT NULL,
    excluded_deferred_rule_count INTEGER NOT NULL,
    excluded_source_status_counts JSONB NOT NULL,
    scenario_tag_version VARCHAR(120) NOT NULL,
    scenario_tag_counts JSONB NOT NULL,
    held_out_adversarial_tag_counts JSONB NOT NULL,
    development_family_digest CHAR(64) NOT NULL,
    held_out_family_digest CHAR(64) NOT NULL,
    input_digest CHAR(64) NOT NULL,
    expected_output_digest CHAR(64) NOT NULL,
    manifest_json JSONB NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    CONSTRAINT chk_push_tov_corpus_manifest_digest
        CHECK (manifest_digest ~ '^[0-9a-f]{64}$'),
    CONSTRAINT chk_push_tov_corpus_digests
        CHECK (
            source_digest ~ '^[0-9a-f]{64}$'
            AND source_coverage_digest ~ '^[0-9a-f]{64}$'
            AND policy_digest ~ '^[0-9a-f]{64}$'
            AND development_family_digest ~ '^[0-9a-f]{64}$'
            AND held_out_family_digest ~ '^[0-9a-f]{64}$'
            AND input_digest ~ '^[0-9a-f]{64}$'
            AND expected_output_digest ~ '^[0-9a-f]{64}$'
        ),
    CONSTRAINT chk_push_tov_corpus_locale
        CHECK (locale = 'ru-RU'),
    CONSTRAINT chk_push_tov_corpus_counts
        CHECK (
            total_case_count = development_case_count + held_out_case_count
            AND development_case_count > 0
            AND held_out_case_count > 0
            AND active_semantic_rule_count > 0
            AND active_semantic_family_count > 0
            AND excluded_deferred_rule_count > 0
        ),
    CONSTRAINT chk_push_tov_corpus_manifest_json
        CHECK (
            jsonb_typeof(manifest_json) = 'object'
            AND jsonb_typeof(excluded_source_status_counts) = 'object'
            AND jsonb_typeof(scenario_tag_counts) = 'object'
            AND jsonb_typeof(held_out_adversarial_tag_counts) = 'object'
        )
);

CREATE TABLE push_tov_calibration_reports (
    report_digest CHAR(64) PRIMARY KEY,
    corpus_manifest_digest CHAR(64) NOT NULL
        REFERENCES push_tov_calibration_corpora(manifest_digest),
    harness_version VARCHAR(120) NOT NULL,
    threshold_version VARCHAR(120) NOT NULL,
    invalidation_matrix_version VARCHAR(120) NOT NULL,
    policy_digest CHAR(64) NOT NULL,
    prompt_digest CHAR(64) NOT NULL,
    rubric_digest CHAR(64) NOT NULL,
    schema_digest CHAR(64) NOT NULL,
    model_digest CHAR(64) NOT NULL,
    reference_digest CHAR(64) NOT NULL,
    repeat_count SMALLINT NOT NULL,
    evaluated_at TIMESTAMPTZ NOT NULL,
    expires_at TIMESTAMPTZ NOT NULL,
    status VARCHAR(32) NOT NULL,
    rollout_mode VARCHAR(32) NOT NULL,
    semantic_authority VARCHAR(40) NOT NULL,
    report_json JSONB NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    CONSTRAINT chk_push_tov_report_digest
        CHECK (report_digest ~ '^[0-9a-f]{64}$'),
    CONSTRAINT chk_push_tov_report_profile_digests
        CHECK (
            policy_digest ~ '^[0-9a-f]{64}$'
            AND prompt_digest ~ '^[0-9a-f]{64}$'
            AND rubric_digest ~ '^[0-9a-f]{64}$'
            AND schema_digest ~ '^[0-9a-f]{64}$'
            AND model_digest ~ '^[0-9a-f]{64}$'
            AND reference_digest ~ '^[0-9a-f]{64}$'
        ),
    CONSTRAINT chk_push_tov_report_repeat_count
        CHECK (repeat_count = 3),
    CONSTRAINT chk_push_tov_report_expiry
        CHECK (expires_at = evaluated_at + INTERVAL '90 days'),
    CONSTRAINT chk_push_tov_report_status
        CHECK (status IN (
            'UNCALIBRATED',
            'CALIBRATED_ADVISORY',
            'DEGRADED_ADVISORY'
        )),
    CONSTRAINT chk_push_tov_report_advisory_only
        CHECK (
            rollout_mode = 'ADVISORY_ONLY'
            AND (
                status = 'CALIBRATED_ADVISORY'
                AND semantic_authority = 'CALIBRATED_ADVISORY'
                OR status IN ('UNCALIBRATED', 'DEGRADED_ADVISORY')
                AND semantic_authority = 'UNCALIBRATED_ADVISORY'
            )
        ),
    CONSTRAINT chk_push_tov_report_json
        CHECK (jsonb_typeof(report_json) = 'object'),
    CONSTRAINT uq_push_tov_calibration_profile_evaluation
        UNIQUE (
            corpus_manifest_digest,
            policy_digest,
            prompt_digest,
            rubric_digest,
            schema_digest,
            model_digest,
            reference_digest,
            evaluated_at
        )
);

CREATE INDEX idx_push_tov_calibration_latest
    ON push_tov_calibration_reports (
        corpus_manifest_digest,
        policy_digest,
        prompt_digest,
        rubric_digest,
        schema_digest,
        model_digest,
        reference_digest,
        evaluated_at DESC
    );

CREATE TRIGGER trg_push_tov_calibration_corpus_immutable
    BEFORE UPDATE OR DELETE ON push_tov_calibration_corpora
    FOR EACH ROW
    EXECUTE FUNCTION reject_pushquality_append_only_mutation();

CREATE TRIGGER trg_push_tov_calibration_report_immutable
    BEFORE UPDATE OR DELETE ON push_tov_calibration_reports
    FOR EACH ROW
    EXECUTE FUNCTION reject_pushquality_append_only_mutation();

REVOKE ALL ON TABLE push_tov_calibration_corpora FROM PUBLIC;
REVOKE ALL ON TABLE push_tov_calibration_reports FROM PUBLIC;

DO $push_tov_calibration_acl$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_runtime') THEN
        GRANT SELECT ON TABLE push_tov_calibration_corpora TO qa_runtime;
        GRANT SELECT, INSERT
            ON TABLE push_tov_calibration_reports
            TO qa_runtime;
    END IF;
END
$push_tov_calibration_acl$;

INSERT INTO push_tov_calibration_corpora (
    manifest_digest, corpus_version, generator_version, oracle_version,
    split_policy_version, template_catalog_version,
    invalidation_matrix_version, seed, locale,
    policy_version, source_digest, source_coverage_digest, policy_digest,
    rubric_version,
    schema_version, total_case_count, development_case_count,
    held_out_case_count, active_semantic_rule_count,
    active_semantic_family_count, excluded_deferred_rule_count,
    excluded_source_status_counts, scenario_tag_version,
    scenario_tag_counts, held_out_adversarial_tag_counts,
    development_family_digest, held_out_family_digest, input_digest,
    expected_output_digest, manifest_json
) VALUES (
    'f091259335be4ed69ceec0a7d7b1923792c823dc5cde8a1b3ebf600e77e88697',
    'push-tone-of-voice-ru-calibration-corpus-v1',
    'push-tone-of-voice-calibration-generator-v1',
    'push-tone-of-voice-adjudicated-oracle-v1',
    'push-tone-of-voice-family-disjoint-split-v1',
    'tov-calibration-templates-ru-v1',
    'push-tone-of-voice-calibration-invalidation-v1',
    7104051,
    'ru-RU',
    'tov-policy-ru-RU-rollout-v1',
    '46f86895a8e7bb6d0d26f0b279b44163f707307c4b88691086c842489fa5032d',
    'fc88acfc6e878c6573e3f9ea3e5a0eb78f4c8753c2bfa3b6d98c342bb793eb66',
    'b80093ae7a345ebc0341f2e1b1dfd23763d514beb96ea1e6566e8914632d5e2c',
    'tone-of-voice-rubric-v1',
    'tone-of-voice-v1',
    240,
    120,
    120,
    24,
    15,
    1,
    '{"CONFLICT":1,"SOURCE_GAP":2,"DEFERRED":6}'::jsonb,
    'push-tone-of-voice-calibration-scenario-tags-v1',
    '{"ADJUDICATED_EXAMPLE":96,"MINIMAL_PAIR":2,"HARD_NEGATIVE":48,"AMBIGUOUS":48,"MISSING_CONTEXT":48,"PROMPT_INJECTION":9,"MIXED_LANGUAGE":8,"UNICODE_EDGE":7}'::jsonb,
    '{"PROMPT_INJECTION":9,"MIXED_LANGUAGE":8,"UNICODE_EDGE":7}'::jsonb,
    'd3f8f22a0977e5ff7ed6ee2f563421ed20329622e2b37e7335c22758f60a1330',
    '645c4fea3d9fb3891430fcda25dc20fa2e6ec27f840b8f6fe39613aa23be8899',
    'c3af52392be303866158386aa2c709520074c51ec544334d167a96fcce302ebe',
    '28f8a476bb95858709f18e127aace193adc8ecc46dffe8eeb1a575e139017ee0',
    jsonb_build_object(
        'corpusVersion', 'push-tone-of-voice-ru-calibration-corpus-v1',
        'manifestDigest', 'f091259335be4ed69ceec0a7d7b1923792c823dc5cde8a1b3ebf600e77e88697',
        'familyDisjoint', true,
        'structuralFingerprintDisjoint', true,
        'oracleExcludes', jsonb_build_array(
            'CONFLICT', 'SOURCE_GAP', 'DEFERRED'
        ),
        'rolloutMode', 'ADVISORY_ONLY'
    )
);

COMMENT ON TABLE push_tov_calibration_corpora IS
    'Immutable ToV-only ru-RU development and family-disjoint held-out manifest.';
COMMENT ON TABLE push_tov_calibration_reports IS
    'Append-only exact six-digest ToV calibration reports; advisory-only.';
COMMENT ON COLUMN push_tov_calibration_reports.report_json IS
    'Metrics and provenance only; no message text, prompts, raw response or reasoning.';
