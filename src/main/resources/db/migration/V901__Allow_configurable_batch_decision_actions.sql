-- A profile may choose how an incomplete or low-quality batch affects its
-- verdict. The inherited worst row remains mandatory; these actions can only
-- preserve or worsen the result. Keep BLOCK restricted to typed zone rules and
-- the three explicit batch-policy action fields.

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
                AND publication_snapshot_json #>>
                    '{score,decisionPolicy,definition,batchPolicy,inheritWorstRowVerdict}'
                    IS NOT DISTINCT FROM 'true'
                AND publication_snapshot_json #>>
                    '{score,decisionPolicy,definition,batchPolicy,partialFailureAction}'
                    IN ('WARN', 'REVIEW', 'BLOCK')
                AND publication_snapshot_json #>>
                    '{score,decisionPolicy,definition,batchPolicy,incompleteAuditAction}'
                    IN ('WARN', 'REVIEW', 'BLOCK')
                AND publication_snapshot_json #>>
                    '{score,decisionPolicy,definition,batchPolicy,belowMinimumAction}'
                    IN ('WARN', 'REVIEW', 'BLOCK')
                AND NOT jsonb_path_exists(
                    (
                    (
                        (
                            (
                                publication_snapshot_json #>
                                    '{score,decisionPolicy,definition}'
                            ) - 'zoneRules'
                        ) #- '{batchPolicy,partialFailureAction}'
                    ) #- '{batchPolicy,incompleteAuditAction}'
                ) #- '{batchPolicy,belowMinimumAction}',
                    '$.** ? (@ == "BLOCK")'
                )
            )
        );
