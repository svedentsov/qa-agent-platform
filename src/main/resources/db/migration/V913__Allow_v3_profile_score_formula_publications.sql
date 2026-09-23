-- PCQG-REF-LANG-03: current profile successors carry the v3 formula schema.
-- Keep existing v2 publications valid and preserve the exact snapshot checks.
ALTER TABLE push_profile_publication_snapshots
    DROP CONSTRAINT chk_push_profile_numeric_score_formula;

ALTER TABLE push_profile_publication_snapshots
    ADD CONSTRAINT chk_push_profile_numeric_score_formula
        CHECK (
            (
                score_formula_schema_version IS NULL
                AND score_formula_digest IS NULL
            )
            OR (
                score_formula_schema_version IN (
                    'push-profile-score-formula-v2',
                    'push-profile-score-formula-v3'
                )
                AND score_formula_digest ~ '^[0-9a-f]{64}$'
                AND publication_snapshot_json #>>
                    '{score,scoreFormula,snapshotVersion}'
                    = 'push-profile-score-formula-snapshot-v1'
                AND publication_snapshot_json #>>
                    '{score,scoreFormula,engineVersion}'
                    = 'push-weighted-group-score-v1'
                AND publication_snapshot_json #>>
                    '{score,definitionVersion}'
                    = score_formula_schema_version
                AND publication_snapshot_json #>>
                    '{score,definitionDigest}'
                    = score_formula_digest
            )
        );
