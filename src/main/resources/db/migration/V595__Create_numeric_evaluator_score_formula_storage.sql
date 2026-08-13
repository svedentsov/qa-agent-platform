-- PCQG-E11: expose immutable numeric formula lineage from the existing
-- append-only profile publication and row evaluation JSON authorities.
-- Historical categorical rows remain NULL and are not reinterpreted.

ALTER TABLE push_profile_publication_snapshots
    ADD COLUMN score_formula_schema_version VARCHAR(80)
        GENERATED ALWAYS AS (
            publication_snapshot_json #>>
                '{score,scoreFormula,definition,schemaVersion}'
        ) STORED,
    ADD COLUMN score_formula_digest VARCHAR(64)
        GENERATED ALWAYS AS (
            publication_snapshot_json #>>
                '{score,scoreFormula,formulaDigest}'
        ) STORED;

ALTER TABLE push_profile_publication_snapshots
    ADD CONSTRAINT chk_push_profile_numeric_score_formula
        CHECK (
            (
                score_formula_schema_version IS NULL
                AND score_formula_digest IS NULL
            )
            OR (
                score_formula_schema_version = 'push-profile-score-formula-v2'
                AND score_formula_digest ~ '^[0-9a-f]{64}$'
                AND publication_snapshot_json #>>
                    '{score,scoreFormula,snapshotVersion}'
                    = 'push-profile-score-formula-snapshot-v1'
                AND publication_snapshot_json #>>
                    '{score,scoreFormula,engineVersion}'
                    = 'push-weighted-group-score-v1'
                AND publication_snapshot_json #>>
                    '{score,definitionVersion}'
                    = 'push-profile-score-formula-v2'
                AND publication_snapshot_json #>>
                    '{score,definitionDigest}'
                    = score_formula_digest
            )
        );

CREATE INDEX idx_push_profile_score_formula_digest
    ON push_profile_publication_snapshots(
        project_id, score_formula_digest, profile_id
    )
    WHERE score_formula_digest IS NOT NULL;

ALTER TABLE push_evaluation_runs
    ADD COLUMN score_formula_result_json JSONB,
    ADD COLUMN score_formula_engine_version VARCHAR(80)
        GENERATED ALWAYS AS (
            score_formula_result_json ->> 'engineVersion'
        ) STORED,
    ADD COLUMN score_formula_digest VARCHAR(64)
        GENERATED ALWAYS AS (
            score_formula_result_json ->> 'formulaDigest'
        ) STORED;

ALTER TABLE push_evaluation_runs
    ADD CONSTRAINT chk_push_audit_numeric_score_formula
        CHECK (
            (
                score_formula_result_json IS NULL
                AND score_formula_engine_version IS NULL
                AND score_formula_digest IS NULL
            )
            OR (
                jsonb_typeof(score_formula_result_json) = 'object'
                AND score_formula_result_json ->> 'snapshotVersion'
                    = 'push-audit-score-formula-result-v1'
                AND score_formula_engine_version
                    = 'push-weighted-group-score-v1'
                AND score_formula_digest ~ '^[0-9a-f]{64}$'
                AND score_formula_result_json ->> 'formulaDigest'
                    = score_formula_digest
                AND score_formula_result_json ->> 'state'
                    IN ('COMPLETE', 'INCOMPLETE', 'UNAVAILABLE')
                AND (
                    NOT (score_formula_result_json ? 'score')
                    OR (score_formula_result_json ->> 'score')::numeric
                        BETWEEN 0 AND 1
                )
                AND (
                    NOT (score_formula_result_json ? 'coverage')
                    OR (score_formula_result_json ->> 'coverage')::numeric
                        BETWEEN 0 AND 1
                )
                AND (
                    (score_formula_result_json ->> 'displayScore' IS NOT NULL)
                    = (total_score IS NOT NULL)
                )
                AND (
                    score_formula_result_json ->> 'displayScore' IS NULL
                    OR (
                        (score_formula_result_json ->> 'displayScore')::numeric
                            BETWEEN 0 AND 100
                        AND (score_formula_result_json
                            ->> 'displayScore')::numeric = total_score
                    )
                )
            )
        );

CREATE INDEX idx_push_audit_score_formula
    ON push_evaluation_runs(project_id, score_formula_digest, id)
    WHERE score_formula_digest IS NOT NULL;

ALTER TABLE push_row_evaluations
    ADD COLUMN score_formula_result_json JSONB
        GENERATED ALWAYS AS (
            display_metrics_json -> 'scoreFormulaResult'
        ) STORED,
    ADD COLUMN score_formula_engine_version VARCHAR(80)
        GENERATED ALWAYS AS (
            display_metrics_json #>>
                '{scoreFormulaResult,engineVersion}'
        ) STORED,
    ADD COLUMN score_formula_digest VARCHAR(64)
        GENERATED ALWAYS AS (
            display_metrics_json #>>
                '{scoreFormulaResult,formulaDigest}'
        ) STORED;

ALTER TABLE push_row_evaluations
    ADD CONSTRAINT chk_push_row_numeric_score_formula
        CHECK (
            (
                score_formula_result_json IS NULL
                AND score_formula_engine_version IS NULL
                AND score_formula_digest IS NULL
            )
            OR (
                jsonb_typeof(score_formula_result_json) = 'object'
                AND score_formula_result_json ->> 'snapshotVersion'
                    = 'push-row-score-formula-result-v1'
                AND score_formula_engine_version
                    = 'push-weighted-group-score-v1'
                AND score_formula_digest ~ '^[0-9a-f]{64}$'
                AND score_formula_result_json ->> 'formulaDigest'
                    = score_formula_digest
                AND score_formula_result_json ->> 'state'
                    IN ('COMPLETE', 'INCOMPLETE', 'UNAVAILABLE')
                AND (
                    NOT (score_formula_result_json ? 'score')
                    OR (
                        (score_formula_result_json ->> 'score')::numeric
                            BETWEEN 0 AND 1
                    )
                )
                AND (
                    NOT (score_formula_result_json ? 'coverage')
                    OR (
                        (score_formula_result_json ->> 'coverage')::numeric
                            BETWEEN 0 AND 1
                    )
                )
            )
        );

CREATE INDEX idx_push_row_score_formula_run
    ON push_row_evaluations(
        project_id, source_run_id, score_formula_digest, id
    )
    WHERE score_formula_digest IS NOT NULL;

COMMENT ON COLUMN push_profile_publication_snapshots
    .score_formula_schema_version IS
    'Generated immutable numeric formula schema; NULL for historical categorical profiles.';
COMMENT ON COLUMN push_profile_publication_snapshots
    .score_formula_digest IS
    'Generated SHA-256 of the exact profile-owned formula snapshot.';
COMMENT ON COLUMN push_evaluation_runs.score_formula_result_json IS
    'Immutable terminal audit formula calculation with evaluator-cell coverage; NULL for categorical runs.';
COMMENT ON COLUMN push_evaluation_runs.score_formula_engine_version IS
    'Generated exact deterministic audit formula engine version.';
COMMENT ON COLUMN push_evaluation_runs.score_formula_digest IS
    'Generated formula digest binding the audit result to its publication.';
COMMENT ON COLUMN push_row_evaluations.score_formula_result_json IS
    'Generated immutable row formula calculation including coverage and denominators; NULL for categorical rows.';
COMMENT ON COLUMN push_row_evaluations.score_formula_engine_version IS
    'Generated exact deterministic formula engine version.';
COMMENT ON COLUMN push_row_evaluations.score_formula_digest IS
    'Generated formula digest binding the row result to its publication.';
