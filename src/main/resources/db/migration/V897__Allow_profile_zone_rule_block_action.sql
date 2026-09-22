-- The profile-owned decision-policy contract now permits BLOCK only as the
-- action of a typed score zone rule. The V768 guard predated zoneRules and
-- rejected that valid action anywhere in the definition. Keep every existing
-- lineage and hard-gate check; scope the legacy BLOCK prohibition to the
-- remaining decision-policy fields.

ALTER TABLE push_profile_publication_snapshots
    DROP CONSTRAINT chk_push_profile_score_decision_policy;

ALTER TABLE push_profile_publication_snapshots
    ADD CONSTRAINT chk_push_profile_score_decision_policy
        CHECK (
            (
                score_decision_policy_schema_version IS NULL
                AND score_decision_policy_digest IS NULL
            )
            OR (
                score_decision_policy_schema_version IS NOT DISTINCT FROM
                    'push-score-decision-policy-v1'
                AND score_decision_policy_digest ~ '^[0-9a-f]{64}$'
                AND publication_snapshot_json #>>
                    '{score,decisionPolicy,snapshotVersion}'
                    IS NOT DISTINCT FROM
                    'push-score-decision-policy-snapshot-v1'
                AND publication_snapshot_json #>>
                    '{score,scorePolicyVersion}' IS NOT DISTINCT FROM
                    'push-score-decision-policy-v1'
                AND publication_snapshot_json #>>
                    '{score,scorePolicyDigest}' IS NOT DISTINCT FROM
                    score_decision_policy_digest
                AND publication_snapshot_json #>
                    '{score,decisionPolicy,definition}' IS NOT DISTINCT FROM
                    publication_snapshot_json #> '{form,decisionPolicy}'
                AND publication_snapshot_json #>>
                    '{score,decisionPolicy,definition,platformHardGatePolicyVersion}'
                    IS NOT DISTINCT FROM
                    'push-hard-gates-v1'
                AND NOT jsonb_path_exists(
                    (
                        publication_snapshot_json #>
                            '{score,decisionPolicy,definition}'
                    ) - 'zoneRules',
                    '$.** ? (@ == "BLOCK")'
                )
            )
        );
